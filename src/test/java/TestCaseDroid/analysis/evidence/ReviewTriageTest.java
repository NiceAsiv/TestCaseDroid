package TestCaseDroid.analysis.evidence;

import TestCaseDroid.agent.ReviewGuard;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReviewTriageTest {
    private final ReachabilityResult none = new ReachabilityResult(Mode.CG, "entry", "target", "CHA", List.of(), 1);

    @Test void scopedAnswersAreNotRuntimeClaims() {
        assertFalse(new ReviewTriage(none, null, null, false).needsAgent());
        var triage = new ReviewTriage(none, null, null, true);
        assertTrue(triage.needsAgent());
        assertEquals(0, triage.preferredPath());
        var hit = new ReachabilityResult(Mode.CG, "entry", "target", "CHA",
                List.of(new WitnessPath(1, List.of("entry", "target"), List.of(), "call")), 2);
        assertFalse(new ReviewTriage(hit, null, null, false).needsAgent());
        var review = new ReviewTriage(hit, null, "cve-2021-29425", false);
        assertEquals("CVE-2021-29425", review.summary().get("advisory"));
        assertEquals(List.of("MISSING_CONDITION"), review.summary().get("gaps"));
        assertThrows(IllegalArgumentException.class, () -> ReviewTriage.advisory("CVE-2021-1234 extra"));
    }

    @Test void onlyAllowActionsGroundedInTheGap() {
        var review = new ReviewTriage(none, null, null, true);
        String packet = ReachabilityReport.agentInput(none, 0, review);
        String valid = "{\"status\":\"NO_PATH_IN_SCOPE\",\"path\":0,\"methods\":[],\"lines\":[],"
                + "\"site\":\"NOT_CHECKED\",\"trigger\":\"NOT_TESTED\",\"partial\":false,"
                + "\"priority\":\"DYNAMIC_DISPATCH\",\"actions\":[\"CHECK_RUNTIME\"]}";
        assertTrue(ReviewGuard.validate(packet, valid, true).contains("同一次调用"));
        for (String bad : List.of(valid.replace("CHECK_RUNTIME", "CHECK_INPUT"),
                valid.replace("DYNAMIC_DISPATCH", "COVERAGE_WITHOUT_PATH"),
                valid.replace("NOT_TESTED", "CONFIRMED"), valid.replace("CHECK_RUNTIME","CHECK_BINDING\",\"CHECK_BUILD"))) {
            assertThrows(IllegalArgumentException.class, () -> ReviewGuard.validate(packet, bad, true));
        }
    }
}
