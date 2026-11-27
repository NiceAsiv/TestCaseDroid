package TestCaseDroid.analysis.reachability;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.SignatureSearch;
import TestCaseDroid.config.SootConfig;
import lombok.Getter;
import soot.Scene;
import soot.SootMethod;
import soot.Unit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
        long startNanos = System.nanoTime();
        if (mode == null) {
            throw new IllegalArgumentException("Reachability mode must not be null");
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
        switch (mode) {
            case CG: {
                SootConfig config = new SootConfig();
                config.setCallGraphAlgorithm(callGraphAlgorithm);
                config.setupSoot(effectiveClass, true, classesPath,
                        Collections.singletonList(resolvedSource));
                ensureMethodClassLoaded(resolvedTarget);
                ReachabilityCG cg = new ReachabilityCG(
                        Scene.v().getCallGraph(),
                        new MethodContext(resolvedSource),
                        new MethodContext(resolvedTarget));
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
                    witnessPaths.add(new WitnessPath(
                            idx,
                            methodChain,
                            Collections.emptyList(),
                            formatShortChain(methodChain)));
                }
                break;
            }
            case CFG: {
                ReachabilityCFG cfg = new ReachabilityCFG(
                        effectiveClass,
                        new MethodContext(resolvedSource),
                        new MethodContext(resolvedTarget),
                        classesPath);
                cfg.setMaxDepth(maxDepth);
                cfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = cfg.inDynamicExtent(target);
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
                                    + " (" + stmts.size() + " CFG stmts)"));
                }
                break;
            }
            case ICFG: {
                ReachabilityICFG icfg = new ReachabilityICFG(effectiveClass, classesPath, callGraphAlgorithm);
                icfg.setMaxDepth(maxDepth);
                icfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedSource);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod source = Scene.v().getMethod(resolvedSource);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = icfg.inDynamicExtent(source, target);
                witnessPaths.addAll(fromContexts(contexts));
                break;
            }
            case BICFG: {
                BackwardReachabilityICFG bicfg = new BackwardReachabilityICFG(
                        effectiveClass, classesPath, callGraphAlgorithm);
                bicfg.setMaxDepth(maxDepth);
                bicfg.setMaxPaths(maxPaths);
                ensureMethodClassLoaded(resolvedSource);
                ensureMethodClassLoaded(resolvedTarget);
                SootMethod source = Scene.v().getMethod(resolvedSource);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = bicfg.inDynamicExtent(source, target);
                witnessPaths.addAll(fromContexts(contexts));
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
                bicfg.setMaxDepth(maxDepth);
                bicfg.setMaxPaths(maxPaths);
                SootMethod target = Scene.v().getMethod(resolvedTarget);
                List<Context> contexts = bicfg.findUnknownSourcesForMethod(target);
                witnessPaths.addAll(fromContexts(contexts));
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
                durationMs);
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

    private static List<WitnessPath> fromContexts(List<Context> contexts) {
        List<WitnessPath> list = new ArrayList<>();
        int idx = 0;
        for (Context ctx : contexts) {
            idx++;
            Set<String> dedupConsecutive = new LinkedHashSet<>();
            List<String> methodChain = new ArrayList<>();
            String prev = null;
            for (SootMethod m : ctx.getMethodCallStack()) {
                String sig = m.getSignature();
                if (!sig.equals(prev)) {
                    methodChain.add(sig);
                    dedupConsecutive.add(sig);
                    prev = sig;
                }
            }
            List<String> stmtTrace = new ArrayList<>();
            for (Unit u : ctx.getCallStack()) {
                if (u != null) {
                    int line = u.getJavaSourceStartLineNumber();
                    stmtTrace.add((line > 0 ? "[L" + line + "] " : "") + u);
                }
            }
            list.add(new WitnessPath(
                    idx,
                    methodChain,
                    stmtTrace,
                    formatShortChain(methodChain)));
        }
        return list;
    }

    private static String formatShortChain(List<String> signatures) {
        if (signatures.isEmpty()) {
            return "(empty)";
        }
        List<String> shortNames = new ArrayList<>(signatures.size());
        for (String sig : signatures) {
            shortNames.add(shortMethod(sig));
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
            return shortCls + "." + mc.getMethodName() + "()";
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

        public ReachabilityResult(Mode mode,
                                  String sourceMethodSignature,
                                  String targetMethodSignature,
                                  String algorithm,
                                  List<WitnessPath> paths,
                                  long durationMs) {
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

        public WitnessPath(int index,
                           List<String> methodSignatures,
                           List<String> statementTrace,
                           String summary) {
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
