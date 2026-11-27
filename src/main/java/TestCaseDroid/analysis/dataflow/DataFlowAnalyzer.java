package TestCaseDroid.analysis.dataflow;

import TestCaseDroid.config.SootConfig;
import lombok.Getter;
import soot.Body;
import soot.Local;
import soot.Modifier;
import soot.Scene;
import soot.SootMethod;
import soot.Trap;
import soot.Unit;
import soot.jimple.AssignStmt;
import soot.jimple.GotoStmt;
import soot.jimple.IdentityStmt;
import soot.jimple.IfStmt;
import soot.jimple.InvokeStmt;
import soot.jimple.ReturnStmt;
import soot.jimple.ReturnVoidStmt;
import soot.jimple.Stmt;
import soot.jimple.SwitchStmt;
import soot.jimple.ThrowStmt;
import soot.toolkits.graph.BriefBlockGraph;
import soot.toolkits.graph.BriefUnitGraph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Facade that runs intra-procedural Jimple inspection, Live Variable Analysis,
 * Reaching Definitions / Def-Use resolution, and dead-local-store detection on
 * a single {@link SootMethod}.
 */
public final class DataFlowAnalyzer {
    private DataFlowAnalyzer() {
    }

    public static MethodDataFlowSnapshot analyze(String entryClass,
                                                 String methodSignature,
                                                 String classesPath) {
        if (methodSignature == null || methodSignature.trim().isEmpty()) {
            throw new IllegalArgumentException("Method signature must not be blank");
        }
        String effectiveClass = entryClass;
        if (effectiveClass == null || effectiveClass.trim().isEmpty()) {
            effectiveClass = extractClassFromSignature(methodSignature);
        }
        new SootConfig().setupSoot(effectiveClass, false, classesPath);
        SootMethod method = Scene.v().getMethod(methodSignature.trim());
        return analyzeMethod(method);
    }

    public static MethodDataFlowSnapshot analyzeMethod(SootMethod method) {
        if (method == null) {
            throw new IllegalArgumentException("SootMethod must not be null");
        }
        if (!method.isConcrete()) {
            return new MethodDataFlowSnapshot(
                    method.getSignature(),
                    method.getDeclaringClass().getName(),
                    method.getName(),
                    Modifier.toString(method.getModifiers()).trim(),
                    false,
                    0,
                    0,
                    0,
                    1,
                    0,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    "/* Abstract or native method — no Jimple body available. */");
        }

        Body body = method.retrieveActiveBody();
        BriefUnitGraph unitGraph = new BriefUnitGraph(body);
        BriefBlockGraph blockGraph = new BriefBlockGraph(body);

        Map<Unit, Integer> unitIndices = new IdentityHashMap<>();
        List<Unit> orderedUnits = new ArrayList<>();
        int index = 0;
        for (Unit u : body.getUnits()) {
            unitIndices.put(u, index++);
            orderedUnits.add(u);
        }

        LiveVariableAnalysis liveness = new LiveVariableAnalysis(unitGraph);
        ReachingDefinitionsAnalysis reaching = new ReachingDefinitionsAnalysis(unitGraph, unitIndices);

        // Identify all DefinitionSites that actually reach at least one use
        Set<ReachingDefinitionsAnalysis.DefinitionSite> usedDefinitionSites = new HashSet<>();
        for (Unit u : orderedUnits) {
            Set<Local> uses = ReachingDefinitionsAnalysis.usedLocals(u);
            if (!uses.isEmpty()) {
                for (ReachingDefinitionsAnalysis.DefinitionSite site : reaching.getFlowBefore(u)) {
                    if (uses.contains(site.getLocal())) {
                        usedDefinitionSites.add(site);
                    }
                }
            }
        }

        int branchCount = 0;
        int loopBackEdges = 0;
        int deadStoreCount = 0;
        Map<Unit, Integer> discoveryOrder = new HashMap<>();
        for (int i = 0; i < orderedUnits.size(); i++) {
            discoveryOrder.put(orderedUnits.get(i), i);
        }
        for (Unit u : orderedUnits) {
            int fromIdx = discoveryOrder.get(u);
            for (Unit succ : unitGraph.getSuccsOf(u)) {
                Integer toIdx = discoveryOrder.get(succ);
                if (toIdx != null && toIdx <= fromIdx) {
                    loopBackEdges++;
                }
            }
            if (u instanceof IfStmt) {
                branchCount++;
            } else if (u instanceof SwitchStmt) {
                branchCount += ((SwitchStmt) u).getTargets().size();
            }
        }
        int cyclomatic = 1 + branchCount + body.getTraps().size();

        List<UnitRow> rows = new ArrayList<>(orderedUnits.size());
        for (int i = 0; i < orderedUnits.size(); i++) {
            Unit u = orderedUnits.get(i);
            int line = u.getJavaSourceStartLineNumber();
            Set<Local> defs = ReachingDefinitionsAnalysis.definedLocals(u);
            Set<Local> uses = ReachingDefinitionsAnalysis.usedLocals(u);

            List<String> defNames = toSortedNames(defs);
            List<String> useNames = toSortedNames(uses);
            List<String> liveIn = liveness.getLiveBeforeNames(u);
            List<String> liveOut = liveness.getLiveAfterNames(u);
            List<String> reachingIn = new ArrayList<>();
            for (ReachingDefinitionsAnalysis.DefinitionSite site : reaching.getReachingDefsBefore(u)) {
                reachingIn.add(site.formatCompact());
            }
            List<String> defUseLinks = reaching.resolveDefUseLinks(u);

            // A definition is a dead local store if it is an AssignStmt without side-effecting
            // invoke expression whose defined local is neither live-out nor ever reached by a use.
            boolean deadStore = false;
            if (u instanceof AssignStmt && !defs.isEmpty()) {
                AssignStmt assign = (AssignStmt) u;
                if (!assign.containsInvokeExpr()) {
                    boolean anyUsed = false;
                    for (Local defLocal : defs) {
                        ReachingDefinitionsAnalysis.DefinitionSite candidate =
                                new ReachingDefinitionsAnalysis.DefinitionSite(defLocal, u, i, line);
                        if (usedDefinitionSites.contains(candidate) || liveOut.contains(defLocal.getName())) {
                            anyUsed = true;
                            break;
                        }
                    }
                    if (!anyUsed) {
                        deadStore = true;
                        deadStoreCount++;
                    }
                }
            }

            rows.add(new UnitRow(
                    i,
                    line,
                    classifyUnit(u),
                    u.toString(),
                    defNames,
                    useNames,
                    liveIn,
                    liveOut,
                    reachingIn,
                    defUseLinks,
                    deadStore));
        }

        List<String> locals = new ArrayList<>();
        for (Local local : body.getLocals()) {
            locals.add(local.getType() + " " + local.getName());
        }
        Collections.sort(locals);

        List<String> traps = new ArrayList<>();
        for (Trap trap : body.getTraps()) {
            traps.add("catch " + trap.getException().getName()
                    + " -> " + trap.getHandlerUnit());
        }

        return new MethodDataFlowSnapshot(
                method.getSignature(),
                method.getDeclaringClass().getName(),
                method.getName(),
                Modifier.toString(method.getModifiers()).trim(),
                true,
                blockGraph.size(),
                branchCount,
                loopBackEdges,
                cyclomatic,
                deadStoreCount,
                locals,
                traps,
                rows,
                body.toString());
    }

    private static String classifyUnit(Unit unit) {
        if (unit instanceof IdentityStmt) {
            return "IDENTITY";
        }
        if (unit instanceof IfStmt) {
            return "BRANCH";
        }
        if (unit instanceof SwitchStmt) {
            return "SWITCH";
        }
        if (unit instanceof GotoStmt) {
            return "GOTO";
        }
        if (unit instanceof InvokeStmt) {
            return "INVOKE";
        }
        if (unit instanceof AssignStmt) {
            AssignStmt assign = (AssignStmt) unit;
            return assign.containsInvokeExpr() ? "INVOKE_ASSIGN" : "ASSIGN";
        }
        if (unit instanceof ReturnStmt || unit instanceof ReturnVoidStmt) {
            return "RETURN";
        }
        if (unit instanceof ThrowStmt) {
            return "THROW";
        }
        if (unit instanceof Stmt && ((Stmt) unit).containsInvokeExpr()) {
            return "INVOKE";
        }
        return "STMT";
    }

    private static List<String> toSortedNames(Set<Local> locals) {
        List<String> names = new ArrayList<>(locals.size());
        for (Local l : locals) {
            names.add(l.getName());
        }
        Collections.sort(names);
        return names;
    }

    public static String extractClassFromSignature(String signature) {
        String trimmed = signature == null ? "" : signature.trim();
        if (trimmed.startsWith("<") && trimmed.contains(":")) {
            return trimmed.substring(1, trimmed.indexOf(':')).trim();
        }
        if (trimmed.contains("#")) {
            return trimmed.substring(0, trimmed.indexOf('#')).trim();
        }
        throw new IllegalArgumentException("Cannot infer class name from method signature: " + signature);
    }

    @Getter
    public static final class MethodDataFlowSnapshot {
        private final String methodSignature;
        private final String className;
        private final String methodName;
        private final String modifiers;
        private final boolean concrete;
        private final int basicBlockCount;
        private final int branchCount;
        private final int loopBackEdgeCount;
        private final int cyclomaticComplexity;
        private final int deadStoreCount;
        private final List<String> locals;
        private final List<String> exceptionTraps;
        private final List<UnitRow> units;
        private final String rawJimple;

        public MethodDataFlowSnapshot(String methodSignature,
                                      String className,
                                      String methodName,
                                      String modifiers,
                                      boolean concrete,
                                      int basicBlockCount,
                                      int branchCount,
                                      int loopBackEdgeCount,
                                      int cyclomaticComplexity,
                                      int deadStoreCount,
                                      List<String> locals,
                                      List<String> exceptionTraps,
                                      List<UnitRow> units,
                                      String rawJimple) {
            this.methodSignature = methodSignature;
            this.className = className;
            this.methodName = methodName;
            this.modifiers = modifiers;
            this.concrete = concrete;
            this.basicBlockCount = basicBlockCount;
            this.branchCount = branchCount;
            this.loopBackEdgeCount = loopBackEdgeCount;
            this.cyclomaticComplexity = cyclomaticComplexity;
            this.deadStoreCount = deadStoreCount;
            this.locals = Collections.unmodifiableList(new ArrayList<>(locals));
            this.exceptionTraps = Collections.unmodifiableList(new ArrayList<>(exceptionTraps));
            this.units = Collections.unmodifiableList(new ArrayList<>(units));
            this.rawJimple = rawJimple;
        }

        public String formatReport() {
            StringBuilder sb = new StringBuilder();
            sb.append("Method Dataflow Analysis: ").append(methodSignature).append('\n');
            sb.append("Blocks: ").append(basicBlockCount)
                    .append(" | Units: ").append(units.size())
                    .append(" | Branches: ").append(branchCount)
                    .append(" | Loops: ").append(loopBackEdgeCount)
                    .append(" | Cyclomatic Complexity: ").append(cyclomaticComplexity)
                    .append(" | Dead Local Stores: ").append(deadStoreCount)
                    .append("\n\n");
            for (UnitRow row : units) {
                sb.append(String.format("#%-3d [%-13s] %-48s | LiveIn=%s | LiveOut=%s",
                        row.getIndex(),
                        row.getKind(),
                        row.getStatement(),
                        row.getLiveIn(),
                        row.getLiveOut()));
                if (!row.getDefUseLinks().isEmpty()) {
                    sb.append(" | DefUse=").append(row.getDefUseLinks());
                }
                if (row.isDeadStore()) {
                    sb.append(" [DEAD STORE]");
                }
                sb.append('\n');
            }
            return sb.toString();
        }
    }

    @Getter
    public static final class UnitRow {
        private final int index;
        private final int sourceLine;
        private final String kind;
        private final String statement;
        private final List<String> defs;
        private final List<String> uses;
        private final List<String> liveIn;
        private final List<String> liveOut;
        private final List<String> reachingDefsIn;
        private final List<String> defUseLinks;
        private final boolean deadStore;

        public UnitRow(int index,
                       int sourceLine,
                       String kind,
                       String statement,
                       List<String> defs,
                       List<String> uses,
                       List<String> liveIn,
                       List<String> liveOut,
                       List<String> reachingDefsIn,
                       List<String> defUseLinks,
                       boolean deadStore) {
            this.index = index;
            this.sourceLine = sourceLine;
            this.kind = kind;
            this.statement = statement;
            this.defs = Collections.unmodifiableList(new ArrayList<>(defs));
            this.uses = Collections.unmodifiableList(new ArrayList<>(uses));
            this.liveIn = Collections.unmodifiableList(new ArrayList<>(liveIn));
            this.liveOut = Collections.unmodifiableList(new ArrayList<>(liveOut));
            this.reachingDefsIn = Collections.unmodifiableList(new ArrayList<>(reachingDefsIn));
            this.defUseLinks = Collections.unmodifiableList(new ArrayList<>(defUseLinks));
            this.deadStore = deadStore;
        }
    }
}
