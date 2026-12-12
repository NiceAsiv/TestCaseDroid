package TestCaseDroid.analysis.report;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.ClassInfo;
import TestCaseDroid.analysis.info.ClassInfoExtractor;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.visualization.I18n;
import TestCaseDroid.visualization.CallGraphCanvas;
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
import java.util.Arrays;

/**
 * Generates Light & Dark screenshots of the modern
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

        String ex = "TestCaseDroid.test.callgraph.CallGraphExamples";
        String fixture = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";
        CallGraphSnapshot graph = CallGraphAnalyzer.analyze(ex, "<" + ex + ": void diamondEntry()>",
                "target/classes", "CHA", new CallGraphAnalysisOptions().setMaxDepth(12).setMaxNodes(1500));
        UnifiedReachabilityAnalyzer.ReachabilityResult result = UnifiedReachabilityAnalyzer.analyze(
                UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE, fixture, null,
                "<" + fixture + ": void dangerSqlSink(java.lang.String)>", "target/classes", "CHA", 12, 100);
        SwingUtilities.invokeAndWait(() -> {
            try {
                I18n.setLang(I18n.Lang.ZH);
                WorkbenchTheme.install(false);
                StaticAnalysisWorkbenchPanel panel = new StaticAnalysisWorkbenchPanel("target/classes", graph);
                panel.loadWorkspaceIndex(wsIndex);
                panel.getCanvas().setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
                panel.getCanvas().setHighlightedPath(Arrays.asList(
                        "<" + ex + ": void diamondEntry()>", "<" + ex + ": void left()>",
                        "<" + ex + ": void shared()>", "<" + ex + ": void diamondSink()>"));
                render(panel, "README.assets/callgraph-explorer.png", 1460, 880);
                panel.loadReachabilityResult(result);
                panel.selectStudioTab(1);
                panel.selectWitnessPath(2);
                render(panel, "README.assets/workbench-reach.png", 1280, 780);
                panel.selectStudioTab(4);
                render(panel, "README.assets/workbench-review.png", 1280, 780);
                I18n.setLang(I18n.Lang.EN);
                WorkbenchTheme.install(true);
                StaticAnalysisWorkbenchPanel dark = new StaticAnalysisWorkbenchPanel("target/classes", null);
                dark.loadWorkspaceIndex(wsIndex);
                dark.loadDataFlowSnapshot(df, ci);
                dark.selectStudioTab(2);
                render(dark, "README.assets/workbench-dark.png", 1460, 880);
                dark.loadReachabilityResult(result);
                dark.selectStudioTab(1);
                render(dark, "target/compact.png", 1024, 650);
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
    }

    private static void render(StaticAnalysisWorkbenchPanel panel, String file, int width, int height)
            throws Exception {
        panel.setSize(width, height);
        for (int i = 0; i < 3; i++) layout(panel);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        panel.paint(graphics); // JTable suppresses the selected row in print mode.
        graphics.dispose();
        ImageIO.write(image, "png", new File(file));
        System.out.println("Rendered " + file);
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
}
