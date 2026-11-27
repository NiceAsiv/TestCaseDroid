package TestCaseDroid.visualization;

import TestCaseDroid.analysis.report.CallGraphDetailLevel;
import TestCaseDroid.analysis.report.CallGraphGranularity;
import TestCaseDroid.analysis.report.CallGraphReportExporter;
import TestCaseDroid.analysis.report.CallGraphSnapshot;
import TestCaseDroid.analysis.report.GraphView;
import TestCaseDroid.analysis.report.GraphViewBuilder;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Modernized three-pane Swing call-graph explorer with interactive minimap,
 * LR/TB layout switcher, caller/callee jump lists, and Light/Dark theme support.
 */
public final class CallGraphViewerPanel extends JPanel {
    private final CallGraphSnapshot snapshot;
    private final CallGraphCanvas canvas = new CallGraphCanvas();
    private final JComboBox<CallGraphGranularity> granularity =
            new JComboBox<>(CallGraphGranularity.values());
    private final JComboBox<CallGraphDetailLevel> detailLevel =
            new JComboBox<>(CallGraphDetailLevel.values());
    private final JSpinner maxDepth;
    private final JCheckBox libraries = new JCheckBox("Show library methods");
    private final JCheckBox constructors = new JCheckBox("Show constructors");
    private final JTextField search = new JTextField();
    private final DefaultListModel<String> nodeModel = new DefaultListModel<>();
    private final JList<String> nodeList = new JList<>(nodeModel);
    private final DefaultListModel<String> callersModel = new DefaultListModel<>();
    private final JList<String> callersList = new JList<>(callersModel);
    private final DefaultListModel<String> calleesModel = new DefaultListModel<>();
    private final JList<String> calleesList = new JList<>(calleesModel);
    private final JTextArea details = textArea();
    private final JTextArea aiContext = textArea();
    private final JLabel status = new JLabel(" ");
    private GraphView currentView;

    public CallGraphViewerPanel(CallGraphSnapshot snapshot) {
        super(new BorderLayout());
        this.snapshot = snapshot;
        this.maxDepth = new JSpinner(new SpinnerNumberModel(
                snapshot.getMetadata().getMaxDepth(), 0,
                Math.max(1, snapshot.getMetadata().getMaxDepth()), 1));
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        setBackground(p.appBg);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        add(buildHeader(), BorderLayout.NORTH);
        add(buildWorkspace(), BorderLayout.CENTER);
        configureInteraction();
        rebuildView();
    }

    public CallGraphCanvas getCanvas() {
        return canvas;
    }

    public GraphView getCurrentView() {
        return currentView;
    }

    private JComponent buildHeader() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel header = new JPanel(new BorderLayout(16, 4));
        header.setBackground(p.surface);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, p.border),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        left.add(new JLabel(WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.BRAND, 28, null)));

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("TestCaseDroid Call Graph Explorer");
        title.setFont(WorkbenchTheme.uiFont(Font.BOLD, 16.5f));
        title.setForeground(p.textPrimary);
        JLabel entry = new JLabel(snapshot.getMetadata().getAlgorithm() + "  •  "
                + snapshot.getMetadata().getEntryMethod());
        entry.setFont(WorkbenchTheme.monoFont(Font.PLAIN, 11.5f));
        entry.setForeground(p.textSecondary);
        titles.add(title);
        titles.add(Box.createVerticalStrut(2));
        titles.add(entry);
        left.add(titles);
        header.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        right.setOpaque(false);
        status.setHorizontalAlignment(SwingConstants.RIGHT);
        status.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        status.setForeground(p.textSecondary);
        right.add(status);

        JButton openWorkbenchBtn = WorkbenchTheme.subtleButton("Open Full Workbench", null);
        openWorkbenchBtn.addActionListener(e -> CallGraphVisualizer.openWorkbench(snapshot));
        right.add(openWorkbenchBtn);

        JButton themeBtn = WorkbenchTheme.subtleButton(
                WorkbenchTheme.isDark() ? "Light" : "Dark",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.THEME, 15, null));
        themeBtn.addActionListener(e -> {
            WorkbenchTheme.toggleTheme();
            themeBtn.setText(WorkbenchTheme.isDark() ? "Light" : "Dark");
            applyPaletteColors();
        });
        right.add(themeBtn);

        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JComponent buildWorkspace() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel centerPanel = new JPanel(new BorderLayout(0, 6));
        centerPanel.setOpaque(false);
        centerPanel.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));

        JScrollPane graphScroll = new JScrollPane(canvas);
        graphScroll.setBorder(BorderFactory.createLineBorder(p.border));
        graphScroll.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
        graphScroll.getViewport().addChangeListener(e -> canvas.repaint());
        graphScroll.getVerticalScrollBar().setUnitIncrement(24);
        graphScroll.getHorizontalScrollBar().setUnitIncrement(24);

        centerPanel.add(buildCanvasToolbar(), BorderLayout.NORTH);
        centerPanel.add(graphScroll, BorderLayout.CENTER);

        JSplitPane graphAndDetails = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT, centerPanel, buildDetailsPanel());
        graphAndDetails.setResizeWeight(0.76);
        graphAndDetails.setDividerLocation(860);
        graphAndDetails.setContinuousLayout(true);

        JSplitPane workspace = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT, buildControlPanel(), graphAndDetails);
        workspace.setResizeWeight(0.0);
        workspace.setDividerLocation(258);
        workspace.setContinuousLayout(true);
        workspace.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        return workspace;
    }

    private JComponent buildCanvasToolbar() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBackground(p.surface);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        JButton fit = WorkbenchTheme.subtleButton("Fit", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.FIT, 14, null));
        fit.addActionListener(e -> canvas.fitToViewport());
        JButton reset = WorkbenchTheme.subtleButton("100%", null);
        reset.addActionListener(e -> canvas.resetView());
        JButton zoomOut = WorkbenchTheme.subtleButton("-", null);
        zoomOut.addActionListener(e -> canvas.setZoom(canvas.getZoom() / 1.18));
        JButton zoomIn = WorkbenchTheme.subtleButton("+", null);
        zoomIn.addActionListener(e -> canvas.setZoom(canvas.getZoom() * 1.18));
        JButton layoutBtn = WorkbenchTheme.subtleButton(
                "LR / TB", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.LAYOUT, 14, null));
        layoutBtn.addActionListener(e -> canvas.toggleOrientation());
        JCheckBox showMinimap = new JCheckBox("Minimap", true);
        showMinimap.setOpaque(false);
        showMinimap.addActionListener(e -> canvas.setMinimapVisible(showMinimap.isSelected()));

        left.add(fit);
        left.add(reset);
        left.add(zoomOut);
        left.add(zoomIn);
        left.add(layoutBtn);
        left.add(showMinimap);
        bar.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        JButton png = WorkbenchTheme.subtleButton(
                "PNG", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.EXPORT, 14, null));
        png.addActionListener(e -> savePng());
        JButton dot = WorkbenchTheme.subtleButton("DOT", null);
        dot.addActionListener(e -> saveDot());
        JButton bundle = WorkbenchTheme.subtleButton("AI Bundle", null);
        bundle.addActionListener(e -> exportAiBundle());
        right.add(png);
        right.add(dot);
        right.add(bundle);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JComponent buildControlPanel() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel panel = new JPanel();
        panel.setBackground(p.surface);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)));
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setPreferredSize(new Dimension(250, 700));

        granularity.setSelectedItem(CallGraphGranularity.METHOD);
        detailLevel.setSelectedItem(CallGraphDetailLevel.STANDARD);
        libraries.setSelected(false);
        constructors.setSelected(false);
        libraries.setEnabled(snapshot.getMetadata().isIncludesLibraries());
        constructors.setEnabled(snapshot.getMetadata().isIncludesConstructors());
        if (!libraries.isEnabled()) {
            libraries.setToolTipText("Re-run with --includeLibraries to make library nodes available.");
        }
        if (!constructors.isEnabled()) {
            constructors.setToolTipText("Re-run with --includeConstructors to make constructors available.");
        }

        panel.add(sectionLabel("SCOPE & GRANULARITY"));
        panel.add(labeled("Structure level", granularity));
        panel.add(Box.createVerticalStrut(8));
        panel.add(labeled("AI detail budget", detailLevel));
        panel.add(Box.createVerticalStrut(8));
        panel.add(labeled("Maximum depth", maxDepth));
        panel.add(Box.createVerticalStrut(6));
        libraries.setOpaque(false);
        constructors.setOpaque(false);
        panel.add(libraries);
        panel.add(constructors);

        panel.add(Box.createVerticalStrut(14));
        panel.add(sectionLabel("FILTER NODES"));
        WorkbenchTheme.applyPlaceholder(search, "Filter by class or method...");
        search.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        panel.add(search);
        panel.add(Box.createVerticalStrut(8));

        nodeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        nodeList.setCellRenderer(new NodeRenderer());
        JScrollPane nodeScroll = new JScrollPane(nodeList);
        nodeScroll.setAlignmentX(LEFT_ALIGNMENT);
        nodeScroll.setPreferredSize(new Dimension(224, 340));
        nodeScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        panel.add(nodeScroll);

        panel.add(Box.createVerticalStrut(10));
        JButton report = WorkbenchTheme.subtleButton(
                "Export Current Report...",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.EXPORT, 14, null));
        report.setAlignmentX(LEFT_ALIGNMENT);
        report.addActionListener(event -> exportSelectedReport());
        panel.add(report);
        return panel;
    }

    private JComponent buildDetailsPanel() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.setPreferredSize(new Dimension(360, 700));
        tabs.addTab("Inspector", new JScrollPane(details));

        JPanel relations = new JPanel(new JSplitPane(JSplitPane.VERTICAL_SPLIT).getLayout());
        relations.setLayout(new BorderLayout(0, 8));
        callersList.setCellRenderer(new NodeRenderer());
        calleesList.setCellRenderer(new NodeRenderer());
        JSplitPane relSplit = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT,
                titledList("Incoming Callers (double-click to jump)", callersList),
                titledList("Outgoing Callees (double-click to jump)", calleesList));
        relSplit.setResizeWeight(0.5);
        relSplit.setDividerLocation(310);
        tabs.addTab("Callers / Callees", relSplit);

        JPanel aiPanel = new JPanel(new BorderLayout(4, 4));
        aiPanel.add(new JScrollPane(aiContext), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        JButton copy = WorkbenchTheme.primaryButton("Copy AI Context", null);
        copy.addActionListener(event -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new StringSelection(aiContext.getText()), null));
        actions.add(copy);
        aiPanel.add(actions, BorderLayout.SOUTH);
        tabs.addTab("AI Context", aiPanel);
        return tabs;
    }

    private JComponent titledList(String title, JList<String> list) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JLabel l = new JLabel(title);
        l.setFont(WorkbenchTheme.uiFont(Font.BOLD, 11.5f));
        p.add(l, BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    canvas.setSelectedNode(list.getSelectedValue());
                }
            }
        });
        return p;
    }

    private void configureInteraction() {
        granularity.addActionListener(event -> rebuildView());
        detailLevel.addActionListener(event -> refreshSelection());
        maxDepth.addChangeListener(event -> rebuildView());
        libraries.addActionListener(event -> rebuildView());
        constructors.addActionListener(event -> rebuildView());
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                updateSearch();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                updateSearch();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                updateSearch();
            }
        });
        nodeList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && nodeList.getSelectedValue() != null) {
                canvas.setSelectedNode(nodeList.getSelectedValue());
            }
        });
        canvas.setSelectionListener(nodeId -> {
            nodeList.setSelectedValue(nodeId, true);
            refreshSelection();
        });
    }

    private void rebuildView() {
        if (granularity.getSelectedItem() == null) {
            return;
        }
        currentView = GraphViewBuilder.build(snapshot,
                (CallGraphGranularity) granularity.getSelectedItem(),
                (Integer) maxDepth.getValue(),
                libraries.isSelected(), constructors.isSelected());
        canvas.setGraphView(currentView);
        updateSearch();
        status.setText(currentView.getNodes().size() + " nodes  •  "
                + currentView.getEdges().size() + " edges"
                + (snapshot.isTruncated() ? "  •  bounded" : ""));
        if (!currentView.getNodes().isEmpty()) {
            canvas.setSelectedNode(currentView.getNodes().get(0).getId());
        } else {
            details.setText("No nodes match the current filters.");
            aiContext.setText("No nodes match the current filters.");
        }
    }

    private void updateSearch() {
        if (currentView == null) {
            return;
        }
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        canvas.setSearchText(query);
        nodeModel.clear();
        for (GraphView.Node node : currentView.getNodes()) {
            if (query.isEmpty()
                    || node.getLabel().toLowerCase(Locale.ROOT).contains(query)
                    || node.getId().toLowerCase(Locale.ROOT).contains(query)) {
                nodeModel.addElement(node.getId());
            }
        }
    }

    private void refreshSelection() {
        if (currentView == null || canvas.getSelectedNodeId() == null) {
            return;
        }
        String selectedId = canvas.getSelectedNodeId();
        GraphView.Node node = currentView.findNode(selectedId);
        if (node == null) {
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append(node.getLabel()).append("\n");
        text.append(repeat('─', Math.min(64, Math.max(18, node.getLabel().length()))))
                .append("\n\n");
        text.append("ID          : ").append(node.getId()).append("\n");
        text.append("Kind        : ").append(node.getKind()).append("\n");
        text.append("Group       : ").append(node.getGroup()).append("\n");
        text.append("Depth       : ").append(node.getDepth()).append("\n");
        text.append("Fan-in      : ").append(node.getFanIn()).append("\n");
        text.append("Fan-out     : ").append(node.getFanOut()).append("\n");
        text.append("Application : ").append(node.isApplication()).append("\n");
        text.append("Library     : ").append(node.isLibrary()).append("\n");
        text.append("Recursive   : ").append(node.isRecursive()).append("\n\n");
        text.append("Evidence\n");
        text.append("────────\n");
        for (Map.Entry<String, Object> entry : node.getDetails().entrySet()) {
            text.append(entry.getKey()).append(": ")
                    .append(String.valueOf(entry.getValue())).append("\n");
        }
        details.setText(text.toString());
        details.setCaretPosition(0);

        callersModel.clear();
        calleesModel.clear();
        for (GraphView.Edge e : currentView.getEdges()) {
            if (e.getTarget().equals(selectedId) && !callersModel.contains(e.getSource())) {
                callersModel.addElement(e.getSource());
            }
            if (e.getSource().equals(selectedId) && !calleesModel.contains(e.getTarget())) {
                calleesModel.addElement(e.getTarget());
            }
        }

        CallGraphDetailLevel selectedDetail =
                (CallGraphDetailLevel) detailLevel.getSelectedItem();
        aiContext.setText(CallGraphReportExporter.nodeContext(
                currentView, node.getId(), selectedDetail));
        aiContext.setCaretPosition(0);
    }

    private void applyPaletteColors() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        setBackground(p.appBg);
        canvas.repaint();
        repaint();
    }

    private void savePng() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("callgraph.png"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path output = ensureExtension(chooser.getSelectedFile().toPath(), ".png");
        try {
            canvas.writePng(output);
            showSuccess("PNG saved to:\n" + output.toAbsolutePath());
        } catch (IOException exception) {
            showError("Could not save PNG", exception);
        }
    }

    private void saveDot() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("callgraph.dot"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path output = ensureExtension(chooser.getSelectedFile().toPath(), ".dot");
        try {
            canvas.writeDot(output);
            showSuccess("DOT saved to:\n" + output.toAbsolutePath());
        } catch (IOException exception) {
            showError("Could not save DOT", exception);
        }
    }

    private void exportSelectedReport() {
        Path directory = chooseDirectory();
        if (directory == null) {
            return;
        }
        try {
            CallGraphReportExporter.ExportResult result =
                    CallGraphReportExporter.writeReport(directory, snapshot,
                            (CallGraphGranularity) granularity.getSelectedItem(),
                            (CallGraphDetailLevel) detailLevel.getSelectedItem());
            showSuccess("Report saved:\n" + result.getJsonPath().toAbsolutePath()
                    + "\n" + result.getMarkdownPath().toAbsolutePath());
        } catch (IOException exception) {
            showError("Could not export report", exception);
        }
    }

    private void exportAiBundle() {
        Path directory = chooseDirectory();
        if (directory == null) {
            return;
        }
        try {
            CallGraphReportExporter.writeAiBundle(directory, snapshot);
            showSuccess("AI report bundle saved to:\n" + directory.toAbsolutePath());
        } catch (IOException exception) {
            showError("Could not export AI bundle", exception);
        }
    }

    private Path chooseDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select report output directory");
        return chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION
                ? chooser.getSelectedFile().toPath() : null;
    }

    private void showSuccess(String message) {
        JOptionPane.showMessageDialog(this, message,
                "TestCaseDroid", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String message, Exception exception) {
        JOptionPane.showMessageDialog(this,
                message + ":\n" + exception.getMessage(),
                "TestCaseDroid", JOptionPane.ERROR_MESSAGE);
    }

    private JComponent labeled(String label, JComponent component) {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel panel = new JPanel(new BorderLayout(3, 3));
        panel.setOpaque(false);
        panel.setAlignmentX(LEFT_ALIGNMENT);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));
        JLabel text = new JLabel(label);
        text.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 11.5f));
        text.setForeground(p.textSecondary);
        panel.add(text, BorderLayout.NORTH);
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    private JLabel sectionLabel(String value) {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JLabel label = new JLabel(value);
        label.setForeground(p.textMuted);
        label.setFont(WorkbenchTheme.uiFont(Font.BOLD, 10.5f));
        label.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        label.setAlignmentX(LEFT_ALIGNMENT);
        return label;
    }

    private static JTextArea textArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(WorkbenchTheme.monoFont(Font.PLAIN, 12f));
        area.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        return area;
    }

    private static Path ensureExtension(Path path, String extension) {
        return path.toString().toLowerCase(Locale.ROOT).endsWith(extension)
                ? path : path.resolveSibling(path.getFileName() + extension);
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            result.append(value);
        }
        return result.toString();
    }

    private final class NodeRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value,
                                                      int index, boolean selected,
                                                      boolean focus) {
            JLabel label = (JLabel) super.getListCellRendererComponent(
                    list, value, index, selected, focus);
            label.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            GraphView.Node node = currentView == null
                    ? null : currentView.findNode(String.valueOf(value));
            if (node != null) {
                label.setText(node.getLabel());
                label.setToolTipText(node.getId());
                if (node.isRecursive() && !selected) {
                    label.setForeground(WorkbenchTheme.palette().rose);
                }
            }
            return label;
        }
    }
}
