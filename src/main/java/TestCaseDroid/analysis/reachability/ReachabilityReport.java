package TestCaseDroid.analysis.reachability;

import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.WitnessPath;
import TestCaseDroid.analysis.evidence.ReviewEvidence;
import TestCaseDroid.analysis.evidence.ReviewTriage;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A detached result with no workspace path, model settings, or Soot objects. */
public final class ReachabilityReport {
    private ReachabilityReport() {}

    public static String json(ReachabilityResult result) {
        return json(result, null);
    }

    public static String json(ReachabilityResult result, ReviewEvidence evidence) {
        return json(result, evidence, new ReviewTriage(result, evidence, null, false));
    }

    public static String json(ReachabilityResult result, ReviewEvidence evidence, ReviewTriage review) {
        Map<String, Object> report = overview(result);
        report.put("triage", review.summary());
        if (evidence != null) {
            report.put("reviewEvidence", evidence);
            report.put("downstreamSha256", evidence.getJarSha256());
        }
        if (result.getKnownSite() != null) report.put("siteStatus", KnownSite.summarize(result));
        report.put("paths", result.getPaths());
        return JSON.toJSONString(report, SerializerFeature.PrettyFormat, SerializerFeature.DisableCircularReferenceDetect);
    }

    /** Only the selected witness may be shared. Keep packet truncation separate from search bounds. */
    public static String agentInput(ReachabilityResult result, int pathIndex) {
        return agentInput(result, pathIndex, new ReviewTriage(result, null, null, false));
    }

    public static String agentInput(ReachabilityResult result, int pathIndex, ReviewTriage review) {
        Map<String, Object> packet = overview(result);
        var investigation = review.forPath(pathIndex);
        if (!investigation.isEmpty()) packet.put("investigation", investigation);
        if (pathIndex == 0 && result.getPaths().isEmpty()) {
            packet.put("methods", List.of());
            packet.put("trace", List.of());
        } else {
            WitnessPath selected = result.getPaths().stream().filter(p -> p.getIndex() == pathIndex)
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown path #" + pathIndex));
            packet.put("selectedPath", pathIndex);
            if (selected.getSiteCheck() != null) packet.put("siteCheck", selected.getSiteCheck());
            packet.put("argumentOrigins", selected.getArgumentOrigins());
            packet.put("methods", selected.getMethodSignatures());
            List<String> trace = selected.getStatementTrace();
            int n = trace.size();
            packet.put("trace", trace.subList(Math.max(0, n - 48), n));
            packet.put("omittedLeadingStatements", Math.max(0, n - 48));
        }
        return JSON.toJSONString(packet, SerializerFeature.PrettyFormat, SerializerFeature.DisableCircularReferenceDetect);
    }

    private static Map<String, Object> overview(ReachabilityResult result) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schema", "testcasedroid.reachability/1");
        report.put("status", result.getStatus());
        if (result.getKnownSite() != null) {
            report.put("knownSite", result.getKnownSite());
        }
        report.put("limits", result.getLimits());
        report.put("mode", result.getMode().name());
        report.put("algorithm", result.getMode() == UnifiedReachabilityAnalyzer.Mode.CFG ? "N/A" : result.getAlgorithm());
        report.put("entryClass", result.getEntryClass());
        report.put("source", result.getSourceMethodSignature());
        report.put("target", result.getTargetMethodSignature());
        report.put("maxDepth", result.getMaxDepth());
        report.put("maxPaths", result.getMaxPaths());
        report.put("maxStates", SearchBudget.MAX_STATES);
        if (result.getMode() == UnifiedReachabilityAnalyzer.Mode.CG) {
            report.put("includeLibraries", result.isIncludeLibraries());
            report.put("includeConstructors", result.isIncludeConstructors());
        }
        report.put("pathCount", result.getPaths().size());
        report.put("interpretation", "Static paths only. No proof of external input, exploitability or safety.");
        return report;
    }
}
