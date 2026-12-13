package TestCaseDroid.analysis.evidence;

import TestCaseDroid.analysis.reachability.KnownSite;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;
import java.util.*;

/** Decisions concern the supplied query only. Neither a CVE label nor coverage verifies applicability. */
public final class ReviewTriage {
    private final Map<String, Object> facts = new LinkedHashMap<>();
    private final List<String> gaps = new ArrayList<>();
    private final int preferredPath;
    private final Set<Integer> unresolved = new LinkedHashSet<>(), observed = new LinkedHashSet<>();

    public static String advisory(String value) {
        if (value == null || value.isBlank()) return "";
        String id = value.trim().toUpperCase(Locale.ROOT);
        if (!id.matches("CVE-[0-9]{4}-[0-9]{4,16}")) throw new IllegalArgumentException("Expected CVE-YYYY-NNNN");
        return id;
    }

    public ReviewTriage(ReachabilityResult result, ReviewEvidence evidence, String cve, boolean runtimeDependent) {
        String id = advisory(cve);
        String component = status(evidence == null ? null : evidence.getComponent());
        String coverage = status(evidence == null ? null : evidence.getCoverage());
        if (!id.isEmpty()) {
            facts.put("advisory", id);
            facts.put("applicability", "NOT_VERIFIED");
        }
        facts.put("runtimeDependent", runtimeDependent);
        facts.put("component", component);
        facts.put("lineCoverage", coverage);
        String invocation = status(evidence == null ? null : evidence.getInvocation());
        facts.put("invocation", invocation);
        facts.put("runtimePath", "NOT_VERIFIED");
        facts.put("trigger", "NOT_TESTED");
        if (!result.getLimits().isEmpty()) gaps.add("SEARCH_LIMIT");
        if (!result.getBoundaries().isEmpty()) {
            facts.put("boundaries", result.getBoundaries());
            if (result.getBoundaries().contains("FILTERED_INITIALIZER")) gaps.add("FILTER_SCOPE");
            if (result.getBoundaries().stream().anyMatch(b -> !"FILTERED_INITIALIZER".equals(b)))
                runtimeDependent = true;
            facts.put("runtimeDependent", runtimeDependent);
        }
        if ("CHAIN_MATCH".equals(invocation)) {
            for (Object index : (List<?>) evidence.getInvocation().get("matchingPaths")) observed.add((Integer) index);
        }
        if (runtimeDependent && (observed.isEmpty() || observed.size() < result.getPaths().size()))
            gaps.add("DYNAMIC_DISPATCH");
        if ("UNMODELED_CHAIN".equals(invocation)) gaps.add("TRACE_OUTSIDE_GRAPH");
        if ("BUILD_MISMATCH".equals(invocation) || "OTHER_ENDPOINTS".equals(invocation)) gaps.add("TRACE_SCOPE");
        if (!component.equals("NOT_SUPPLIED") && !component.equals("HASH_MATCH")) gaps.add("COMPONENT_IDENTITY");
        if (!coverage.equals("NOT_SUPPLIED")) {
            facts.put("coverageBuild", "UNVERIFIED");
            facts.put("methodCovered", evidence.getCoverage().getOrDefault("methodCovered", "UNKNOWN"));
            if (!coverage.equals("LINE_OBSERVED") && !coverage.equals("LINE_NOT_OBSERVED")) gaps.add("COVERAGE_MAPPING");
            if (coverage.equals("LINE_OBSERVED") && !result.isReachable()) gaps.add("COVERAGE_WITHOUT_PATH");
        }

        for (var path : result.getPaths()) {
            if (path.getSiteCheck() != null && path.getSiteCheck().getStatus() == KnownSite.Status.UNKNOWN)
                unresolved.add(path.getIndex());
        }
        if (!unresolved.isEmpty()) gaps.add("UNRESOLVED_CONDITION");
        preferredPath = result.getPaths().stream().filter(path -> unresolved.isEmpty()
                ? !observed.contains(path.getIndex()) : unresolved.contains(path.getIndex()))
                .findFirst().map(p -> p.getIndex()).orElse(result.isReachable() ? result.getPaths().get(0).getIndex() : 0);
        if (!id.isEmpty() && result.isReachable() && result.getKnownSite() == null) gaps.add("MISSING_CONDITION");
    }

    private static String status(Map<String, Object> record) {
        return record == null ? "NOT_SUPPLIED" : (String) record.get("status");
    }

    public boolean needsAgent() { return !gaps.isEmpty(); }
    public int preferredPath() { return preferredPath; }
    public Map<String, Object> forPath(int index) {
        var local = new LinkedHashMap<>(facts);
        var reasons = new ArrayList<>(gaps);
        if (!unresolved.contains(index)) reasons.remove("UNRESOLVED_CONDITION");
        if (observed.contains(index)) reasons.remove("DYNAMIC_DISPATCH");
        else if (!observed.isEmpty()) local.put("invocation", "OTHER_PATH");
        local.put("gaps", reasons);
        return reasons.isEmpty() ? Map.of() : local;
    }

    public Map<String, Object> summary() {
        Map<String, Object> summary = new LinkedHashMap<>(facts);
        summary.put("route", needsAgent() ? "AGENT_REVIEW" : "STATIC_ONLY");
        summary.put("gaps", List.copyOf(gaps));
        summary.put("preferredPath", preferredPath);
        return summary;
    }
}
