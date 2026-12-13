package TestCaseDroid.analysis.evidence;

import com.alibaba.fastjson2.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdvisoryCaseTest {
    private static final String ID = "CVE-2099-0001";
    private static final Path SNAPSHOT = Path.of("benchmarks/review/advisory-fixture.json");

    @Test void numericRangesOnly() {
        assertEquals("IN_RANGE", AdvisoryCase.compare("1.11", ">= 1.9, < 2.0"));
        assertEquals("OUT_OF_RANGE", AdvisoryCase.compare("2.0", "< 2"));
        assertEquals("UNKNOWN", AdvisoryCase.compare("1.2-RC1", "< 2"));
        assertEquals("UNKNOWN", AdvisoryCase.compare("1.1", "< 1.0 || = 2"));
        assertEquals("OUT_OF_RANGE", AdvisoryCase.compare("2.16.0", ">= 2.0-beta9, < 2.3.1"));
        assertEquals("UNKNOWN", AdvisoryCase.compare("2.1", ">= 2.0-beta9, < 2.3.1"));
        assertThrows(IllegalArgumentException.class, () -> AdvisoryCase.fetch("CVE-2020-0000&other"));
    }

    @Test void explicitEmptyReportIsNotAnAbsentQuery(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var path = Files.writeString(temp.resolve("empty.json"), "null");
        assertThrows(IllegalArgumentException.class, () -> DownstreamReview.read(path));
    }

    @Test void offlineInventoryNeedsSeparateDownstreamEvidence() throws Exception {
        var report = DownstreamReview.prepare(AdvisoryCase.open(ID, Path.of("target/classes"),
                Path.of("benchmarks/review/downstream.cdx.json"), SNAPSHOT), null);
        assertEquals("NO_QUERY", report.getString("linkage"));
        assertTrue(report.getJSONArray("gaps").contains("DOWNSTREAM"));
        assertFalse(report.getJSONObject("tools").toJSONString().contains("RatioDemo"));
        assertThrows(IllegalArgumentException.class, () -> AdvisoryCase.open("CVE-2099-0002", Path.of("target/classes"), null, SNAPSHOT));
        assertThrows(IllegalArgumentException.class, () -> DownstreamReview.prepare(report, new JSONObject()));
    }

    @Test void historicalDownstreamPairIsNotAClaimAboutMethods() throws Exception {
        var base = Path.of("benchmarks/solr-history");
        for (String version : List.of("8.11.0","8.11.1")) {
            var root = base.resolve(version);
            var report = DownstreamReview.prepare(AdvisoryCase.open("CVE-2021-44228", root,
                    root.resolve("dependencies.cdx.json"), base.resolve("reviewed-subset.json")), null);
            boolean old = version.equals("8.11.0");
            assertEquals(old ? "REVIEW_REQUIRED" : "NO_IN_RANGE_CANDIDATE", report.get("status"));
            assertEquals(old ? "NO_QUERY" : "NOT_ESTABLISHED", report.get("linkage"));
            assertEquals(old, report.getJSONArray("gaps").contains("FUNCTION"));
            assertEquals("NOT_TESTED", report.get("trigger"));
        }
    }

    @Test void withdrawnNotReviewedAndAbsentFunctions() throws Exception {
        var sample = Files.readString(SNAPSHOT);
        for (String ignored : List.of(sample.replace("reviewed","unreviewed"),sample.replace("null","\"2025\""))) {
            assertTrue(AdvisoryCase.parse(ID,ignored.getBytes(), Set.of(),Set.of()).getJSONArray("records").isEmpty());
        }
        var report = AdvisoryCase.parse(ID, sample.replace("vulnerable_functions","unused").getBytes(),
                Set.of("example:ratio-lib:1.2"),Set.of());
        report.put("source","LOCAL_SNAPSHOT");
        DownstreamReview.prepare(report,null);
        assertTrue(report.getJSONArray("gaps").contains("FUNCTION"));
        assertEquals("POSSIBLE_UPSTREAM_ARTIFACT",report.getJSONArray("records").getJSONObject(0).get("identity"));
    }
}
