package TestCaseDroid.analysis.benchmark;

import TestCaseDroid.agent.ReviewGuard;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.config.SootConfig;
import TestCaseDroid.visualization.ExampleWorkspace;
import com.alibaba.fastjson2.*;
import soot.SourceLocator;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/** Local diagnostic suite. Live graph tests, archived evidence checks and protocol tests are distinct. */
public final class BenchmarkCenter {
    private BenchmarkCenter() {}

    private static final String OWNER = "TestCaseDroid.test.callgraph.CallGraphExamples";
    private static String sig(String name) { return "<" + OWNER + ": void " + name + "()>"; }

    public static JSONObject run() throws IOException {
        long start = System.nanoTime();
        JSONObject report = new JSONObject();
        report.put("schema", "testcasedroid.benchmark/1");
        report.put("createdAt", Instant.now().toString());
        report.put("java", System.getProperty("java.version"));
        report.put("engine", engine());
        report.put("evidence", evidence());
        report.put("agent", agent());
        report.put("jcg", jcg());
        report.put("elapsedMs", (System.nanoTime() - start) / 1_000_000L);
        report.put("passed", List.of("engine", "evidence", "agent").stream()
                .allMatch(k -> report.getJSONObject(k).getIntValue("failed") == 0));
        return report;
    }

    private static JSONObject suite(String scope, List<JSONObject> cases) {
        var data = new JSONObject();
        data.put("scope", scope);
        data.put("total", cases.size());
        data.put("failed", cases.stream().filter(row -> !row.getBooleanValue("pass")).count());
        data.put("cases", cases);
        return data;
    }

    private static void add(List<JSONObject> cases, String name, String expected, String actual) {
        var row = new JSONObject();
        row.put("name", name);
        row.put("expected", expected);
        row.put("actual", actual);
        row.put("pass", expected.equals(actual));
        cases.add(row);
    }

    static JSONObject engine() throws IOException {
        var cases = new ArrayList<JSONObject>();
        try {
            new SootConfig().setupSoot(OWNER, true, ExampleWorkspace.open().toString(),
                    List.of(sig("diamondEntry"), sig("overloadEntry"), sig("recursiveEntry")));
            query(cases, "diamondEntry", "diamondSink", 10, 10, "REACHABLE:3");
            query(cases, "diamondEntry", "recursiveSink", 10, 10, "NO_PATH_IN_SCOPE:0");
            query(cases, "recursiveEntry", "recursiveSink", 10, 10, "REACHABLE:1");
            query(cases, "overloadEntry", "intOverloadSink", 10, 10, "REACHABLE:1");
            query(cases, "overloadEntry", "stringOverloadSink", 10, 10, "NO_PATH_IN_SCOPE:0");
            query(cases, "diamondEntry", "diamondSink", 1, 10, "INCONCLUSIVE:0:DEPTH");
            query(cases, "diamondEntry", "diamondSink", 10, 1, "REACHABLE:1:PATHS");
        } finally {
            SourceLocator.v().invalidateCaches();
        }
        return suite("EngineBench · live CHA", cases);
    }

    private static void query(List<JSONObject> cases, String source, String target, int depth, int paths, String expected) {
        var result = UnifiedReachabilityAnalyzer.analyzeLoadedCg(sig(source), sig(target), "CHA",
                depth, paths, false, false, false, null);
        String actual = result.getStatus() + ":" + result.getPaths().size();
        for (String limit : result.getLimits()) actual += ":" + limit;
        add(cases, source + " → " + target + " · d" + depth + " p" + paths, expected, actual);
    }

    private static List<String> lines(String name) throws IOException {
        InputStream src = BenchmarkCenter.class.getResourceAsStream("/benchmarks/" + name);
        if (src == null) throw new IOException("Missing benchmark resource: " + name);
        try (var reader = new BufferedReader(new InputStreamReader(src, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.toList());
        }
    }

    static JSONObject evidence() throws IOException {
        var labels = lines("juliet/results.csv");
        var proofs = lines("juliet/evidence.jsonl");
        var cases = new ArrayList<JSONObject>();
        int matched = 0, excluded = 0, unknown = 0, controls = 0, wrong = 0;
        Set<String> seen = new HashSet<>();
        add(cases, "Juliet · CSV / JSONL", "284 / 284", (labels.size() - 1) + " / " + proofs.size());
        for (int i = 0; i < Math.min(labels.size() - 1, proofs.size()); i++) {
            // Fixed cohort: all targets have exactly one argument and no commas in signatures.
            String[] row = labels.get(i + 1).split(",", -1);
            if (row.length != 12) throw new IOException("Invalid snapshot row " + (i + 1));
            String id = row[0] + " · " + row[1] + " · " + row[2];
            var p = JSON.parseObject(proofs.get(i));
            var paths = p.getJSONArray("paths");
            var site = p.getJSONObject("knownSite");
            boolean reachable = !paths.isEmpty();
            boolean positive = Boolean.parseBoolean(row[7]);
            String status = p.getString("siteStatus");
            boolean ok = seen.add(id) && row[3].equals(p.getString("source")) && row[4].equals(p.getString("target"))
                    && row[5].equals(site.getString("line")) && row[9].equals(site.getString("condition"))
                    && row[6].equals(row[8]) && reachable == Boolean.parseBoolean(row[6])
                    && row[10].equals(status) && p.getJSONArray("limits").isEmpty()
                    && p.getIntValue("pathCount") == paths.size()
                    && (reachable ? "REACHABLE" : "NO_PATH_IN_SCOPE").equals(p.getString("status"));
            if (reachable) {
                for (int j = 0; j < paths.size(); j++) {
                    var witness = paths.getJSONObject(j);
                    var methods = witness.getJSONArray("methodSignatures");
                    var check = witness.getJSONObject("siteCheck");
                    ok &= row[3].equals(methods.getString(0)) && row[4].equals(methods.getString(methods.size()-1))
                            && row[11].equals(check.getString("reason")) && row[5].equals(check.getString("line"))
                            && row[9].equals(check.getString("condition"))
                            && expectedSite(check.getString("status")).equals(status);
                }
                if ("INCONCLUSIVE".equals(status)) unknown++;
                else if (positive && "MATCH".equals(status)) matched++;
                else if (!positive && "EXCLUDED_ON_PATHS".equals(status)) excluded++;
                else { wrong++; ok = false; }
            } else {
                controls++;
                ok &= "control".equals(row[2]) && "NO_PATH_IN_SCOPE".equals(status);
            }
            add(cases, id, row[10], ok ? status : "INCONSISTENT");
        }
        var data = suite("EvidenceBench · Juliet snapshot", cases);
        data.put("matched", matched);
        data.put("excluded", excluded);
        data.put("inconclusive", unknown);
        data.put("controls", controls);
        data.put("wrong", wrong);
        return data;
    }

    private static String expectedSite(String status) {
        switch (status) {
            case "MATCH": return "MATCH";
            case "UNKNOWN": return "INCONCLUSIVE";
            case "CONTRADICTED":
            case "GUARDED": return "EXCLUDED_ON_PATHS";
            default: return "INVALID";
        }
    }

    /** Cohort replay, not a new Soot run. Missing paths are research results, not installation failures. */
    static JSONObject jcg() throws IOException {
        var cases = new ArrayList<JSONObject>();
        var ids = new HashSet<String>();
        var unique = new HashSet<String>();
        int positives=0, negatives=0, before=0, after=0, fp=0, warned=0, noisy=0, skipped=0;
        for (String line : lines("jcg/results.jsonl")) {
            var row = JSON.parseObject(line);
            String id=row.getString("case"), target=row.getString("target");
            ids.add(id);
            if (!unique.add(id+" "+target)) throw new IOException("Duplicate JCG target");
            String a=row.getString("default"), b=row.getString("expanded");
            boolean positive="YES".equals(row.get("expected"));
            boolean hint=row.getJSONArray("defaultBoundaries")!=null && !row.getJSONArray("defaultBoundaries").isEmpty();
            String note = "";
            if (Set.of("EXTERNAL","AMBIGUOUS").contains(a)) { skipped++; note=a; }
            else {
                if (positive) {
                    positives++;
                    if ("REACHABLE".equals(a)) before++;
                    else if (hint) warned++;
                    if ("REACHABLE".equals(b)) after++;
                } else {
                    negatives++;
                    if ("REACHABLE".equals(b)) fp++;
                    if (hint) noisy++;
                }
                note = a+" → "+b;
                if (hint) note += " · "+row.getJSONArray("defaultBoundaries").toJSONString();
            }
            boolean valid = Set.of("YES","NO").contains(row.get("expected"));
            for (var key : List.of("default","expanded")) {
                String value = row.getString(key);
                var chain = row.getJSONArray(key+"Witness");
                if ("REACHABLE".equals(value)) {
                    valid &= chain!=null && chain.size()>=2 && row.get("source").equals(chain.get(0))
                            && target.equals(chain.get(chain.size()-1));
                } else valid &= chain==null && Set.of("AMBIGUOUS","EXTERNAL","NO_PATH_IN_SCOPE","INCONCLUSIVE").contains(value);
            }
            var item = JSONObject.of("name",row.getString("family")+" · "+id+" · "+target,
                    "expected",positive?"REACHABLE":"NO_PATH_IN_SCOPE");
            cases.add(item);
            item.put("actual",note);
            item.put("pass",valid && (positive ? "REACHABLE".equals(b) : "NO_PATH_IN_SCOPE".equals(b)));
        }
        var out=suite("JCG · archived main-to-target comparison",cases);
        out.put("positives",positives);
        out.put("controls",negatives);
        out.put("before",before);
        out.put("after",after);
        out.put("falsePositives",fp);
        out.put("flaggedMisses",warned);
        out.put("flaggedControls",noisy);
        out.put("skipped",skipped);
        out.put("examples",ids.size());
        out.put("diagnosticOnly",true);
        return out;
    }

    static JSONObject agent() throws IOException {
        var comparisons = JSON.parseObject(String.join("\n", lines("cve-2021-29425/evidence.json")))
                .getJSONArray("comparisons");
        var row = comparisons.getJSONObject(0);
        var witness = row.getJSONArray("paths").getJSONObject(0);
        var packet = new JSONObject();
        packet.put("methods", witness.get("methodSignatures"));
        packet.put("trace", witness.get("statementTrace"));
        packet.put("selectedPath", 1);
        packet.put("status", row.get("status"));
        packet.put("limits", List.of());
        var good = new JSONObject();
        good.put("path", 1);
        good.put("status", "REACHABLE");
        good.put("methods", witness.get("methodSignatures"));
        good.put("lines", List.of(9, 13));
        good.put("partial", false);
        good.put("site", "NOT_CHECKED");
        good.put("trigger", "NOT_TESTED");
        good.put("actions", List.of("CHECK_BUILD"));
        var cases = new ArrayList<JSONObject>();
        examine(cases, "Exact path", packet, good, true);
        var mixed = new ArrayList<>(witness.getJSONArray("methodSignatures"));
        mixed.add(comparisons.getJSONObject(1).getString("source"));
        reject(cases, packet, good, "Cross-path reference · fixedLabel", "methods", mixed);
        reject(cases, packet, good, "Wrong source line", "lines", List.of(9, 14));
        reject(cases, packet, good, "Wrong path index", "path", 2);
        reject(cases, packet, good, "Unsupported verdict", "trigger", "CONFIRMED");
        reject(cases, packet, good, "Fabricated condition", "site", "MATCH");
        reject(cases, packet, good, "Unverified prose", "notes", "untrusted");
        reject(cases, packet, good, "Unlisted action", "actions", List.of("AUTO_APPROVE"));
        reject(cases, packet, good, "Wrong method status", "status", "NO_PATH_IN_SCOPE");
        packet.put("omittedLeadingStatements", 1);
        examine(cases, "Hidden truncation", packet, good, false);
        good.put("partial", true);
        examine(cases, "Missing limit acknowledgement", packet, good, false);
        good.put("actions", List.of("CHECK_LIMITS"));
        examine(cases, "Acknowledged truncation", packet, good, true);
        return suite("AgentBench · offline protocol, no LLM", cases);
    }

    private static void reject(List<JSONObject> cases, JSONObject packet, JSONObject good,
                               String name, String key, Object value) {
        var mutated = new JSONObject(good);
        mutated.put(key, value);
        examine(cases, name, packet, mutated, false);
    }

    private static void examine(List<JSONObject> cases, String name, JSONObject packet, JSONObject response,
                                boolean accept) {
        String actual = "ACCEPT";
        try { ReviewGuard.validate(packet.toJSONString(), response.toJSONString(), true); }
        catch (IllegalArgumentException e) {
            if (!e.getMessage().startsWith("INVALID_REVIEW:")) throw e;
            actual = "REJECT";
        }
        add(cases, name, accept ? "ACCEPT" : "REJECT", actual);
    }
}
