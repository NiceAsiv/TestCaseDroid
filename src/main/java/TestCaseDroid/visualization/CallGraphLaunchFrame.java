package TestCaseDroid.visualization;

import TestCaseDroid.analysis.report.CallGraphSnapshot;

import javax.swing.JFrame;
import java.awt.Dimension;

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
        setMinimumSize(new Dimension(1120, 720));
        setSize(1520, 920);
        setLocationByPlatform(true);
        setContentPane(new StaticAnalysisWorkbenchPanel(initialClassPath, initialSnapshot));
        I18n.addListener(() -> setTitle(titleForCurrentLang()));
    }

    private static String titleForCurrentLang() {
        return I18n.t(
                "TestCaseDroid Studio — Soot 4.7.1 Java 静态分析工作台",
                "TestCaseDroid Studio — Soot 4.7.1 Static Analysis Workbench");
    }
}
