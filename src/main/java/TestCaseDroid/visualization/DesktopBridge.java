package TestCaseDroid.visualization;

import TestCaseDroid.agent.MiniSweAgent;
import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.evidence.ReviewEvidence;
import TestCaseDroid.analysis.evidence.AdvisoryCase;
import TestCaseDroid.analysis.evidence.DownstreamReview;
import TestCaseDroid.analysis.evidence.ReviewTriage;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import TestCaseDroid.analysis.reachability.KnownSite;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.analysis.report.*;
import TestCaseDroid.config.ClasspathResolver;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Private newline-delimited JSON channel. A single worker owns the entire Soot scene. */
public final class DesktopBridge {
    private String workspace;
    private CallGraphSnapshot snapshot;
    private UnifiedReachabilityAnalyzer.ReachabilityResult result;
    private long revision;
    private String selectedReport;
    private String caseTools;
    private long caseRevision;
    private ReviewTriage triage;

    public static void main(String[] args) throws IOException {
        PrintStream replies = System.out;
        System.setOut(System.err); // Keep third-party diagnostics off the protocol channel.
        DesktopBridge bridge = new DesktopBridge();
        // Keep reading stdin while a review runs. Closing the pipe interrupts the Python
        // exchange so MiniSweAgent can tear down its subprocess even on window close.
        var tasks = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = input.readLine()) != null) {
                String request = line;
                tasks.execute(() -> bridge.reply(request, replies));
            }
        } finally {
            tasks.shutdownNow();
        }
    }

    private void reply(String request, PrintStream replies) {
        String response;
        try {
            Object data = handle(JSON.parseObject(request));
            response = JSON.toJSONString(Map.of("data", data), SerializerFeature.DisableCircularReferenceDetect);
        } catch (Exception e) {
            String message = e.getMessage();
            response = JSON.toJSONString(Map.of("error", message == null ? e.getClass().getSimpleName() : message));
        }
        byte[] bytes = (response + "\n").getBytes(StandardCharsets.UTF_8);
        replies.write(bytes, 0, bytes.length);
        replies.flush();
    }

    Object handle(JSONObject q) throws Exception {
        String op = q.getString("op");
        if ("benchmark".equals(op)) return TestCaseDroid.analysis.benchmark.BenchmarkCenter.run();
        if ("init".equals(op)) {
            return Map.of("examples", WorkspaceScanner.builtInPresets(), "java", System.getProperty("java.version"));
        }
        if ("scan".equals(op)) {
            String path = q.getString("path");
            String next = path == null ? ExampleWorkspace.open().toString() : ClasspathResolver.normalizeClassPathString(path);
            var index = WorkspaceScanner.scan(next);
            if (index.getMethods().isEmpty()) throw new IllegalArgumentException("未找到 Java 字节码，请选择编译目录或 JAR。");
            workspace = next;
            snapshot = null;
            selectedReport = caseTools = null;
            result = null;
            triage = null;
            revision++;
            return index.getClasses();
        }
        if (workspace == null) throw new IllegalStateException("请先打开工作区");
        if ("advisory".equals(op)) {
            caseTools = null;
            var report = AdvisoryCase.open(q.getString("cve"), Path.of(workspace),
                    q.containsKey("sbom") ? Path.of(q.getString("sbom")) : null,
                    q.containsKey("advisoryFile") ? Path.of(q.getString("advisoryFile")) : null);
            boolean useQuery = q.getBooleanValue("useQuery");
            if (useQuery && (selectedReport == null || revision != q.getLongValue("revision")))
                throw new IllegalStateException("下游静态证据已过期，请重新分析");
            DownstreamReview.prepare(report, useQuery ? com.alibaba.fastjson2.JSON.parseObject(selectedReport) : null);
            if ("REVIEW_REQUIRED".equals(report.get("status")))
                caseTools = report.getJSONObject("tools").toJSONString();
            return Map.of("revision", ++caseRevision, "report", report.toJSONString());
        }
        if ("reviewCase".equals(op)) {
            if (caseTools == null || caseRevision != q.getLongValue("revision"))
                throw new IllegalStateException("复核已过期或无待处理疑点");
            return MiniSweAgent.review(q.getString("model"), caseTools, true);
        }
        if ("project".equals(op) || "report".equals(op)) {
            if (snapshot == null) throw new IllegalStateException("请先构建调用图");
            var level = CallGraphGranularity.parse(q.getString("level"));
            if ("project".equals(op)) return GraphViewBuilder.build(snapshot, level);
            var report = CallGraphReportExporter.createReport(snapshot, level,
                    CallGraphDetailLevel.valueOf(q.getString("detail")));
            return Map.of("json", report, "markdown", CallGraphReportExporter.toMarkdown(report));
        }
        if ("preview".equals(op) || "review".equals(op)) {
            if (result == null || revision != q.getLongValue("revision")) throw new IllegalStateException("路径证据已过期");
            String packet = ReachabilityReport.agentInput(result, q.getIntValue("index"), triage);
            if ("preview".equals(op)) return packet;
            return MiniSweAgent.review(q.getString("model"), packet, true);
        }
        String source = q.getString("source");
        String algorithm = q.getString("algorithm");
        int depth = q.getIntValue("depth");
        if (!List.of("CHA", "Spark", "VTA", "RTA").contains(algorithm) || depth < 0 || depth > 10000) {
            throw new IllegalArgumentException("算法或深度无效");
        }
        boolean constructors = q.getBooleanValue("constructors");
        boolean libraries = q.getBooleanValue("libraries");
        if ("reach".equals(op)) {
            String cve = ReviewTriage.advisory(q.getString("cve"));
            int paths = q.getIntValue("paths");
            if (paths < 1 || paths > 500) throw new IllegalArgumentException("路径数应在 1 到 500 之间");
            var mode = UnifiedReachabilityAnalyzer.Mode.valueOf(q.getString("mode"));
            KnownSite site = q.getString("condition") == null ? null :
                    new KnownSite(q.getIntValue("line"), q.getString("condition"));
            Path sbom = q.containsKey("sbom") ? Path.of(q.getString("sbom")) : null;
            Path xml = q.containsKey("jacoco") ? Path.of(q.getString("jacoco")) : null;
            Path invocation = q.containsKey("invocation") ? Path.of(q.getString("invocation")) : null;
            boolean attached = sbom != null || xml != null || invocation != null;
            if (attached && (mode != UnifiedReachabilityAnalyzer.Mode.CG || xml != null && site == null))
                throw new IllegalArgumentException("请使用 CG，并为 JaCoCo 指定已知条件和行号");
            boolean bindJar = !cve.isEmpty() && mode == UnifiedReachabilityAnalyzer.Mode.CG
                    && java.nio.file.Files.isRegularFile(Path.of(workspace));
            String hash = attached || bindJar ? ReviewEvidence.fingerprint(Path.of(workspace)) : null;
            var next = UnifiedReachabilityAnalyzer.analyze(mode, null, source, q.getString("target"), workspace,
                    algorithm, depth, paths, libraries, constructors, false, site);
            var review = attached || bindJar ? ReviewEvidence.collect(Path.of(workspace), hash, sbom, xml, invocation, next) : null;
            triage = new ReviewTriage(next, review, cve, q.getBooleanValue("runtimeDependent"));
            result = next;
            caseTools = null;
            selectedReport = ReachabilityReport.json(result, review, triage);
            return Map.of("revision", ++revision, "report", selectedReport);
        }
        String owner = DataFlowAnalyzer.extractClassFromSignature(source);
        switch (op) {
            case "cg":
                var options = new CallGraphAnalysisOptions().setMaxDepth(depth).setMaxNodes(1500)
                        .setIncludeLibraries(libraries).setIncludeConstructors(constructors);
                snapshot = CallGraphAnalyzer.analyze(owner, source, workspace, algorithm, options);
                return GraphViewBuilder.build(snapshot, CallGraphGranularity.parse(q.getString("level")));
            case "cfg":
            case "blocks":
                return ControlFlowGraphAnalyzer.analyze(owner, source, workspace, op.equals("blocks"),
                        q.getBooleanValue("exceptions")).getGraphView();
            case "icfg":
                return InterproceduralCfgAnalyzer.analyze(owner, source, workspace, algorithm, depth, 1500,
                        constructors).getGraphView();
            case "flow":
                return DataFlowAnalyzer.analyze(owner, source, workspace);
            default:
                throw new IllegalArgumentException("Unknown request");
        }
    }
}
