package TestCaseDroid.analysis.reachability;

import lombok.Getter;
import soot.*;
import soot.jimple.*;
import soot.toolkits.graph.BriefUnitGraph;
import soot.toolkits.graph.ExceptionalUnitGraph;
import soot.toolkits.scalar.SimpleLocalDefs;

import java.util.*;

/**
 * Check one explicitly supplied maintenance advisory (target method + source line + precondition).
 * No site discovery. A match is evidence about an operand, not a vulnerability verdict.
 */
@Getter
public final class KnownSite {
    public enum Condition { NULL, ZERO }
    public enum Status { MATCH, CONTRADICTED, GUARDED, UNKNOWN }

    @Getter
    public static final class Check {
        private final Condition condition;
        private final int line;
        private final Status status;
        private final String reason;

        private Check(KnownSite site, Status status, String reason) {
            this.condition = site.condition;
            this.line = site.line;
            this.status = status;
            this.reason = reason;
        }
    }

    private final int line;
    private final Condition condition;

    public KnownSite(int line, String condition) {
        if (line <= 0 || condition == null) throw new IllegalArgumentException("Specify a positive line and NULL or ZERO");
        this.line = line;
        this.condition = Condition.valueOf(condition.trim().toUpperCase(Locale.ROOT));
    }

    private enum Fact { NULL, NON_NULL, ZERO, NON_ZERO, BOXED_ZERO, BOXED_NON_ZERO, UNKNOWN }

    /** Aggregate only within the requested bounds. A positive witness survives truncation. */
    public static String summarize(UnifiedReachabilityAnalyzer.ReachabilityResult result) {
        if (result.getKnownSite() == null) throw new IllegalArgumentException("No known site supplied");
        boolean uncertain = !result.getLimits().isEmpty();
        for (var path : result.getPaths()) {
            if (path.getSiteCheck().status == Status.MATCH) return "MATCH";
            if (path.getSiteCheck().status == Status.UNKNOWN) uncertain = true;
        }
        if (uncertain) return "INCONCLUSIVE";
        return result.getPaths().isEmpty() ? "NO_PATH_IN_SCOPE" : "EXCLUDED_ON_PATHS";
    }

    Check evaluate(List<SootMethod> chain, List<Unit> sites) {
        SootMethod target = chain.get(chain.size() - 1);
        if (!target.hasActiveBody()) return unknown("NO_BODY");
        if (!target.getActiveBody().getTraps().isEmpty()) return unknown("EXCEPTION_FLOW");
        Unit operation = null;
        Value operand = null;
        for (Unit u : target.getActiveBody().getUnits()) {
            if (u.getJavaSourceStartLineNumber() != line) continue;
            Value candidate = operand(u);
            if (candidate == null) continue;
            if (operation != null) return unknown("AMBIGUOUS_LINE");
            operation = u;
            operand = candidate;
        }
        if (operation == null) return unknown("NO_MATCHING_OPERATION_ON_LINE");

        Map<SootMethod, SimpleLocalDefs> defs = new HashMap<>();
        List<Fact> args = List.of();
        for (int i = 0; i < sites.size(); i++) {
            Unit u = sites.get(i);
            if (!(u instanceof Stmt) || !((Stmt) u).containsInvokeExpr()) return unknown("AMBIGUOUS_CALL");
            InvokeExpr invoke = ((Stmt) u).getInvokeExpr();
            if (!invoke.getMethodRef().getSubSignature().toString().equals(chain.get(i+1).getSubSignature()))
                return unknown("IMPLICIT_CALL");
            List<Fact> next = new ArrayList<>();
            for (Value v : invoke.getArgs()) next.add(resolve(chain.get(i), v, u, args, defs));
            args = next;
        }
        Fact fact = resolve(target, operand, operation, args, defs);
        if (fact == Fact.UNKNOWN) return unknown("UNRESOLVED_OPERAND");
        if (condition == Condition.NULL && (fact == Fact.BOXED_ZERO || fact == Fact.BOXED_NON_ZERO))
            fact = Fact.NON_NULL;
        if (condition == Condition.NULL && fact == Fact.NON_NULL || condition == Condition.ZERO && fact == Fact.NON_ZERO)
            return new Check(this, Status.CONTRADICTED, fact.name());
        if (fact != (condition == Condition.NULL ? Fact.NULL : Fact.ZERO)) return unknown("TYPE_MISMATCH");
        if (!canVisit(target, operation, args, defs))
            return new Check(this, Status.GUARDED, "BRANCH_EXCLUDES_LINE");
        return new Check(this, Status.MATCH, fact.name());
    }

    private Check unknown(String reason) {
        return new Check(this, Status.UNKNOWN, reason);
    }

    private Value operand(Unit unit) {
        if (condition == Condition.NULL && unit instanceof Stmt && ((Stmt) unit).containsInvokeExpr()) {
            InvokeExpr expr = ((Stmt) unit).getInvokeExpr();
            if (expr instanceof InstanceInvokeExpr && !expr.getMethodRef().getName().equals("<init>"))
                return ((InstanceInvokeExpr) expr).getBase();
        }
        if (!(unit instanceof DefinitionStmt)) return null;
        Value rhs = ((DefinitionStmt) unit).getRightOp();
        if (condition == Condition.NULL && rhs instanceof LengthExpr) return ((LengthExpr) rhs).getOp();
        if (condition == Condition.ZERO && (rhs instanceof DivExpr || rhs instanceof RemExpr)
                && rhs.getType() instanceof IntType) return ((BinopExpr) rhs).getOp2();
        return null;
    }

    private static Fact resolve(SootMethod method, Value value, Unit use, List<Fact> args,
                                Map<SootMethod, SimpleLocalDefs> defs) {
        return resolve(method, value, use, args, defs, 32);
    }

    private static Fact resolve(SootMethod method, Value value, Unit use, List<Fact> args,
                                Map<SootMethod, SimpleLocalDefs> defs, int budget) {
        while (budget-- > 0) {
            if (value instanceof NullConstant) return Fact.NULL;
            if (value instanceof IntConstant) return ((IntConstant) value).value == 0 ? Fact.ZERO : Fact.NON_ZERO;
            if (value instanceof StringConstant || value instanceof AnyNewExpr || value instanceof ThisRef)
                return Fact.NON_NULL;
            if (value instanceof ParameterRef) {
                int index = ((ParameterRef) value).getIndex();
                return index < args.size() ? args.get(index) : Fact.UNKNOWN;
            }
            if (value instanceof CastExpr && value.getType() instanceof RefLikeType) {
                value = ((CastExpr) value).getOp();
                continue;
            }
            if (value instanceof StaticInvokeExpr && ((StaticInvokeExpr) value).getMethodRef().getSignature()
                    .equals("<java.lang.Integer: java.lang.Integer valueOf(int)>")) {
                Fact n = resolve(method, ((InvokeExpr) value).getArg(0), use, args, defs, budget);
                return n == Fact.ZERO ? Fact.BOXED_ZERO : n == Fact.NON_ZERO ? Fact.BOXED_NON_ZERO : Fact.NON_NULL;
            }
            if (value instanceof InstanceInvokeExpr && ((InvokeExpr) value).getMethodRef().getSignature()
                    .equals("<java.lang.Integer: int intValue()>")) {
                Fact boxed = resolve(method, ((InstanceInvokeExpr) value).getBase(), use, args, defs, budget);
                return boxed == Fact.BOXED_ZERO ? Fact.ZERO : boxed == Fact.BOXED_NON_ZERO ? Fact.NON_ZERO : Fact.UNKNOWN;
            }
            if (!(value instanceof Local) || !method.hasActiveBody()) return Fact.UNKNOWN;
            List<Unit> candidates = defs.computeIfAbsent(method,
                    m -> new SimpleLocalDefs(new ExceptionalUnitGraph(m.getActiveBody())))
                    .getDefsOfAt((Local) value, use);
            if (candidates.size() != 1 || !(candidates.get(0) instanceof DefinitionStmt)) return Fact.UNKNOWN;
            use = candidates.get(0);
            value = ((DefinitionStmt) use).getRightOp();
        }
        return Fact.UNKNOWN;
    }

    private static boolean canVisit(SootMethod method, Unit goal, List<Fact> args,
                                    Map<SootMethod, SimpleLocalDefs> defs) {
        BriefUnitGraph graph = new BriefUnitGraph(method.getActiveBody());
        Deque<Unit> todo = new ArrayDeque<>();
        todo.add(method.getActiveBody().getUnits().getFirst());
        Set<Unit> seen = new HashSet<>();
        while (!todo.isEmpty()) {
            Unit u = todo.removeFirst();
            if (u == goal) return true;
            if (!seen.add(u)) continue;
            if (u instanceof IfStmt) {
                IfStmt branch = (IfStmt) u;
                Value condition = branch.getCondition();
                if (condition instanceof EqExpr || condition instanceof NeExpr) {
                    BinopExpr cmp = (BinopExpr) condition;
                    Fact a = resolve(method, cmp.getOp1(), u, args, defs);
                    Fact b = resolve(method, cmp.getOp2(), u, args, defs);
                    Boolean equal = equal(a, b);
                    if (equal != null) {
                        Unit next = equal == (cmp instanceof EqExpr) ? branch.getTarget() :
                                method.getActiveBody().getUnits().getSuccOf(u);
                        if (next != null) todo.add(next);
                        continue;
                    }
                }
            }
            todo.addAll(graph.getSuccsOf(u));
        }
        return false;
    }

    private static Boolean equal(Fact a, Fact b) {
        if (a == Fact.UNKNOWN || b == Fact.UNKNOWN) return null;
        if (a == Fact.NULL || b == Fact.NULL) return a == b;
        if (a == Fact.ZERO || b == Fact.ZERO) return a == b;
        return null; // Two nonzero values need not be equal.
    }
}
