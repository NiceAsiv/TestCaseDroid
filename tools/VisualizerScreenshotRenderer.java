package TestCaseDroid.analysis.report;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.ClassInfo;
import TestCaseDroid.analysis.info.ClassInfoExtractor;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.visualization.I18n;
import TestCaseDroid.visualization.StaticAnalysisWorkbenchPanel;
import TestCaseDroid.visualization.WorkbenchTheme;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Generates deterministic high-DPI Light & Dark screenshots of the modern
 * FlatLaf Swing Static Analysis Workbench for documentation and visual QA.
 */
public final class VisualizerScreenshotRenderer {
    private VisualizerScreenshotRenderer() {
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        final WorkspaceScanner.WorkspaceIndex wsIndex = WorkspaceScanner.scan("target/classes");
        final DataFlowAnalyzer.MethodDataFlowSnapshot df = DataFlowAnalyzer.analyze(
                "TestCaseDroid.test.callgraph.StaticAnalysisFixtures",
                "<TestCaseDroid.test.callgraph.StaticAnalysisFixtures: int dataflowTarget(int)>",
                "target/classes");
        final ClassInfo ci = ClassInfoExtractor.extractClassInfo(
                "TestCaseDroid.test.callgraph.StaticAnalysisFixtures",
                "target/classes");

        SwingUtilities.invokeAndWait(() -> {
            try {
                renderLightGraphStudio(wsIndex);
                renderDarkDataflowStudio(wsIndex, df, ci);
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
    }

    private static void renderLightGraphStudio(WorkspaceScanner.WorkspaceIndex wsIndex) throws Exception {
        I18n.setLang(I18n.Lang.ZH);
        WorkbenchTheme.install(false);
        CallGraphSnapshot snap = snapshot();
        StaticAnalysisWorkbenchPanel panel = new StaticAnalysisWorkbenchPanel("target/classes", snap);
        panel.loadWorkspaceIndex(wsIndex);
        panel.getCanvas().setHighlightedPath(Arrays.asList(
                "<demo.checkout.OrderService: void checkout()>",
                "<demo.checkout.OrderService: void charge()>",
                "<demo.checkout.OrderService: void retryPayment()>"));
        panel.setSize(1540, 920);
        layout(panel);

        BufferedImage image = new BufferedImage(1540, 920, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        panel.printAll(graphics);
        graphics.dispose();

        File output = new File("README.assets/callgraph-explorer.png");
        ImageIO.write(image, "png", output);
        System.out.println("Rendered Light Workbench -> " + output.getAbsolutePath());
    }

    private static void renderDarkDataflowStudio(WorkspaceScanner.WorkspaceIndex wsIndex,
                                                 DataFlowAnalyzer.MethodDataFlowSnapshot df,
                                                 ClassInfo ci) throws Exception {
        I18n.setLang(I18n.Lang.EN);
        WorkbenchTheme.install(true);
        StaticAnalysisWorkbenchPanel panel = new StaticAnalysisWorkbenchPanel("target/classes", snapshot());
        panel.loadWorkspaceIndex(wsIndex);
        panel.loadDataFlowSnapshot(df, ci);
        panel.selectStudioTab(2);
        panel.setSize(1540, 920);
        layout(panel);

        BufferedImage image = new BufferedImage(1540, 920, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        panel.printAll(graphics);
        graphics.dispose();

        File output = new File("README.assets/workbench-dark.png");
        ImageIO.write(image, "png", output);
        System.out.println("Rendered Dark Workbench -> " + output.getAbsolutePath());
        WorkbenchTheme.install(false);
    }

    private static void layout(Component component) {
        if (component instanceof Container) {
            Container container = (Container) component;
            container.doLayout();
            for (Component child : container.getComponents()) {
                layout(child);
            }
        }
    }

    private static CallGraphSnapshot snapshot() {
        String owner = "demo.checkout.OrderService";
        List<CallGraphSnapshot.MethodNode> nodes = new ArrayList<>();
        nodes.add(node(owner, "checkout", 0));
        nodes.add(node(owner, "validate", 1));
        nodes.add(node(owner, "reserveInventory", 1));
        nodes.add(node(owner, "charge", 1));
        nodes.add(node(owner, "audit", 2));
        CallGraphSnapshot.MethodNode retry = node(owner, "retryPayment", 2);
        retry.setRecursive(true);
        nodes.add(retry);

        List<CallGraphSnapshot.CallEdge> edges = Arrays.asList(
                edge("checkout-validate", nodes.get(0), nodes.get(1), 42, "validate(order)"),
                edge("checkout-reserve", nodes.get(0), nodes.get(2), 45, "reserveInventory(order)"),
                edge("checkout-charge", nodes.get(0), nodes.get(3), 48, "charge(order)"),
                edge("validate-audit", nodes.get(1), nodes.get(4), 71, "audit(order)"),
                edge("charge-retry", nodes.get(3), nodes.get(5), 109, "retryPayment(order)"),
                edge("retry-retry", nodes.get(5), nodes.get(5), 128, "retryPayment(order)"));

        return new CallGraphSnapshot(
                new CallGraphSnapshot.Metadata(
                        owner,
                        nodes.get(0).getId(),
                        "SPARK",
                        "target/classes",
                        12,
                        2000,
                        true,
                        true),
                nodes,
                edges,
                Collections.singletonList(Collections.singletonList(retry.getId())),
                Collections.singletonList(
                        "<demo.checkout.LegacyPayment: void unused()>"),
                Collections.singletonList(
                        "Spark pointer analysis pruned uninstantiated gateway subtypes."),
                false);
    }

    private static CallGraphSnapshot.MethodNode node(String owner, String name, int depth) {
        return new CallGraphSnapshot.MethodNode(
                "<" + owner + ": void " + name + "()>",
                "demo.checkout",
                owner,
                name,
                "void " + name + "()",
                "void",
                Collections.emptyList(),
                "public",
                true,
                false,
                false,
                true,
                depth,
                40 + depth * 30);
    }

    private static CallGraphSnapshot.CallEdge edge(String id,
                                                   CallGraphSnapshot.MethodNode source,
                                                   CallGraphSnapshot.MethodNode target,
                                                   int line,
                                                   String statement) {
        return new CallGraphSnapshot.CallEdge(
                id,
                source.getId(),
                target.getId(),
                "VIRTUAL",
                statement,
                line,
                true,
                true);
    }
}
