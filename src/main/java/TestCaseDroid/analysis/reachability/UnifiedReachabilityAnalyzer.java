package TestCaseDroid.analysis.reachability;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.SignatureSearch;
import TestCaseDroid.config.SootConfig;
import lombok.Getter;
import soot.Scene;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.toolkits.callgraph.Edge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Unified reachability engine across CG, Intra-procedural CFG, Context-Sensitive
 * Forward ICFG, Backward ICFG, and Unknown-Source (Any-Entry-to-Sink) impact
 * analysis. Produces structured {@link WitnessPath} objects suitable for both
 * CLI reporting and interactive path highlighting in the GUI.
 */
public final class UnifiedReachabilityAnalyzer {
    private UnifiedReachabilityAnalyzer() {
    }

    public enum Mode {
        CG("CG (Method Call Graph)"),
        CFG("CFG (Intra-Method Control Flow)"),
        ICFG("ICFG (Context-Sensitive Forward)"),
        BICFG("Backward ICFG (Target <- Source)"),
        UNKNOWN_SOURCE("Unknown Source (All Entries -> Sink)");

        private final String displayName;

        Mode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        public static Mode parse(String raw) {
            if (raw == null) {
                return CG;
            }
            String v = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
            switch (v) {
                case "CG":
                    return CG;
                case "CFG":
                    return CFG;
                case "ICFG":
                    return ICFG;
                case "BICFG":
                    return BICFG;
                case "UNKNOWN":
                case "UNKNOWN_SOURCE":
                case "SINK":
                    return UNKNOWN_SOURCE;
                default:
                    throw new IllegalArgumentException(
                            "Unknown reachability mode '" + raw
                                    + "'. Expected: cg, cfg, icfg, bicfg, or unknown");
            }
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public static ReachabilityResult analyze(Mode mode,
                                             String entryClass,
                                             String rawSourceMethod,
                                             String rawTargetMethod,
                                             String classesPath,
                                             String callGraphAlgorithm,
                                             int maxDepth,
                                             int maxPaths) {
        return analyze(mode, entryClass, rawSourceMethod, rawTargetMethod, classesPath, callGraphAlgorithm,
                maxDepth, maxPaths, false, false, false);
    }

    public static ReachabilityResult analyze(Mode mode, String entryClass, String rawSourceMethod,
                                             String rawTargetMethod, String classesPath, String callGraphAlgorithm,
                                             int maxDepth, int maxPaths, boolean libraries, boolean constructors,
                                             boolean renderDot) {
        return analyze(mode, entryClass, rawSourceMethod, rawTargetMethod, classesPath, callGraphAlgorithm,
                maxDepth, maxPaths, libraries, constructors, renderDot, null);
    }

    public static ReachabilityResult analyze(Mode mode, String entryClass, String rawSourceMethod,
                                             String rawTargetMethod, String classesPath, String callGraphAlgorithm,
                                             int maxDepth, int maxPaths, boolean libraries, boolean constructors,
                                             boolean renderDot, KnownSite site) {
        if (site != null && mode != Mode.CG) throw new IllegalArgumentException("Known-site checks require CG");
        long startNanos = System.nanoTime();
        if (mode == null) {
            throw new IllegalArgumentException("Reachability mode must not be null");
        }
        if (maxDepth < 0 || maxPaths < 1) {
            throw new IllegalArgumentException("maxDepth must be >= 0 and maxPaths >= 1");
        }
        String resolvedTarget = resolveMethodSignature(rawTargetMethod, classesPath);
        if (resolvedTarget == null || resolvedTarget.isEmpty()) {
            throw new IllegalArgumentException("Target (sink) method signature is required and must exist");
        }

        String resolvedSource = null;
        if (mode != Mode.UNKNOWN_SOURCE) {
            resolvedSource = resolveMethodSignature(rawSourceMethod, classesPath);
            if (resolvedSource == null || resolvedSource.isEmpty()) {
                throw new IllegalArgumentException(
                        "Source method signature is required for " + mode.getDisplayName());
            }
        }

        String effectiveClass = entryClass;
        if ((effectiveClass == null || effectiveClass.trim().isEmpty()) && mode != Mode.UNKNOWN_SOURCE) {
            effectiveClass = DataFlowAnalyzer.extractClassFromSignature(resolvedSource);
        }

        List<WitnessPath> witnessPaths = new ArrayList<>();
        SearchBudget budget;
        ArgumentEvidence evidence = new ArgumentEvidence();
        switch (mode) {
            case CG: {
                try {
                    SootConfig config = new SootConfig();
                    config.setCallGraphAlgorithm(callGraphAlgorithm);
                    config.setupSoot(effectiveClass, true, classesPath,
                            Collections.singletonList(resolvedSource));
                    ensureMethodClassLoaded(resolvedTarget);
                    ReachabilityResult cg = analyzeLoadedCg(resolvedSource, resolvedTarget, callGraphAlgorithm,
                            maxDepth, maxPaths, libraries, constructors, renderDot, site);
                    return new ReachabilityResult(mode, resolvedSource, resolvedTarget,
                            callGraphAlgorithm == null ? "CHA" : callGraphAlgorithm.toUpperCase(Locale.ROOT),
                            cg.getPaths(), (System.nanoTime() - startNanos) / 1_000_000L, effectiveClass,
                            maxDepth, maxPaths, cg.getLimits(), libraries, constructors, site, cg.getBoundaries());
                } finally {
                    // Paths are detached. Release Soot ZIP handles before clients replace the JAR on Windows.
                    soot.SourceLocator.v().invalidateCaches();
                }
            }
            case CFG: {
                ReachabilityCFG cfg = new ReachabilityCFG(
                        effectiveClass,
                        new MethodContext(resolvedSource),
                        new MethodContext(resolvedTarget),
                        classesPath);
                budget = cfg.budget;
                cfg.setMaxDepth(maxDepth);
                cfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = cfg.inDynamicExtent(target);
                if (renderDot) {
                    int number = 0;
                    for (TestCaseDroid.utils.DotGraphWrapper graph : cfg.markPaths(contexts)) {
                        graph.plot(new MethodContext(resolvedSource), new MethodContext(resolvedTarget), ++number);
                    }
                }
                int idx = 0;
                for (Context ctx : contexts) {
                    idx++;
                    List<String> stmts = new ArrayList<>();
                    for (Unit u : ctx.getCallStack()) {
                        int line = u.getJavaSourceStartLineNumber();
                        stmts.add((line > 0 ? "[L" + line + "] " : "") + u);
                    }
                    List<String> methods = new ArrayList<>();
                    methods.add(resolvedSource);
                    methods.add(resolvedTarget);
                    witnessPaths.add(new WitnessPath(
                            idx,
                            methods,
                            stmts,
                            shortMethod(resolvedSource) + " -> " + shortMethod(resolvedTarget)
                                    + " (" + stmts.size() + " CFG stmts)",
                            evidence.trace(List.of(Scene.v().getMethod(resolvedSource), target),
                                    List.of(ctx.getReachedNode()))));
                }
                break;
            }
            case ICFG: {
                ReachabilityICFG icfg = new ReachabilityICFG(effectiveClass, classesPath, callGraphAlgorithm, resolvedSource);
                budget = icfg.budget;
                icfg.setMaxDepth(maxDepth);
                icfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedSource);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod source = Scene.v().getMethod(resolvedSource);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = icfg.inDynamicExtent(source, target);
                witnessPaths.addAll(fromContexts(contexts, evidence));
                break;
            }
            case BICFG: {
                SootConfig config = new SootConfig();
                config.setCallGraphAlgorithm(callGraphAlgorithm);
                config.setupSoot(effectiveClass, true, classesPath, List.of(resolvedSource));
                BackwardReachabilityICFG bicfg = new BackwardReachabilityICFG(Scene.v().getCallGraph());
                budget = bicfg.budget;
                bicfg.setMaxDepth(maxDepth);
                bicfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedSource);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod source = Scene.v().getMethod(resolvedSource);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = bicfg.inDynamicExtent(source, target);
                witnessPaths.addAll(fromContexts(contexts, evidence));
                break;
            }
            case UNKNOWN_SOURCE: {
                SootConfig config = new SootConfig();
                config.setCallGraphAlgorithm(callGraphAlgorithm);
                if (effectiveClass != null && !effectiveClass.trim().isEmpty()) {
                    config.setupSoot(effectiveClass.trim(), true, classesPath);
                } else {
                    config.setupWorkspaceSoot(classesPath, true, Collections.emptyList());
                }
                ensureMethodClassLoaded(resolvedTarget);
                BackwardReachabilityICFG bicfg = new BackwardReachabilityICFG(Scene.v().getCallGraph());
                budget = bicfg.budget;
                bicfg.setMaxDepth(maxDepth);
                bicfg.setMaxPaths(maxPaths);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = bicfg.findUnknownSourcesForMethod(target);
                witnessPaths.addAll(fromContexts(contexts, evidence));
                break;
            }
            default:
                throw new IllegalArgumentException("Unsupported mode: " + mode);
        }

        long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
        return new ReachabilityResult(
                mode,
                resolvedSource,
                resolvedTarget,
                callGraphAlgorithm == null ? "CHA" : callGraphAlgorithm.toUpperCase(Locale.ROOT),
                witnessPaths,
                durationMs, effectiveClass, maxDepth, maxPaths,
                budget.limits().stream().map(Enum::name).collect(Collectors.toList()),
                false, false, null, List.of());
    }

    /** Query the current, already configured Soot scene, e.g. for a fixed benchmark cohort. */
    public static ReachabilityResult analyzeLoadedCg(String resolvedSource, String resolvedTarget,
            String algorithm, int maxDepth, int maxPaths, boolean libraries, boolean constructors,
            boolean renderDot, KnownSite site) {
        long start = System.nanoTime();
        ArgumentEvidence evidence = new ArgumentEvidence();
        List<WitnessPath> witnessPaths = new ArrayList<>();
        ReachabilityCG cg = new ReachabilityCG(
                Scene.v().getCallGraph(),
                new MethodContext(resolvedSource),
                new MethodContext(resolvedTarget));
        Scene.v().getMethod(resolvedTarget); // reject misspelled targets instead of reporting a negative
        cg.setIncludeLibraryMethods(libraries);
        cg.setIncludeConstructors(constructors);
        SearchBudget budget = cg.budget;
        cg.setMaxDepth(maxDepth);
        cg.setMaxPaths(maxPaths);
        List<MethodContext> paths = cg.analyzeCallGraph(
                cg.getSourceMethodContext(), cg.getTargetMethodContext());
        int idx = 0;
        for (MethodContext mc : paths) {
            idx++;
            List<String> methodChain = new ArrayList<>();
            for (SootMethod m : mc.getReverseMethodCallStack()) {
                methodChain.add(m.getSignature());
            }
            List<SootMethod> methods = new ArrayList<>(mc.getReverseMethodCallStack());
            List<Unit> sites = new ArrayList<>();
            List<String> trace = new ArrayList<>();
            for (int i = 1; i < methods.size(); i++) {
                Iterator<Edge> edges = cg.getCallGraph().edgesOutOf(methods.get(i - 1));
                Unit unique = null;
                int count = 0;
                while (edges.hasNext()) {
                    Edge edge = edges.next();
                    if (edge.tgt().equals(methods.get(i))) {
                        unique = edge.srcUnit();
                        count++;
                        trace.add("[" + i + "] " + statement(unique));
                    }
                }
                sites.add(count == 1 ? unique : null);
            }
            witnessPaths.add(new WitnessPath(idx, methodChain, trace, formatShortChain(methodChain),
                    evidence.trace(methods, sites), site == null ? null : site.evaluate(methods, sites)));
            if (renderDot) {
                TestCaseDroid.utils.DotGraphWrapper.methodContextToDotGraph(
                        mc, cg.getSourceMethodContext(), cg.getTargetMethodContext(), idx);
            }
        }
        return new ReachabilityResult(Mode.CG, resolvedSource, resolvedTarget, algorithm, witnessPaths,
                (System.nanoTime() - start) / 1_000_000L, DataFlowAnalyzer.extractClassFromSignature(resolvedSource),
                maxDepth, maxPaths, budget.limits().stream().map(Enum::name).collect(Collectors.toList()),
                libraries, constructors, site, cg.getBoundaries());
    }

    private static void ensureMethodClassLoaded(String signature) {
        if (signature != null && signature.startsWith("<") && signature.contains(":")) {
            String cls = signature.substring(1, signature.indexOf(':')).trim();
            if (!cls.isEmpty()) {
                Scene.v().loadClassAndSupport(cls);
            }
        }
    }

    public static String resolveMethodSignature(String raw, String classesPath) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.contains("#")) {
            return SignatureSearch.getMethodSignatureByIDEARef(trimmed, classesPath);
        }
        return trimmed;
    }

    private static String statement(Unit unit) {
        if (unit == null) return "[implicit call]";
        int line = unit.getJavaSourceStartLineNumber();
        return (line > 0 ? "[L" + line + "] " : "") + unit;
    }

    private static List<WitnessPath> fromContexts(List<Context> contexts, ArgumentEvidence evidence) {
        List<WitnessPath> list = new ArrayList<>();
        for (Context ctx : contexts) {
            List<SootMethod> methods = new ArrayList<>(ctx.getMethodCallStack());
            List<String> chain = methods.stream().map(SootMethod::getSignature).collect(Collectors.toList());
            List<Unit> sites = new ArrayList<>(ctx.isBackward() ? ctx.getReversedCallStack() : ctx.getCallStack());
            List<String> trace = sites.stream().map(UnifiedReachabilityAnalyzer::statement).collect(Collectors.toList());
            list.add(new WitnessPath(list.size() + 1, chain, trace, formatShortChain(chain),
                    ctx.isBackward() ? evidence.trace(methods, sites) : Collections.emptyList()));
        }
        return list;
    }

    private static String formatShortChain(List<String> signatures) {
        if (signatures.isEmpty()) {
            return "(empty)";
        }
        List<String> shortNames = new ArrayList<>(signatures.size());
        for (String sig : signatures) {
            String label = shortMethod(sig);
            if (!shortNames.isEmpty() && sig.startsWith("<") && sig.contains(":")
                    && signatures.get(shortNames.size() - 1).startsWith(sig.substring(0, sig.indexOf(':') + 1))) {
                label = label.substring(label.indexOf('.') + 1);
            }
            shortNames.add(label);
        }
        return String.join(" -> ", shortNames);
    }

    public static String shortMethod(String signature) {
        if (signature == null) {
            return "";
        }
        try {
            MethodContext mc = new MethodContext(signature);
            int dot = mc.getClassName().lastIndexOf('.');
            String shortCls = dot >= 0 ? mc.getClassName().substring(dot + 1) : mc.getClassName();
            String params = mc.getParamTypes().stream().map(p -> p.substring(p.lastIndexOf('.') + 1))
                    .collect(Collectors.joining(", "));
            return shortCls + "." + mc.getMethodName() + "(" + params + ")";
        } catch (RuntimeException ignored) {
            return signature;
        }
    }

    @Getter
    public static final class ReachabilityResult {
        private final Mode mode;
        private final String sourceMethodSignature;
        private final String targetMethodSignature;
        private final String algorithm;
        private final List<WitnessPath> paths;
        private final long durationMs;
        private final String entryClass;
        private final int maxDepth;
        private final int maxPaths;
        private final List<String> limits;
        private final boolean includeLibraries;
        private final boolean includeConstructors;
        private final KnownSite knownSite;
        private final List<String> boundaries;

        public String getStatus() {
            return isReachable() ? "REACHABLE" : limits.isEmpty() ? "NO_PATH_IN_SCOPE" : "INCONCLUSIVE";
        }

        public ReachabilityResult(Mode mode,
                                  String sourceMethodSignature,
                                  String targetMethodSignature,
                                  String algorithm,
                                  List<WitnessPath> paths,
                                  long durationMs) {
            this(mode, sourceMethodSignature, targetMethodSignature, algorithm, paths, durationMs,
                    null, -1, -1, List.of(), false, false, null, List.of());
        }

        private ReachabilityResult(Mode mode, String sourceMethodSignature, String targetMethodSignature,
                                   String algorithm, List<WitnessPath> paths, long durationMs, String entryClass,
                                   int maxDepth, int maxPaths, List<String> limits,
                                   boolean includeLibraries, boolean includeConstructors, KnownSite site,
                                   List<String> boundaries) {
            this.boundaries = List.copyOf(boundaries);
            this.knownSite = site;
            this.entryClass = entryClass;
            this.maxDepth = maxDepth;
            this.maxPaths = maxPaths;
            this.limits = List.copyOf(limits);
            this.includeLibraries = includeLibraries;
            this.includeConstructors = includeConstructors;
            this.mode = mode;
            this.sourceMethodSignature = sourceMethodSignature;
            this.targetMethodSignature = targetMethodSignature;
            this.algorithm = algorithm;
            this.paths = Collections.unmodifiableList(new ArrayList<>(paths));
            this.durationMs = durationMs;
        }

        public boolean isReachable() {
            return !paths.isEmpty();
        }
    }

    @Getter
    public static final class WitnessPath {
        private final int index;
        private final List<String> methodSignatures;
        private final List<String> statementTrace;
        private final String summary;
        private final List<String> argumentOrigins;
        private final KnownSite.Check siteCheck;

        public WitnessPath(int index,
                           List<String> methodSignatures,
                           List<String> statementTrace,
                           String summary) {
            this(index, methodSignatures, statementTrace, summary, List.of());
        }

        private WitnessPath(int index, List<String> methodSignatures, List<String> statementTrace,
                            String summary, List<String> argumentOrigins) {
            this(index, methodSignatures, statementTrace, summary, argumentOrigins, null);
        }

        private WitnessPath(int index, List<String> methodSignatures, List<String> statementTrace,
                            String summary, List<String> argumentOrigins, KnownSite.Check check) {
            this.siteCheck = check;
            this.argumentOrigins = List.copyOf(argumentOrigins);
            this.index = index;
            this.methodSignatures = Collections.unmodifiableList(new ArrayList<>(methodSignatures));
            this.statementTrace = Collections.unmodifiableList(new ArrayList<>(statementTrace));
            this.summary = summary;
        }

        public int getHopCount() {
            return Math.max(0, methodSignatures.size() - 1);
        }

        @Override
        public String toString() {
            return "#" + index + " [" + getHopCount() + " hops] " + summary;
        }
    }
}
