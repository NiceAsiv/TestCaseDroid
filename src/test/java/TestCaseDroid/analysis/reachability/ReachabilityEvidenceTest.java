package TestCaseDroid.analysis.reachability;

import TestCaseDroid.TestCaseDroidApplication;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.Mode;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.WitnessPath;
import com.alibaba.fastjson.JSON;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReachabilityEvidenceTest {
    private static final String OWNER = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";
    private static final String TARGET = "<" + OWNER + ": void dangerSqlSink(java.lang.String)>";
    private static final String ENTRY = "<" + OWNER + ": void httpControllerEntry(java.lang.String)>";

    private ReachabilityResult search(Mode mode, int depth, int paths) {
        return UnifiedReachabilityAnalyzer.analyze(mode, OWNER, ENTRY, TARGET, "target/classes", "CHA", depth, paths);
    }

    @Test
    void inclusiveDepthAndActualCallSitesArePreservedInCallerOrder() {
        ReachabilityResult result = search(Mode.UNKNOWN_SOURCE, 2, 10);
        assertEquals("REACHABLE", result.getStatus());
        assertEquals(2, result.getPaths().size());
        assertTrue(result.getLimits().isEmpty());
        WitnessPath forwarded = result.getPaths().get(1);
        assertEquals(ENTRY, forwarded.getMethodSignatures().get(0));
        assertTrue(forwarded.getStatementTrace().get(0).contains("serviceDispatch"));
        assertTrue(forwarded.getStatementTrace().get(1).contains("dangerSqlSink"));
        assertEquals(List.of("ENTRY_PARAMETER[0]"), forwarded.getArgumentOrigins());
        assertEquals(List.of("CONSTANT"), result.getPaths().get(0).getArgumentOrigins());
        String packet = ReachabilityReport.agentInput(result, 2);
        assertFalse(packet.contains("scheduledJobEntry"));
        assertFalse(packet.contains("SELECT 1"));
        assertFalse(packet.contains("target/classes"));
        assertThrows(IllegalArgumentException.class, () -> ReachabilityReport.agentInput(result, 3));
        assertEquals(2, JSON.parseObject(ReachabilityReport.json(result)).getJSONArray("paths").size());
    }

    @Test
    void zeroDepthCannotProduceFalseNegativeAndBoundedHitsRemainHits() {
        ReachabilityResult none = search(Mode.UNKNOWN_SOURCE, 0, 1);
        assertEquals("INCONCLUSIVE", none.getStatus());
        assertEquals(List.of("DEPTH"), none.getLimits());
        assertTrue(ReachabilityReport.agentInput(none, 0).contains("INCONCLUSIVE"));
        ReachabilityResult partial = search(Mode.UNKNOWN_SOURCE, 2, 1);
        assertTrue(partial.isReachable());
        assertEquals(List.of("PATHS"), partial.getLimits());
        assertEquals(1, partial.getPaths().size());
    }

    @Test
    void forwardAndBackwardGiveSameOriginAndTrace() {
        ReachabilityResult forward = search(Mode.CG, 2, 5);
        WitnessPath path = forward.getPaths().get(0);
        assertEquals(List.of("ENTRY_PARAMETER[0]"), path.getArgumentOrigins());
        assertEquals(2, path.getStatementTrace().size());
        assertEquals(path.getArgumentOrigins(), search(Mode.BICFG, 2, 5).getPaths().get(0).getArgumentOrigins());
        assertEquals("INCONCLUSIVE", search(Mode.CG, 1, 10).getStatus());
    }

    @Test
    void agentTraceIsBoundedAndExportIsComplete() {
        WitnessPath path = new WitnessPath(1, List.of(ENTRY, TARGET), Collections.nCopies(60, "line"), "test");
        ReachabilityResult report = new ReachabilityResult(Mode.ICFG, ENTRY, TARGET, "CHA", List.of(path), 1);
        String json = ReachabilityReport.agentInput(report, 1);
        assertEquals(12, JSON.parseObject(json).getIntValue("omittedLeadingStatements"));
        assertEquals(48, JSON.parseObject(json).getJSONArray("trace").size());
        assertEquals(60, path.getStatementTrace().size());
    }

    @Test
    void cliHonorsDepthAndWritesUtf8Evidence(@TempDir Path temp) throws Exception {
        Path report = temp.resolve("证据/result.json");
        TestCaseDroidApplication.main(new String[]{"--path", "target/classes", "--entryClass", OWNER,
                "--reachability", "unknown", "--targetMethodSig", TARGET, "--maxDepth", "1",
                "--maxPaths", "10", "--reachOutput", report.toString()});
        var output = JSON.parseObject(Files.readString(report));
        assertEquals(1, output.getJSONArray("paths").size());
        assertEquals("DEPTH", output.getJSONArray("limits").getString(0));
        assertEquals("CONSTANT", output.getJSONArray("paths").getJSONObject(0)
                .getJSONArray("argumentOrigins").getString(0));
    }

    @Test
    void capsQueuedStatesEvenWhenNoTargetIsFound() {
        SearchBudget budget = new SearchBudget();
        for (int i = 0; i < SearchBudget.MAX_STATES; i++) assertTrue(budget.enqueue(1, 1));
        assertFalse(budget.enqueue(1, 1));
        assertTrue(budget.limits().contains(SearchBudget.Limit.STATES));
        budget.reset();
        assertTrue(budget.enqueue(1, 1));
        assertTrue(budget.limits().isEmpty());
    }
}
