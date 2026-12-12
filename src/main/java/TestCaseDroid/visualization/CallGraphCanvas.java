package TestCaseDroid.visualization;

import TestCaseDroid.analysis.report.GraphView;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Smear-free, single-surface Swing 2D Graph Studio Canvas supporting Call Graphs,
 * Control Flow Graphs (CFG), and Interprocedural Control Flow Graphs (ICFG), with
 * built-in viewport-pinned interactive Minimap (eliminating JLayeredPane ghosting).
 */
public final class CallGraphCanvas extends JComponent {

    public enum LayoutOrientation {
        LEFT_TO_RIGHT,
        TOP_TO_BOTTOM
    }

    private static final int CG_NODE_WIDTH = 208;
    private static final int CFG_NODE_WIDTH = 304;
    private static final int NODE_HEIGHT = 68;
    private static final int LR_COLUMN_GAP = 72;
    private static final int LR_ROW_GAP = 34;
    private static final int TB_ROW_GAP = 54;
    private static final int TB_COL_GAP = 24;
    private static final int MARGIN = 42;

    private static final int MINIMAP_W = 192;
    private static final int MINIMAP_H = 124;
    private static final int MINIMAP_MARGIN = 14;
    private static final int MINIMAP_PAD = 8;

    private final Map<String, Rectangle> nodeBounds = new LinkedHashMap<>();
    private GraphView view;
    private String selectedNodeId;
    private String hoveredNodeId;
    private String searchText = "";
    private List<String> highlightedPath = Collections.emptyList();
    private final Map<String, Integer> highlightedStepIndex = new HashMap<>();
    private LayoutOrientation orientation = LayoutOrientation.LEFT_TO_RIGHT;
    private boolean minimapVisible = true;
    private double zoom = 1.0;
    private Dimension logicalSize = new Dimension(900, 640);
    private Consumer<String> selectionListener;
    private Consumer<String> doubleClickListener;
    private Runnable viewTransformListener;
    private Point dragStart;
    private Point viewportStart;
    private boolean dragged;
    private boolean draggingMinimap;

    public CallGraphCanvas() {
        setOpaque(true);
        setFont(WorkbenchTheme.uiFont(Font.PLAIN, 12f));
        setToolTipText("");
        setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
        installMouseInteraction();
    }

    public void setGraphView(GraphView view) {
        clearHighlightedPath();
        this.view = view;
        this.selectedNodeId = null;
        this.hoveredNodeId = null;
        if (view != null && !view.getNodes().isEmpty()) {
            String firstKind = view.getNodes().get(0).getKind();
            if (firstKind != null && (firstKind.startsWith("cfg-") || firstKind.startsWith("icfg-"))) {
                this.orientation = LayoutOrientation.TOP_TO_BOTTOM;
            }
        }
        rebuildLayout();
        revalidate();
        repaint();
        notifyTransformChanged();
    }

    public GraphView getGraphView() {
        return view;
    }

    public boolean isMinimapVisible() {
        return minimapVisible;
    }

    public void setMinimapVisible(boolean minimapVisible) {
        this.minimapVisible = minimapVisible;
        repaint();
    }

    public LayoutOrientation getOrientation() {
        return orientation;
    }

    public void setOrientation(LayoutOrientation orientation) {
        if (orientation != null && this.orientation != orientation) {
            this.orientation = orientation;
            rebuildLayout();
            revalidate();
            repaint();
            notifyTransformChanged();
        }
    }

    public void toggleOrientation() {
        setOrientation(orientation == LayoutOrientation.LEFT_TO_RIGHT
                ? LayoutOrientation.TOP_TO_BOTTOM
                : LayoutOrientation.LEFT_TO_RIGHT);
    }

    public double getZoom() {
        return zoom;
    }

    public void setZoom(double newZoom) {
        this.zoom = Math.max(0.25, Math.min(2.75, newZoom));
        updatePreferredSize();
        revalidate();
        repaint();
        notifyTransformChanged();
    }

    public Dimension getLogicalSize() {
        return new Dimension(logicalSize);
    }

    public Map<String, Rectangle> getNodeBoundsSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(nodeBounds));
    }

    public void setSelectionListener(Consumer<String> selectionListener) {
        this.selectionListener = selectionListener;
    }

    public void setDoubleClickListener(Consumer<String> doubleClickListener) {
        this.doubleClickListener = doubleClickListener;
    }

    public void setViewTransformListener(Runnable viewTransformListener) {
        this.viewTransformListener = viewTransformListener;
    }

    public void setHighlightedPath(List<String> orderedNodeIds) {
        highlightedStepIndex.clear();
        if (orderedNodeIds == null || orderedNodeIds.isEmpty()) {
            this.highlightedPath = Collections.emptyList();
        } else {
            this.highlightedPath = new ArrayList<>(orderedNodeIds);
            for (int i = 0; i < orderedNodeIds.size(); i++) {
                highlightedStepIndex.putIfAbsent(orderedNodeIds.get(i), i + 1);
            }
            if (view != null && view.findNode(orderedNodeIds.get(0)) != null) {
                setSelectedNode(orderedNodeIds.get(0));
            }
        }
        repaint();
    }

    public List<String> getHighlightedPath() {
        return Collections.unmodifiableList(highlightedPath);
    }

    public void clearHighlightedPath() {
        setHighlightedPath(Collections.emptyList());
    }

    public void setSelectedNode(String nodeId) {
        if (view == null || nodeId == null || view.findNode(nodeId) == null) {
            return;
        }
        selectedNodeId = nodeId;
        Rectangle bounds = nodeBounds.get(nodeId);
        if (bounds != null) {
            int pad = 36;
            Rectangle scaled = new Rectangle(
                    Math.max(0, (int) (bounds.x * zoom) - pad),
                    Math.max(0, (int) (bounds.y * zoom) - pad),
                    (int) (bounds.width * zoom) + pad * 2,
                    (int) (bounds.height * zoom) + pad * 2);
            scrollRectToVisible(scaled);
        }
        repaint();
        notifyTransformChanged();
        if (selectionListener != null) {
            selectionListener.accept(nodeId);
        }
    }

    public String getSelectedNodeId() {
        return selectedNodeId;
    }

    public void setSearchText(String searchText) {
        this.searchText = searchText == null
                ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        repaint();
    }

    private boolean matches(GraphView.Node node) {
        return !searchText.isEmpty()
                && (node.getLabel().toLowerCase(Locale.ROOT).contains(searchText)
                || node.getId().toLowerCase(Locale.ROOT).contains(searchText)
                || (node.getGroup() != null && node.getGroup().toLowerCase(Locale.ROOT).contains(searchText)));
    }

    public void selectNextMatch() {
        if (view == null || searchText.isEmpty()) return;
        List<GraphView.Node> nodes = view.getNodes();
        int start = nodes.indexOf(view.findNode(selectedNodeId));
        for (int offset = 1; offset <= nodes.size(); offset++) {
            GraphView.Node node = nodes.get((start + offset) % nodes.size());
            if (matches(node)) {
                setSelectedNode(node.getId());
                return;
            }
        }
    }

    public void resetView() {
        zoom = 1.0;
        updatePreferredSize();
        revalidate();
        JViewport viewport = currentViewport();
        if (viewport != null) {
            viewport.setViewPosition(new Point(0, 0));
        }
        repaint();
        notifyTransformChanged();
    }

    public void fitToViewport() {
        JViewport viewport = currentViewport();
        if (viewport == null || logicalSize.width <= 0 || logicalSize.height <= 0) {
            resetView();
            return;
        }
        Dimension ext = viewport.getExtentSize();
        if (ext.width <= 40 || ext.height <= 40) {
            resetView();
            return;
        }
        double sx = (ext.width - 24.0) / logicalSize.width;
        double sy = (ext.height - 24.0) / logicalSize.height;
        double targetZoom = Math.max(0.3, Math.min(1.35, Math.min(sx, sy)));
        setZoom(targetZoom);
        viewport.setViewPosition(new Point(0, 0));
        repaint();
        notifyTransformChanged();
    }

    public void writePng(Path output) throws IOException {
        double exportScale = Math.min(2.0,
                Math.min(12000.0 / Math.max(1, logicalSize.width),
                        12000.0 / Math.max(1, logicalSize.height)));
        exportScale = Math.min(exportScale, Math.sqrt(16_000_000.0 / logicalSize.width / logicalSize.height));
        if (exportScale < 0.15) throw new IOException("Graph too large for PNG. Reduce the scope or export DOT.");
        int width = Math.max(1, (int) Math.ceil(logicalSize.width * exportScale));
        int height = Math.max(1, (int) Math.ceil(logicalSize.height * exportScale));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            WorkbenchTheme.Palette p = WorkbenchTheme.palette();
            graphics.setColor(p.canvasBg);
            graphics.fillRect(0, 0, width, height);
            graphics.scale(exportScale, exportScale);
            paintDotGrid(graphics, logicalSize.width, logicalSize.height, p);
            paintGraph(graphics);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", output.toFile());
    }

    public void writeDot(Path output) throws IOException {
        Files.write(output, toDotString().getBytes(StandardCharsets.UTF_8));
    }

    public String toDotString() {
        StringBuilder sb = new StringBuilder();
        sb.append("digraph TestCaseDroid {\n");
        sb.append("  rankdir=").append(orientation == LayoutOrientation.LEFT_TO_RIGHT ? "LR" : "TB").append(";\n");
        sb.append("  node [shape=box, style=\"rounded,filled\", fontname=\"Helvetica\", fillcolor=\"#F8FAFC\"];\n");
        if (view != null) {
            for (GraphView.Node node : view.getNodes()) {
                sb.append("  \"").append(escapeDot(node.getId())).append("\" [label=\"")
                        .append(escapeDot(node.getLabel())).append("\"];\n");
            }
            for (GraphView.Edge edge : view.getEdges()) {
                sb.append("  \"").append(escapeDot(edge.getSource())).append("\" -> \"")
                        .append(escapeDot(edge.getTarget())).append("\" [label=\"")
                        .append(escapeDot(edge.getLabel())).append("\"];\n");
            }
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String escapeDot(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(
                (int) Math.ceil(logicalSize.width * zoom),
                (int) Math.ceil(logicalSize.height * zoom));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        // IMPORTANT: Never call setBackground() or any mutating setter inside paintComponent!
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();

        Graphics2D gFill = (Graphics2D) graphics.create();
        try {
            gFill.setColor(p.canvasBg);
            gFill.fillRect(0, 0, getWidth(), getHeight());
        } finally {
            gFill.dispose();
        }

        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.scale(zoom, zoom);
            int w = Math.max(logicalSize.width, (int) Math.ceil(getWidth() / zoom));
            int h = Math.max(logicalSize.height, (int) Math.ceil(getHeight() / zoom));
            paintDotGrid(g2, w, h, p);
            g2.translate(offsetX() / zoom, offsetY() / zoom);
            paintGraph(g2);
        } finally {
            g2.dispose();
        }

        if (minimapVisible && !nodeBounds.isEmpty()) {
            Graphics2D gMap = (Graphics2D) graphics.create();
            try {
                paintMinimapInViewport(gMap, p);
            } finally {
                gMap.dispose();
            }
        }
    }

    private Rectangle currentMinimapRect() {
        JViewport vp = currentViewport();
        if (vp != null) {
            Rectangle vr = vp.getViewRect();
            if (vr.width < 400 || vr.height < 280
                    || (logicalSize.width * zoom <= vr.width && logicalSize.height * zoom <= vr.height)) {
                return null;
            }
            return new Rectangle(
                    vr.x + vr.width - MINIMAP_W - MINIMAP_MARGIN,
                    vr.y + vr.height - MINIMAP_H - MINIMAP_MARGIN,
                    MINIMAP_W,
                    MINIMAP_H);
        }
        if (getWidth() < 320 || getHeight() < 220) {
            return null;
        }
        return new Rectangle(
                getWidth() - MINIMAP_W - MINIMAP_MARGIN,
                getHeight() - MINIMAP_H - MINIMAP_MARGIN,
                MINIMAP_W,
                MINIMAP_H);
    }

    private void paintMinimapInViewport(Graphics2D g2, WorkbenchTheme.Palette p) {
        Rectangle rect = currentMinimapRect();
        if (rect == null) {
            return;
        }
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g2.setColor(p.shadow);
        g2.fill(new RoundRectangle2D.Double(rect.x + 2, rect.y + 3, rect.width, rect.height, 12, 12));
        g2.setColor(p.surface);
        RoundRectangle2D box = new RoundRectangle2D.Double(rect.x, rect.y, rect.width, rect.height, 12, 12);
        g2.fill(box);
        g2.setColor(p.border);
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(box);

        double availW = rect.width - MINIMAP_PAD * 2;
        double availH = rect.height - MINIMAP_PAD * 2;
        double scale = Math.min(availW / Math.max(1, logicalSize.width),
                availH / Math.max(1, logicalSize.height));
        double ox = rect.x + (rect.width - logicalSize.width * scale) / 2.0;
        double oy = rect.y + (rect.height - logicalSize.height * scale) / 2.0;

        for (Map.Entry<String, Rectangle> entry : nodeBounds.entrySet()) {
            String id = entry.getKey();
            Rectangle r = entry.getValue();
            int nx = (int) Math.round(ox + r.x * scale);
            int ny = (int) Math.round(oy + r.y * scale);
            int nw = Math.max(4, (int) Math.round(r.width * scale));
            int nh = Math.max(3, (int) Math.round(r.height * scale));
            if (id.equals(selectedNodeId)) {
                g2.setColor(p.accent);
            } else if (highlightedStepIndex.containsKey(id)) {
                g2.setColor(p.amber);
            } else {
                g2.setColor(p.emerald);
            }
            g2.fillRect(nx, ny, nw, nh);
        }

        JViewport vp = currentViewport();
        if (vp != null) {
            Point vpPos = vp.getViewPosition();
            Dimension ext = vp.getExtentSize();
            int vx = (int) Math.round(ox + (vpPos.x / zoom) * scale);
            int vy = (int) Math.round(oy + (vpPos.y / zoom) * scale);
            int vw = Math.min(rect.width - 4, Math.max(12, (int) Math.round((ext.width / zoom) * scale)));
            int vh = Math.min(rect.height - 4, Math.max(10, (int) Math.round((ext.height / zoom) * scale)));
            vx = Math.max(rect.x + 2, Math.min(rect.x + rect.width - vw - 2, vx));
            vy = Math.max(rect.y + 2, Math.min(rect.y + rect.height - vh - 2, vy));

            g2.setColor(new Color(p.accent.getRed(), p.accent.getGreen(), p.accent.getBlue(), 42));
            g2.fill(new RoundRectangle2D.Double(vx, vy, vw, vh, 4, 4));
            g2.setColor(p.accent);
            g2.setStroke(new BasicStroke(1.3f));
            g2.draw(new RoundRectangle2D.Double(vx, vy, vw, vh, 4, 4));
        }
    }

    private void panViaMinimap(Point canvasPoint) {
        Rectangle rect = currentMinimapRect();
        JViewport vp = currentViewport();
        if (rect == null || vp == null || logicalSize.width <= 0 || logicalSize.height <= 0) {
            return;
        }
        double availW = rect.width - MINIMAP_PAD * 2;
        double availH = rect.height - MINIMAP_PAD * 2;
        double scale = Math.min(availW / Math.max(1, logicalSize.width),
                availH / Math.max(1, logicalSize.height));
        double ox = rect.x + (rect.width - logicalSize.width * scale) / 2.0;
        double oy = rect.y + (rect.height - logicalSize.height * scale) / 2.0;

        double logicalX = (canvasPoint.x - ox) / scale;
        double logicalY = (canvasPoint.y - oy) / scale;
        Dimension ext = vp.getExtentSize();

        int targetX = (int) Math.round(logicalX * zoom - ext.width / 2.0);
        int targetY = (int) Math.round(logicalY * zoom - ext.height / 2.0);
        int maxX = Math.max(0, getWidth() - ext.width);
        int maxY = Math.max(0, getHeight() - ext.height);

        vp.setViewPosition(new Point(
                Math.max(0, Math.min(maxX, targetX)),
                Math.max(0, Math.min(maxY, targetY))));
        repaint();
    }

    private JViewport currentViewport() {
        return (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
    }

    private void paintDotGrid(Graphics2D g2, int width, int height, WorkbenchTheme.Palette p) {
        g2.setColor(p.canvasGrid);
        int step = 26;
        Rectangle clip = g2.getClipBounds();
        if (clip == null) clip = new Rectangle(0, 0, width, height);
        for (int x = step * (clip.x / step) + step / 2; x < clip.x + clip.width; x += step) {
            for (int y = step * (clip.y / step) + step / 2; y < clip.y + clip.height; y += step) {
                g2.fillRect(x, y, 2, 2);
            }
        }
    }

    void paintGraph(Graphics2D graphics) {
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        if (view == null || view.getNodes().isEmpty()) {
            graphics.setColor(p.textSecondary);
            graphics.setFont(WorkbenchTheme.uiFont(Font.BOLD, 15f));
            graphics.drawString(
                    I18n.t("打开编译目录或 JAR", "Open compiled classes or a JAR"),
                    MARGIN, MARGIN + 10);
            graphics.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 12.5f));
            graphics.setColor(p.textMuted);
            graphics.drawString(
                    I18n.t("拖入文件后，双击项目树中的方法构建关系图。",
                            "Select a method in the Workspace Explorer or pick a Preset above."),
                    MARGIN, MARGIN + 34);
            return;
        }

        for (GraphView.Edge edge : view.getEdges()) {
            paintEdge(graphics, edge, p);
        }
        for (GraphView.Node node : view.getNodes()) {
            paintNode(graphics, node, p);
        }
    }

    private boolean isHighlightedEdge(GraphView.Edge edge) {
        if (highlightedPath.size() < 2) {
            return false;
        }
        for (int i = 0; i < highlightedPath.size() - 1; i++) {
            if (highlightedPath.get(i).equals(edge.getSource())
                    && highlightedPath.get(i + 1).equals(edge.getTarget())) {
                return true;
            }
        }
        return false;
    }

    private void paintEdge(Graphics2D graphics, GraphView.Edge edge, WorkbenchTheme.Palette p) {
        Rectangle source = nodeBounds.get(edge.getSource());
        Rectangle target = nodeBounds.get(edge.getTarget());
        if (source == null || target == null) {
            return;
        }

        boolean onWitnessPath = isHighlightedEdge(edge);
        boolean touchesSelected = edge.getSource().equals(selectedNodeId)
                || edge.getTarget().equals(selectedNodeId);
        boolean dimmed = !highlightedPath.isEmpty() && !onWitnessPath;

        Composite oldComp = graphics.getComposite();
        if (dimmed) {
            graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.52f));
        }

        Color edgeColor = resolveEdgeColor(edge, onWitnessPath, touchesSelected, p);
        float strokeWidth = onWitnessPath ? 3.0f : (touchesSelected ? 2.2f : 1.35f);
        if ("EXCEPTION".equalsIgnoreCase(edge.getKind()) || "RETURN".equalsIgnoreCase(edge.getKind())) {
            graphics.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    10f, new float[]{6f, 4f}, 0f));
        } else {
            graphics.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        }
        graphics.setColor(edgeColor);

        Point labelAnchor;
        if (edge.getSource().equals(edge.getTarget())) {
            int sx = source.x + source.width - 28;
            int sy = source.y;
            int ex = source.x + source.width;
            int ey = source.y + 22;
            CubicCurve2D selfLoop = new CubicCurve2D.Double(
                    sx, sy,
                    sx + 24, sy - 42,
                    ex + 42, ey - 24,
                    ex, ey);
            graphics.draw(selfLoop);
            paintArrowHead(graphics, ex, ey, ex + 12, ey - 6);
            labelAnchor = new Point(ex + 16, sy - 14);
        } else if (orientation == LayoutOrientation.LEFT_TO_RIGHT) {
            int startX = source.x + source.width;
            int startY = source.y + source.height / 2;
            int endX = target.x;
            int endY = target.y + target.height / 2;

            if (endX - startX > LR_COLUMN_GAP && Math.abs(startY - endY) > NODE_HEIGHT) {
                int tipY = endY + (startY < endY ? -target.height / 2 : target.height / 2);
                int tipX = target.x + target.width / 2;
                graphics.draw(new CubicCurve2D.Double(startX, startY, tipX, startY, tipX, startY, tipX, tipY));
                paintArrowHead(graphics, tipX, tipY, tipX, startY);
                labelAnchor = new Point((startX + tipX) / 2, startY);
            } else if (endX >= startX + 16) {
                double control = Math.max(46, (endX - startX) * 0.46);
                CubicCurve2D curve = new CubicCurve2D.Double(
                        startX, startY,
                        startX + control, startY,
                        endX - control, endY,
                        endX, endY);
                graphics.draw(curve);
                paintArrowHead(graphics, endX, endY, (int) (endX - control), endY);
                labelAnchor = new Point((startX + endX) / 2, (startY + endY) / 2 - 6);
            } else {
                int bend = Math.max(source.y + source.height, target.y + target.height) + 36;
                CubicCurve2D curve = new CubicCurve2D.Double(
                        startX, startY,
                        startX + 54, bend,
                        endX - 54, bend,
                        endX, endY);
                graphics.draw(curve);
                paintArrowHead(graphics, endX, endY, endX - 20, bend);
                labelAnchor = new Point((startX + endX) / 2, bend - 6);
            }
        } else {
            int startX = source.x + source.width / 2;
            int startY = source.y + source.height;
            int endX = target.x + target.width / 2;
            int endY = target.y;

            if (endY - startY > TB_ROW_GAP && Math.abs(startX - endX) > target.width / 2) {
                int tipX = endX + (startX < endX ? -target.width / 2 : target.width / 2);
                int tipY = target.y + target.height / 2;
                graphics.draw(new CubicCurve2D.Double(startX, startY, startX, tipY, startX, tipY, tipX, tipY));
                paintArrowHead(graphics, tipX, tipY, startX, tipY);
                labelAnchor = new Point(startX, (startY + tipY) / 2);
            } else if (endY >= startY + 12) {
                double control = Math.max(32, (endY - startY) * 0.45);
                CubicCurve2D curve = new CubicCurve2D.Double(
                        startX, startY,
                        startX, startY + control,
                        endX, endY - control,
                        endX, endY);
                graphics.draw(curve);
                paintArrowHead(graphics, endX, endY, endX, (int) (endY - control));
                labelAnchor = new Point((startX + endX) / 2, (startY + endY) / 2);
            } else {
                int rightOut = Math.max(source.x + source.width, target.x + target.width) + 46;
                int sX = source.x + source.width;
                int sY = source.y + source.height / 2;
                int eX = target.x + target.width;
                int eY = target.y + target.height / 2;
                CubicCurve2D backCurve = new CubicCurve2D.Double(
                        sX, sY,
                        rightOut, sY,
                        rightOut, eY,
                        eX, eY);
                graphics.draw(backCurve);
                paintArrowHead(graphics, eX, eY, rightOut, eY);
                labelAnchor = new Point(rightOut - 12, (sY + eY) / 2);
            }
        }

        paintEdgeLabelIfMeaningful(graphics, edge, labelAnchor, edgeColor, p);
        graphics.setComposite(oldComp);
    }

    private Color resolveEdgeColor(GraphView.Edge edge,
                                   boolean onWitnessPath,
                                   boolean touchesSelected,
                                   WorkbenchTheme.Palette p) {
        if (onWitnessPath) {
            return p.amber;
        }
        String k = edge.getKind() == null ? "" : edge.getKind().toUpperCase(Locale.ROOT);
        if ("TRUE".equals(k)) {
            return p.emerald;
        }
        if ("FALSE".equals(k) || "EXCEPTION".equals(k)) {
            return p.rose;
        }
        if ("CALL".equals(k)) {
            return p.accent;
        }
        if ("RETURN".equals(k) || "BACK_EDGE".equals(k)) {
            return p.violet;
        }
        return touchesSelected ? p.accent : p.edgeDefault;
    }

    private void paintEdgeLabelIfMeaningful(Graphics2D g2,
                                            GraphView.Edge edge,
                                            Point anchor,
                                            Color edgeColor,
                                            WorkbenchTheme.Palette p) {
        if (anchor == null) {
            return;
        }
        String kind = edge.getKind() == null ? "" : edge.getKind().toUpperCase(Locale.ROOT);
        String pill = null;
        if ("TRUE".equals(kind) || "FALSE".equals(kind) || "CALL".equals(kind)
                || "RETURN".equals(kind) || "EXCEPTION".equals(kind)
                || "CASE".equals(kind) || "DEFAULT".equals(kind) || "BACK_EDGE".equals(kind)) {
            pill = kind;
        } else if (edge.getCount() > 1) {
            pill = edge.getCount() + "x";
        }
        if (pill == null) {
            return;
        }

        g2.setFont(WorkbenchTheme.uiFont(Font.BOLD, 9.5f));
        FontMetrics fm = g2.getFontMetrics();
        int pw = fm.stringWidth(pill) + 10;
        int ph = 16;
        int px = anchor.x - pw / 2;
        int py = anchor.y - ph / 2;

        g2.setStroke(new BasicStroke(1f));
        g2.setColor(p.surface);
        g2.fill(new RoundRectangle2D.Double(px, py, pw, ph, 8, 8));
        g2.setColor(edgeColor);
        g2.draw(new RoundRectangle2D.Double(px, py, pw, ph, 8, 8));
        g2.drawString(pill, px + 5, py + ((ph - fm.getHeight()) / 2) + fm.getAscent());
    }

    private void paintArrowHead(Graphics2D graphics, int tipX, int tipY, int fromX, int fromY) {
        double dx = tipX - fromX;
        double dy = tipY - fromY;
        double angle = Math.atan2(dy, dx);
        int len = 9;
        double spread = Math.toRadians(27);

        Polygon arrow = new Polygon();
        arrow.addPoint(tipX, tipY);
        arrow.addPoint(
                (int) Math.round(tipX - len * Math.cos(angle - spread)),
                (int) Math.round(tipY - len * Math.sin(angle - spread)));
        arrow.addPoint(
                (int) Math.round(tipX - len * Math.cos(angle + spread)),
                (int) Math.round(tipY - len * Math.sin(angle + spread)));
        graphics.fill(arrow);
    }

    private void paintNode(Graphics2D graphics, GraphView.Node node, WorkbenchTheme.Palette p) {
        Rectangle bounds = nodeBounds.get(node.getId());
        if (bounds == null) {
            return;
        }
        boolean selected = node.getId().equals(selectedNodeId);
        boolean hovered = node.getId().equals(hoveredNodeId);
        Integer stepNo = highlightedStepIndex.get(node.getId());
        boolean onWitnessPath = stepNo != null;
        boolean dimmed = !highlightedPath.isEmpty() && !onWitnessPath && !selected;

        boolean matchesSearch = matches(node);

        Composite oldComp = graphics.getComposite();
        if (dimmed) {
            graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.62f));
        }

        Color stripeColor;
        Color tintBg;
        String badgeText;
        String kind = node.getKind() == null ? "method" : node.getKind();

        if (node.isRecursive()) {
            stripeColor = p.rose;
            tintBg = p.roseSoft;
            badgeText = kind.startsWith("cfg-") ? "LOOP" : "CYCLE";
        } else if ("cfg-entry".equals(kind) || (node.getDepth() == 0 && "method".equals(kind))) {
            stripeColor = p.accent;
            tintBg = p.accentSoft;
            badgeText = "ENTRY";
        } else if ("cfg-branch".equals(kind)) {
            stripeColor = p.violet;
            tintBg = p.violetSoft;
            badgeText = "BRANCH";
        } else if ("call-site".equals(kind) || "cfg-invoke".equals(kind) || "icfg-call".equals(kind)) {
            stripeColor = p.accent;
            tintBg = p.accentSoft;
            badgeText = "CALL";
        } else if ("cfg-return".equals(kind)) {
            stripeColor = p.textMuted;
            tintBg = p.surfaceAlt;
            badgeText = "EXIT";
        } else if (node.isLibrary()) {
            stripeColor = p.textMuted;
            tintBg = p.surfaceAlt;
            badgeText = "LIB";
        } else {
            stripeColor = p.emerald;
            tintBg = p.emeraldSoft;
            badgeText = kind.toUpperCase(Locale.ROOT).replace("CFG-", "").replace("ICFG-", "");
        }

        Color cardFill = matchesSearch ? p.amberSoft : p.surface;
        Color borderColor = onWitnessPath
                ? p.amber
                : (selected ? p.accent : (hovered ? stripeColor : p.border));

        graphics.setColor(p.shadow);
        graphics.fill(new RoundRectangle2D.Double(
                bounds.x + 2, bounds.y + 4, bounds.width, bounds.height, 14, 14));

        RoundRectangle2D cardShape = new RoundRectangle2D.Double(
                bounds.x, bounds.y, bounds.width, bounds.height, 14, 14);
        graphics.setColor(cardFill);
        graphics.fill(cardShape);

        ShapeClipHelper.withClip(graphics, cardShape, () -> {
            graphics.setColor(stripeColor);
            graphics.fillRect(bounds.x, bounds.y, 5, bounds.height);
        });

        graphics.setColor(borderColor);
        graphics.setStroke(new BasicStroke(selected || onWitnessPath ? 2.6f : (hovered ? 1.8f : 1.2f)));
        graphics.draw(cardShape);

        graphics.setFont(WorkbenchTheme.uiFont(Font.BOLD, 9.5f));
        FontMetrics badgeFm = graphics.getFontMetrics();
        int badgeW = badgeFm.stringWidth(badgeText) + 10;
        int badgeX = bounds.x + bounds.width - badgeW - 9;
        int badgeY = bounds.y + 8;
        graphics.setColor(tintBg);
        graphics.fill(new RoundRectangle2D.Double(badgeX, badgeY, badgeW, 16, 8, 8));
        graphics.setColor(stripeColor);
        graphics.drawString(badgeText, badgeX + 5, badgeY + 12);

        int textMaxW = Math.max(60, badgeX - (bounds.x + 14) - 6);
        graphics.setColor(p.textPrimary);
        graphics.setFont(WorkbenchTheme.uiFont(Font.BOLD, 14f));
        FontMetrics titleFm = graphics.getFontMetrics();
        String title = node.getLabel();
        if ("method".equals(kind)) {
            int open = title.indexOf('(');
            if (open >= 0) title = title.substring(title.lastIndexOf('.', open) + 1);
        }
        graphics.drawString(ellipsize(title, titleFm, textMaxW),
                bounds.x + 13, bounds.y + 23);

        graphics.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 12f));
        graphics.setColor(p.textSecondary);
        String group = node.getGroup() == null ? "" : node.getGroup();
        if ("method".equals(kind)) group = group.substring(group.lastIndexOf('.') + 1);
        Object line = node.getDetails().get("sourceLine");
        String meta = group + (line instanceof Number && ((Number) line).intValue() > 0 ? "   ·   L" + line : "");
        graphics.drawString(ellipsize(meta, graphics.getFontMetrics(), bounds.width - 24),
                bounds.x + 13, bounds.y + 47);

        if (onWitnessPath) {
            String stepStr = String.valueOf(stepNo);
            graphics.setFont(WorkbenchTheme.uiFont(Font.BOLD, 10.5f));
            int d = 22;
            int sx = bounds.x - 7;
            int sy = bounds.y - 8;
            graphics.setColor(p.amber);
            graphics.fill(new Ellipse2D.Double(sx, sy, d, d));
            graphics.setColor(Color.WHITE);
            FontMetrics sfm = graphics.getFontMetrics();
            graphics.drawString(stepStr,
                    sx + (d - sfm.stringWidth(stepStr)) / 2,
                    sy + ((d - sfm.getHeight()) / 2) + sfm.getAscent());
        }

        graphics.setComposite(oldComp);
    }

    private static String ellipsize(String value, FontMetrics metrics, int maxWidth) {
        if (value == null) {
            return "";
        }
        if (metrics.stringWidth(value) <= maxWidth) {
            return value;
        }
        String ellipsis = "...";
        int length = value.length();
        while (length > 1 && metrics.stringWidth(value.substring(0, length) + ellipsis) > maxWidth) {
            length--;
        }
        return value.substring(0, Math.max(1, length)) + ellipsis;
    }

    private int activeNodeWidth() {
        if (view != null && !view.getNodes().isEmpty()) {
            String k = view.getNodes().get(0).getKind();
            if (k != null && (k.startsWith("cfg-") || k.startsWith("icfg-"))) {
                return CFG_NODE_WIDTH;
            }
        }
        return CG_NODE_WIDTH;
    }

    // Longest DAG levels keep a short route from putting a shared sink beside its own caller.
    // Preserve the analyzer's depths for cyclic graphs and control-flow views.
    private Map<String, Integer> displayLevels() {
        if (!"method".equals(view.getNodes().get(0).getKind())) return Collections.emptyMap();
        Map<String, List<String>> outgoing = new HashMap<>();
        Map<String, Integer> degree = new HashMap<>();
        Map<String, Integer> levels = new HashMap<>();
        for (GraphView.Node n : view.getNodes()) levels.put(n.getId(), 0);
        for (GraphView.Edge e : view.getEdges()) {
            outgoing.computeIfAbsent(e.getSource(), k -> new ArrayList<>()).add(e.getTarget());
            degree.merge(e.getTarget(), 1, Integer::sum);
        }
        java.util.Queue<String> roots = new java.util.ArrayDeque<>();
        for (String id : levels.keySet()) if (!degree.containsKey(id)) roots.add(id);
        int processed = 0;
        while (!roots.isEmpty()) {
            String id = roots.remove();
            processed++;
            for (String to : outgoing.getOrDefault(id, Collections.emptyList())) {
                levels.merge(to, levels.get(id) + 1, Math::max);
                if (degree.merge(to, -1, Integer::sum) == 0) roots.add(to);
            }
        }
        return processed == levels.size() ? levels : Collections.emptyMap();
    }

    private void rebuildLayout() {
        nodeBounds.clear();
        if (view == null || view.getNodes().isEmpty()) {
            logicalSize = new Dimension(900, 640);
            updatePreferredSize();
            return;
        }

        Map<String, Integer> levels = displayLevels();
        Map<Integer, List<GraphView.Node>> layers = new TreeMap<>();
        for (GraphView.Node node : view.getNodes()) {
            layers.computeIfAbsent(levels.getOrDefault(node.getId(), node.getDepth()), ignored -> new ArrayList<>()).add(node);
        }

        Map<String, List<String>> preds = new HashMap<>();
        for (GraphView.Edge e : view.getEdges()) {
            if (!e.getSource().equals(e.getTarget())) {
                preds.computeIfAbsent(e.getTarget(), ignored -> new ArrayList<>()).add(e.getSource());
            }
        }

        Map<String, Integer> orderInPrevLayer = new HashMap<>();
        List<List<GraphView.Node>> orderedLayers = new ArrayList<>();
        for (List<GraphView.Node> layerNodes : layers.values()) {
            if (!orderInPrevLayer.isEmpty()) {
                layerNodes.sort(Comparator.comparingDouble((GraphView.Node n) -> {
                    List<String> incoming = preds.get(n.getId());
                    if (incoming == null || incoming.isEmpty()) {
                        return Double.MAX_VALUE / 2;
                    }
                    double sum = 0;
                    int count = 0;
                    for (String src : incoming) {
                        Integer pos = orderInPrevLayer.get(src);
                        if (pos != null) {
                            sum += pos;
                            count++;
                        }
                    }
                    return count == 0 ? Double.MAX_VALUE / 2 : sum / count;
                }).thenComparing(GraphView.Node::getId));
            }
            orderInPrevLayer.clear();
            for (int i = 0; i < layerNodes.size(); i++) {
                orderInPrevLayer.put(layerNodes.get(i).getId(), i);
            }
            orderedLayers.add(layerNodes);
        }

        int nodeW = activeNodeWidth();
        int maxBreadthCount = 1;
        for (List<GraphView.Node> l : orderedLayers) {
            maxBreadthCount = Math.max(maxBreadthCount, l.size());
        }

        if (orientation == LayoutOrientation.LEFT_TO_RIGHT) {
            int totalHeightContent = maxBreadthCount * NODE_HEIGHT + Math.max(0, maxBreadthCount - 1) * LR_ROW_GAP;
            int col = 0;
            for (List<GraphView.Node> layer : orderedLayers) {
                int layerHeight = layer.size() * NODE_HEIGHT + Math.max(0, layer.size() - 1) * LR_ROW_GAP;
                int startY = MARGIN + Math.max(0, (totalHeightContent - layerHeight) / 2);
                int x = MARGIN + col * (nodeW + LR_COLUMN_GAP);
                int y = startY;
                for (GraphView.Node node : layer) {
                    nodeBounds.put(node.getId(), new Rectangle(x, y, nodeW, NODE_HEIGHT));
                    y += NODE_HEIGHT + LR_ROW_GAP;
                }
                col++;
            }
            logicalSize = new Dimension(
                    MARGIN * 2 + col * nodeW + Math.max(0, col - 1) * LR_COLUMN_GAP,
                    MARGIN * 2 + totalHeightContent);
        } else {
            int totalWidthContent = maxBreadthCount * nodeW + Math.max(0, maxBreadthCount - 1) * TB_COL_GAP;
            int row = 0;
            for (List<GraphView.Node> layer : orderedLayers) {
                int layerWidth = layer.size() * nodeW + Math.max(0, layer.size() - 1) * TB_COL_GAP;
                int startX = MARGIN + Math.max(0, (totalWidthContent - layerWidth) / 2);
                int y = MARGIN + row * (NODE_HEIGHT + TB_ROW_GAP);
                int x = startX;
                for (GraphView.Node node : layer) {
                    nodeBounds.put(node.getId(), new Rectangle(x, y, nodeW, NODE_HEIGHT));
                    x += nodeW + TB_COL_GAP;
                }
                row++;
            }
            logicalSize = new Dimension(
                    MARGIN * 2 + totalWidthContent,
                    MARGIN * 2 + row * NODE_HEIGHT + Math.max(0, row - 1) * TB_ROW_GAP);
        }
        updatePreferredSize();
    }

    private void updatePreferredSize() {
        setPreferredSize(getPreferredSize());
    }

    private void notifyTransformChanged() {
        if (viewTransformListener != null) {
            viewTransformListener.run();
        }
    }

    private int offsetX() {
        return Math.max(0, (getWidth() - getPreferredSize().width) / 2);
    }

    private int offsetY() {
        return Math.max(0, (getHeight() - getPreferredSize().height) / 2);
    }

    private String nodeAt(Point point) {
        int logicalX = (int) ((point.x - offsetX()) / zoom);
        int logicalY = (int) ((point.y - offsetY()) / zoom);
        for (Map.Entry<String, Rectangle> entry : nodeBounds.entrySet()) {
            if (entry.getValue().contains(logicalX, logicalY)) {
                return entry.getKey();
            }
        }
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Rectangle mapRect = minimapVisible ? currentMinimapRect() : null;
        if (mapRect != null && mapRect.contains(event.getPoint())) {
            return I18n.t("缩略小地图 — 点击或拖拽快速定位视口", "Minimap — click or drag to pan viewport");
        }
        String nodeId = nodeAt(event.getPoint());
        if (nodeId == null || view == null) {
            return null;
        }
        GraphView.Node node = view.findNode(nodeId);
        if (node == null) {
            return null;
        }
        return "<html><b>" + html(node.getLabel()) + "</b><br><span style='color:#64748b'>"
                + html(node.getId()) + "</span><br>Kind: " + html(node.getKind())
                + " | Depth: " + node.getDepth()
                + " | In: " + node.getFanIn() + " / Out: " + node.getFanOut() + "</html>";
    }

    private void installMouseInteraction() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                Rectangle mapRect = minimapVisible ? currentMinimapRect() : null;
                if (mapRect != null && mapRect.contains(event.getPoint())) {
                    draggingMinimap = true;
                    panViaMinimap(event.getPoint());
                    return;
                }
                draggingMinimap = false;
                dragStart = event.getPoint();
                dragged = false;
                JViewport viewport = currentViewport();
                viewportStart = viewport == null ? null : viewport.getViewPosition();
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }

            @Override
            public void mouseMoved(MouseEvent event) {
                Rectangle mapRect = minimapVisible ? currentMinimapRect() : null;
                if (mapRect != null && mapRect.contains(event.getPoint())) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    return;
                }
                String hit = nodeAt(event.getPoint());
                if ((hit == null && hoveredNodeId != null)
                        || (hit != null && !hit.equals(hoveredNodeId))) {
                    hoveredNodeId = hit;
                    setCursor(Cursor.getPredefinedCursor(
                            hit != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent event) {
                if (hoveredNodeId != null) {
                    hoveredNodeId = null;
                    repaint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (draggingMinimap) {
                    panViaMinimap(event.getPoint());
                    return;
                }
                if (dragStart == null || viewportStart == null) {
                    return;
                }
                int dx = dragStart.x - event.getX();
                int dy = dragStart.y - event.getY();
                if (Math.abs(dx) + Math.abs(dy) > 4) {
                    dragged = true;
                }
                JViewport viewport = currentViewport();
                if (viewport != null) {
                    int maxX = Math.max(0, getWidth() - viewport.getWidth());
                    int maxY = Math.max(0, getHeight() - viewport.getHeight());
                    viewport.setViewPosition(new Point(
                            Math.max(0, Math.min(maxX, viewportStart.x + dx)),
                            Math.max(0, Math.min(maxY, viewportStart.y + dy))));
                    repaint();
                    notifyTransformChanged();
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (draggingMinimap) {
                    draggingMinimap = false;
                    return;
                }
                setCursor(Cursor.getPredefinedCursor(
                        hoveredNodeId != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                if (!dragged) {
                    String nodeId = nodeAt(event.getPoint());
                    if (nodeId != null) {
                        setSelectedNode(nodeId);
                        if (event.getClickCount() == 2 && doubleClickListener != null) {
                            doubleClickListener.accept(nodeId);
                        }
                    }
                }
                dragStart = null;
                viewportStart = null;
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                if (!event.isControlDown() && !event.isMetaDown()) {
                    JViewport vp = currentViewport();
                    if (vp != null) {
                        Point pos = vp.getViewPosition();
                        int delta = event.getUnitsToScroll() * 18;
                        if (event.isShiftDown()) {
                            int maxX = Math.max(0, getWidth() - vp.getWidth());
                            vp.setViewPosition(new Point(Math.max(0, Math.min(maxX, pos.x + delta)), pos.y));
                        } else {
                            int maxY = Math.max(0, getHeight() - vp.getHeight());
                            vp.setViewPosition(new Point(pos.x, Math.max(0, Math.min(maxY, pos.y + delta))));
                        }
                        repaint();
                    }
                    return;
                }
                event.consume();
                double oldZoom = zoom;
                double factor = event.getWheelRotation() < 0 ? 1.12 : 1.0 / 1.12;
                double nextZoom = Math.max(0.25, Math.min(2.75, oldZoom * factor));
                if (Math.abs(nextZoom - oldZoom) < 1e-4) {
                    return;
                }

                JViewport viewport = currentViewport();
                Point mousePt = event.getPoint();
                double logicalX = (mousePt.x - offsetX()) / oldZoom;
                double logicalY = (mousePt.y - offsetY()) / oldZoom;

                zoom = nextZoom;
                updatePreferredSize();
                revalidate();
                if (viewport != null) {
                    Point vpPos = viewport.getViewPosition();
                    int offsetInViewportX = mousePt.x - vpPos.x;
                    int offsetInViewportY = mousePt.y - vpPos.y;
                    int newVpX = (int) Math.round(logicalX * nextZoom - offsetInViewportX);
                    int newVpY = (int) Math.round(logicalY * nextZoom - offsetInViewportY);
                    viewport.setViewPosition(new Point(Math.max(0, newVpX), Math.max(0, newVpY)));
                }
                repaint();
                notifyTransformChanged();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    private static String html(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static final class ShapeClipHelper {
        static void withClip(Graphics2D g2, java.awt.Shape clip, Runnable task) {
            java.awt.Shape previous = g2.getClip();
            g2.clip(clip);
            try {
                task.run();
            } finally {
                g2.setClip(previous);
            }
        }
    }
}
