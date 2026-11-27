package TestCaseDroid.analysis.report;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CfgAndIcfgAnalyzerTest {
    private static final String CLASSES = Paths.get("target", "classes").toAbsolutePath().toString();
    private static final String FIXTURE = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";

    @Test
    void buildsUnitAndBasicBlockControlFlowGraphsWithBranchLabels() {
        String sig = "<" + FIXTURE + ": int dataflowTarget(int)>";

        ControlFlowGraphAnalyzer.CfgAnalysisResult unitCfg =
                ControlFlowGraphAnalyzer.analyze(FIXTURE, sig, CLASSES, false, false);
        ControlFlowGraphAnalyzer.CfgAnalysisResult blockCfg =
                ControlFlowGraphAnalyzer.analyze(FIXTURE, sig, CLASSES, true, false);

        assertFalse(unitCfg.getGraphView().getNodes().isEmpty());
        assertFalse(blockCfg.getGraphView().getNodes().isEmpty());
        assertTrue(unitCfg.getGraphView().getNodes().size() > blockCfg.getGraphView().getNodes().size(),
                "basic-block CFG should coalesce straight-line statements into fewer nodes");
        assertTrue(unitCfg.getGraphView().getEdges().stream().anyMatch(e -> "TRUE".equals(e.getKind())));
        assertTrue(unitCfg.getGraphView().getEdges().stream().anyMatch(e -> "FALSE".equals(e.getKind())));
        assertTrue(unitCfg.getGraphView().getNodes().stream().anyMatch(GraphView.Node::isRecursive),
                "loop header should be marked recursive");
    }

    @Test
    void buildsInterproceduralCfgIncludingAssignStmtInvocations() {
        String sig = "<" + FIXTURE + ": int invoiceEntry(int,int)>";

        InterproceduralCfgAnalyzer.IcfgAnalysisResult icfg =
                InterproceduralCfgAnalyzer.analyze(FIXTURE, sig, CLASSES, "CHA", 4, 500, false);

        assertTrue(icfg.getExpandedMethodCount() >= 3,
                "invoiceEntry should expand both computeSubtotal and computeTax AssignStmt calls");
        assertTrue(icfg.getGraphView().getEdges().stream().anyMatch(e -> "CALL".equals(e.getKind())));
        assertTrue(icfg.getGraphView().getEdges().stream().anyMatch(e -> "RETURN".equals(e.getKind())));
    }
}
