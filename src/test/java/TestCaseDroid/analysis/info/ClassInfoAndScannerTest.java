package TestCaseDroid.analysis.info;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassInfoAndScannerTest {
    private static final String CLASSES = Paths.get("target", "classes").toAbsolutePath().toString();
    private static final String FIXTURE = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures";

    @Test
    void extractsFieldsCompileTimeConstantsInterfacesAndMethodsStatically() {
        ClassInfo info = ClassInfoExtractor.extractClassInfo(FIXTURE, CLASSES);

        assertEquals(FIXTURE, info.getClassName());
        assertEquals("TestCaseDroid.test.callgraph", info.getPackageName());
        assertTrue(info.getInterfaces().contains("java.lang.Runnable"));

        assertTrue(info.getFieldDetails().stream().anyMatch(
                f -> "FIXTURE_VERSION".equals(f.getName()) && "\"1.5.0\"".equals(f.getConstantValue())));
        assertTrue(info.getFieldDetails().stream().anyMatch(
                f -> "MAX_RETRIES".equals(f.getName()) && "3".equals(f.getConstantValue())));

        assertTrue(info.getMethodDetails().stream().anyMatch(
                m -> "dataflowTarget".equals(m.getMethodName()) && m.getCyclomaticComplexity() >= 3));
    }

    @Test
    void scansWorkspacePackagesClassesMethodsAndFuzzySearches() {
        WorkspaceScanner.WorkspaceIndex index = WorkspaceScanner.scan(CLASSES);

        assertFalse(index.getPackages().isEmpty());
        assertFalse(index.getClasses().isEmpty());
        assertFalse(index.getMethods().isEmpty());

        WorkspaceScanner.ClassSummary summary = index.findClass(FIXTURE);
        assertNotNull(summary);
        assertEquals("C", summary.getKindBadge());

        List<WorkspaceScanner.MethodSummary> hits = index.searchMethods("dangerSqlSink");
        assertEquals(1, hits.size());
        assertTrue(hits.get(0).getIdeaReference().contains("StaticAnalysisFixtures#dangerSqlSink"));
    }
}
