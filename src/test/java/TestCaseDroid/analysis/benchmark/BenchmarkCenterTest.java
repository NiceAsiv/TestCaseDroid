package TestCaseDroid.analysis.benchmark;

import TestCaseDroid.agent.ReviewGuard;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BenchmarkCenterTest {
    @Test void jcgDiagnosticDoesNotCountWarningsAsPaths() throws Exception {
        var suite=BenchmarkCenter.jcg();
        assertEquals(61,suite.getIntValue("examples"));
        assertEquals(73,suite.getIntValue("total"));
        assertEquals(63,suite.getIntValue("positives"));
        assertEquals(7,suite.getIntValue("controls"));
        assertEquals(3,suite.getIntValue("skipped"));
        assertEquals(35,suite.getIntValue("before"));
        assertEquals(46,suite.getIntValue("after"));
        assertEquals(0,suite.getIntValue("falsePositives"));
        assertEquals(27,suite.getIntValue("flaggedMisses"));
        assertEquals(0,suite.getIntValue("flaggedControls"));
        assertEquals(20,suite.getIntValue("failed"));
    }

    @Test void frozenCohort() throws Exception {
        var suite = BenchmarkCenter.evidence();
        assertEquals(0, suite.getIntValue("failed"));
        assertEquals(42, suite.getIntValue("matched"));
        assertEquals(84, suite.getIntValue("excluded"));
        assertEquals(87, suite.getIntValue("inconclusive"));
        assertEquals(71, suite.getIntValue("controls"));
        assertEquals(0, suite.getIntValue("wrong"));
    }

    @Test void protocolRegressions() throws Exception {
        var suite = BenchmarkCenter.agent();
        assertEquals(12, suite.getIntValue("total"));
        assertEquals(0, suite.getIntValue("failed"));
    }

    @Test void noWitnessAndInvalidAnswers() {
        String packet = "{\"status\":\"INCONCLUSIVE\",\"trace\":[],\"methods\":[],\"limits\":[\"DEPTH\"]}";
        String valid = "{\"status\":\"INCONCLUSIVE\",\"path\":0,\"methods\":[],\"lines\":[],"
                + "\"site\":\"NOT_CHECKED\",\"trigger\":\"NOT_TESTED\",\"partial\":true,\"actions\":[\"CHECK_LIMITS\"]}";
        assertTrue(ReviewGuard.validate(packet, valid, true).contains("无路径"));
        for (String bad : new String[]{"{}", "null", "garbage", valid.replace("true", "false"),
                valid.replace("0,", "0,\"path\":0,"), valid.replace("0,", "\"0\","),
                valid.replace("CHECK_LIMITS", "CHECK_LIMITS\",\"CHECK_LIMITS")}) {
            assertThrows(IllegalArgumentException.class, () -> ReviewGuard.validate(packet, bad, false));
        }
    }
}
