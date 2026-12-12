package TestCaseDroid.analysis.reachability;

import TestCaseDroid.config.SootConfig;
import TestCaseDroid.utils.SootUtils;
import lombok.Setter;
import soot.Scene;
import soot.SootClass;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.toolkits.callgraph.CallGraph;
import soot.jimple.toolkits.callgraph.Edge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

/**
 * Backward, method-sensitive reachability based on incoming call-graph edges.
 * Supports both targeted ancestor search ({@code source -> target}) and
 * unknown-source vulnerability/impact search ({@code any entry root -> target}).
 */
public class BackwardReachabilityICFG {
    final SearchBudget budget = new SearchBudget();
    private final CallGraph callGraph;
    @Setter
    private int maxDepth = 100;
    @Setter
    private int maxPaths = 100;

    public BackwardReachabilityICFG(String appMainClass) {
        this(appMainClass, null, "CHA");
    }

    public BackwardReachabilityICFG(String appMainClass, String classPath) {
        this(appMainClass, classPath, "CHA");
    }

    public BackwardReachabilityICFG(String appMainClass, String classPath, String callGraphAlgorithm) {
        SootConfig config = new SootConfig();
        config.setCallGraphAlgorithm(callGraphAlgorithm);
        config.setupSoot(appMainClass, true, classPath);
        this.callGraph = Scene.v().getCallGraph();
    }

    public BackwardReachabilityICFG(CallGraph callGraph) {
        if (callGraph == null) {
            throw new IllegalArgumentException("CallGraph must not be null");
        }
        this.callGraph = callGraph;
    }

    /**
     * Finds call chains proving that {@code source} can invoke {@code target}.
     * An empty list means no chain was found.
     */
    public List<Context> inDynamicExtent(SootMethod source, SootMethod target) {
        if (source == null || target == null) {
            throw new IllegalArgumentException("Source and target methods must not be null");
        }
        return search(target, source, false);
    }

    public List<Context> reachable(Context target, SootMethod source) {
        if (target == null || target.getReachedNode() == null) {
            throw new IllegalArgumentException("Target context must contain a reached node");
        }
        SootMethod targetMethod = target.getReachedMethod() != null
                ? target.getReachedMethod()
                : methodOf(target.getReachedNode());
        return search(targetMethod, source, false);
    }

    /**
     * Finds roots (main methods or entry methods without application callers)
     * that can reach {@code targetMethod}. If {@code targetMethod} itself has
     * no callers and is not {@code main}, an empty list is returned rather than
     * falsely reporting an isolated method as reachable.
     */
    public List<Context> findUnknownSourcesForMethod(SootMethod targetMethod) {
        if (targetMethod == null) {
            throw new IllegalArgumentException("Target method must not be null");
        }
        return search(targetMethod, null, true);
    }

    /**
     * Finds roots (main methods or methods without application callers) that can
     * reach the method containing {@code target}.
     */
    public List<Context> findUnknownSource(Context target) {
        if (target == null || target.getReachedNode() == null) {
            throw new IllegalArgumentException("Target context must contain a reached node");
        }
        SootMethod targetMethod = target.getReachedMethod() != null
                ? target.getReachedMethod()
                : methodOf(target.getReachedNode());
        return search(targetMethod, null, true);
    }

    private List<Context> search(SootMethod target, SootMethod expectedSource, boolean collectRoots) {
        validateBounds();
        budget.reset();
        Deque<BackwardPath> worklist = new ArrayDeque<>();
        worklist.add(new BackwardPath(target));
        List<Context> results = new ArrayList<>();

        while (!worklist.isEmpty() && results.size() < maxPaths) {
            BackwardPath current = worklist.removeFirst();
            SootMethod method = current.last();
            if (expectedSource != null && method.equals(expectedSource)) {
                results.add(current.toContext());
                continue;
            }
            List<Edge> incoming = incomingApplicationEdges(method);
            if (collectRoots) {
                if (current.edgeCount() > 0 && (method.isMain() || incoming.stream().allMatch(edge -> edge.src().equals(method)))) {
                    results.add(current.toContext());
                    continue;
                }
                if (current.edgeCount() == 0 && method.isMain() && incoming.isEmpty()) {
                    results.add(current.toContext());
                    continue;
                }
            }
            for (Edge edge : incoming) {
                SootMethod caller = edge.src();
                if (!current.contains(caller) && budget.enqueue(current.edgeCount() + 1, maxDepth)) {
                    worklist.addLast(current.append(caller, edge.srcUnit()));
                }
            }
        }
        if (!worklist.isEmpty()) {
            budget.pathsLimited();
        }
        return results;
    }

    private List<Edge> incomingApplicationEdges(SootMethod method) {
        List<Edge> result = new ArrayList<>();
        Iterator<Edge> incoming = callGraph.edgesInto(method);
        while (incoming.hasNext()) {
            Edge edge = incoming.next();
            SootMethod caller = edge.src();
            if (!caller.isJavaLibraryMethod()
                    && SootUtils.isNotExcludedMethod(caller)
                    && SootUtils.isUserApplicationClass(caller.getDeclaringClass())) {
                result.add(edge);
            }
        }
        result.sort(java.util.Comparator.comparing((Edge e) -> e.src().getSignature())
                .thenComparingInt(e -> e.srcUnit() == null ? -1 : e.srcUnit().getJavaSourceStartLineNumber()));
        return result;
    }

    public void runAnalysis(MethodContext sourceMethod, MethodContext targetMethod) {
        SootMethod source = Scene.v().getMethod(sourceMethod.getMethodSignature());
        SootMethod target = Scene.v().getMethod(targetMethod.getMethodSignature());
        List<Context> paths = inDynamicExtent(source, target);
        if (paths.isEmpty()) {
            System.out.println("The source method cannot reach the target method.");
            return;
        }
        System.out.println("The source method can reach the target method.");
        for (Context context : paths) {
            System.out.println(context.getMethodCallStackString());
        }
    }

    public void runUnknownSourceAnalysis(MethodContext targetMethod) {
        SootMethod target = Scene.v().getMethod(targetMethod.getMethodSignature());
        List<Context> paths = findUnknownSourcesForMethod(target);
        if (paths.isEmpty()) {
            System.out.println("No application entry method can reach " + target.getSignature());
            return;
        }
        System.out.println("Found " + paths.size() + " caller paths reaching " + target.getSignature() + ":");
        int idx = 0;
        for (Context context : paths) {
            idx++;
            System.out.println("Path " + idx + ":");
            System.out.println(context.getMethodCallStackString());
        }
    }

    private void validateBounds() {
        if (maxDepth < 0) {
            throw new IllegalStateException("maxDepth must be at least 0");
        }
        if (maxPaths < 1) {
            throw new IllegalStateException("maxPaths must be at least 1");
        }
    }

    private static SootMethod methodOf(Unit unit) {
        for (SootClass sootClass : Scene.v().getApplicationClasses()) {
            if (!SootUtils.isUserApplicationClass(sootClass)) {
                continue;
            }
            for (SootMethod method : sootClass.getMethods()) {
                if (method.isConcrete() && method.hasActiveBody()
                        && method.getActiveBody().getUnits().contains(unit)) {
                    return method;
                }
            }
        }
        throw new IllegalArgumentException("Reached node is not part of an application method: " + unit);
    }

    private static final class BackwardPath {
        /** target first, current caller last */
        private final List<SootMethod> methods;
        private final List<Unit> callSites;

        private BackwardPath(SootMethod target) {
            this.methods = Collections.singletonList(target);
            this.callSites = Collections.emptyList();
        }

        private BackwardPath(List<SootMethod> methods, List<Unit> callSites) {
            this.methods = methods;
            this.callSites = callSites;
        }

        private SootMethod last() {
            return methods.get(methods.size() - 1);
        }

        private int edgeCount() {
            return methods.size() - 1;
        }

        private boolean contains(SootMethod method) {
            return methods.contains(method);
        }

        private BackwardPath append(SootMethod caller, Unit callSite) {
            List<SootMethod> newMethods = new ArrayList<>(methods);
            newMethods.add(caller);
            List<Unit> newCallSites = new ArrayList<>(callSites);
            newCallSites.add(callSite);
            return new BackwardPath(newMethods, newCallSites);
        }

        private Context toContext() {
            List<SootMethod> sourceToTarget = new ArrayList<>(methods);
            Collections.reverse(sourceToTarget);
            Unit reachedNode = callSites.isEmpty() ? firstUnit(last()) : callSites.get(callSites.size() - 1);
            Context context = new Context(reachedNode, new LinkedList<>(callSites),
                    new LinkedList<>(sourceToTarget));
            context.setReachedMethod(last());
            context.setBackward(true);
            return context;
        }

        private static Unit firstUnit(SootMethod method) {
            return method.isConcrete() && method.hasActiveBody()
                    ? method.getActiveBody().getUnits().getFirst()
                    : null;
        }
    }
}
