package TestCaseDroid.analysis.dataflow;

import soot.Local;
import soot.Unit;
import soot.Value;
import soot.ValueBox;
import soot.toolkits.graph.DirectedGraph;
import soot.toolkits.scalar.BackwardFlowAnalysis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Backward dataflow analysis computing the set of {@link Local} variables that
 * are live before and after each Jimple {@link Unit}.
 *
 * <p>Recall that in Soot's {@link BackwardFlowAnalysis}, {@code flowThrough(in, u, out)}
 * receives {@code in = liveAfter(u)} and computes {@code out = liveBefore(u)} via
 * {@code (liveAfter(u) - kill(u)) U gen(u)}.</p>
 */
public class LiveVariableAnalysis extends BackwardFlowAnalysis<Unit, Set<Local>> {

    public LiveVariableAnalysis(DirectedGraph<Unit> graph) {
        super(graph);
        doAnalysis();
    }

    @Override
    protected void flowThrough(Set<Local> liveAfter, Unit unit, Set<Local> liveBefore) {
        liveBefore.clear();
        liveBefore.addAll(liveAfter);

        for (ValueBox defBox : unit.getDefBoxes()) {
            Value value = defBox.getValue();
            if (value instanceof Local) {
                liveBefore.remove((Local) value);
            }
        }
        for (ValueBox useBox : unit.getUseBoxes()) {
            Value value = useBox.getValue();
            if (value instanceof Local) {
                liveBefore.add((Local) value);
            }
        }
    }

    @Override
    protected Set<Local> newInitialFlow() {
        return new LinkedHashSet<>();
    }

    @Override
    protected Set<Local> entryInitialFlow() {
        return new LinkedHashSet<>();
    }

    @Override
    protected void merge(Set<Local> in1, Set<Local> in2, Set<Local> out) {
        out.clear();
        out.addAll(in1);
        out.addAll(in2);
    }

    @Override
    protected void copy(Set<Local> source, Set<Local> dest) {
        dest.clear();
        dest.addAll(source);
    }

    public List<String> getLiveBeforeNames(Unit unit) {
        return sortedNames(getFlowBefore(unit));
    }

    public List<String> getLiveAfterNames(Unit unit) {
        return sortedNames(getFlowAfter(unit));
    }

    private static List<String> sortedNames(Set<Local> locals) {
        if (locals == null || locals.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> names = new ArrayList<>(locals.size());
        for (Local local : locals) {
            names.add(local.getName());
        }
        Collections.sort(names);
        return names;
    }
}
