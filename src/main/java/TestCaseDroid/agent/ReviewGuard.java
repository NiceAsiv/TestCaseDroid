package TestCaseDroid.agent;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONFactory;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONReader;
import java.util.*;

/** No model prose is trusted as a fact. Render only checked fields and a closed set of review actions. */
public final class ReviewGuard {
    private ReviewGuard() {}

    private static final Map<String, List<String>> ACTIONS = Map.of(
            "CHECK_INPUT", List.of("核对参数来源与实际输入范围", "Review argument origins and actual input scope"),
            "CHECK_BUILD", List.of("核对依赖版本与实际构建", "Check component version against the build"),
            "CHECK_COVERAGE", List.of("对照同一构建的测试覆盖", "Compare test coverage on the same build"),
            "CHECK_LIMITS", List.of("核对搜索上限和省略的语句", "Review search limits and omitted statements"),
            "HUMAN_REVIEW", List.of("保留人工复核", "Keep for manual review"));

    private static void require(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException("INVALID_REVIEW: " + reason);
    }

    public static String validate(String packet, String response, boolean zh) {
        JSONObject e = JSON.parseObject(packet);
        JSONObject a;
        try {
            var ctx = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
            ctx.setMaxLevel(8);
            a = JSON.parseObject(response.getBytes(java.nio.charset.StandardCharsets.UTF_8), JSONObject.class, ctx);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("INVALID_REVIEW: JSON");
        }
        require(a != null && a.keySet().equals(Set.of("path", "status", "methods", "lines",
                "site", "partial", "trigger", "actions")), "fields");
        var methods = e.getJSONArray("methods");
        var trace = e.getJSONArray("trace");
        var limits = e.getJSONArray("limits");
        require(methods != null && trace != null && limits != null && e.getString("status") != null, "packet");
        int index = e.getIntValue("selectedPath");
        require(Integer.valueOf(index).equals(a.get("path")), "path");
        require(e.get("status").equals(a.get("status")), "status");
        require(methods.equals(a.get("methods")), "method sequence");
        boolean partial = !limits.isEmpty() || e.getIntValue("omittedLeadingStatements") > 0;
        require(Boolean.valueOf(partial).equals(a.get("partial")), "partial");
        var site = e.getJSONObject("siteCheck");
        String condition = site == null ? "NOT_CHECKED" : site.getString("status");
        require(condition.equals(a.get("site")), "site");
        require("NOT_TESTED".equals(a.get("trigger")), "unsupported verdict");
        var lines = new ArrayList<Integer>();
        var pattern = java.util.regex.Pattern.compile("^(?:\\[\\d+\\] )?\\[L(\\d+)\\]");
        for (Object statement : trace) {
            var matcher = pattern.matcher(statement.toString());
            if (matcher.find()) lines.add(Integer.parseInt(matcher.group(1)));
        }
        require(lines.equals(a.get("lines")), "source lines");
        require(a.get("actions") instanceof JSONArray, "actions");
        JSONArray actions = a.getJSONArray("actions");
        require(!actions.isEmpty() && actions.size() <= ACTIONS.size()
                && new HashSet<>(actions).size() == actions.size(), "action count");
        for (Object code : actions) require(code instanceof String && ACTIONS.containsKey(code), "unknown action");
        require(!partial || actions.contains("CHECK_LIMITS"), "limits not acknowledged");

        StringBuilder out = new StringBuilder(zh ? "已核对证据字段" : "Evidence fields verified");
        out.append(" · ").append(index == 0 ? (zh ? "无路径" : "No path") : "#" + index)
                .append(" · ").append(e.getString("status")).append("\n");
        for (Object method : methods) out.append("  ").append(method).append("\n");
        out.append(zh ? "引用行：" : "Lines: ").append(lines).append("\n")
                .append(zh ? "已知条件：" : "Site: ").append(condition).append("\n")
                .append(zh ? "存在搜索上限或省略：" : "Limited or truncated: ").append(partial).append("\n")
                .append(zh ? "未验证触发条件；不能据此判定安全或可利用。\n\n复核建议：" :
                        "Trigger not tested. No verdict of safety or exploitability.\n\nReview actions:");
        for (Object code : actions) out.append("\n- ").append(ACTIONS.get(code).get(zh ? 0 : 1));
        return out.toString();
    }
}
