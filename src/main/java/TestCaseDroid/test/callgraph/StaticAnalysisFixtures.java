package TestCaseDroid.test.callgraph;

/**
 * Rich static-analysis fixtures exercising polymorphism (CHA vs Spark/RTA),
 * non-static instance entry points, AssignStmt invocations, intra-procedural
 * live variables / reaching definitions / dead stores, compile-time constants,
 * and multi-entry unknown-source sink reachability.
 */
public class StaticAnalysisFixtures implements Runnable {
    public static final String FIXTURE_VERSION = "1.5.0";
    public static final int MAX_RETRIES = 3;
    private static String runtimeBanner = "banner";
    private String stateLabel = "ready";

    @Override
    public void run() {
        instanceHelper();
    }

    /** Non-static entry method with a reference parameter to test Spark harness. */
    public void instanceEntry(WorkerImpl worker) {
        this.instanceHelper();
        worker.performTask();
    }

    private void instanceHelper() {
        instanceSink();
    }

    public static void instanceSink() {
        // reached from non-static instanceEntry
    }

    public interface Worker {
        void performTask();
    }

    public static class WorkerImpl implements Worker {
        @Override
        public void performTask() {
            workerImplSink();
        }
    }

    public static class UnusedWorkerImpl implements Worker {
        @Override
        public void performTask() {
            unusedWorkerSink();
        }
    }

    public static void workerImplSink() {
    }

    public static void unusedWorkerSink() {
    }

    /** Interprocedural factory dispatch where CHA includes UnusedWorkerImpl while Spark/RTA prune it. */
    public static void polymorphicDispatchEntry() {
        Worker worker = createWorker();
        worker.performTask();
    }

    private static Worker createWorker() {
        return new WorkerImpl();
    }

    /** AssignStmt invocation test: return value captured in local variable. */
    public static int invoiceEntry(int unitPrice, int quantity) {
        int subtotal = computeSubtotal(unitPrice, quantity);
        int tax = computeTax(subtotal);
        return subtotal + tax;
    }

    private static int computeSubtotal(int price, int qty) {
        return price * qty;
    }

    private static int computeTax(int amount) {
        return amount / 10;
    }

    /** Dataflow fixture with branching reaching definitions, loop liveness, and dead stores. */
    public static int dataflowTarget(int input) {
        String deadLocal = runtimeBanner; // dead local store: read from field and never used
        int base;
        if (input > 10) {
            base = input * 2;
        } else {
            base = input + 5;
        }
        int acc = base;
        for (int i = 0; i < 3; i++) {
            acc += i;
        }
        return acc;
    }

    // Unknown-source multi-entry -> sink scenario
    public static void httpControllerEntry(String query) {
        serviceDispatch(query);
    }

    public static void scheduledJobEntry() {
        dangerSqlSink("SELECT 1");
    }

    private static void serviceDispatch(String q) {
        dangerSqlSink(q);
    }

    public static void dangerSqlSink(String sql) {
        // target sink for unknown-source impact analysis
    }

    public static void isolatedDeadSink() {
        // nobody calls this method
    }
}
