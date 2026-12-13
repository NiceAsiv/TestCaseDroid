package TestCaseDroid.analysis.evidence;

import TestCaseDroid.TestCaseDroidApplication;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.*;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import java.util.List;
import java.util.Map;
import com.alibaba.fastjson2.JSON;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.*;
import java.nio.file.*;
import java.util.jar.*;

import static org.junit.jupiter.api.Assertions.*;

class ReviewEvidenceTest {
    @TempDir Path tmp;
    private Path jar;
    private static final Path DEMO = Path.of("benchmarks/review");
    private static final String TARGET = "<example.RatioDemo: int ratio(int,boolean)>";

    @BeforeEach
    void demo() throws Exception {
        jar = tmp.resolve("示例.jar");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-g", "-proc:none",
                "-d", tmp.toString(), DEMO.resolve("RatioDemo.java").toString()));
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            String metadata = "META-INF/maven/example/ratio-demo/pom.properties";
            out.putNextEntry(new JarEntry(metadata));
            Files.copy(DEMO.resolve(metadata), out);
            out.closeEntry();
            out.putNextEntry(new JarEntry("example/RatioDemo.class"));
            Files.copy(tmp.resolve("example/RatioDemo.class"), out);
            out.closeEntry();
        }
    }

    private String inventory() throws IOException { return Files.readString(DEMO.resolve("inventory.cdx.json")); }

    private ReviewEvidence component(String json) throws IOException {
        Path report = Files.writeString(tmp.resolve("inventory.json"), json);
        return ReviewEvidence.collect(jar, ReviewEvidence.fingerprint(jar), report, null, null);
    }

    @Test void inventoryStrengthAndStrictPolicy() throws Exception {
        String hash = ReviewEvidence.fingerprint(jar);
        String original = inventory();
        assertEquals("COORDINATE_ONLY", component(original).getComponent().get("status"));
        var doc = JSON.parseObject(original);
        var row = doc.getJSONArray("components").getJSONObject(0);
        row.put("hashes", java.util.List.of(java.util.Map.of("alg", "SHA-256", "content", hash)));
        assertTrue(component(doc.toJSONString()).hashMatched());
        String mismatch = doc.toJSONString().replace(hash, "0".repeat(64));
        assertEquals("HASH_MISMATCH", component(mismatch).getComponent().get("status"));
        assertFalse(component(mismatch).hashMatched());
        assertEquals("NO_MATCH", component(original.replace("1.0", "1.1")).getComponent().get("status"));
        doc.getJSONArray("components").add(row.clone());
        assertThrows(IllegalArgumentException.class, () -> component(doc.toJSONString()));
        doc.getJSONArray("components").getJSONObject(1).put("bom-ref", "second");
        assertEquals("AMBIGUOUS", component(doc.toJSONString()).getComponent().get("status"));
    }

    @Test void invalidReportsAndArtifactChangesAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> component("{}"));
        assertThrows(IllegalArgumentException.class, () -> component(inventory().replace("\"type\":",
                "\"hashes\":[{\"alg\":\"SHA-256\",\"content\":\"bad\"}],\"type\":")));
        assertThrows(IOException.class, () -> ReviewEvidence.collect(jar, "0".repeat(64),
                DEMO.resolve("inventory.cdx.json"), null, null));
    }

    private String coverage(String xml, int line) throws IOException {
        try (var file = new JarFile(jar.toFile())) {
            return (String) CoverageEvidence.check(file, TARGET, line,
                    xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)).get("status");
        }
    }

    @Test void methodExecutedDoesNotImplyLineWasCovered() throws Exception {
        String xml = Files.readString(DEMO.resolve("normal.xml"));
        assertEquals("LINE_OBSERVED", coverage(xml, 14));
        assertEquals("LINE_NOT_OBSERVED", coverage(Files.readString(DEMO.resolve("skipped.xml")), 14));
        assertEquals("METHOD_NOT_REPORTED", coverage(xml.replace("(IZ)I", "(II)I"), 14));
        assertEquals("LINE_NOT_IN_METHOD", coverage(xml, 9));
        assertEquals("LINE_NOT_REPORTED", coverage(xml.replace("nr=\"14\"", "nr=\"44\""), 14));
        String pkg = xml.substring(xml.indexOf("<package "), xml.indexOf("</package>") + 10);
        assertEquals("AMBIGUOUS_REPORT", coverage(xml.replace("</report>", pkg + "</report>"), 14));
        assertThrows(IOException.class, () -> coverage("<other/>", 14));
        assertThrows(IOException.class, () -> coverage(xml.replace("nr=\"14\"", "nr=\"&missing;\""), 14));
    }

    @Test void singleInvocationMustMatchBuildAndCompletePath() throws Exception {
        String entry = "<example.RatioDemo: int normal()>";
        String hash = ReviewEvidence.fingerprint(jar);
        var path = List.of(entry, TARGET);
        var result = new ReachabilityResult(Mode.CG, entry, TARGET, "CHA",
                List.of(new WitnessPath(1, path, List.of(), "direct")), 1);
        String record = JSON.toJSONString(Map.of("schema", "testcasedroid.invocation/1", "jarSha256", hash,
                "methods", path));
        Path input = tmp.resolve("stack.json");
        var review = ReviewEvidence.collect(jar, hash, null, null, Files.writeString(input, record), result);
        assertEquals("CHAIN_MATCH", review.getInvocation().get("status"));
        assertEquals(List.of(1), review.getInvocation().get("matchingPaths"));
        assertFalse(new ReviewTriage(result, review, null, true).needsAgent());
        var twoPaths = new ReachabilityResult(Mode.CG, entry, TARGET, "CHA", List.of(
                new WitnessPath(1, path, List.of(), "direct"),
                new WitnessPath(2, List.of(entry, "<example.RatioDemo: int step()>", TARGET), List.of(), "indirect")), 1);
        var twoRecords = ReviewEvidence.collect(jar, hash, null, null, input, twoPaths);
        var scoped = new ReviewTriage(twoPaths, twoRecords, null, true);
        assertEquals(2, scoped.preferredPath());
        assertTrue(scoped.forPath(1).isEmpty());
        assertEquals("OTHER_PATH", scoped.forPath(2).get("invocation"));
        assertFalse(ReachabilityReport.agentInput(twoPaths, 1, scoped).contains("DYNAMIC_DISPATCH"));
        assertFalse(ReachabilityReport.agentInput(twoPaths, 2, scoped).contains("CHAIN_MATCH"));
        var other = InvocationEvidence.check(record.replace("normal()", "skipped()").getBytes(), hash, result);
        assertEquals("OTHER_ENDPOINTS", other.get("status"));
        assertEquals("BUILD_MISMATCH", InvocationEvidence.check(record.getBytes(), "0".repeat(64), result).get("status"));
        var empty = new ReachabilityResult(Mode.CG, entry, TARGET, "CHA", List.of(), 1);
        var mismatch = ReviewEvidence.collect(jar, hash, null, null, input, empty);
        assertEquals("UNMODELED_CHAIN", mismatch.getInvocation().get("status"));
        var triage = new ReviewTriage(empty, mismatch, null, false);
        assertEquals(List.of("TRACE_OUTSIDE_GRAPH"), triage.summary().get("gaps"));
        assertFalse(ReachabilityReport.agentInput(empty, 0, triage).contains(hash));
        var altered = record.replace("{", "{\"rawArguments\":[],");
        assertThrows(IllegalArgumentException.class, () -> InvocationEvidence.check(altered.getBytes(), hash, result));
    }

    @Test void cliKeepsStaticAndCoverageEvidenceSeparate() throws Exception {
        Path output = tmp.resolve("result.json");
        TestCaseDroidApplication.main(new String[]{"--path", jar.toString(), "--reachability", "cg",
                "--sourceMethodSig", "<example.RatioDemo: int skipped()>", "--targetMethodSig", TARGET,
                "--siteLine", "14", "--siteCondition", "ZERO", "--sbom", DEMO.resolve("inventory.cdx.json").toString(),
                "--jacoco", DEMO.resolve("skipped.xml").toString(), "--reachOutput", output.toString()});
        String json = Files.readString(output);
        assertFalse(json.contains("示例.jar"));
        var report = JSON.parseObject(json);
        assertEquals("EXCLUDED_ON_PATHS", report.getString("siteStatus"));
        var triage = report.getJSONObject("triage");
        assertEquals("AGENT_REVIEW", triage.getString("route"));
        assertEquals("LINE_NOT_OBSERVED", triage.getString("lineCoverage"));
        assertEquals("NOT_VERIFIED", triage.getString("runtimePath"));
        assertFalse(triage.toJSONString().contains("Sha256"));
        assertTrue(triage.getJSONArray("gaps").contains("COMPONENT_IDENTITY"));
        var evidence = report.getJSONObject("reviewEvidence");
        assertEquals("COORDINATE_ONLY", evidence.getJSONObject("component").getString("status"));
        var coverage = evidence.getJSONObject("coverage");
        assertTrue(coverage.getBooleanValue("methodCovered"));
        assertEquals("UNVERIFIED", coverage.getString("buildIdentity"));
        assertEquals("LINE_NOT_OBSERVED", coverage.getString("status"));
        // Soot must not keep a ZIP handle on a previous build after the report is returned.
        Files.move(jar, tmp.resolve("previous-build.jar"));
    }
}
