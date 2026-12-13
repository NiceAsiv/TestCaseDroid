package TestCaseDroid.analysis.evidence;

import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;
import lombok.Getter;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/** Local evidence only. No resolving dependencies, loading classes, or contacting services. */
@Getter
public final class ReviewEvidence {
    private final String jarSha256;
    private final Map<String, Object> component;
    private final Map<String, Object> coverage;

    private final Map<String, Object> invocation;

    private ReviewEvidence(String hash, Map<String, Object> component, Map<String, Object> coverage,
                           Map<String, Object> invocation) {
        this.invocation = invocation;
        this.jarSha256 = hash;
        this.component = component;
        this.coverage = coverage;
    }

    public static String fingerprint(Path jar) throws IOException {
        if (!Files.isRegularFile(jar) || !jar.toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
            throw new IllegalArgumentException("Evidence review requires one JAR / 请先打开单个 JAR");
        MessageDigest digest = sha256();
        try (InputStream in = new DigestInputStream(Files.newInputStream(jar), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return hex(digest.digest());
    }

    public static ReviewEvidence collect(Path path, String originalHash, Path sbom, Path jacoco,
                                         ReachabilityResult result) throws IOException {
        return collect(path, originalHash, sbom, jacoco, null, result);
    }

    public static ReviewEvidence collect(Path path, String originalHash, Path sbom, Path jacoco,
                                         Path invocation, ReachabilityResult result) throws IOException {
        Map<String, Object> component = null, coverage = null, trace = null;
        if (invocation != null) {
            if (!Files.isRegularFile(invocation)) throw new IOException("Expected a local invocation file");
            trace = InvocationEvidence.check(limited(Files.newInputStream(invocation), 1024 * 1024), originalHash, result);
        }
        try (JarFile jar = new JarFile(path.toFile(), false)) {
            if (sbom != null) component = ComponentEvidence.check(jar, originalHash, read(sbom));
            if (jacoco != null) {
                if (result == null || result.getKnownSite() == null)
                    throw new IllegalArgumentException("JaCoCo requires a known-site CG query");
                coverage = CoverageEvidence.check(jar, result.getTargetMethodSignature(),
                        result.getKnownSite().getLine(), read(jacoco));
            }
        }
        if (!originalHash.equals(fingerprint(path)))
            throw new IOException("JAR changed during analysis / 请重新打开项目");
        return new ReviewEvidence(originalHash, component, coverage, trace);
    }

    public boolean hashMatched() {
        return component != null && "HASH_MATCH".equals(component.get("status"));
    }

    static byte[] read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("Expected a local report file");
        return limited(Files.newInputStream(file), 16 * 1024 * 1024);
    }

    static byte[] entry(JarFile jar, ZipEntry entry, int limit) throws IOException {
        return limited(jar.getInputStream(entry), limit);
    }

    private static byte[] limited(InputStream in, int limit) throws IOException {
        try (InputStream src = in) {
            byte[] bytes = src.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Evidence exceeds size limit: " + limit);
            return bytes;
        }
    }

    static String digest(byte[] bytes) { return hex(sha256().digest(bytes)); }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String hex(byte[] bytes) {
        return String.format("%064x", new java.math.BigInteger(1, bytes));
    }
}
