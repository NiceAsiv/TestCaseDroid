package TestCaseDroid.analysis.reachability;

import TestCaseDroid.config.SootConfig;
import lombok.Setter;
import soot.Scene;
import soot.SootMethod;
import soot.Unit;
import soot.jimple.Stmt;
import soot.jimple.toolkits.ide.icfg.JimpleBasedInterproceduralCFG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Context-sensitive reachability over Soot's interprocedural control-flow graph.
 *
 * <p>Call sites enter callee start nodes and remember the matching return site.
 * Exit nodes return only to that remembered site. This avoids the false paths
 * produced by flattening complete method bodies into one worklist.</p>
 */
public class ReachabilityICFG {
    final SearchBudget budget = new SearchBudget();
    private final JimpleBasedInterproceduralCFG icfg;
    @Setter
    private int maxDepth = 10_000;
    @Setter
    private int maxPaths = 100;

    public ReachabilityICFG(String targetClass) {
        this(targetClass, null, "CHA");
    }

    public ReachabilityICFG(String targetClass, String classPath) {
        this(targetClass, classPath, "CHA");
    }

    public ReachabilityICFG(String targetClass, String classPath, String callGraphAlgorithm) {
        this(targetClass, classPath, callGraphAlgorithm, null);
    }

    ReachabilityICFG(String targetClass, String classPath, String callGraphAlgorithm, String source) {
        SootConfig config = new SootConfig();
        config.setCallGraphAlgorithm(callGraphAlgorithm);
        config.setupSoot(targetClass, true, classPath, Collections.singletonList(source));
        this.icfg = new JimpleBasedInterproceduralCFG();
    }

    /**
     * Returns witness paths from any start node of {@code source} to
     * {@code target}. Check search limits before interpreting an empty result.
     */
    public List<Context> inDynamicExtent(SootMethod source, SootMethod target) {
        if (source == null || target == null) {
            throw new IllegalArgumentException("Source and target methods must not be null");
        }
        validateBounds();
        budget.reset();
        List<Context> result = new ArrayList<>();
        for (Unit start : icfg.getStartPointsOf(source)) {
            if (result.size() == maxPaths) {
                budget.pathsLimited();
                break;
            }
            search(start, target, result);
        }
        return result;
    }

    public List<Context> reachable(Context source, SootMethod target) {
        if (source == null || source.getReachedNode() == null || target == null) {
            throw new IllegalArgumentException("Source context and target method must not be null");
        }
        validateBounds();

        budget.reset();
        List<Context> paths = new ArrayList<>();
        search(source.getReachedNode(), target, paths);
        return paths;
    }

    private void search(Unit start, SootMethod target, List<Context> paths) {
        SootMethod sourceMethod = icfg.getMethodOf(start);
        Deque<State> worklist = new ArrayDeque<>();
        worklist.add(State.start(start, sourceMethod));
        Set<StateKey> visited = new HashSet<>();

        while (!worklist.isEmpty() && paths.size() < maxPaths) {
            State current = worklist.removeFirst();
            if (!visited.add(current.key())) {
                continue;
            }

            SootMethod reachedMethod = icfg.getMethodOf(current.node);
            if (reachedMethod.equals(target)) {
                paths.add(current.toContext(reachedMethod));
                continue;
            }
            if (icfg.isCallStmt(current.node)) {
                if ((!target.hasActiveBody() || target.isJavaLibraryMethod())
                        && (icfg.getCalleesOfCallAt(current.node).contains(target)
                        || ((Stmt) current.node).getInvokeExpr().getMethodRef().getSignature().equals(target.getSignature()))) {
                    if (!budget.enqueue(current.depth + 1, maxDepth)) continue;
                    Context hit = current.toContext(target);
                    hit.getMethodCallStack().add(target);
                    paths.add(hit);
                    continue;
                }
                enqueueCallTransitions(current, worklist);
            } else if (icfg.isExitStmt(current.node) && current.frame.caller != null) {
                Unit returnSite = current.frame.returnSite;
                if (returnSite != null && budget.enqueue(current.depth + 1, maxDepth)) {
                    worklist.addLast(current.returnTo(returnSite));
                }
            } else {
                for (Unit successor : icfg.getSuccsOf(current.node)) {
                    if (budget.enqueue(current.depth + 1, maxDepth)) {
                        worklist.addLast(current.moveTo(successor));
                    }
                }
            }
        }
        if (!worklist.isEmpty()) {
            budget.pathsLimited();
        }
    }

    private void enqueueCallTransitions(State current, Deque<State> worklist) {
        Collection<SootMethod> callees = icfg.getCalleesOfCallAt(current.node);
        Collection<Unit> returnSites = icfg.getReturnSitesOfCallAt(current.node);
        boolean enteredCallee = false;

        for (SootMethod callee : callees) {
            if (!callee.isConcrete() || !callee.hasActiveBody() || callee.isJavaLibraryMethod()) {
                continue;
            }
            for (Unit startPoint : icfg.getStartPointsOf(callee)) {
                Collection<Unit> continuations = returnSites.isEmpty()
                        ? Collections.singletonList(null) : returnSites;
                for (Unit returnSite : continuations) {
                    if (budget.enqueue(current.depth + 1, maxDepth)) {
                        worklist.addLast(current.call(startPoint, callee, returnSite));
                    }
                }
                enteredCallee = true;
            }
        }

        // External/phantom calls have no body. Continue at their return sites.
        if (!enteredCallee) {
            for (Unit returnSite : returnSites) {
                if (budget.enqueue(current.depth + 1, maxDepth)) {
                    worklist.addLast(current.moveTo(returnSite));
                }
            }
        }
    }

    public void runAnalysis(MethodContext entryMethod, MethodContext targetMethod) {
        SootMethod source = Scene.v().getMethod(entryMethod.getMethodSignature());
        SootMethod target = Scene.v().getMethod(targetMethod.getMethodSignature());
        List<Context> reachedContexts = inDynamicExtent(source, target);
        if (reachedContexts.isEmpty()) {
            System.out.println("The target method cannot be reached from the source method.");
            return;
        }
        System.out.println("The target method can be reached from the source method.");
        for (Context context : reachedContexts) {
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

    /** Immutable frames share their tails; recursion must not copy an entire stack per step. */
    private static final class Frame {
        final SootMethod method;
        final Unit returnSite;
        final Frame caller;
        final int hash;

        Frame(SootMethod method, Unit returnSite, Frame caller) {
            this.method = method;
            this.returnSite = returnSite;
            this.caller = caller;
            this.hash = Objects.hash(method, returnSite, caller);
        }

        @Override public int hashCode() {
            return hash;
        }

        @Override public boolean equals(Object obj) {
            if (!(obj instanceof Frame)) return false;
            Frame left = this, right = (Frame) obj;
            while (left != right) {
                if (left == null || right == null || left.hash != right.hash
                        || !left.method.equals(right.method) || !Objects.equals(left.returnSite, right.returnSite)) {
                    return false;
                }
                left = left.caller;
                right = right.caller;
            }
            return true;
        }
    }

    private static final class State {
        final Unit node;
        final State previous;
        final Frame frame;
        final int depth;

        private State(Unit node, State previous, Frame frame) {
            this.node = node;
            this.previous = previous;
            this.frame = frame;
            this.depth = previous == null ? 0 : previous.depth + 1;
        }

        private static State start(Unit node, SootMethod method) {
            return new State(node, null, new Frame(method, null, null));
        }

        private State moveTo(Unit next) {
            return new State(next, this, frame);
        }

        private State call(Unit calleeStart, SootMethod callee, Unit returnSite) {
            return new State(calleeStart, this, new Frame(callee, returnSite, frame));
        }

        private State returnTo(Unit returnSite) {
            return new State(returnSite, this, frame.caller);
        }

        private StateKey key() {
            return new StateKey(node, frame);
        }

        private Context toContext(SootMethod reachedMethod) {
            Deque<Unit> trace = new LinkedList<>();
            Deque<SootMethod> methods = new LinkedList<>();
            for (State step = this; step != null; step = step.previous) trace.addFirst(step.node);
            for (Frame f = frame; f != null; f = f.caller) methods.addFirst(f.method);
            Context context = new Context(node, trace, methods);
            context.setReachedMethod(reachedMethod);
            return context;
        }
    }

    private static final class StateKey {
        private final Unit node;
        private final Frame frame;

        private StateKey(Unit node, Frame frame) {
            this.node = node;
            this.frame = frame;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof StateKey)) {
                return false;
            }
            StateKey that = (StateKey) other;
            return Objects.equals(node, that.node)
                    && Objects.equals(frame, that.frame);
        }

        @Override
        public int hashCode() {
            return Objects.hash(node, frame);
        }
    }
}
