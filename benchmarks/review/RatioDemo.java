package example;

/** Both runs use non-zero denominators. No network, input files, or external dependencies. */
public final class RatioDemo {
    public static void main(String[] args) {
        System.out.println(args.length == 0 ? normal() : skipped());
    }

    public static int normal() { return ratio(2, true); }
    public static int skipped() { return ratio(2, false); }

    private static int ratio(int divisor, boolean enabled) {
        if (!enabled) return 0;
        return 42 / divisor;
    }
}
