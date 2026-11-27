package TestCaseDroid.visualization;

import TestCaseDroid.analysis.report.CallGraphSnapshot;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Desktop launcher for the modern FlatLaf Swing static analysis workbench.
 */
public final class CallGraphVisualizer {
    private CallGraphVisualizer() {
    }

    public static void open(CallGraphSnapshot snapshot) {
        openWorkbench(snapshot);
    }

    public static void openWorkbench(String initialClassPath) {
        SwingUtilities.invokeLater(() -> {
            WorkbenchTheme.install(WorkbenchTheme.isDark());
            CallGraphLaunchFrame frame = new CallGraphLaunchFrame(initialClassPath, null);
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setVisible(true);
        });
    }

    public static void openWorkbench(CallGraphSnapshot snapshot) {
        SwingUtilities.invokeLater(() -> {
            WorkbenchTheme.install(WorkbenchTheme.isDark());
            String path = snapshot == null ? null : snapshot.getMetadata().getClassPath();
            CallGraphLaunchFrame frame = new CallGraphLaunchFrame(path, snapshot);
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setVisible(true);
        });
    }
}
