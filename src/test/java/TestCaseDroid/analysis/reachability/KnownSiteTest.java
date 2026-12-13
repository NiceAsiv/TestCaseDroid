package TestCaseDroid.analysis.reachability;

import TestCaseDroid.config.SootConfig;
import TestCaseDroid.analysis.evidence.ReviewTriage;
import com.alibaba.fastjson.JSON;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import soot.Scene;
import soot.Unit;
import soot.jimple.AssignStmt;
import soot.jimple.DivExpr;
import soot.jimple.LengthExpr;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KnownSiteTest {
    // Only parsed by Soot. All the numerical queries share the exact same target line.
    public static class Fixture {
        public static int boxed() { return ratio(Integer.valueOf(0)); }
        public static int fixed() { return ratio(Integer.valueOf(2)); }
        public static int mixed() { return ratio(0) + ratio(2); }
        public static int guarded() { return checked(null); }
        public static int other() { return 123; }
        static int ratio(Object input) { return 42 / (Integer) input; }
        static int checked(int[] input) { return input == null ? 0 : input.length; }
    }

    private static String sig(String method) {
        return "<" + Fixture.class.getName() + ": int " + method + ">";
    }

    private static final String RATIO = sig("ratio(java.lang.Object)");
    private static final String CHECKED = sig("checked(int[])");

    @BeforeAll
    static void setup() {
        new SootConfig().setupSoot(Fixture.class.getName(), true, "target/test-classes",
                List.of(sig("boxed()"), sig("fixed()"), sig("guarded()"), sig("mixed()"), sig("other()")));
    }

    private static KnownSite site(String target) {
        for (Unit u : Scene.v().getMethod(target).getActiveBody().getUnits()) {
            if (!(u instanceof AssignStmt)) continue;
            var op = ((AssignStmt) u).getRightOp();
            if (op instanceof DivExpr || op instanceof LengthExpr)
                return new KnownSite(u.getJavaSourceStartLineNumber(), op instanceof DivExpr ? "ZERO" : "NULL");
        }
        throw new AssertionError(target);
    }

    private static UnifiedReachabilityAnalyzer.ReachabilityResult run(String entry, String target, int depth, KnownSite site) {
        return UnifiedReachabilityAnalyzer.analyzeLoadedCg(sig(entry + "()"), target, "CHA", depth, 10,
                false, false, false, site);
    }

    @Test
    void escalateOnlyWhenTheRequestedQuestionIsUnresolved() {
        for (String entry : List.of("boxed", "fixed", "other")) {
            var certain = run(entry, RATIO, 3, site(RATIO));
            var triage = new ReviewTriage(certain, null, "cve-2021-29425", false);
            assertFalse(triage.needsAgent());
            assertEquals("NOT_VERIFIED", triage.summary().get("applicability"));
            assertEquals("NOT_TESTED", triage.summary().get("trigger"));
        }
        var mixed = run("mixed", RATIO, 3, site(RATIO));
        var info = new ReviewTriage(mixed, null, "", false);
        assertEquals(List.of("UNRESOLVED_CONDITION"), info.summary().get("gaps"));
        assertEquals(1, info.preferredPath());
        var shallow = run("boxed", RATIO, 0, site(RATIO));
        var partial = new ReviewTriage(shallow, null, "", false);
        assertEquals(0, partial.preferredPath());
        assertEquals(List.of("SEARCH_LIMIT"), partial.summary().get("gaps"));
    }

    @Test
    void sameLineDifferentArgumentsAndScopedEvidence() {
        var hit = run("boxed", RATIO, 3, site(RATIO));
        var fixed = run("fixed", RATIO, 3, site(RATIO));
        assertTrue(hit.isReachable() && fixed.isReachable());
        assertEquals("MATCH", KnownSite.summarize(hit));
        assertEquals("EXCLUDED_ON_PATHS", KnownSite.summarize(fixed));
        assertEquals("NON_ZERO", fixed.getPaths().get(0).getSiteCheck().getReason());
        assertEquals("MATCH", JSON.parseObject(ReachabilityReport.json(hit)).getString("siteStatus"));
        var packet = JSON.parseObject(ReachabilityReport.agentInput(hit, 1));
        assertFalse(packet.containsKey("siteStatus"));
        assertEquals("ZERO", packet.getJSONObject("siteCheck").getString("condition"));
    }

    @Test
    void guardAndMissingPathAreDifferent() {
        var guard = run("guarded", CHECKED, 3, site(CHECKED));
        assertEquals(KnownSite.Status.GUARDED, guard.getPaths().get(0).getSiteCheck().getStatus());
        assertEquals("EXCLUDED_ON_PATHS", KnownSite.summarize(guard));
        assertEquals("NO_PATH_IN_SCOPE", KnownSite.summarize(run("other", CHECKED, 3, site(CHECKED))));
    }

    @Test
    void doNotGuessOnAmbiguousCallMissingLineOrTruncation() {
        var mixed = run("mixed", RATIO, 3, site(RATIO));
        assertEquals("INCONCLUSIVE", KnownSite.summarize(mixed));
        assertEquals("AMBIGUOUS_CALL", mixed.getPaths().get(0).getSiteCheck().getReason());
        assertEquals("INCONCLUSIVE", KnownSite.summarize(run("boxed", RATIO, 3, new KnownSite(1, "zero"))));
        assertEquals("INCONCLUSIVE", KnownSite.summarize(run("boxed", RATIO, 0, site(RATIO))));
        assertThrows(IllegalArgumentException.class, () -> new KnownSite(0, "NULL"));
        assertThrows(IllegalArgumentException.class, () -> new KnownSite(1, "anything"));
    }
}
