package TestCaseDroid.visualization;

import TestCaseDroid.analysis.report.CallGraphSnapshot;

import javax.swing.JFrame;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;

/**
 * Main desktop window hosting the {@link StaticAnalysisWorkbenchPanel}.
 */
final class CallGraphLaunchFrame extends JFrame {

    CallGraphLaunchFrame() {
        this(null, null);
    }

    CallGraphLaunchFrame(String initialClassPath, CallGraphSnapshot initialSnapshot) {
        super(titleForCurrentLang());
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(1024, screen.width), Math.min(650, screen.height)));
        setSize(Math.min(1520, screen.width), Math.min(920, screen.height));
        setLocationByPlatform(true);
        setContentPane(new StaticAnalysisWorkbenchPanel(initialClassPath, initialSnapshot));
        Runnable languageListener = () -> setTitle(titleForCurrentLang());
        I18n.addListener(languageListener);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                I18n.removeListener(languageListener);
            }
        });
    }

    private static String titleForCurrentLang() {
        return I18n.t(
                "TestCaseDroid Studio — Soot 4.7.1 Java 静态分析工作台",
                "TestCaseDroid Studio — Soot 4.7.1 Static Analysis Workbench");
    }
}
