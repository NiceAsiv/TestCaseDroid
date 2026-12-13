package TestCaseDroid.visualization;

import TestCaseDroid.TestCaseDroidApplication;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

class DesktopBridgeTest {
    @Test
    void standaloneExamplesHaveResolvableEndpoints() throws Exception {
        var index = WorkspaceScanner.scan(ExampleWorkspace.open().toString());
        for (var preset : WorkspaceScanner.builtInPresets()) {
            assertTrue(index.getMethods().stream().anyMatch(m ->
                    m.getSignature().equals(preset.getSourceMethodSignature())), preset.getTitle());
            assertTrue(index.getMethods().stream().anyMatch(m ->
                    m.getSignature().equals(preset.getTargetMethodSignature())), preset.getTitle());
        }
    }

    @Test
    void bridgeExposesPresetsAndRejectsQueriesBeforeScan() throws Exception {
        DesktopBridge worker = new DesktopBridge();
        JSONObject init = (JSONObject) JSON.toJSON(worker.handle(JSON.parseObject("{\"op\":\"init\"}")));
        assertEquals(WorkspaceScanner.builtInPresets().size(), init.getJSONArray("examples").size());
        assertThrows(IllegalStateException.class, () -> worker.handle(JSON.parseObject("{\"op\":\"cg\"}")));
        assertFalse(((java.util.List<?>) worker.handle(JSON.parseObject("{\"op\":\"scan\"}"))).isEmpty());
    }

    @Test
    void cliSupportsDataflowUnknownSourceAndWorkspaceScan() throws Exception {
        String classes = Paths.get("target", "classes").toAbsolutePath().toString();
        PrintStream originalOut = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8.name()));
            TestCaseDroidApplication.main(new String[]{"--help"});
            TestCaseDroidApplication.main(new String[]{"--path", classes, "--scan"});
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
        assertFalse(output.contains("--visualize"));
        assertTrue(output.contains("Scanned workspace"));
        assertTrue(output.contains("Method Dataflow Analysis:"));
        assertTrue(output.contains("[DEAD STORE]"));
        assertTrue(output.contains("httpControllerEntry"));
        assertTrue(output.contains("scheduledJobEntry"));
    }
}
