package TestCaseDroid;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.ClassInfoExtractor;
import TestCaseDroid.analysis.info.SignatureSearch;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.evidence.AdvisoryCase;
import TestCaseDroid.analysis.evidence.DownstreamReview;
import TestCaseDroid.analysis.evidence.ReviewEvidence;
import TestCaseDroid.agent.MiniSweAgent;
import TestCaseDroid.analysis.evidence.ReviewTriage;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import TestCaseDroid.analysis.reachability.KnownSite;
import TestCaseDroid.analysis.reachability.MethodContext;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.analysis.report.CallGraphAnalysisOptions;
import TestCaseDroid.analysis.report.CallGraphAnalyzer;
import TestCaseDroid.analysis.report.CallGraphDetailLevel;
import TestCaseDroid.analysis.report.CallGraphGranularity;
import TestCaseDroid.analysis.report.CallGraphReportExporter;
import TestCaseDroid.analysis.report.CallGraphSnapshot;
import TestCaseDroid.graph.BuildCallGraphForJar;
import TestCaseDroid.graph.BuildControlFlowGraph;
import TestCaseDroid.graph.BuildICFG;
import TestCaseDroid.visualization.CallGraphVisualizer;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.HelpFormatter;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class TestCaseDroidApplication {
    public static void main(String[] args) {
        TestCaseDroid.visualization.CallGraphGuiApplication.normalizeWindowsConsoleEncoding();
        Options options = getOptions();
        CommandLineParser parser = new DefaultParser();
        HelpFormatter formatter = new HelpFormatter();
        CommandLine cmd;
        try {
            cmd = parser.parse(options, args);
        } catch (ParseException e) {
            System.out.println(e.getMessage());
            formatter.printHelp("TestCaseDroid", options);
            System.exit(1);
            return;
        }

        if (cmd.hasOption("help")) {
            formatter.printHelp("TestCaseDroid", options, true);
            return;
        }

        if (cmd.hasOption("benchmark")) {
            try {
                var checks = TestCaseDroid.analysis.benchmark.BenchmarkCenter.run();
                Path output = Path.of(cmd.getOptionValue("benchmark")).toAbsolutePath();
                Files.createDirectories(output.getParent());
                Files.writeString(output, checks.toJSONString(com.alibaba.fastjson2.JSONWriter.Feature.PrettyFormat));
                System.out.println("Offline benchmark: " + output + " passed=" + checks.getBooleanValue("passed"));
                if (!checks.getBooleanValue("passed")) System.exit(3);
                return;
            } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
        }
        String classPath = cmd.getOptionValue("path");
        String graphType = cmd.getOptionValue("graphType");
        String classNameForAnalysis = cmd.getOptionValue("entryClass");
        String sourceMethodSig = cmd.getOptionValue("sourceMethodSig");
        String targetMethodSig = cmd.getOptionValue("targetMethodSig");
        String reachabilityType = cmd.getOptionValue("reachability");
        String extraInfo = cmd.getOptionValue("classInfo");
        String methodName = cmd.getOptionValue("methodName");
        String callGraphAlgorithm = cmd.getOptionValue("callGraphAlgorithm", "CHA");
        boolean visualize = cmd.hasOption("visualize");
        boolean dataflow = cmd.hasOption("dataflow");
        boolean scan = cmd.hasOption("scan");
        String reportOutput = cmd.getOptionValue("reportOutput");
        Path sbom = cmd.hasOption("sbom") ? Path.of(cmd.getOptionValue("sbom")) : null;
        Path jacoco = cmd.hasOption("jacoco") ? Path.of(cmd.getOptionValue("jacoco")) : null;
        Path invocation = cmd.hasOption("invocation") ? Path.of(cmd.getOptionValue("invocation")) : null;
        if (cmd.hasOption("advisoryReport")) {
            if (classPath == null || reachabilityType != null || cmd.hasOption("agent")
                    || cmd.hasOption("requireJarHash") || invocation != null || jacoco != null || cmd.hasOption("reachOutput"))
                throw new IllegalArgumentException("Use --advisoryReport with --path, --cve and optional --sbom, --advisoryFile, --staticEvidence, --agentIfNeeded");
            try {
                Path input = cmd.hasOption("advisoryFile") ? Path.of(cmd.getOptionValue("advisoryFile")) : null;
                Path output = Path.of(cmd.getOptionValue("advisoryReport")).toAbsolutePath();
                if (Files.exists(output)) throw new IllegalArgumentException("Choose a new output file");
                var report = AdvisoryCase.open(cmd.getOptionValue("cve"), Path.of(classPath), sbom, input);
                var selected = cmd.hasOption("staticEvidence")
                        ? DownstreamReview.read(Path.of(cmd.getOptionValue("staticEvidence"))) : null;
                DownstreamReview.prepare(report, selected);
                Files.createDirectories(output.getParent());
                Files.writeString(output, report.toJSONString(com.alibaba.fastjson2.JSONWriter.Feature.PrettyFormat),
                        java.nio.file.StandardOpenOption.CREATE_NEW);
                System.out.println("Downstream: " + report.getString("downstream") + "  " + report.getString("cve")
                        + "  " + report.getString("status") + "  " + report.getString("evidenceLevel") + "  " + output);
                if (cmd.hasOption("agentIfNeeded") && "REVIEW_REQUIRED".equals(report.getString("status"))) {
                    try {
                        String model = cmd.getOptionValue("agentModel", System.getenv("MSWEA_MODEL_NAME"));
                        System.out.println(MiniSweAgent.review(model, report.getJSONObject("tools").toJSONString(), true));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Agent interrupted");
                    } catch (IOException | IllegalArgumentException ex) {
                        System.err.println("Agent review incomplete. Advisory report unchanged.");
                        System.exit(4);
                    }
                }
            } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
            return;
        }
        if (cmd.hasOption("advisoryFile") || cmd.hasOption("staticEvidence"))
            throw new IllegalArgumentException("--advisoryFile and --staticEvidence need --advisoryReport");
        boolean requireHash = cmd.hasOption("requireJarHash");
        if (requireHash && sbom == null) throw new IllegalArgumentException("--requireJarHash needs --sbom");
        KnownSite site = null;
        if (cmd.hasOption("siteLine") || cmd.hasOption("siteCondition")) {
            if (!"cg".equalsIgnoreCase(reachabilityType))
                throw new IllegalArgumentException("--siteLine and --siteCondition require --reachability cg");
            site = new KnownSite(integerOption(cmd, "siteLine", -1), cmd.getOptionValue("siteCondition"));
        }

        if (sbom != null || jacoco != null || invocation != null) {
            if (classPath == null || !"cg".equalsIgnoreCase(reachabilityType) || !cmd.hasOption("reachOutput")
                    || sourceMethodSig == null || targetMethodSig == null || jacoco != null && site == null)
                throw new IllegalArgumentException("Evidence requires --path JAR, --reachability cg, source, target, "
                        + "--reachOutput and, for --jacoco, --siteLine and --siteCondition");
            Path output = Path.of(cmd.getOptionValue("reachOutput"));
            for (Path input : new Path[]{Path.of(classPath), sbom, jacoco, invocation}) {
                if (input != null && Files.exists(output)) {
                    try {
                        if (Files.isSameFile(input, output)) throw new IllegalArgumentException("Output would overwrite an input");
                    } catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
                }
            }
        }
        boolean conditional = cmd.hasOption("agentIfNeeded");
        boolean runtime = cmd.hasOption("runtimeDependent");
        String advisory = ReviewTriage.advisory(cmd.getOptionValue("cve"));
        if (conditional && cmd.hasOption("agent"))
            throw new IllegalArgumentException("Choose either --agentIfNeeded or --agent");
        if (reachabilityType == null && (conditional || runtime || !advisory.isEmpty()
                || cmd.hasOption("agent") || cmd.hasOption("reachOutput"))) {
            throw new IllegalArgumentException("Review flags require --reachability");
        }
        if (classPath == null) {
            System.out.println("Error: The path is not specified.");
            formatter.printHelp("usage: TestCaseDroid", options, true);
            return;
        }

        if (scan) {
            WorkspaceScanner.WorkspaceIndex index = WorkspaceScanner.scan(classPath);
            System.out.printf("Scanned workspace '%s' in %d ms: %d packages, %d classes, %d methods%n",
                    classPath, index.getScanDurationMs(),
                    index.getPackages().size(), index.getClasses().size(), index.getMethods().size());
            for (WorkspaceScanner.ClassSummary cls : index.getClasses()) {
                System.out.printf("  [%s] %s (%d methods)%n",
                        cls.getKindBadge(), cls.getClassName(), cls.getMethods().size());
            }
            if (!visualize && reportOutput == null && reachabilityType == null
                    && graphType == null && !dataflow && extraInfo == null && !cmd.hasOption("methodName")) {
                return;
            }
        }

        // Infer entryClass from sourceMethodSig or targetMethodSig when omitted
        if (classNameForAnalysis == null || classNameForAnalysis.trim().isEmpty()) {
            if (sourceMethodSig != null && !sourceMethodSig.trim().isEmpty()) {
                try {
                    classNameForAnalysis = DataFlowAnalyzer.extractClassFromSignature(sourceMethodSig);
                } catch (IllegalArgumentException ignored) {
                    // Handled below if entryClass is strictly required.
                }
            } else if ("unknown".equalsIgnoreCase(reachabilityType)
                    || "unknown-source".equalsIgnoreCase(reachabilityType)) {
                classNameForAnalysis = null;
            }
        }

        boolean unknownSourceReachability = "unknown".equalsIgnoreCase(reachabilityType)
                || "unknown-source".equalsIgnoreCase(reachabilityType)
                || ("bicfg".equalsIgnoreCase(reachabilityType) && sourceMethodSig == null && targetMethodSig != null);

        if (classNameForAnalysis == null && !unknownSourceReachability) {
            if (visualize) {
                if (GraphicsEnvironment.isHeadless()) {
                    System.out.println("Error: Swing visualization is unavailable in a headless environment.");
                } else {
                    CallGraphVisualizer.openWorkbench(classPath);
                }
                return;
            }
            System.out.println("Error: The entry class is not specified.");
            formatter.printHelp("usage: TestCaseDroid", options, true);
            return;
        }

        if (dataflow) {
            if (sourceMethodSig == null) {
                System.out.println("Error: --sourceMethodSig is required for --dataflow.");
                return;
            }
            String resolved = UnifiedReachabilityAnalyzer.resolveMethodSignature(sourceMethodSig, classPath);
            if (resolved == null) {
                System.out.println("Error: The source method is not found.");
                return;
            }
            DataFlowAnalyzer.MethodDataFlowSnapshot df =
                    DataFlowAnalyzer.analyze(classNameForAnalysis, resolved, classPath);
            System.out.print(df.formatReport());
        }

        if (visualize || reportOutput != null) {
            if (sourceMethodSig == null) {
                if (visualize && reportOutput == null) {
                    if (GraphicsEnvironment.isHeadless()) {
                        System.out.println("Error: Swing visualization is unavailable "
                                + "in a headless environment. Use --reportOutput instead.");
                    } else {
                        CallGraphVisualizer.openWorkbench(classPath);
                    }
                    return;
                }
                System.out.println("Error: --sourceMethodSig is required for visualization and reports.");
                formatter.printHelp("usage: TestCaseDroid", options, true);
                return;
            }
            if (sourceMethodSig.contains("#")) {
                sourceMethodSig = SignatureSearch.getMethodSignatureByIDEARef(
                        sourceMethodSig, classPath);
                if (sourceMethodSig == null) {
                    System.out.println("Error: The source method is not found.");
                    return;
                }
            }
            try {
                CallGraphAnalysisOptions analysisOptions = new CallGraphAnalysisOptions()
                        .setMaxDepth(integerOption(cmd, "maxDepth", 12))
                        .setMaxNodes(integerOption(cmd, "maxNodes", 2000))
                        .setIncludeLibraries(cmd.hasOption("includeLibraries"))
                        .setIncludeConstructors(cmd.hasOption("includeConstructors"));
                CallGraphSnapshot snapshot = CallGraphAnalyzer.analyze(
                        classNameForAnalysis, sourceMethodSig, classPath,
                        callGraphAlgorithm, analysisOptions);
                System.out.println("Call-graph snapshot: " + snapshot.getNodes().size()
                        + " nodes, " + snapshot.getEdges().size() + " edges"
                        + (snapshot.isTruncated() ? " (bounded)" : ""));

                if (reportOutput != null) {
                    Path output = Paths.get(reportOutput);
                    if (cmd.hasOption("detailLevel") || cmd.hasOption("granularity")) {
                        CallGraphDetailLevel level = CallGraphDetailLevel.parse(
                                cmd.getOptionValue("detailLevel", "standard"));
                        CallGraphGranularity graphGranularity = CallGraphGranularity.parse(
                                cmd.getOptionValue("granularity", "method"));
                        CallGraphReportExporter.ExportResult result =
                                CallGraphReportExporter.writeReport(
                                        output, snapshot, graphGranularity, level);
                        System.out.println("JSON report: "
                                + result.getJsonPath().toAbsolutePath());
                        System.out.println("Markdown report: "
                                + result.getMarkdownPath().toAbsolutePath());
                    } else {
                        CallGraphReportExporter.writeAiBundle(output, snapshot);
                        System.out.println("AI report bundle: " + output.toAbsolutePath());
                    }
                }
                if (visualize) {
                    if (GraphicsEnvironment.isHeadless()) {
                        System.out.println("Error: Swing visualization is unavailable "
                                + "in a headless environment. Use --reportOutput instead.");
                    } else {
                        CallGraphVisualizer.open(snapshot);
                    }
                }
            } catch (IllegalArgumentException | IOException exception) {
                System.out.println("Error: " + exception.getMessage());
                return;
            }
        }

        if (reachabilityType != null) {
            UnifiedReachabilityAnalyzer.Mode mode = unknownSourceReachability
                    ? UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE
                    : UnifiedReachabilityAnalyzer.Mode.parse(reachabilityType);
            boolean statementMode = mode == UnifiedReachabilityAnalyzer.Mode.CFG
                    || mode == UnifiedReachabilityAnalyzer.Mode.ICFG;
            String originalHash = null;
            boolean bindJar = !advisory.isEmpty() && cmd.hasOption("reachOutput") && Files.isRegularFile(Path.of(classPath))
                    && classPath.toLowerCase(java.util.Locale.ROOT).endsWith(".jar");
            if (bindJar || sbom != null || jacoco != null || invocation != null) {
                try { originalHash = ReviewEvidence.fingerprint(Path.of(classPath)); }
                catch (IOException ex) { throw new java.io.UncheckedIOException(ex); }
            }
            UnifiedReachabilityAnalyzer.ReachabilityResult result = UnifiedReachabilityAnalyzer.analyze(
                    mode, unknownSourceReachability ? cmd.getOptionValue("entryClass") : classNameForAnalysis,
                    sourceMethodSig, targetMethodSig, classPath, callGraphAlgorithm,
                    integerOption(cmd, "maxDepth", statementMode ? 10000 : 100),
                    integerOption(cmd, "maxPaths", 100), cmd.hasOption("includeLibraries"),
                    cmd.hasOption("includeConstructors"), true, site);
            if (site != null) System.out.println("Known site L" + site.getLine() + " " + site.getCondition()
                    + ": " + KnownSite.summarize(result));
            System.out.println(result.getStatus() + "  limits=" + result.getLimits()
                    + "  target=" + result.getTargetMethodSignature());
            System.out.println("Found " + result.getPaths().size() + " paths");
            for (UnifiedReachabilityAnalyzer.WitnessPath path : result.getPaths()) {
                System.out.println("Path " + path.getIndex() + ":");
                System.out.println(String.join(" -> ", path.getMethodSignatures()));
                if (site != null) System.out.println("Site: " + path.getSiteCheck().getStatus()
                        + " (" + path.getSiteCheck().getReason() + ")");
                if (!path.getArgumentOrigins().isEmpty()) {
                    System.out.println("Argument origins: " + path.getArgumentOrigins());
                }
            }
            try {
                ReviewEvidence review = originalHash == null ? null :
                        ReviewEvidence.collect(Path.of(classPath), originalHash, sbom, jacoco, invocation, result);
                var triage = new ReviewTriage(result, review, advisory, runtime);
                System.out.println("Triage: " + triage.summary().get("route") + " gaps=" + triage.summary().get("gaps")
                        + "  trigger=NOT_TESTED");
                if (cmd.hasOption("reachOutput")) {
                    Path output = Paths.get(cmd.getOptionValue("reachOutput")).toAbsolutePath();
                    Files.createDirectories(output.getParent());
                    if (Files.exists(output) && Files.isSameFile(output, Path.of(classPath)))
                        throw new IllegalArgumentException("Output would overwrite project JAR");
                    Files.writeString(output, ReachabilityReport.json(result, review, triage));
                    System.out.println("Evidence: " + output);
                    if (sbom != null) System.out.println("SBOM: " + review.getComponent().get("status"));
                    if (jacoco != null) System.out.println("JaCoCo: " + review.getCoverage().get("status"));
                    if (invocation != null) System.out.println("Invocation: " + review.getInvocation().get("status"));
                    if (requireHash && !review.hashMatched()) {
                        System.err.println("Policy failed: expected one matching SHA-256 in the SBOM");
                        System.exit(2);
                        return;
                    }
                }
                if (cmd.hasOption("agent") || conditional && triage.needsAgent()) {
                    int index = integerOption(cmd, "agentPath", conditional ? triage.preferredPath() : result.isReachable() ? 1 : 0);
                    String evidence = ReachabilityReport.agentInput(result, index, triage);
                    if (conditional && triage.forPath(index).isEmpty()) {
                        System.out.println("Selected path has no pending review; model skipped.");
                        return;
                    }
                    String model = cmd.getOptionValue("agentModel", System.getenv("MSWEA_MODEL_NAME"));
                    try {
                        System.out.println(MiniSweAgent.review(model, evidence, true));
                    } catch (IOException | IllegalArgumentException ex) {
                        String message = ex instanceof IllegalArgumentException ? ex.getMessage()
                                : "Check TCD_PYTHON, mini-swe-agent and model service settings.";
                        System.err.println("Agent review incomplete. Static result unchanged. " + message);
                        System.exit(4);
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Agent interrupted", ex);
            } catch (IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        }

        if (graphType != null) {
            if (sourceMethodSig == null) {
                System.out.println("Error: The source method is not specified.");
                formatter.printHelp("usage: TestCaseDroid", options, true);
            } else {
                if (sourceMethodSig.contains("#")) {
                    sourceMethodSig = SignatureSearch.getMethodSignatureByIDEARef(sourceMethodSig, classPath);
                    if (sourceMethodSig == null) {
                        System.out.println("Error: The source method is not found.");
                        formatter.printHelp("usage: TestCaseDroid", options, true);
                        return;
                    }
                }
                MethodContext sourceMethodContext = new MethodContext(sourceMethodSig);
                switch (graphType) {
                    case "cg":
                        BuildCallGraphForJar.buildCallGraphForJar(
                                classPath, callGraphAlgorithm, classNameForAnalysis, sourceMethodContext);
                        break;
                    case "cfg":
                        BuildControlFlowGraph.buildPrettyControlFlowGraph(classPath, classNameForAnalysis,
                                sourceMethodContext);
                        break;
                    case "rcfg":
                        BuildControlFlowGraph.buildControlFlowGraph(classPath, classNameForAnalysis,
                                sourceMethodContext);
                        break;
                    case "icfg":
                        BuildICFG.buildICFGForClass(
                                classPath, callGraphAlgorithm, classNameForAnalysis, sourceMethodContext);
                        break;
                    default:
                        System.out.println("Error: Invalid graph type. Use 'cg', 'cfg', 'rcfg', or 'icfg'.");
                        formatter.printHelp("usage: TestCaseDroid", options, true);
                        break;
                }
            }
        }

        if (cmd.hasOption("methodName")) {
            if (methodName != null && !methodName.isEmpty()) {
                if (methodName.contains("#")) {
                    String signature = SignatureSearch.getMethodSignatureByIDEARef(methodName, classPath);
                    if (signature != null) {
                        System.out.println("The method signature is: " + signature);
                    } else {
                        System.out.println("No method found, please check the method name.");
                        formatter.printHelp("usage: TestCaseDroid", options, true);
                    }
                } else {
                    SignatureSearch signatureSearch = new SignatureSearch(classNameForAnalysis, methodName, classPath);
                    signatureSearch.getMethodSignature();
                }
            }
        }
        if ("true".equalsIgnoreCase(extraInfo)) {
            ClassInfoExtractor.runAnalysis(classNameForAnalysis, classPath);
        }
    }

    private static Options getOptions() {
        Options options = new Options();
        options.addOption(new Option("h", "help", false, "display help"));
        options.addOption(new Option(null, "benchmark", true, "run offline self-checks and write JSON (no project or model required)"));
        options.addOption(new Option(null, "sbom", true, "local CycloneDX JSON for one JAR (CG + reachOutput)"));
        options.addOption(new Option(null, "jacoco", true, "JaCoCo XML for a known-site CG query"));
        options.addOption(new Option(null, "requireJarHash", false, "exit 2 unless SBOM uniquely matches JAR SHA-256"));
        options.addOption(new Option("p", "path", true,
                "select jar path or class file path, e.g., -p target/classes"));
        options.addOption(new Option("ec", "entryClass", true,
                "entry class for analysis (optional when inferred from -sms or using -r unknown)"));
        options.addOption(new Option("sms", "sourceMethodSig", true,
                "source/entry method signature (<Class: ret m(args)> or Class#method(args))"));
        options.addOption(new Option("tms", "targetMethodSig", true,
                "target/sink method signature (<Class: ret m(args)> or Class#method(args))"));
        options.addOption(new Option("gt", "graphType", true,
                "graph type to build: 'cg', 'cfg' (pretty), 'rcfg' (raw), or 'icfg'"));
        options.addOption(new Option("r", "reachability", true,
                "reachability mode: 'cg', 'cfg', 'icfg', 'bicfg', or 'unknown' (any entry -> sink)"));
        options.addOption(new Option("cga", "callGraphAlgorithm", true,
                "call graph algorithm: CHA (default), Spark, VTA, or RTA"));
        options.addOption(new Option("df", "dataflow", false,
                "run intra-procedural Jimple, Live Variables, Reaching Definitions & Dead-Store analysis"));
        options.addOption(new Option("sc", "scan", false,
                "scan and list all application packages, classes, and methods in --path"));
        options.addOption(new Option("viz", "visualize", false,
                "open the modern Java Swing static analysis workbench"));
        options.addOption(new Option("ro", "reportOutput", true,
                "write UTF-8 JSON and Markdown AI reports to this directory"));
        options.addOption(new Option("dl", "detailLevel", true,
                "report detail: summary, standard, or detailed"));
        options.addOption(new Option("gr", "granularity", true,
                "graph granularity: package, class, method, or call-site"));
        options.addOption(new Option(null, "maxDepth", true,
                "maximum call depth for visualization/report extraction (default: 12)"));
        options.addOption(new Option(null, "maxPaths", true, "witness path limit (default 100)"));
        options.addOption(new Option(null, "reachOutput", true, "write reachability evidence JSON to file"));
        options.addOption(new Option(null, "siteLine", true, "known source line in the target method (CG)"));
        options.addOption(new Option(null, "siteCondition", true, "known operand condition: NULL or ZERO (CG)"));
        options.addOption(new Option(null, "agent", false, "send one path to mini-swe-agent for review"));
        options.addOption(new Option(null, "invocation", true, "one redacted stack segment (JSON), requires JAR + cg + reachOutput"));
        options.addOption(new Option(null, "agentIfNeeded", false, "authorize one model review only on uncertain results"));
        options.addOption(new Option(null, "runtimeDependent", false, "flag known dynamic binding / missing runtime evidence"));
        options.addOption(new Option(null, "advisoryReport", true, "downstream inventory vs reviewed Maven advisory (online unless --advisoryFile)"));
        options.addOption(new Option(null, "staticEvidence", true, "existing CG report for the same downstream JAR and CVE"));
        options.addOption(new Option(null, "advisoryFile", true, "offline GitHub advisory array, no network"));
        options.addOption(new Option(null, "cve", true, "CVE for --advisoryReport; label only for static queries"));
        options.addOption(new Option(null, "agentModel", true, "LiteLLM provider/model (or MSWEA_MODEL_NAME)"));
        options.addOption(new Option(null, "agentPath", true, "1-based witness index to share (default 1)"));
        options.addOption(new Option(null, "maxNodes", true,
                "maximum extracted method nodes (default: 2000)"));
        options.addOption(new Option(null, "includeLibraries", false,
                "include library methods in the snapshot"));
        options.addOption(new Option(null, "includeConstructors", false,
                "include constructors and static initializers in the snapshot"));
        options.addOption(new Option("mn", "methodName", true,
                "search method signature by method name or IDEA reference"));
        options.addOption(new Option("ci", "classInfo", true,
                "extract static class structure, fields, constants, and complexity (-ci true)"));
        return options;
    }

    private static int integerOption(CommandLine commandLine,
                                     String option,
                                     int defaultValue) {
        String value = commandLine.getOptionValue(option);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "--" + option + " must be an integer: " + value);
        }
    }
}
