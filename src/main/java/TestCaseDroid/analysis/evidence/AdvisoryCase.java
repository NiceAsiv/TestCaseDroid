package TestCaseDroid.analysis.evidence;

import com.alibaba.fastjson2.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.jar.JarFile;

/** A single, explicitly requested advisory. Never infer a method from prose, patches or a model. */
public final class AdvisoryCase {
    private AdvisoryCase() {}

    static byte[] fetch(String id) throws IOException {
        String cve = requiredId(id);
        URL url = URI.create("https://api.github.com/advisories?ecosystem=maven&type=reviewed"
                + "&is_withdrawn=false&per_page=100&cve_id=" + cve).toURL();
        HttpURLConnection http = (HttpURLConnection) url.openConnection();
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(8000);
        http.setReadTimeout(12000);
        http.setRequestProperty("Accept", "application/vnd.github+json");
        http.setRequestProperty("User-Agent", "TestCaseDroid-advisory-review");
        try {
            if (http.getResponseCode() != 200)
                throw new IOException("GitHub advisory service: HTTP " + http.getResponseCode() + "; use an offline snapshot");
            String links = http.getHeaderField("Link");
            if (links != null && links.contains("rel=\"next\"")) throw new IOException("Incomplete advisory response");
            try (InputStream in = http.getInputStream()) {
                byte[] data = in.readNBytes(4 * 1024 * 1024 + 1);
                if (data.length > 4 * 1024 * 1024) throw new IOException("Advisory response too large");
                return data;
            }
        } finally { http.disconnect(); }
    }

    private static String requiredId(String id) {
        String cve = ReviewTriage.advisory(id);
        if (cve.isEmpty()) throw new IllegalArgumentException("CVE identifier required");
        return cve;
    }
    public static JSONObject open(String id, Path workspace, Path sbom, Path snapshot) throws IOException {
        String cve = requiredId(id);
        boolean jar = Files.isRegularFile(workspace);
        if (!jar && !Files.isDirectory(workspace)) throw new IOException("Expected JAR or compiled project directory");
        Set<String> embedded = Set.of(), inventory = Set.of();
        String digest = "";
        if (jar) {
            digest = ReviewEvidence.fingerprint(workspace);
            try (JarFile file = new JarFile(workspace.toFile(), false)) {
                embedded = ComponentEvidence.coordinates(file);
            }
        }
        byte[] bom = sbom == null ? null : ReviewEvidence.read(sbom);
        if (bom != null) inventory = ComponentEvidence.mavenInventory(bom);
        byte[] bytes = snapshot == null ? fetch(cve) : ReviewEvidence.read(snapshot);
        var report = parse(cve, bytes, embedded, inventory);
        report.put("downstream", workspace.toAbsolutePath().normalize().getFileName().toString());
        report.put("projectKind", jar ? "JAR" : "DIRECTORY");
        report.put("source", snapshot == null ? "GITHUB_REVIEWED" : "LOCAL_SNAPSHOT");
        report.put("checkedAt", Instant.now().toString());
        report.put("advisorySha256", ReviewEvidence.digest(bytes));
        if (jar) {
            if (!digest.equals(ReviewEvidence.fingerprint(workspace))) throw new IOException("Project JAR changed");
            report.put("jarSha256", digest);
        }
        if (bom != null) report.put("sbomSha256", ReviewEvidence.digest(bom));
        report.put("embeddedCount", embedded.size());
        report.put("inventoryCount", inventory.size());
        return report;
    }

    static JSONObject parse(String cve, byte[] data, Set<String> embedded, Set<String> inventory) {
        var ctx = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
        ctx.setMaxLevel(24);
        JSONArray docs;
        try { docs = JSON.parseObject(data, JSONArray.class, ctx); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Invalid GitHub advisory JSON"); }
        if (docs == null || docs.size() > 100) throw new IllegalArgumentException("Expected GitHub advisory array");
        var rows = new JSONArray();
        for (Object item : docs) {
            var doc = object(item);
            if (!cve.equals(doc.get("cve_id"))) throw new IllegalArgumentException("CVE mismatch in advisory snapshot");
            if (doc.get("withdrawn_at") != null || !"reviewed".equals(doc.get("type"))) continue;
            String ghsa = field(doc, "ghsa_id");
            if (!ghsa.matches("GHSA-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}"))
                throw new IllegalArgumentException("Invalid GHSA identifier");
            for (Object entry : list(doc.get("vulnerabilities"))) {
                var rule = object(entry);
                var pkg = object(rule.get("package"));
                if (!"maven".equals(pkg.get("ecosystem"))) continue;
                String ga = field(pkg, "name");
                if (!ga.matches("[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+")) throw new IllegalArgumentException("Invalid Maven name");
                if (rows.size() >= 256) throw new IllegalArgumentException("Too many advisory records");
                var row = new JSONObject();
                row.put("ghsa", ghsa);
                row.put("packageName", ga);
                row.put("updatedAt", field(doc, "updated_at"));
                row.put("severity", field(doc, "severity"));
                row.put("title", field(doc, "summary"));
                String range = field(rule, "vulnerable_version_range");
                row.put("range", range);
                Object patch = rule.get("first_patched_version");
                row.put("fixed", patch instanceof JSONObject ? field((JSONObject)patch, "identifier")
                        : field(rule, "first_patched_version"));
                var functions = new LinkedHashSet<String>();
                if (rule.get("vulnerable_functions") != null) {
                    for (Object name : list(rule.get("vulnerable_functions"))) {
                        if (!(name instanceof String) || ((String) name).isBlank() || ((String)name).length() > 1024
                                || functions.size() >= 256) throw new IllegalArgumentException("Invalid advisory function list");
                        functions.add((String) name);
                    }
                }
                row.put("functions", new JSONArray(functions));
                var candidates = new ArrayList<Map<String, String>>();
                match(candidates, ga, range, embedded, "JAR_METADATA");
                match(candidates, ga, range, inventory, "SBOM");
                row.put("candidates", new JSONArray(candidates));
                row.put("identity", embedded.size()==1 && embedded.iterator().next().startsWith(ga + ":")
                        ? "POSSIBLE_UPSTREAM_ARTIFACT" : candidates.isEmpty() ? "NO_INVENTORY_MATCH" : "COORDINATE_ONLY");
                rows.add(row);
            }
        }
        JSONObject out = new JSONObject();
        out.put("schema", "testcasedroid.advisory/1");
        out.put("cve", cve);
        out.put("records", rows);
        out.put("status", rows.isEmpty() ? "NO_REVIEWED_RECORD" : "REVIEW_REQUIRED");
        out.put("trigger", "NOT_TESTED");
        return out;
    }

    private static JSONObject object(Object value) {
        if (value instanceof JSONObject) return (JSONObject)value;
        throw new IllegalArgumentException("Expected advisory object");
    }

    private static JSONArray list(Object value) {
        if (value instanceof JSONArray) return (JSONArray)value;
        throw new IllegalArgumentException("Expected advisory array");
    }

    private static String field(JSONObject doc, String key) {
        Object value = doc.get(key);
        if (value == null) return "";
        if (value instanceof String && ((String)value).length() <= 4096) return (String)value;
        throw new IllegalArgumentException("Invalid advisory field: " + key);
    }

    private static void match(List<Map<String, String>> candidates, String ga, String range,
                              Set<String> coordinates, String source) {
        for (String gav : coordinates) {
            if (!gav.startsWith(ga + ":")) continue;
            if (candidates.size() >= 256) throw new IllegalArgumentException("Too many versions");
            String version = gav.substring(ga.length()+1);
            candidates.add(Map.of("version", version, "source", source, "comparison", compare(version, range)));
        }
    }

    // Only handle plain, non-negative numeric releases and conjunctions, not Maven qualifiers or unions.
    static String compare(String version, String range) {
        String number = "[0-9]{1,9}(?:\\.[0-9]{1,9}){0,9}";
        if (!version.matches(number)) return "UNKNOWN";
        var pattern = java.util.regex.Pattern.compile("(<=|>=|=|<|>)\\s*(" + number + ")");
        boolean matches = true, unknown = false;
        for (String clause : range.split(",", -1)) {
            var matcher = pattern.matcher(clause.trim());
            if (!matcher.matches()) {
                if (!clause.trim().matches("(<=|>=|=|<|>)\\s*[0-9][A-Za-z0-9.\\-+]*")) return "UNKNOWN";
                unknown = true;
                continue;
            }
            String[] left = version.split("\\."), right = matcher.group(2).split("\\.");
            int cmp = 0;
            for (int i=0; i<Math.max(left.length,right.length) && cmp==0; i++)
                cmp = Integer.compare(i < left.length ? Integer.parseInt(left[i]) : 0,
                        i < right.length ? Integer.parseInt(right[i]) : 0);
            switch (matcher.group(1)) {
                case "<": matches &= cmp < 0; break;
                case "<=": matches &= cmp <= 0; break;
                case ">": matches &= cmp > 0; break;
                case ">=": matches &= cmp >= 0; break;
                case "=": matches &= cmp == 0; break;
                default: return "UNKNOWN";
            }
        }
        return !matches ? "OUT_OF_RANGE" : unknown ? "UNKNOWN" : "IN_RANGE";
    }
}
