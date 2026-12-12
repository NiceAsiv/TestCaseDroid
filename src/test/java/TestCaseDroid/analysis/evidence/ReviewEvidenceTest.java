package TestCaseDroid.analysis.evidence;

import TestCaseDroid.TestCaseDroidApplication;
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
