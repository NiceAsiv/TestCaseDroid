package TestCaseDroid.analysis.evidence;

import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;
import com.alibaba.fastjson2.*;
import java.util.*;

/** Compare one user-supplied continuous stack segment; never join separate invocations or trust provenance. */
final class InvocationEvidence {
    private InvocationEvidence() {}

    static Map<String, Object> check(byte[] bytes, String jarHash, ReachabilityResult result) {
        var ctx = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
        ctx.setMaxLevel(6);
        JSONObject input;
        try { input = JSON.parseObject(bytes, JSONObject.class, ctx); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Invalid invocation JSON"); }
        if (result == null || input == null || !input.keySet().equals(Set.of("schema", "jarSha256", "methods"))
                || !"testcasedroid.invocation/1".equals(input.get("schema"))
                || !(input.get("jarSha256") instanceof String)
                || !input.getString("jarSha256").matches("[0-9a-fA-F]{64}")
                || !(input.get("methods") instanceof JSONArray))
            throw new IllegalArgumentException("Expected testcasedroid.invocation/1 with jarSha256 and methods");
        var methods = input.getJSONArray("methods");
        if (methods.size() < 2 || methods.size() > 256)
            throw new IllegalArgumentException("Expected a single stack segment of 2-256 frames");
        for (Object method : methods) {
            if (!(method instanceof String) || ((String) method).length() > 2048
                    || !method.toString().matches("<[^\\r\\n:]+: [^\\r\\n]+\\(.*\\)>"))
                throw new IllegalArgumentException("Expected full method signatures without parameter values");
        }
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("reportSha256", ReviewEvidence.digest(bytes));
        out.put("provenance", "USER_SUPPLIED");
        out.put("frameCount", methods.size());
        String status;
        if (!jarHash.equalsIgnoreCase(input.getString("jarSha256"))) status = "BUILD_MISMATCH";
        else if (!methods.get(0).equals(result.getSourceMethodSignature())
                || !methods.get(methods.size()-1).equals(result.getTargetMethodSignature())) status = "OTHER_ENDPOINTS";
        else {
            List<Integer> matches = new ArrayList<>();
            for (var path : result.getPaths()) {
                if (path.getMethodSignatures().equals(methods)) matches.add(path.getIndex());
            }
            out.put("matchingPaths", matches);
            status = matches.isEmpty() ? "UNMODELED_CHAIN" : "CHAIN_MATCH";
        }
        out.put("status", status);
        return out;
    }
}
