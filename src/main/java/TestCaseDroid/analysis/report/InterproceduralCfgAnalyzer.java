package TestCaseDroid.analysis.report;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.config.SootConfig;
import TestCaseDroid.utils.SootUtils;
import lombok.Getter;
import soot.Scene;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.IfStmt;
import soot.jimple.ReturnStmt;
import soot.jimple.ReturnVoidStmt;
import soot.jimple.SwitchStmt;
import soot.jimple.toolkits.ide.icfg.JimpleBasedInterproceduralCFG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds a bounded, presentation-ready {@link GraphView} of Soot's
 * {@link JimpleBasedInterproceduralCFG} starting from an entry method,
 * distinguishing intra-procedural flow, branches, interprocedural {@code CALL}s,
 * and matched {@code RETURN} edges.
 */
public final class InterproceduralCfgAnalyzer {
    private InterproceduralCfgAnalyzer() {
    }

    public static IcfgAnalysisResult analyze(String entryClass,
                                             String entryMethodSignature,
                                             String classesPath,
                                             String callGraphAlgorithm,
                                             int maxCallDepth,
                                             int maxNodes,
                                             boolean includeConstructors) {
        if (entryMethodSignature == null || entryMethodSignature.trim().isEmpty()) {
            throw new IllegalArgumentException("Entry method signature is required for ICFG analysis");
        }
        String effectiveClass = (entryClass == null || entryClass.trim().isEmpty())
                ? DataFlowAnalyzer.extractClassFromSignature(entryMethodSignature)
                : entryClass.trim();

        SootConfig config = new SootConfig();
        config.setCallGraphAlgorithm(callGraphAlgorithm);
        config.setupSoot(
                effectiveClass,
                true,
                classesPath,
                Collections.singletonList(entryMethodSignature.trim()));

        SootMethod entryMethod = Scene.v().getMethod(entryMethodSignature.trim());
        if (!entryMethod.isConcrete()) {
            GraphView empty = new GraphView(
                    CallGraphGranularity.CALL_SITE,
                    Collections.emptyList(),
                    Collections.emptyList());
            return new IcfgAnalysisResult(entryMethod.getSignature(), callGraphAlgorithm, 0, false, empty);
        }
        entryMethod.retrieveActiveBody();

        JimpleBasedInterproceduralCFG icfg = new JimpleBasedInterproceduralCFG();
        int effectiveMaxNodes = Math.max(20, maxNodes);
        int effectiveMaxCallDepth = Math.max(0, maxCallDepth);

        Map<Unit, String> unitNodeIds = new IdentityHashMap<>();
        Map<Unit, Integer> unitBfsDepth = new IdentityHashMap<>();
        Map<Unit, Integer> methodCallDepth = new IdentityHashMap<>();
        Set<SootMethod> expandedMethods = new HashSet<>();
        List<GraphView.Node> nodes = new ArrayList<>();
        List<GraphView.Edge> edges = new ArrayList<>();
        Set<String> edgeKeys = new HashSet<>();
        Deque<Unit> worklist = new ArrayDeque<>();
        boolean truncated = false;

        expandedMethods.add(entryMethod);
        for (Unit start : icfg.getStartPointsOf(entryMethod)) {
            unitBfsDepth.put(start, 0);
            methodCallDepth.put(start, 0);
            registerUnitNode(start, icfg, unitNodeIds, unitBfsDepth, nodes, true);
            worklist.addLast(start);
        }

        int edgeSeq = 0;
        while (!worklist.isEmpty()) {
            Unit current = worklist.removeFirst();
            String currentId = registerUnitNode(current, icfg, unitNodeIds, unitBfsDepth, nodes, false);
            int curLayer = unitBfsDepth.getOrDefault(current, 0);
            int curCallDepth = methodCallDepth.getOrDefault(current, 0);

            if (icfg.isCallStmt(current)) {
                Collection<SootMethod> callees = icfg.getCalleesOfCallAt(current);
                Collection<Unit> returnSites = icfg.getReturnSitesOfCallAt(current);
                boolean expandedAnyCallee = false;

                if (curCallDepth < effectiveMaxCallDepth) {
                    for (SootMethod callee : callees) {
                        if (!isExpandableCallee(callee, includeConstructors)) {
                            continue;
                        }
                        expandedAnyCallee = true;
                        expandedMethods.add(callee);

                        for (Unit calleeStart : icfg.getStartPointsOf(callee)) {
                            if (!unitNodeIds.containsKey(calleeStart) && nodes.size() >= effectiveMaxNodes) {
                                truncated = true;
                                continue;
                            }
                            unitBfsDepth.putIfAbsent(calleeStart, curLayer + 1);
                            methodCallDepth.putIfAbsent(calleeStart, curCallDepth + 1);
                            String startId = registerUnitNode(
                                    calleeStart, icfg, unitNodeIds, unitBfsDepth, nodes, true);
                            edgeSeq = addUniqueEdge(
                                    edges, edgeKeys, edgeSeq, currentId, startId,
                                    "CALL", current.getJavaSourceStartLineNumber(), current.toString());
                            worklist.addLast(calleeStart);
                        }

                        for (Unit calleeEnd : icfg.getEndPointsOf(callee)) {
                            if (!unitNodeIds.containsKey(calleeEnd) && nodes.size() >= effectiveMaxNodes) {
                                truncated = true;
                                continue;
                            }
                            unitBfsDepth.putIfAbsent(calleeEnd, curLayer + 2);
                            methodCallDepth.putIfAbsent(calleeEnd, curCallDepth + 1);
                            String endId = registerUnitNode(
                                    calleeEnd, icfg, unitNodeIds, unitBfsDepth, nodes, false);
                            for (Unit retSite : returnSites) {
                                if (!unitNodeIds.containsKey(retSite) && nodes.size() >= effectiveMaxNodes) {
                                    truncated = true;
                                    continue;
                                }
                                unitBfsDepth.putIfAbsent(retSite, curLayer + 3);
                                methodCallDepth.putIfAbsent(retSite, curCallDepth);
                                String retId = registerUnitNode(
                                        retSite, icfg, unitNodeIds, unitBfsDepth, nodes, false);
                                edgeSeq = addUniqueEdge(
                                        edges, edgeKeys, edgeSeq, endId, retId,
                                        "RETURN", calleeEnd.getJavaSourceStartLineNumber(), calleeEnd.toString());
                                worklist.addLast(retSite);
                            }
                        }
                    }
                } else if (!callees.isEmpty()) {
                    truncated = true;
                }

                if (!expandedAnyCallee) {
                    for (Unit retSite : returnSites) {
                        if (!unitNodeIds.containsKey(retSite) && nodes.size() >= effectiveMaxNodes) {
                            truncated = true;
                            continue;
                        }
                        boolean isNew = !unitNodeIds.containsKey(retSite);
                        unitBfsDepth.putIfAbsent(retSite, curLayer + 1);
                        methodCallDepth.putIfAbsent(retSite, curCallDepth);
                        String retId = registerUnitNode(
                                retSite, icfg, unitNodeIds, unitBfsDepth, nodes, false);
                        edgeSeq = addUniqueEdge(
                                edges, edgeKeys, edgeSeq, currentId, retId,
                                "CALL_OVER", current.getJavaSourceStartLineNumber(), current.toString());
                        if (isNew) {
                            worklist.addLast(retSite);
                        }
                    }
                }
            } else {
                for (Unit succ : icfg.getSuccsOf(current)) {
                    SootMethod succOwner = icfg.getMethodOf(succ);
                    if (succOwner == null || !expandedMethods.contains(succOwner)) {
                        continue;
                    }
                    if (!unitNodeIds.containsKey(succ) && nodes.size() >= effectiveMaxNodes) {
                        truncated = true;
                        continue;
                    }
                    boolean isNew = !unitNodeIds.containsKey(succ);
                    unitBfsDepth.putIfAbsent(succ, curLayer + 1);
                    methodCallDepth.putIfAbsent(succ, curCallDepth);
                    String succId = registerUnitNode(
                            succ, icfg, unitNodeIds, unitBfsDepth, nodes, false);
                    String edgeKind = "FLOW";
                    if (current instanceof IfStmt) {
                        edgeKind = ((IfStmt) current).getTarget().equals(succ) ? "TRUE" : "FALSE";
                    } else if (current instanceof SwitchStmt) {
                        edgeKind = "CASE";
                    }
                    edgeSeq = addUniqueEdge(
                            edges, edgeKeys, edgeSeq, currentId, succId,
                            edgeKind, current.getJavaSourceStartLineNumber(), current.toString());
                    if (isNew) {
                        worklist.addLast(succ);
                    }
                }
            }
        }

        ControlFlowGraphAnalyzer.populateFanCounts(nodes, edges);
        GraphView view = new GraphView(CallGraphGranularity.CALL_SITE, nodes, edges);
        return new IcfgAnalysisResult(
                entryMethod.getSignature(),
                callGraphAlgorithm == null ? "CHA" : callGraphAlgorithm.toUpperCase(),
                expandedMethods.size(),
                truncated,
                view);
    }

    private static boolean isExpandableCallee(SootMethod callee, boolean includeConstructors) {
        if (callee == null || !callee.isConcrete() || callee.isJavaLibraryMethod()) {
            return false;
        }
        if (!SootUtils.isNotExcludedMethod(callee)
                || !SootUtils.isUserApplicationClass(callee.getDeclaringClass())) {
            return false;
        }
        if (!includeConstructors && (callee.isConstructor() || callee.isStaticInitializer())) {
            return false;
        }
        try {
            callee.retrieveActiveBody();
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static String registerUnitNode(Unit unit,
                                           JimpleBasedInterproceduralCFG icfg,
                                           Map<Unit, String> unitNodeIds,
                                           Map<Unit, Integer> depths,
                                           List<GraphView.Node> nodes,
                                           boolean isEntry) {
        String existing = unitNodeIds.get(unit);
        if (existing != null) {
            return existing;
        }
        SootMethod owner = icfg.getMethodOf(unit);
        String ownerShort = owner == null
                ? "unknown"
                : owner.getDeclaringClass().getShortName() + "." + owner.getName();
        String id = "IU" + nodes.size();
        unitNodeIds.put(unit, id);

        String kind = isEntry
                ? "cfg-entry"
                : (icfg.isCallStmt(unit)
                ? "icfg-call"
                : (unit instanceof ReturnStmt || unit instanceof ReturnVoidStmt
                ? "cfg-return"
                : (unit instanceof IfStmt || unit instanceof SwitchStmt ? "cfg-branch" : "icfg-stmt")));

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("method", owner == null ? "" : owner.getSignature());
        details.put("statement", unit.toString());
        if (unit.getJavaSourceStartLineNumber() > 0) {
            details.put("sourceLine", unit.getJavaSourceStartLineNumber());
        }
        if (icfg.isCallStmt(unit)) {
            List<String> calleeSigs = new ArrayList<>();
            for (SootMethod callee : icfg.getCalleesOfCallAt(unit)) {
                calleeSigs.add(callee.getSignature());
            }
            details.put("callees", calleeSigs);
        }

        nodes.add(new GraphView.Node(
                id,
                "[" + ownerShort + "] " + unit,
                kind,
                ownerShort,
                depths.getOrDefault(unit, 0),
                true,
                false,
                owner != null && owner.isConstructor(),
                false,
                details));
        return id;
    }

    private static int addUniqueEdge(List<GraphView.Edge> edges,
                                     Set<String> edgeKeys,
                                     int edgeSeq,
                                     String sourceId,
                                     String targetId,
                                     String kind,
                                     int line,
                                     String callSite) {
        String key = sourceId + "->" + targetId + ":" + kind;
        if (edgeKeys.add(key)) {
            edges.add(new GraphView.Edge(
                    "IE" + edgeSeq,
                    sourceId,
                    targetId,
                    kind,
                    kind,
                    1,
                    line,
                    callSite));
            return edgeSeq + 1;
        }
        return edgeSeq;
    }

    @Getter
    public static final class IcfgAnalysisResult {
        private final String entryMethodSignature;
        private final String algorithm;
        private final int expandedMethodCount;
        private final boolean truncated;
        private final GraphView graphView;

        public IcfgAnalysisResult(String entryMethodSignature,
                                  String algorithm,
                                  int expandedMethodCount,
                                  boolean truncated,
                                  GraphView graphView) {
            this.entryMethodSignature = entryMethodSignature;
            this.algorithm = algorithm;
            this.expandedMethodCount = expandedMethodCount;
            this.truncated = truncated;
            this.graphView = graphView;
        }
    }
}
