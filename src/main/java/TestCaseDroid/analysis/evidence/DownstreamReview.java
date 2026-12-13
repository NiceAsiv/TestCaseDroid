package TestCaseDroid.analysis.evidence;

import com.alibaba.fastjson2.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;

/** Reconcile reviewed facts only. Never resolve a target, classpath or URL supplied by the model. */
public final class DownstreamReview {
    private DownstreamReview() {}

    public static JSONObject read(Path path) throws IOException {
        var ctx = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
        ctx.setMaxLevel(32);
        try {
            JSONObject result = JSON.parseObject(ReviewEvidence.read(path), JSONObject.class, ctx);
            return Objects.requireNonNull(result);
        } catch (RuntimeException ex) { throw new IllegalArgumentException("Invalid static report"); }
    }

    public static JSONObject prepare(JSONObject report, JSONObject query) {
        String cve = report.getString("cve");
        report.put("evidenceLevel", "NO_LINK");
        Set<String> gaps = new LinkedHashSet<>();
        var rows = report.getJSONArray("records");
        boolean relevant = false, exact = false, listed = false, unclear = false;
        var candidates = new ArrayList<Map<String,Object>>();
        JSONObject triage = null;
        String target = null;
        if (query != null) {
            triage = query.getJSONObject("triage");
            if (!"testcasedroid.reachability/1".equals(query.get("schema")) || !"CG".equals(query.get("mode"))
                    || triage == null || !cve.equals(triage.get("advisory"))
                    || !report.containsKey("jarSha256") || !report.get("jarSha256").equals(query.get("downstreamSha256")))
                throw new IllegalArgumentException("Use a CG report for this CVE and the identical downstream JAR");
            target = query.getString("target");
            validate(query, target);
        }
        for (int i=0; i<rows.size(); i++) {
            var row = rows.getJSONObject(i);
            var names = row.getJSONArray("functions");
            boolean inScope = false;
            boolean possiblyUpstream = "POSSIBLE_UPSTREAM_ARTIFACT".equals(row.get("identity"));
            Set<String> versions = new HashSet<>();
            for (Object value : row.getJSONArray("candidates")) {
                Map<?,?> item = (Map<?,?>)value;
                versions.add(item.get("version").toString());
                if ("UNKNOWN".equals(item.get("comparison"))) unclear = true;
                if ("IN_RANGE".equals(item.get("comparison"))) inScope = true;
                candidates.add(Map.of("packageName", row.get("packageName"), "source", item.get("source"),
                        "comparison", item.get("comparison"), "range", row.get("range"), "version", item.get("version")));
            }
            if (versions.size() > 1) unclear = true;
            if (possiblyUpstream) gaps.add("DOWNSTREAM");
            if (inScope) {
                relevant = true;
                listed |= !names.isEmpty();
                if (!possiblyUpstream && target != null && names.contains(target)) exact = true;
            }
        }
        // Do not transfer a candidate method to an ambiguous build.
        if (unclear) exact = false;
        if (rows.isEmpty()) gaps.add("ADVISORY");
        else if (candidates.isEmpty()) gaps.add("INVENTORY");
        if (unclear) gaps.add("VERSION");
        if (relevant) {
            if (!listed || query != null && !exact) gaps.add("FUNCTION");
            if (query == null) gaps.add("DOWNSTREAM");
        }
        String linkage = !relevant ? "NOT_ESTABLISHED" : query == null ? "NO_QUERY"
                : exact ? "SIGNATURE_MATCH" : "UNCONFIRMED_MAPPING";
        Map<String,Object> graph = new LinkedHashMap<>();
        graph.put("linkage", linkage);
        Map<String,Object> runtime = new LinkedHashMap<>();
        runtime.put("trigger", "NOT_TESTED");
        if (exact) {
            boolean reached = "REACHABLE".equals(query.get("status"));
            report.put("evidenceLevel", reached
                    ? "CHAIN_MATCH".equals(triage.get("invocation")) ? "REPORTED_CHAIN" : "STATIC_PATH"
                    : query.get("status"));
            graph.put("methodStatus", query.get("status"));
            graph.put("paths", query.getIntValue("pathCount"));
            graph.put("limited", !query.getJSONArray("limits").isEmpty());
            graph.put("condition", query.getOrDefault("siteStatus","NOT_CHECKED"));
            if (!query.getJSONArray("limits").isEmpty()) gaps.add("SCOPE");
            if (query.getIntValue("pathCount") > 0 && (query.get("siteStatus") == null
                    || "INCONCLUSIVE".equals(query.get("siteStatus")))) gaps.add("CONDITION");
            runtime.put("invocation", triage.get("invocation"));
            runtime.put("runtimeDependent", triage.get("runtimeDependent"));
            String line = triage.getString("lineCoverage");
            runtime.put("lineCoverage", "LINE_OBSERVED".equals(line) || "LINE_NOT_OBSERVED".equals(line)
                    ? line : "NOT_ESTABLISHED");
            if (triage.getBooleanValue("runtimeDependent") && !"CHAIN_MATCH".equals(triage.get("invocation")))
                gaps.add("RUNTIME");
            if (Set.of("BUILD_MISMATCH", "OTHER_ENDPOINTS", "UNMODELED_CHAIN").contains(triage.get("invocation")))
                gaps.add("RUNTIME");
            var boundaries = triage.getJSONArray("boundaries");
            if (boundaries != null) {
                var known = new LinkedHashSet<String>();
                for (Object item : boundaries) {
                    if (!(item instanceof String) || !Set.of("FILTERED_INITIALIZER","DYNAMIC_PROXY",
                            "REFLECTION","JVM_CALLBACK").contains(item))
                        throw new IllegalArgumentException("Unexpected analysis boundary");
                    known.add((String)item);
                    if ("FILTERED_INITIALIZER".equals(item)) gaps.add("SCOPE");
                    else gaps.add("RUNTIME");
                }
                graph.put("boundaries",known);
                if (known.contains("JVM_CALLBACK") && Boolean.FALSE.equals(query.get("includeLibraries"))) {
                    graph.put("librariesExcluded",true);
                    gaps.add("SCOPE");
                }
            }
            var reasons = triage.getJSONArray("gaps");
            if (reasons != null && reasons.contains("DYNAMIC_DISPATCH")) gaps.add("RUNTIME");
            if (reasons != null && reasons.contains("FILTER_SCOPE")) gaps.add("SCOPE");
            if ("AGENT_REVIEW".equals(triage.get("route")) && gaps.isEmpty()) gaps.add("SCOPE");
        }
        var tools = new JSONObject();
        tools.put("schema", "testcasedroid.case-tools/1");
        tools.put("advisory", Map.of("cve", cve, "source", report.get("source"), "count", rows.size(),
                "gaps", gaps, "functionsListedForInRange", listed));
        tools.put("downstream", Map.of("candidates", candidates, "identity", "NOT_VERIFIED"));
        tools.put("static_evidence", graph);
        tools.put("runtime_evidence", runtime);
        report.put("linkage", linkage);
        report.put("gaps", gaps);
        report.put("status", gaps.isEmpty() ? relevant ? "SCOPED_EVIDENCE" : "NO_IN_RANGE_CANDIDATE" : "REVIEW_REQUIRED");
        report.put("tools", tools);
        return report;
    }

    private static void validate(JSONObject query, String target) {
        var paths = query.getJSONArray("paths");
        var limits = query.getJSONArray("limits");
        var triage = query.getJSONObject("triage");
        if (!(query.get("target") instanceof String) || !(query.get("source") instanceof String)
                || !signature(target) || !signature(query.getString("source")) || paths == null || limits == null
                || !"NOT_TESTED".equals(triage.get("trigger")) || !Integer.valueOf(paths.size()).equals(query.get("pathCount"))
                || !(paths.isEmpty() ? limits.isEmpty() ? "NO_PATH_IN_SCOPE" : "INCONCLUSIVE" : "REACHABLE")
                .equals(query.get("status"))) throw new IllegalArgumentException("Invalid static report");
        for (int i=0; i<paths.size(); i++) {
            var row = paths.getJSONObject(i);
            if (row == null || !Integer.valueOf(i+1).equals(row.get("index")))
                throw new IllegalArgumentException("Invalid downstream path index");
            var chain = row.getJSONArray("methodSignatures");
            if (chain == null || chain.size() < 2 || chain.stream().anyMatch(m -> !signature(m))
                    || !query.get("source").equals(chain.get(0))
                    || !target.equals(chain.get(chain.size()-1)))
                throw new IllegalArgumentException("Invalid downstream path endpoints");
        }
        if (!(triage.get("route") instanceof String) || !(triage.get("invocation") instanceof String)
                || !Set.of("STATIC_ONLY","AGENT_REVIEW").contains(triage.getString("route"))
                || !(triage.get("runtimeDependent") instanceof Boolean)
                || !Set.of("NOT_SUPPLIED","CHAIN_MATCH","OTHER_ENDPOINTS","BUILD_MISMATCH","UNMODELED_CHAIN")
                        .contains(triage.getString("invocation")))
            throw new IllegalArgumentException("Invalid static triage");
        if ("CHAIN_MATCH".equals(triage.get("invocation"))) {
            var review = query.getJSONObject("reviewEvidence");
            var record = review == null ? null : review.getJSONObject("invocation");
            var indexes = record == null ? null : record.getJSONArray("matchingPaths");
            if (indexes == null || indexes.isEmpty() || !"CHAIN_MATCH".equals(record.get("status"))
                    || !query.get("downstreamSha256").equals(review.get("jarSha256"))
                    || indexes.stream().anyMatch(i -> !(i instanceof Integer) || (int)i < 1 || (int)i > paths.size()))
                throw new IllegalArgumentException("Invocation is not tied to a reported downstream path");
        }
        if (query.containsKey("siteStatus") && !Set.of("MATCH","EXCLUDED_ON_PATHS","INCONCLUSIVE","NO_PATH_IN_SCOPE")
                .contains(query.getString("siteStatus"))) throw new IllegalArgumentException("Invalid condition");
    }
    private static boolean signature(Object value) {
        return value instanceof String && ((String)value).length() <= 2048
                && value.toString().matches("<[^\\r\\n:]+: [^\\s]+ [^\\s(]+\\([^\\r\\n()]*\\)>");
    }
}
