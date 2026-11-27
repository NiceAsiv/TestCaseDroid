package TestCaseDroid.analysis.report;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.config.SootConfig;
import lombok.Getter;
import soot.Body;
import soot.Scene;
import soot.SootMethod;
import soot.Trap;
import soot.Unit;
import soot.jimple.GotoStmt;
import soot.jimple.IfStmt;
import soot.jimple.ReturnStmt;
import soot.jimple.ReturnVoidStmt;
import soot.jimple.Stmt;
import soot.jimple.SwitchStmt;
import soot.jimple.ThrowStmt;
import soot.toolkits.graph.Block;
import soot.toolkits.graph.BriefBlockGraph;
import soot.toolkits.graph.BriefUnitGraph;
import soot.toolkits.graph.CompleteBlockGraph;
import soot.toolkits.graph.CompleteUnitGraph;
import soot.toolkits.graph.DirectedGraph;
import soot.toolkits.graph.UnitGraph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds structured, presentation-ready {@link GraphView} representations of a
 * method's Control Flow Graph (CFG) at either Statement (Unit) or Basic-Block
 * granularity, enriched with live-variable and def-use dataflow facts.
 */
public final class ControlFlowGraphAnalyzer {
    private ControlFlowGraphAnalyzer() {
    }

    public static CfgAnalysisResult analyze(String entryClass,
                                            String methodSignature,
                                            String classesPath,
                                            boolean basicBlockMode,
                                            boolean includeExceptionalEdges) {
        if (methodSignature == null || methodSignature.trim().isEmpty()) {
            throw new IllegalArgumentException("Method signature is required for CFG analysis");
        }
        String effectiveClass = (entryClass == null || entryClass.trim().isEmpty())
                ? DataFlowAnalyzer.extractClassFromSignature(methodSignature)
                : entryClass.trim();
        new SootConfig().setupSoot(effectiveClass, false, classesPath);
        SootMethod method = Scene.v().getMethod(methodSignature.trim());
        DataFlowAnalyzer.MethodDataFlowSnapshot dataFlow = DataFlowAnalyzer.analyzeMethod(method);

        if (!method.isConcrete()) {
            GraphView empty = new GraphView(
                    CallGraphGranularity.CALL_SITE,
                    Collections.emptyList(),
                    Collections.emptyList());
            return new CfgAnalysisResult(method.getSignature(), basicBlockMode, includeExceptionalEdges, empty, dataFlow);
        }

        Body body = method.retrieveActiveBody();
        GraphView view = basicBlockMode
                ? buildBlockView(method, body, includeExceptionalEdges, dataFlow)
                : buildUnitView(method, body, includeExceptionalEdges, dataFlow);
        return new CfgAnalysisResult(method.getSignature(), basicBlockMode, includeExceptionalEdges, view, dataFlow);
    }

    private static GraphView buildUnitView(SootMethod method,
                                           Body body,
                                           boolean includeExceptionalEdges,
                                           DataFlowAnalyzer.MethodDataFlowSnapshot dataFlow) {
        UnitGraph cfg = includeExceptionalEdges ? new CompleteUnitGraph(body) : new BriefUnitGraph(body);
        Set<Unit> trapHandlers = new HashSet<>();
        for (Trap trap : body.getTraps()) {
            trapHandlers.add(trap.getHandlerUnit());
        }

        List<Unit> orderedUnits = new ArrayList<>();
        Map<Unit, Integer> unitIndex = new IdentityHashMap<>();
        int idx = 0;
        for (Unit u : body.getUnits()) {
            unitIndex.put(u, idx++);
            orderedUnits.add(u);
        }

        Map<Unit, Integer> bfsDepth = computeUnitDepths(cfg, orderedUnits);
        Set<Unit> loopHeaders = detectLoopHeaders(cfg, unitIndex);

        List<GraphView.Node> nodes = new ArrayList<>(orderedUnits.size());
        Map<Unit, String> nodeIds = new IdentityHashMap<>();

        for (int i = 0; i < orderedUnits.size(); i++) {
            Unit u = orderedUnits.get(i);
            String id = "U" + i;
            nodeIds.put(u, id);

            DataFlowAnalyzer.UnitRow row = i < dataFlow.getUnits().size()
                    ? dataFlow.getUnits().get(i) : null;
            String kind = unitNodeKind(u, cfg.getHeads().contains(u), trapHandlers.contains(u));
            String label = "#" + i + ": " + u;

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("statementIndex", i);
            details.put("statement", u.toString());
            details.put("method", method.getSignature());
            if (u.getJavaSourceStartLineNumber() > 0) {
                details.put("sourceLine", u.getJavaSourceStartLineNumber());
            }
            if (row != null) {
                details.put("stmtCategory", row.getKind());
                details.put("defs", row.getDefs());
                details.put("uses", row.getUses());
                details.put("liveIn", row.getLiveIn());
                details.put("liveOut", row.getLiveOut());
                if (!row.getDefUseLinks().isEmpty()) {
                    details.put("defUse", row.getDefUseLinks());
                }
                if (row.isDeadStore()) {
                    details.put("deadStore", true);
                }
            }

            nodes.add(new GraphView.Node(
                    id,
                    label,
                    kind,
                    method.getDeclaringClass().getShortName() + "." + method.getName(),
                    bfsDepth.getOrDefault(u, i),
                    true,
                    false,
                    false,
                    loopHeaders.contains(u),
                    details));
        }

        List<GraphView.Edge> edges = new ArrayList<>();
        int edgeSeq = 0;
        for (int i = 0; i < orderedUnits.size(); i++) {
            Unit u = orderedUnits.get(i);
            String srcId = nodeIds.get(u);
            for (Unit succ : cfg.getSuccsOf(u)) {
                String tgtId = nodeIds.get(succ);
                if (tgtId == null) {
                    continue;
                }
                String edgeKind = classifyUnitEdge(u, succ, orderedUnits, i, trapHandlers);
                edges.add(new GraphView.Edge(
                        "E" + (edgeSeq++),
                        srcId,
                        tgtId,
                        edgeKind,
                        edgeKind,
                        1,
                        u.getJavaSourceStartLineNumber(),
                        u.toString()));
            }
        }

        populateFanCounts(nodes, edges);
        return new GraphView(CallGraphGranularity.CALL_SITE, nodes, edges);
    }

    private static GraphView buildBlockView(SootMethod method,
                                            Body body,
                                            boolean includeExceptionalEdges,
                                            DataFlowAnalyzer.MethodDataFlowSnapshot dataFlow) {
        DirectedGraph<Block> blockGraph = includeExceptionalEdges
                ? new CompleteBlockGraph(body)
                : new BriefBlockGraph(body);
        Set<Unit> trapHandlers = new HashSet<>();
        for (Trap trap : body.getTraps()) {
            trapHandlers.add(trap.getHandlerUnit());
        }

        List<Block> blocks = new ArrayList<>();
        for (Block block : blockGraph) {
            blocks.add(block);
        }

        Map<Block, Integer> depths = new IdentityHashMap<>();
        Deque<Block> queue = new ArrayDeque<>();
        for (Block head : blockGraph.getHeads()) {
            depths.put(head, 0);
            queue.addLast(head);
        }
        while (!queue.isEmpty()) {
            Block b = queue.removeFirst();
            int d = depths.get(b);
            for (Block succ : blockGraph.getSuccsOf(b)) {
                if (!depths.containsKey(succ)) {
                    depths.put(succ, d + 1);
                    queue.addLast(succ);
                }
            }
        }

        Set<Block> loopBlocks = new HashSet<>();
        for (Block b : blocks) {
            for (Block succ : blockGraph.getSuccsOf(b)) {
                if (succ.getIndexInMethod() <= b.getIndexInMethod()) {
                    loopBlocks.add(succ);
                }
            }
        }

        List<GraphView.Node> nodes = new ArrayList<>(blocks.size());
        for (Block block : blocks) {
            String id = "BB" + block.getIndexInMethod();
            List<String> stmts = new ArrayList<>();
            int firstLine = -1;
            for (Unit u : block) {
                stmts.add(u.toString());
                if (firstLine <= 0 && u.getJavaSourceStartLineNumber() > 0) {
                    firstLine = u.getJavaSourceStartLineNumber();
                }
            }
            Unit tail = block.getTail();
            String headPreview = stmts.isEmpty() ? "(empty)" : stmts.get(0);
            String label = "BB #" + block.getIndexInMethod()
                    + " (" + stmts.size() + " stmts): " + headPreview;
            String kind = blockGraph.getHeads().contains(block)
                    ? "cfg-entry"
                    : (tail instanceof IfStmt || tail instanceof SwitchStmt
                    ? "cfg-branch"
                    : (tail instanceof ReturnStmt || tail instanceof ReturnVoidStmt
                    ? "cfg-return"
                    : "cfg-block"));

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("blockIndex", block.getIndexInMethod());
            details.put("statementCount", stmts.size());
            if (firstLine > 0) {
                details.put("sourceLine", firstLine);
            }
            details.put("statements", stmts);
            details.put("cyclomaticComplexity", dataFlow.getCyclomaticComplexity());

            nodes.add(new GraphView.Node(
                    id,
                    label,
                    kind,
                    method.getDeclaringClass().getShortName() + "." + method.getName(),
                    depths.getOrDefault(block, block.getIndexInMethod()),
                    true,
                    false,
                    false,
                    loopBlocks.contains(block),
                    details));
        }

        List<GraphView.Edge> edges = new ArrayList<>();
        int edgeSeq = 0;
        for (Block block : blocks) {
            String srcId = "BB" + block.getIndexInMethod();
            Unit tail = block.getTail();
            for (Block succ : blockGraph.getSuccsOf(block)) {
                String tgtId = "BB" + succ.getIndexInMethod();
                Unit succHead = succ.getHead();
                String edgeKind = "FLOW";
                if (succHead != null && trapHandlers.contains(succHead)) {
                    edgeKind = "EXCEPTION";
                } else if (tail instanceof IfStmt) {
                    edgeKind = ((IfStmt) tail).getTarget().equals(succHead) ? "TRUE" : "FALSE";
                } else if (tail instanceof SwitchStmt) {
                    edgeKind = "CASE";
                } else if (succ.getIndexInMethod() <= block.getIndexInMethod()) {
                    edgeKind = "BACK_EDGE";
                }
                edges.add(new GraphView.Edge(
                        "BBE" + (edgeSeq++),
                        srcId,
                        tgtId,
                        edgeKind,
                        edgeKind,
                        1,
                        tail == null ? -1 : tail.getJavaSourceStartLineNumber(),
                        tail == null ? "" : tail.toString()));
            }
        }

        populateFanCounts(nodes, edges);
        return new GraphView(CallGraphGranularity.METHOD, nodes, edges);
    }

    private static Map<Unit, Integer> computeUnitDepths(UnitGraph cfg, List<Unit> orderedUnits) {
        Map<Unit, Integer> depths = new IdentityHashMap<>();
        Deque<Unit> queue = new ArrayDeque<>();
        for (Unit head : cfg.getHeads()) {
            depths.put(head, 0);
            queue.addLast(head);
        }
        while (!queue.isEmpty()) {
            Unit current = queue.removeFirst();
            int depth = depths.get(current);
            for (Unit succ : cfg.getSuccsOf(current)) {
                if (!depths.containsKey(succ)) {
                    depths.put(succ, depth + 1);
                    queue.addLast(succ);
                }
            }
        }
        for (int i = 0; i < orderedUnits.size(); i++) {
            depths.putIfAbsent(orderedUnits.get(i), i);
        }
        return depths;
    }

    private static Set<Unit> detectLoopHeaders(UnitGraph cfg, Map<Unit, Integer> unitIndex) {
        Set<Unit> headers = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map.Entry<Unit, Integer> entry : unitIndex.entrySet()) {
            Unit u = entry.getKey();
            int from = entry.getValue();
            for (Unit succ : cfg.getSuccsOf(u)) {
                Integer to = unitIndex.get(succ);
                if (to != null && to <= from) {
                    headers.add(succ);
                }
            }
        }
        return headers;
    }

    private static String unitNodeKind(Unit u, boolean isHead, boolean isTrapHandler) {
        if (isHead) {
            return "cfg-entry";
        }
        if (isTrapHandler) {
            return "cfg-handler";
        }
        if (u instanceof IfStmt || u instanceof SwitchStmt) {
            return "cfg-branch";
        }
        if (u instanceof ReturnStmt || u instanceof ReturnVoidStmt || u instanceof ThrowStmt) {
            return "cfg-return";
        }
        if (u instanceof Stmt && ((Stmt) u).containsInvokeExpr()) {
            return "cfg-invoke";
        }
        return "cfg-stmt";
    }

    private static String classifyUnitEdge(Unit u,
                                           Unit succ,
                                           List<Unit> orderedUnits,
                                           int currentIndex,
                                           Set<Unit> trapHandlers) {
        if (trapHandlers.contains(succ) && !(u instanceof GotoStmt) && !(u instanceof IfStmt)) {
            boolean normalFallthrough = (currentIndex + 1 < orderedUnits.size())
                    && orderedUnits.get(currentIndex + 1).equals(succ);
            if (!normalFallthrough) {
                return "EXCEPTION";
            }
        }
        if (u instanceof IfStmt) {
            return ((IfStmt) u).getTarget().equals(succ) ? "TRUE" : "FALSE";
        }
        if (u instanceof SwitchStmt) {
            SwitchStmt sw = (SwitchStmt) u;
            return succ.equals(sw.getDefaultTarget()) ? "DEFAULT" : "CASE";
        }
        if (u instanceof GotoStmt) {
            return "GOTO";
        }
        return "FALLTHROUGH";
    }

    static void populateFanCounts(List<GraphView.Node> nodes, List<GraphView.Edge> edges) {
        Map<String, Set<String>> inMap = new HashMap<>();
        Map<String, Set<String>> outMap = new HashMap<>();
        for (GraphView.Edge e : edges) {
            outMap.computeIfAbsent(e.getSource(), ignored -> new HashSet<>()).add(e.getTarget());
            inMap.computeIfAbsent(e.getTarget(), ignored -> new HashSet<>()).add(e.getSource());
        }
        for (GraphView.Node node : nodes) {
            node.setFanIn(inMap.containsKey(node.getId()) ? inMap.get(node.getId()).size() : 0);
            node.setFanOut(outMap.containsKey(node.getId()) ? outMap.get(node.getId()).size() : 0);
        }
    }

    @Getter
    public static final class CfgAnalysisResult {
        private final String methodSignature;
        private final boolean basicBlockMode;
        private final boolean includesExceptionalEdges;
        private final GraphView graphView;
        private final DataFlowAnalyzer.MethodDataFlowSnapshot dataFlow;

        public CfgAnalysisResult(String methodSignature,
                                 boolean basicBlockMode,
                                 boolean includesExceptionalEdges,
                                 GraphView graphView,
                                 DataFlowAnalyzer.MethodDataFlowSnapshot dataFlow) {
            this.methodSignature = methodSignature;
            this.basicBlockMode = basicBlockMode;
            this.includesExceptionalEdges = includesExceptionalEdges;
            this.graphView = graphView;
            this.dataFlow = dataFlow;
        }
    }
}
