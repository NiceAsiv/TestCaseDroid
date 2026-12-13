package TestCaseDroid.analysis.evidence;

import com.alibaba.fastjson2.*;
import java.io.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;

/** Inventory matching, not vulnerability matching. Only a unique SHA-256 can pass the CI check. */
final class ComponentEvidence {
    private static final Pattern GAV = Pattern.compile("[A-Za-z0-9_.+-]+");
    private static final Pattern PURL = Pattern.compile("pkg:maven/([A-Za-z0-9_.+-]+)/([A-Za-z0-9_.+-]+)@([A-Za-z0-9_.+-]+)");

    static Map<String, Object> check(JarFile jar, String hash, byte[] bytes) throws IOException {
        var root = inventory(bytes);
        List<JSONObject> components = entries(root);
        Set<String> embedded = coordinates(jar);
        List<JSONObject> exact = new ArrayList<>(), same = new ArrayList<>();
        for (var c : components) {
            String sha = sha256(c);
            if (sha.equalsIgnoreCase(hash)) exact.add(c);
            if (embedded.contains(gav(c))) same.add(c);
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("sbomSha256", ReviewEvidence.digest(bytes));
        out.put("specVersion", field(root, "specVersion"));
        out.put("componentCount", components.size());
        out.put("embeddedCoordinates", embedded);
        List<JSONObject> hits = exact.isEmpty() ? same : exact;
        String status;
        if (hits.size() > 1 || exact.isEmpty() && embedded.size() > 1) status = "AMBIGUOUS";
        else if (hits.isEmpty()) status = embedded.isEmpty() ? "UNVERIFIED" : "NO_MATCH";
        else {
            var hit = hits.get(0);
            for (String key : List.of("name", "version", "purl", "bom-ref", "group"))
                if (!field(hit, key).isEmpty()) out.put(key, field(hit, key));
            String expected = sha256(hit);
            if (!expected.isEmpty()) out.put("expectedSha256", expected);
            status = !exact.isEmpty() ? "HASH_MATCH" : expected.isEmpty() ? "COORDINATE_ONLY" : "HASH_MISMATCH";
        }
        out.put("status", status);
        return out;
    }

    private static JSONObject inventory(byte[] bytes) {
        var context = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
        context.setMaxLevel(64);
        JSONObject root = JSON.parseObject(bytes, JSONObject.class, context);
        if (root == null || !"CycloneDX".equals(root.get("bomFormat")) ||
                !Set.of("1.3", "1.4", "1.5", "1.6", "1.7").contains(field(root, "specVersion")))
            throw new IllegalArgumentException("Expected CycloneDX JSON 1.3–1.7");
        return root;
    }

    private static List<JSONObject> entries(JSONObject root) {
        List<JSONObject> components = new ArrayList<>();
        if (root.containsKey("metadata")) {
            var meta = obj(root.get("metadata"));
            if (meta.containsKey("component")) components.add(obj(meta.get("component")));
        }
        children(root, "components", components);
        Set<String> refs = new HashSet<>();
        for (int i = 0; i < components.size(); i++) {
            var c = components.get(i);
            children(c, "components", components);
            String ref = field(c, "bom-ref");
            if (!ref.isEmpty() && !refs.add(ref))
                throw new IllegalArgumentException("Duplicate CycloneDX bom-ref");
            if (field(c, "name").isBlank()) throw new IllegalArgumentException("Missing component name");
        }
        return components;
    }

    static Set<String> mavenInventory(byte[] data) {
        Set<String> out = new TreeSet<>();
        for (var c : entries(inventory(data))) {
            String value = gav(c);
            if (value.matches("[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+")) out.add(value);
        }
        return out;
    }

    private static String sha256(JSONObject comp) {
        List<JSONObject> hashes = new ArrayList<>();
        children(comp, "hashes", hashes);
        String sha = "";
        for (var h : hashes) {
            if (!"SHA-256".equalsIgnoreCase(field(h, "alg"))) continue;
            String value = field(h, "content");
            if (!value.matches("[a-fA-F0-9]{64}") || !sha.isEmpty() && !sha.equalsIgnoreCase(value))
                throw new IllegalArgumentException("Invalid or conflicting SHA-256");
            sha = value;
        }
        return sha;
    }

    static Set<String> coordinates(JarFile jar) throws IOException {
        Set<String> found = new TreeSet<>();
        var files = jar.entries();
        int count = 0;
        while (files.hasMoreElements()) {
            ZipEntry e = files.nextElement();
            if (!e.getName().startsWith("META-INF/maven/") || !e.getName().endsWith("/pom.properties")) continue;
            if (++count > 256) throw new IOException("Too many Maven metadata entries");
            Properties meta = new Properties();
            meta.load(new ByteArrayInputStream(ReviewEvidence.entry(jar, e, 16384)));
            String group = meta.getProperty("groupId", ""), artifact = meta.getProperty("artifactId", "");
            String version = meta.getProperty("version", "");
            if (GAV.matcher(group).matches() && GAV.matcher(artifact).matches() && GAV.matcher(version).matches())
                found.add(group + ":" + artifact + ":" + version);
        }
        return found;
    }

    private static String gav(JSONObject c) {
        String purl = field(c, "purl");
        if (!purl.isEmpty()) {
            var m = PURL.matcher(purl);
            if (!m.matches() || !m.group(2).equals(field(c, "name"))
                    || c.containsKey("version") && !m.group(3).equals(field(c, "version"))
                    || c.containsKey("group") && !m.group(1).equals(field(c, "group"))) return "";
            return m.group(1) + ":" + m.group(2) + ":" + m.group(3);
        }
        return field(c, "group") + ":" + field(c, "name") + ":" + field(c, "version");
    }

    private static JSONObject obj(Object o) {
        if (!(o instanceof JSONObject)) throw new IllegalArgumentException("Expected SBOM object");
        return (JSONObject) o;
    }

    private static String field(JSONObject obj, String key) {
        Object value = obj.getOrDefault(key, "");
        if (!(value instanceof String) || ((String) value).length() > 2048)
            throw new IllegalArgumentException("Invalid SBOM field: " + key);
        return (String) value;
    }

    private static void children(JSONObject parent, String key, List<JSONObject> list) {
        if (!parent.containsKey(key)) return;
        if (!(parent.get(key) instanceof JSONArray)) throw new IllegalArgumentException("Expected " + key + " array");
        for (Object value : (JSONArray) parent.get(key)) {
            if (list.size() >= 50000) throw new IllegalArgumentException("Too many SBOM entries");
            list.add(obj(value));
        }
    }
}
