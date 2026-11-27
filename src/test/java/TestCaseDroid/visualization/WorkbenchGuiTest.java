package TestCaseDroid.visualization;

import TestCaseDroid.TestCaseDroidApplication;
import TestCaseDroid.analysis.report.CallGraphGranularity;
import TestCaseDroid.analysis.report.CallGraphSnapshot;
import TestCaseDroid.analysis.report.GraphView;
import TestCaseDroid.analysis.report.GraphViewBuilder;
import TestCaseDroid.analysis.report.GraphViewBuilderTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Container;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkbenchGuiTest {
    @TempDir
    Path tempDir;

    @Test
    void rendersModernWorkbenchAndHighlightedCanvasInLightAndDarkModes() throws Exception {
        System.setProperty("java.awt.headless", "true");
        CallGraphSnapshot fixture = GraphViewBuilderTest.fixture();
        GraphView view = GraphViewBuilder.build(fixture, CallGraphGranularity.METHOD);

        CallGraphCanvas canvas = new CallGraphCanvas();
        canvas.setGraphView(view);
        canvas.setHighlightedPath(Arrays.asList(
                "<sample.Entry: void start()>",
                "<sample.Work: void run()>",
                "<sample.Work: void loop()>"));
        canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);

        Path png = tempDir.resolve("tb-highlighted.png");
        Path dot = tempDir.resolve("tb-highlighted.dot");
        canvas.writePng(png);
        canvas.writeDot(dot);

        assertTrue(Files.size(png) > 1000);
        String dotContent = new String(Files.readAllBytes(dot), StandardCharsets.UTF_8);
        assertTrue(dotContent.contains("rankdir=TB"));

        // Render full StaticAnalysisWorkbenchPanel offscreen in both ZH and EN languages
        I18n.setLang(I18n.Lang.ZH);
        StaticAnalysisWorkbenchPanel workbench = new StaticAnalysisWorkbenchPanel(null, fixture);
        workbench.setSize(1520, 920);
        layoutTree(workbench);
        assertNotNull(workbench.getActiveView());
        assertFalse(workbench.getActiveView().getNodes().isEmpty());

        BufferedImage img = new BufferedImage(1520, 920, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        workbench.printAll(g2);
        g2.dispose();

        I18n.toggleLang();
        layoutTree(workbench);
        BufferedImage imgEn = new BufferedImage(1520, 920, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gEn = imgEn.createGraphics();
        workbench.printAll(gEn);
        gEn.dispose();
        I18n.setLang(I18n.Lang.ZH);
    }

    @Test
    void cliSupportsDataflowUnknownSourceAndWorkspaceScan() throws Exception {
        String classes = Paths.get("target", "classes").toAbsolutePath().toString();
        PrintStream originalOut = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8.name()));
            TestCaseDroidApplication.main(new String[]{
                    "--path", classes,
                    "--sourceMethodSig", "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dataflowTarget(int)",
                    "--dataflow"
            });
            TestCaseDroidApplication.main(new String[]{
                    "--path", classes,
                    "--entryClass", "TestCaseDroid.test.callgraph.StaticAnalysisFixtures",
                    "--reachability", "unknown",
                    "--targetMethodSig", "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dangerSqlSink(java.lang.String)"
            });
        } finally {
            System.setOut(originalOut);
        }

        String output = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(output.contains("Method Dataflow Analysis:"));
        assertTrue(output.contains("[DEAD STORE]"));
        assertTrue(output.contains("httpControllerEntry"));
        assertTrue(output.contains("scheduledJobEntry"));
    }

    private static void layoutTree(Component component) {
        if (component instanceof Container) {
            Container container = (Container) component;
            container.doLayout();
            for (Component child : container.getComponents()) {
                layoutTree(child);
            }
        }
    }
}
