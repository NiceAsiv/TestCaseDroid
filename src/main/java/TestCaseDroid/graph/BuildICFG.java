package TestCaseDroid.graph;

import TestCaseDroid.analysis.reachability.MethodContext;
import TestCaseDroid.config.SootConfig;
import TestCaseDroid.utils.DotGraphWrapper;
import TestCaseDroid.utils.SootUtils;
import heros.InterproceduralCFG;
import lombok.Setter;
import soot.Scene;
import soot.SceneTransformer;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.toolkits.ide.icfg.JimpleBasedInterproceduralCFG;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Builds and exports an interprocedural control-flow graph (ICFG) rooted at a
 * target method using {@link JimpleBasedInterproceduralCFG}.
 *
 * <p>Handles both {@code InvokeStmt} and {@code AssignStmt} call sites, connects
 * call sites to callee start units and callee exit units back to their matching
 * return sites, and keeps per-run graph state isolated.</p>
 */
@Setter
public class BuildICFG extends SceneTransformer {

    private static String targetClassName = "TestCaseDroid.test.callgraph.CallGraphExamples";
    private static MethodContext methodEntryContext;

    public static void main(String[] args) {
        String cls = "TestCaseDroid.test.callgraph.CallGraphExamples";
        String entryMethod = "<TestCaseDroid.test.callgraph.CallGraphExamples: void diamondEntry()>";
        buildICFGForClass("target/classes", cls, new MethodContext(entryMethod));
    }

    public static DotGraphWrapper buildICFGForClass(String inputFilePath,
                                                    String classNameForAnalysis,
                                                    MethodContext entryContext) {
        return buildICFGForClass(inputFilePath, "CHA", classNameForAnalysis, entryContext);
    }

    public static DotGraphWrapper buildICFGForClass(String inputFilePath,
                                                    String callGraphAlgorithm,
                                                    String classNameForAnalysis,
                                                    MethodContext entryContext) {
        if (entryContext == null) {
            throw new IllegalArgumentException("Entry method context must not be null");
        }
        SootConfig sootConfig = new SootConfig();
        sootConfig.setCallGraphAlgorithm(callGraphAlgorithm);
        sootConfig.setupSoot(
                classNameForAnalysis,
                true,
                inputFilePath,
                Collections.singletonList(entryContext.getMethodSignature()));

        targetClassName = classNameForAnalysis;
        methodEntryContext = entryContext;

        BuildICFG builder = new BuildICFG();
        return builder.buildAndPlot(classNameForAnalysis, entryContext);
    }

    @Override
    protected void internalTransform(String phaseName, Map<String, String> options) {
        if (methodEntryContext != null) {
            buildAndPlot(targetClassName, methodEntryContext);
        }
    }

    private DotGraphWrapper buildAndPlot(String className, MethodContext entryContext) {
        SootMethod entryMethod = Scene.v().getMethod(entryContext.getMethodSignature());
        DotGraphWrapper dotGraph = new DotGraphWrapper(
                "ICFG_" + entryContext.getClassName() + "_" + entryMethod.getName());

        if (!entryMethod.isConcrete()) {
            System.out.println("No concrete body for method " + entryMethod);
            return dotGraph;
        }
        entryMethod.retrieveActiveBody();

        JimpleBasedInterproceduralCFG icfg = new JimpleBasedInterproceduralCFG();
        traverseIcfg(entryMethod, icfg, dotGraph);
        dotGraph.plot("icfg", className, entryMethod.getName());
        return dotGraph;
    }

    private void traverseIcfg(SootMethod entryMethod,
                              JimpleBasedInterproceduralCFG icfg,
                              DotGraphWrapper dotGraph) {
        Map<Unit, String> unitIds = new IdentityHashMap<>();
        Set<Unit> visitedUnits = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> visitedEdges = new HashSet<>();
        Set<SootMethod> expandedMethods = new HashSet<>();
        Deque<Unit> worklist = new ArrayDeque<>();

        expandedMethods.add(entryMethod);
        for (Unit start : icfg.getStartPointsOf(entryMethod)) {
            if (visitedUnits.add(start)) {
                worklist.addLast(start);
            }
            registerNode(dotGraph, unitIds, icfg, start);
        }

        while (!worklist.isEmpty()) {
            Unit current = worklist.removeFirst();
            String currentId = registerNode(dotGraph, unitIds, icfg, current);

            if (icfg.isCallStmt(current)) {
                Collection<SootMethod> callees = icfg.getCalleesOfCallAt(current);
                Collection<Unit> returnSites = icfg.getReturnSitesOfCallAt(current);
                boolean enteredConcreteCallee = false;

                for (SootMethod callee : callees) {
                    if (!callee.isConcrete()
                            || callee.isJavaLibraryMethod()
                            || !SootUtils.isNotExcludedMethod(callee)
                            || callee.isConstructor()
                            || callee.isStaticInitializer()) {
                        continue;
                    }
                    enteredConcreteCallee = true;
                    for (Unit calleeStart : icfg.getStartPointsOf(callee)) {
                        String calleeStartId = registerNode(dotGraph, unitIds, icfg, calleeStart);
                        addEdge(dotGraph, visitedEdges, currentId, calleeStartId);
                        if (visitedUnits.add(calleeStart)) {
                            worklist.addLast(calleeStart);
                        }
                    }
                    expandedMethods.add(callee);
                    for (Unit calleeEnd : icfg.getEndPointsOf(callee)) {
                        String calleeEndId = registerNode(dotGraph, unitIds, icfg, calleeEnd);
                        for (Unit returnSite : returnSites) {
                            String returnId = registerNode(dotGraph, unitIds, icfg, returnSite);
                            addEdge(dotGraph, visitedEdges, calleeEndId, returnId);
                            if (visitedUnits.add(returnSite)) {
                                worklist.addLast(returnSite);
                            }
                        }
                    }
                }

                if (!enteredConcreteCallee) {
                    for (Unit returnSite : returnSites) {
                        String returnId = registerNode(dotGraph, unitIds, icfg, returnSite);
                        addEdge(dotGraph, visitedEdges, currentId, returnId);
                        if (visitedUnits.add(returnSite)) {
                            worklist.addLast(returnSite);
                        }
                    }
                }
            } else {
                for (Unit succ : icfg.getSuccsOf(current)) {
                    SootMethod succMethod = icfg.getMethodOf(succ);
                    if (succMethod != null && expandedMethods.contains(succMethod)) {
                        String succId = registerNode(dotGraph, unitIds, icfg, succ);
                        addEdge(dotGraph, visitedEdges, currentId, succId);
                        if (visitedUnits.add(succ)) {
                            worklist.addLast(succ);
                        }
                    }
                }
            }
        }
    }

    private static String registerNode(DotGraphWrapper dotGraph,
                                       Map<Unit, String> unitIds,
                                       InterproceduralCFG<Unit, SootMethod> icfg,
                                       Unit unit) {
        String existing = unitIds.get(unit);
        if (existing != null) {
            return existing;
        }
        SootMethod owner = icfg.getMethodOf(unit);
        String ownerLabel = owner == null
                ? ""
                : owner.getDeclaringClass().getShortName() + "." + owner.getName();
        String id = ownerLabel + "#" + unitIds.size() + ": " + unit;
        unitIds.put(unit, id);
        dotGraph.drawNode(id);
        return id;
    }

    private static void addEdge(DotGraphWrapper dotGraph,
                                Set<String> visitedEdges,
                                String sourceId,
                                String targetId) {
        String key = sourceId + " -> " + targetId;
        if (visitedEdges.add(key)) {
            dotGraph.drawEdge(sourceId, targetId);
        }
    }
}
