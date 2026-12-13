package TestCaseDroid.agent;

import com.alibaba.fastjson2.*;
import java.util.*;

/** Fixed capabilities for one immutable review snapshot. No shell, file or URL parameters. */
public final class JavaReviewTools {
    public static final String PROTOCOL = "testcasedroid.tools/2";
    private final JSONObject evidence;
    private final Set<String> names = new LinkedHashSet<>();
    private final Set<String> used = new LinkedHashSet<>();
    private final boolean advisory;

    /** A single-use, task-scoped session. The host supplies the same minimized packet it previews. */
    public JavaReviewTools(String packet) {
        if (packet == null || packet.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MiniSweAgent.MAX_BYTES)
            throw new IllegalArgumentException("Invalid evidence size");
        evidence = JSON.parseObject(packet);
        if (evidence == null) throw new IllegalArgumentException("Missing evidence");
        advisory = "testcasedroid.case-tools/1".equals(evidence.get("schema"));
        if (advisory) {
            names.addAll(List.of("advisory", "downstream", "static_evidence", "runtime_evidence"));
        } else {
            names.addAll(List.of("scope", "methods", "trace"));
            if (evidence.containsKey("investigation")) names.add("investigation");
        }
    }

    public Set<String> capabilities() { return Collections.unmodifiableSet(names); }

    public List<String> audit() { return List.copyOf(used); }

    String start(String model) {
        return JSON.toJSONString(Map.of("protocol", PROTOCOL, "model", model.trim(), "tools", names));
    }

    public String execute(String name) throws java.io.IOException {
        if (!names.contains(name) || !used.add(name)) throw new java.io.IOException("Denied or repeated Java tool");
        if ("scope".equals(name)) {
            var scope = new JSONObject(evidence);
            scope.remove("trace");
            scope.remove("methods");
            scope.remove("investigation");
            return scope.toJSONString();
        }
        return JSON.toJSONString(evidence.get(name));
    }

    public String finish(String response, boolean zh) {
        if (!used.equals(names)) throw new IllegalArgumentException("INVALID_REVIEW: missing Java evidence");
        String audit = (zh ? "已调用 Java 工具：" : "Java tools: ") + String.join(" → ", used);
        if (!advisory) return ReviewGuard.validate(evidence.toJSONString(), response, zh) + "\n\n" + audit;

        var ctx = JSONFactory.createReadContext(JSONReader.Feature.DuplicateKeyValueAsArray);
        ctx.setMaxLevel(4);
        JSONObject answer;
        try {
            answer = JSON.parseObject(response.getBytes(java.nio.charset.StandardCharsets.UTF_8), JSONObject.class, ctx);
        } catch (RuntimeException ex) { throw new IllegalArgumentException("INVALID_REVIEW: JSON"); }
        var advisoryInfo = evidence.getJSONObject("advisory");
        String level = evidenceLevel(evidence);
        if (answer == null || !answer.keySet().equals(Set.of("cve", "priority", "trigger", "evidenceLevel"))
                || !level.equals(answer.get("evidenceLevel"))
                || !advisoryInfo.get("cve").equals(answer.get("cve"))
                || !"NOT_TESTED".equals(answer.get("trigger"))
                || !(answer.get("priority") instanceof String)
                || !advisoryInfo.getJSONArray("gaps").contains(answer.get("priority")))
            throw new IllegalArgumentException("INVALID_REVIEW: ungrounded advisory decision");
        String priority = answer.getString("priority");
        if (!GUIDANCE.containsKey(priority)) throw new IllegalArgumentException("Invalid review priority");
        var result = new StringBuilder("下游证据：").append(level)
                .append("\n模型建议优先核对：").append(priority).append("\n").append(GUIDANCE.get(priority));
        var alternatives = new TreeSet<String>();
        for (Object other : advisoryInfo.getJSONArray("gaps")) {
            if (!priority.equals(other) && other instanceof String && GUIDANCE.containsKey(other))
                alternatives.add((String)other);
        }
        if (!alternatives.isEmpty()) {
            result.append("\n其他待核对项（未排除，顺序不代表风险）：");
            for (String other : alternatives)
                result.append("\n- ").append(other).append(" · ").append(GUIDANCE.get(other));
        }
        return result.append("\n不代表已验证漏洞触发或已证明安全。\n\n").append(audit).toString();
    }

    private static String evidenceLevel(JSONObject evidence) {
        var graph = evidence.getJSONObject("static_evidence");
        if (!"SIGNATURE_MATCH".equals(graph.get("linkage"))) return "NO_LINK";
        String status = graph.getString("methodStatus");
        if (Set.of("NO_PATH_IN_SCOPE", "INCONCLUSIVE").contains(status)) return status;
        if (!"REACHABLE".equals(status) || graph.getIntValue("paths") <= 0)
            throw new IllegalArgumentException("Invalid method evidence");
        return "CHAIN_MATCH".equals(evidence.getJSONObject("runtime_evidence").get("invocation"))
                ? "REPORTED_CHAIN" : "STATIC_PATH";
    }

    private static final Map<String,String> GUIDANCE = Map.of(
            "ADVISORY", "缺少有效的 Maven 公告记录，请核对公告编号和数据源。",
            "INVENTORY", "核对下游构建使用的依赖清单，不能根据缺少记录断言组件不存在。",
            "VERSION", "核实实际部署版本、同名依赖或不支持的版本范围。",
            "FUNCTION", "请由维护方确认受影响方法及完整签名，不能凭方法名推断。",
            "DOWNSTREAM", "缺少与该下游构建及选定上游方法对应的静态证据。",
            "SCOPE", "静态证据有范围限制，需核对分析边界与缺失的上下文。",
            "RUNTIME", "请对照同一构建和同一次调用的脱敏记录；仅有覆盖率不够。",
            "CONDITION", "已知操作的必要条件尚未核实，保留人工复核。");
}
