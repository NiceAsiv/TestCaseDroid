package TestCaseDroid.analysis.dataflow;

import lombok.Getter;
import soot.Local;
import soot.Unit;
import soot.Value;
import soot.ValueBox;
import soot.toolkits.graph.DirectedGraph;
import soot.toolkits.scalar.ForwardFlowAnalysis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Forward intra-procedural Reaching Definitions analysis over Jimple {@link Unit}s,
 * along with exact Def-Use resolution and unused/dead local definition detection.
 */
public class ReachingDefinitionsAnalysis extends ForwardFlowAnalysis<Unit, Set<ReachingDefinitionsAnalysis.DefinitionSite>> {

    private final Map<Unit, Integer> unitIndices;

    public ReachingDefinitionsAnalysis(DirectedGraph<Unit> graph, Map<Unit, Integer> unitIndices) {
        super(graph);
        this.unitIndices = unitIndices == null ? new IdentityHashMap<>() : unitIndices;
        doAnalysis();
    }

    @Override
    protected void flowThrough(Set<DefinitionSite> in, Unit unit, Set<DefinitionSite> out) {
        out.clear();
        out.addAll(in);

        Set<Local> killedLocals = definedLocals(unit);
        if (!killedLocals.isEmpty()) {
            out.removeIf(def -> killedLocals.contains(def.getLocal()));
            int idx = unitIndices.getOrDefault(unit, -1);
            int line = unit.getJavaSourceStartLineNumber();
            for (Local defined : killedLocals) {
                out.add(new DefinitionSite(defined, unit, idx, line));
            }
        }
    }

    @Override
    protected Set<DefinitionSite> newInitialFlow() {
        return new LinkedHashSet<>();
    }

    @Override
    protected Set<DefinitionSite> entryInitialFlow() {
        return new LinkedHashSet<>();
    }

    @Override
    protected void merge(Set<DefinitionSite> in1, Set<DefinitionSite> in2, Set<DefinitionSite> out) {
        out.clear();
        out.addAll(in1);
        out.addAll(in2);
    }

    @Override
    protected void copy(Set<DefinitionSite> source, Set<DefinitionSite> dest) {
        dest.clear();
        dest.addAll(source);
    }

    public List<DefinitionSite> getReachingDefsBefore(Unit unit) {
        List<DefinitionSite> list = new ArrayList<>(getFlowBefore(unit));
        list.sort(Comparator.comparing((DefinitionSite d) -> d.getLocal().getName())
                .thenComparingInt(DefinitionSite::getStatementIndex));
        return list;
    }

    /**
     * Resolves every {@link Local} read by {@code unit} to the definitions reaching it.
     */
    public List<String> resolveDefUseLinks(Unit unit) {
        Set<Local> uses = usedLocals(unit);
        if (uses.isEmpty()) {
            return Collections.emptyList();
        }
        Set<DefinitionSite> reaching = getFlowBefore(unit);
        List<String> links = new ArrayList<>();
        List<Local> sortedUses = new ArrayList<>(uses);
        sortedUses.sort(Comparator.comparing(Local::getName));

        for (Local used : sortedUses) {
            List<String> origins = new ArrayList<>();
            for (DefinitionSite site : reaching) {
                if (site.getLocal().equals(used)) {
                    String origin = "#" + site.getStatementIndex()
                            + (site.getSourceLine() > 0 ? " (L" + site.getSourceLine() + ")" : "");
                    origins.add(origin);
                }
            }
            if (!origins.isEmpty()) {
                links.add(used.getName() + " <- " + String.join(", ", origins));
            }
        }
        return links;
    }

    public static Set<Local> definedLocals(Unit unit) {
        Set<Local> defs = new LinkedHashSet<>();
        for (ValueBox box : unit.getDefBoxes()) {
            Value v = box.getValue();
            if (v instanceof Local) {
                defs.add((Local) v);
            }
        }
        return defs;
    }

    public static Set<Local> usedLocals(Unit unit) {
        Set<Local> uses = new LinkedHashSet<>();
        for (ValueBox box : unit.getUseBoxes()) {
            Value v = box.getValue();
            if (v instanceof Local) {
                uses.add((Local) v);
            }
        }
        return uses;
    }

    @Getter
    public static final class DefinitionSite {
        private final Local local;
        private final Unit unit;
        private final int statementIndex;
        private final int sourceLine;

        public DefinitionSite(Local local, Unit unit, int statementIndex, int sourceLine) {
            this.local = local;
            this.unit = unit;
            this.statementIndex = statementIndex;
            this.sourceLine = sourceLine;
        }

        public String formatCompact() {
            return local.getName() + "@#" + statementIndex
                    + (sourceLine > 0 ? "(L" + sourceLine + ")" : "");
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof DefinitionSite)) {
                return false;
            }
            DefinitionSite that = (DefinitionSite) o;
            return statementIndex == that.statementIndex
                    && Objects.equals(local, that.local)
                    && unit == that.unit;
        }

        @Override
        public int hashCode() {
            return Objects.hash(local, System.identityHashCode(unit), statementIndex);
        }
    }
}
