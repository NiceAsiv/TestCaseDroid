package TestCaseDroid.analysis.reachability;

import TestCaseDroid.analysis.report.CallGraphAnalysisOptions;
import TestCaseDroid.analysis.report.CallGraphAnalyzer;
import TestCaseDroid.analysis.report.CallGraphSnapshot;
import org.junit.jupiter.api.Test;
import soot.Scene;

import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecisionAndUnknownSourceTest {
    private static final String CLASSES = Paths.get("target", "classes").toAbsolutePath().toString();
    private static final String EXAMPLES = "TestCaseDroid.test.callgraph.CallGraphExamples";
    private static final String FIXTURE = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";

    @Test
    void sparkAndRtaPruneUninstantiatedInterfaceImplementationComparedWithCha() {
        String entry = "<" + FIXTURE + ": void polymorphicDispatchEntry()>";
        CallGraphAnalysisOptions opts = new CallGraphAnalysisOptions().setMaxDepth(8).setMaxNodes(200);

        CallGraphSnapshot cha = CallGraphAnalyzer.analyze(FIXTURE, entry, CLASSES, "CHA", opts);
        CallGraphSnapshot spark = CallGraphAnalyzer.analyze(FIXTURE, entry, CLASSES, "Spark", opts);
        CallGraphSnapshot rta = CallGraphAnalyzer.analyze(FIXTURE, entry, CLASSES, "RTA", opts);

        List<String> chaIds = cha.getNodes().stream().map(CallGraphSnapshot.MethodNode::getId).collect(Collectors.toList());
        List<String> sparkIds = spark.getNodes().stream().map(CallGraphSnapshot.MethodNode::getId).collect(Collectors.toList());
        List<String> rtaIds = rta.getNodes().stream().map(CallGraphSnapshot.MethodNode::getId).collect(Collectors.toList());

        assertTrue(chaIds.stream().anyMatch(id -> id.contains("unusedWorkerSink()")),
                "CHA conservatively includes uninstantiated UnusedWorkerImpl");
        assertTrue(sparkIds.stream().anyMatch(id -> id.contains("workerImplSink()")));
        assertFalse(sparkIds.stream().anyMatch(id -> id.contains("unusedWorkerSink()")),
                "Spark eliminates uninstantiated UnusedWorkerImpl");
        assertFalse(rtaIds.stream().anyMatch(id -> id.contains("unusedWorkerSink()")),
                "RTA eliminates uninstantiated UnusedWorkerImpl");
    }

    @Test
    void sparkResolvesNonStaticParameterizedEntryMethodViaSyntheticHarness() {
        String instanceEntry = "<" + FIXTURE
                + ": void instanceEntry(TestCaseDroid.test.callgraph.StaticAnalysisFixtures$WorkerImpl)>";
        CallGraphSnapshot spark = CallGraphAnalyzer.analyze(
                FIXTURE,
                instanceEntry,
                CLASSES,
                "Spark",
                new CallGraphAnalysisOptions().setMaxDepth(8).setMaxNodes(200));

        List<String> ids = spark.getNodes().stream()
                .map(CallGraphSnapshot.MethodNode::getId)
                .collect(Collectors.toList());

        assertTrue(ids.stream().anyMatch(id -> id.contains("instanceSink()")),
                "this.instanceHelper() -> instanceSink() must resolve under Spark");
        assertTrue(ids.stream().anyMatch(id -> id.contains("workerImplSink()")),
                "worker.performTask() -> workerImplSink() must resolve under Spark");
        assertFalse(ids.stream().anyMatch(id -> id.contains("__SyntheticEntryHarness__")),
                "synthetic harness must not leak into user snapshot");
        assertEquals(1, Scene.v().getEntryPoints().size());
        assertEquals(instanceEntry, Scene.v().getEntryPoints().get(0).getSignature());
    }

    @Test
    void findsAllUnknownSourceEntryCallersReachingVulnerabilitySink() {
        String sink = "<" + FIXTURE + ": void dangerSqlSink(java.lang.String)>";
        UnifiedReachabilityAnalyzer.ReachabilityResult result =
                UnifiedReachabilityAnalyzer.analyze(
                        UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE,
                        FIXTURE,
                        null,
                        sink,
                        CLASSES,
                        "CHA",
                        20,
                        50);

        assertTrue(result.isReachable());
        assertEquals(2, result.getPaths().size(),
                "both httpControllerEntry and scheduledJobEntry should be discovered");
        assertTrue(result.getPaths().stream().anyMatch(
                p -> p.getSummary().contains("httpControllerEntry")));
        assertTrue(result.getPaths().stream().anyMatch(
                p -> p.getSummary().contains("scheduledJobEntry")));

        // Isolated dead method should have 0 unknown-source paths
        String deadSink = "<" + FIXTURE + ": void isolatedDeadSink()>";
        UnifiedReachabilityAnalyzer.ReachabilityResult deadResult =
                UnifiedReachabilityAnalyzer.analyze(
                        UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE,
                        FIXTURE,
                        null,
                        deadSink,
                        CLASSES,
                        "CHA",
                        20,
                        50);
        assertFalse(deadResult.isReachable());
    }
}
