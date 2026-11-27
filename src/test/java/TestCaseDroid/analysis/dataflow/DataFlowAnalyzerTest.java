package TestCaseDroid.analysis.dataflow;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataFlowAnalyzerTest {
    private static final String CLASS = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";
    private static final String CLASSES = Paths.get("target", "classes").toAbsolutePath().toString();
    private static final String METHOD = "<" + CLASS + ": int dataflowTarget(int)>";

    @Test
    void computesLivenessReachingDefinitionsComplexityAndDeadStores() {
        DataFlowAnalyzer.MethodDataFlowSnapshot snapshot =
                DataFlowAnalyzer.analyze(CLASS, METHOD, CLASSES);

        assertNotNull(snapshot);
        assertTrue(snapshot.isConcrete());
        assertTrue(snapshot.getBasicBlockCount() >= 4, "branch + loop should produce multiple basic blocks");
        assertTrue(snapshot.getBranchCount() >= 2, "if + loop condition should count at least 2 branches");
        assertTrue(snapshot.getLoopBackEdgeCount() >= 1, "for-loop should have a back-edge");
        assertTrue(snapshot.getCyclomaticComplexity() >= 3);
        assertTrue(snapshot.getDeadStoreCount() >= 1, "unused deadLocal store should be flagged");

        List<DataFlowAnalyzer.UnitRow> rows = snapshot.getUnits();
        assertFalse(rows.isEmpty());
        assertTrue(rows.stream().anyMatch(DataFlowAnalyzer.UnitRow::isDeadStore));
        assertTrue(rows.stream().anyMatch(r -> !r.getLiveIn().isEmpty()));
        assertTrue(rows.stream().anyMatch(r -> !r.getDefUseLinks().isEmpty()));

        String formatted = snapshot.formatReport();
        assertTrue(formatted.contains("[DEAD STORE]"));
        assertTrue(formatted.contains("DefUse="));
    }
}
