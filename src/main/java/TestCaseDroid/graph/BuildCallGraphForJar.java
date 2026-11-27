package TestCaseDroid.graph;

import TestCaseDroid.analysis.reachability.MethodContext;
import TestCaseDroid.config.SootConfig;
import TestCaseDroid.utils.DotGraphWrapper;
import TestCaseDroid.utils.SootUtils;
import lombok.Setter;
import soot.MethodOrMethodContext;
import soot.Scene;
import soot.SceneTransformer;
import soot.SootMethod;
import soot.jimple.toolkits.callgraph.CallGraph;
import soot.jimple.toolkits.callgraph.Targets;

import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

public class BuildCallGraphForJar extends SceneTransformer {

    @Setter
    private static MethodContext entryMethodContext;

    public static void main(String[] args) {
        buildCallGraphForJar(
                "target/classes",
                "TestCaseDroid.test.callgraph.CallGraphExamples",
                new MethodContext("<TestCaseDroid.test.callgraph.CallGraphExamples: void diamondEntry()>"));
    }

    public static void buildCallGraphForJar(String targetJarPath,
                                            String callGraphAlgorithm,
                                            String entryClassName,
                                            MethodContext entryMethod) {
        SootConfig sootConfig = new SootConfig();
        sootConfig.setCallGraphAlgorithm(callGraphAlgorithm);
        runBuild(sootConfig, targetJarPath, entryClassName, entryMethod);
    }

    public static void buildCallGraphForJar(String targetJarPath,
                                            String entryClassName,
                                            MethodContext entryMethod) {
        SootConfig sootConfig = new SootConfig();
        runBuild(sootConfig, targetJarPath, entryClassName, entryMethod);
    }

    private static void runBuild(SootConfig sootConfig,
                                 String targetJarPath,
                                 String entryClassName,
                                 MethodContext entryMethod) {
        if (entryMethod == null) {
            throw new IllegalArgumentException("Entry method must not be null");
        }
        setEntryMethodContext(entryMethod);
        sootConfig.setupSoot(
                entryClassName,
                true,
                targetJarPath,
                Collections.singletonList(entryMethod.getMethodSignature()));
        SootUtils.isApplicationClass(entryClassName);
        SootUtils.reportSootEntryPointsInfo();
        renderCallGraphFromScene(entryMethod);
    }

    private static void renderCallGraphFromScene(MethodContext context) {
        CallGraph callGraph = Scene.v().getCallGraph();
        DotGraphWrapper dotGraph = new DotGraphWrapper(
                "The call graph of " + context.getClassName() + "." + context.getMethodName());
        List<SootMethod> sootEntryMethods = Scene.v().getEntryPoints();
        for (SootMethod entryMethod : sootEntryMethods) {
            System.out.println("Entry method: " + entryMethod);
            Set<String> visitedEdges = new HashSet<>();
            int numOfEdges = visit(callGraph, entryMethod, dotGraph, visitedEdges);
            System.out.println("Total number of edges: " + numOfEdges);
            dotGraph.plot("cg", context.getClassName() + "." + entryMethod.getName());
        }
    }

    private static int visit(CallGraph cg,
                             SootMethod method,
                             DotGraphWrapper dotGraph,
                             Set<String> visitedEdges) {
        Queue<SootMethod> worklist = new LinkedList<>();
        Set<SootMethod> enqueued = new HashSet<>();
        int edgeCount = 0;

        worklist.add(method);
        enqueued.add(method);
        dotGraph.drawNode(method.getSignature());

        while (!worklist.isEmpty()) {
            SootMethod current = worklist.poll();
            Iterator<MethodOrMethodContext> targets = new Targets(cg.edgesOutOf(current));
            while (targets.hasNext()) {
                SootMethod tgt = (SootMethod) targets.next();
                if (SootUtils.isNotExcludedMethod(tgt) && !tgt.isJavaLibraryMethod()) {
                    String tgtIdentifier = tgt.getSignature();
                    String edge = current.getSignature() + "->" + tgtIdentifier;
                    dotGraph.drawNode(tgtIdentifier);
                    if (visitedEdges.add(edge)) {
                        dotGraph.drawEdge(current.getSignature(), tgtIdentifier);
                        System.out.println(current + " may call " + tgt);
                        edgeCount++;
                    }
                    if (enqueued.add(tgt)) {
                        worklist.add(tgt);
                    }
                }
            }
        }
        return edgeCount;
    }

    @Override
    protected void internalTransform(String phaseName, Map<String, String> options) {
        if (entryMethodContext != null) {
            renderCallGraphFromScene(entryMethodContext);
        }
    }
}
