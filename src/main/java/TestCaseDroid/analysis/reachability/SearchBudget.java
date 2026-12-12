package TestCaseDroid.analysis.reachability;

import java.util.EnumSet;
import java.util.Set;

/** One budget per query, shared by all start points. Count queued states, not just hits. */
final class SearchBudget {
    enum Limit { DEPTH, PATHS, STATES }
    static final int MAX_STATES = 50_000;
    private int states;
    private final Set<Limit> limits = EnumSet.noneOf(Limit.class);

    void reset() {
        states = 0;
        limits.clear();
    }

    boolean enqueue(int depth, int maxDepth) {
        if (depth > maxDepth) {
            limits.add(Limit.DEPTH);
            return false;
        }
        if (states >= MAX_STATES) {
            limits.add(Limit.STATES);
            return false;
        }
        states++;
        return true;
    }

    void pathsLimited() {
        limits.add(Limit.PATHS);
    }

    Set<Limit> limits() {
        return limits;
    }
}
