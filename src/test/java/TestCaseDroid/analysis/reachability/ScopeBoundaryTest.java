package TestCaseDroid.analysis.reachability;

import TestCaseDroid.analysis.evidence.ReviewTriage;
import TestCaseDroid.config.SootConfig;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class ScopeBoundaryTest {
    static class Fixture {
        static class Label {
            Label() { record(); }
        }
        static void record() {}
        static void other() {}
        static void build() { new Label(); }
        static void callback() { new Thread().start(); }
        static void metadata() throws Exception { Class.forName("java.lang.String"); }
    }

    static String method(String name) {
        return "<" + Fixture.class.getName() + ": void " + name + "()>";
    }

    @BeforeAll static void graph() {
        new SootConfig().setupSoot(Fixture.class.getName(), true, Path.of("target","test-classes").toAbsolutePath().toString(),
                List.of(method("build"),method("metadata"),method("callback")));
    }

    static UnifiedReachabilityAnalyzer.ReachabilityResult query(String start, String end, boolean include) {
        return UnifiedReachabilityAnalyzer.analyzeLoadedCg(method(start),method(end),"CHA",12,50,false,include,false,null);
    }

    @Test void doNotChangeScopeOrWarnOnAnUnrelatedConstructor() {
        var narrow = query("build","record",false);
        assertEquals("NO_PATH_IN_SCOPE",narrow.getStatus());
        assertEquals(List.of("FILTERED_INITIALIZER"),narrow.getBoundaries());
        assertEquals(List.of("FILTER_SCOPE"),new ReviewTriage(narrow,null,null,false).summary().get("gaps"));
        var wide = query("build","record",true);
        assertTrue(wide.isReachable());
        assertTrue(wide.getBoundaries().isEmpty());
        assertTrue(query("build","other",false).getBoundaries().isEmpty());
    }

    @Test void dynamicBoundariesAreNotWitnesses() {
        for (var pair : Map.of("metadata","REFLECTION","callback","JVM_CALLBACK").entrySet()) {
            var result=query(pair.getKey(),"other",false);
            assertFalse(result.isReachable());
            assertTrue(result.getBoundaries().contains(pair.getValue()));
            var review=new ReviewTriage(result,null,null,false);
            assertTrue(review.needsAgent());
            assertEquals("NOT_TESTED",review.summary().get("trigger"));
            assertTrue(ReachabilityReport.agentInput(result,0,review).contains(pair.getValue()));
        }
    }
}
