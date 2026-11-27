package TestCaseDroid;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.ClassInfoExtractor;
import TestCaseDroid.analysis.info.SignatureSearch;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.reachability.BackwardReachabilityICFG;
import TestCaseDroid.analysis.reachability.MethodContext;
import TestCaseDroid.analysis.reachability.ReachabilityCFG;
import TestCaseDroid.analysis.reachability.ReachabilityCG;
import TestCaseDroid.analysis.reachability.ReachabilityICFG;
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
            } else if (targetMethodSig != null && !targetMethodSig.trim().isEmpty()
                    && "bicfg".equalsIgnoreCase(reachabilityType)) {
                try {
                    classNameForAnalysis = DataFlowAnalyzer.extractClassFromSignature(targetMethodSig);
                } catch (IllegalArgumentException ignored) {
                    // Handled below.
                }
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
            if (unknownSourceReachability) {
                if (targetMethodSig == null) {
                    System.out.println("Error: --targetMethodSig is required for unknown-source reachability.");
                    formatter.printHelp("usage: TestCaseDroid", options, true);
                    return;
                }
                UnifiedReachabilityAnalyzer.ReachabilityResult res =
                        UnifiedReachabilityAnalyzer.analyze(
                                UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE,
                                classNameForAnalysis,
                                null,
                                targetMethodSig,
                                classPath,
                                callGraphAlgorithm,
                                integerOption(cmd, "maxDepth", 100),
                                100);
                if (!res.isReachable()) {
                    System.out.println("No application entry method can reach " + res.getTargetMethodSignature());
                } else {
                    System.out.println("Found " + res.getPaths().size()
                            + " caller paths reaching " + res.getTargetMethodSignature() + ":");
                    for (UnifiedReachabilityAnalyzer.WitnessPath wp : res.getPaths()) {
                        System.out.println("Path " + wp.getIndex() + ":");
                        System.out.println(String.join(" -> ", wp.getMethodSignatures()));
                    }
                }
            } else if (sourceMethodSig == null || targetMethodSig == null) {
                System.out.println("Error: The source method or target method is not specified.");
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
                if (targetMethodSig.contains("#")) {
                    targetMethodSig = SignatureSearch.getMethodSignatureByIDEARef(targetMethodSig, classPath);
                    if (targetMethodSig == null) {
                        System.out.println("Error: The target method is not found.");
                        formatter.printHelp("usage: TestCaseDroid", options, true);
                        return;
                    }
                }

                MethodContext sourceMethodContext = new MethodContext(sourceMethodSig);
                MethodContext targetMethodContext = new MethodContext(targetMethodSig);
                switch (reachabilityType) {
                    case "cg":
                        ReachabilityCG reachabilityCG = new ReachabilityCG(classNameForAnalysis, sourceMethodContext,
                                targetMethodContext, classPath, callGraphAlgorithm);
                        reachabilityCG.runAnalysis();
                        break;
                    case "icfg":
                        ReachabilityICFG reachabilityICFG = new ReachabilityICFG(
                                classNameForAnalysis, classPath, callGraphAlgorithm);
                        reachabilityICFG.runAnalysis(sourceMethodContext, targetMethodContext);
                        break;
                    case "cfg":
                        ReachabilityCFG reachabilityCFG = new ReachabilityCFG(classNameForAnalysis, sourceMethodContext,
                                targetMethodContext, classPath);
                        reachabilityCFG.runAnalysisUsingMarkNode();
                        break;
                    case "bicfg":
                        BackwardReachabilityICFG backwardReachabilityICFG = new BackwardReachabilityICFG(
                                classNameForAnalysis, classPath, callGraphAlgorithm);
                        backwardReachabilityICFG.runAnalysis(sourceMethodContext, targetMethodContext);
                        break;
                    default:
                        System.out.println("Error: Invalid reachability analysis type. Use 'cg', 'cfg', 'icfg', 'bicfg', or 'unknown'.");
                        formatter.printHelp("usage: TestCaseDroid", options, true);
                        break;
                }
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
