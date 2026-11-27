package TestCaseDroid.visualization;

import TestCaseDroid.TestCaseDroidApplication;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Dedicated entry point for the GUI edition JARs.
 *
 * <p>With no arguments it opens the full modern FlatLaf Static Analysis Workbench.
 * When CLI arguments are supplied, {@code --visualize} is added automatically.</p>
 */
public final class CallGraphGuiApplication {
    private CallGraphGuiApplication() {
    }

    public static void main(String[] args) {
        normalizeWindowsConsoleEncoding();
        if (args != null && args.length > 0) {
            TestCaseDroidApplication.main(withVisualization(args));
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("Error: The GUI edition requires a desktop display. "
                    + "Use the CLI edition for headless environments.");
            return;
        }
        SwingUtilities.invokeLater(() -> {
            WorkbenchTheme.install(false);
            CallGraphLaunchFrame frame = new CallGraphLaunchFrame();
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setVisible(true);
        });
    }

    public static void normalizeWindowsConsoleEncoding() {
        for (String prop : new String[]{"sun.stdout.encoding", "sun.stderr.encoding"}) {
            String val = System.getProperty(prop);
            if (val != null && "cp65001".equalsIgnoreCase(val.trim())) {
                System.setProperty(prop, "UTF-8");
            }
        }
    }

    static String[] withVisualization(String[] args) {
        List<String> values = new ArrayList<>(Arrays.asList(args));
        if (!values.contains("--visualize") && !values.contains("-viz")
                && !values.contains("--help") && !values.contains("-h")) {
            values.add("--visualize");
        }
        return values.toArray(new String[0]);
    }
}
