package TestCaseDroid.analysis.reachability;

import soot.Local;
import soot.SootMethod;
import soot.Unit;
import soot.Value;
import soot.jimple.CastExpr;
import soot.jimple.Constant;
import soot.jimple.DefinitionStmt;
import soot.jimple.ParameterRef;
import soot.jimple.Stmt;
import soot.toolkits.graph.ExceptionalUnitGraph;
import soot.toolkits.scalar.SimpleLocalDefs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Conservative origin of each sink argument along a specific sequence of invocation sites. */
final class ArgumentEvidence {
    private final Map<SootMethod, SimpleLocalDefs> definitions = new HashMap<>();

    List<String> trace(List<SootMethod> chain, List<Unit> sites) {
        if (chain.size() < 2 || sites.size() != chain.size() - 1) {
            return Collections.emptyList();
        }
        List<String> origins = new ArrayList<>();
        for (int i = 0; i < chain.get(0).getParameterCount(); i++) {
            origins.add("ENTRY_PARAMETER[" + i + "]");
        }
        for (int i = 0; i < sites.size(); i++) {
            Unit site = sites.get(i);
            SootMethod caller = chain.get(i);
            SootMethod callee = chain.get(i + 1);
            List<String> next = new ArrayList<>();
            if (site instanceof Stmt && ((Stmt) site).containsInvokeExpr()
                    && ((Stmt) site).getInvokeExpr().getArgCount() == callee.getParameterCount()
                    && ((Stmt) site).getInvokeExpr().getMethodRef().getName().equals(callee.getName())) {
                for (Value value : ((Stmt) site).getInvokeExpr().getArgs()) {
                    next.add(resolve(caller, value, site, origins));
                }
            } else {
                next.addAll(Collections.nCopies(callee.getParameterCount(), "UNKNOWN"));
            }
            origins = next;
        }
        return origins;
    }

    private String resolve(SootMethod method, Value value, Unit use, List<String> params) {
        // Stop at merges, transformations, fields and return values. A call path alone
        // does not justify claiming a taint flow or that input is externally controlled.
        for (int step = 0; step < 32; step++) {
            if (value instanceof Constant) return "CONSTANT";
            if (value instanceof ParameterRef) {
                int i = ((ParameterRef) value).getIndex();
                return i < params.size() ? params.get(i) : "UNKNOWN";
            }
            if (value instanceof CastExpr) {
                value = ((CastExpr) value).getOp();
                continue;
            }
            if (!(value instanceof Local) || !method.hasActiveBody()) break;
            SimpleLocalDefs defs = definitions.computeIfAbsent(method,
                    m -> new SimpleLocalDefs(new ExceptionalUnitGraph(m.getActiveBody())));
            List<Unit> candidates = defs.getDefsOfAt((Local) value, use);
            if (candidates.size() != 1 || !(candidates.get(0) instanceof DefinitionStmt)) break;
            use = candidates.get(0);
            value = ((DefinitionStmt) use).getRightOp();
        }
        return "UNKNOWN";
    }
}
