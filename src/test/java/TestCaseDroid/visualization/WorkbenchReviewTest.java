package TestCaseDroid.visualization;

import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.*;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class WorkbenchReviewTest {
    @Test
    void standaloneExamplesHaveResolvableEndpoints() throws Exception {
        var index = WorkspaceScanner.scan(ExampleWorkspace.open().toString());
        for (var preset : WorkspaceScanner.builtInPresets()) {
            assertTrue(index.getMethods().stream().anyMatch(m ->
                    m.getSignature().equals(preset.getSourceMethodSignature())), preset.getTitle());
            assertTrue(index.getMethods().stream().anyMatch(m ->
                    m.getSignature().equals(preset.getTargetMethodSignature())), preset.getTitle());
        }
    }

    @Test
    void fontIncludesChineseAndCodeGlyphs() {
        Font font = WorkbenchTheme.uiFont(Font.PLAIN, 13);
        assertTrue(font.getFamily().contains("OPPO"), font.toString());
        assertEquals(-1, font.canDisplayUpTo("可达性 目标方法 foo(String)"));
    }

    @Test
    void selectionAndGraphSearchFollowTheChosenPathAndEditsInvalidateIt() throws Exception {
        String entry = "<example.Run: void start()>";
        String mid = "<example.Run: void dispatch()>";
        String target = "<example.Run: void finish()>";
        var chain = List.of(entry, mid, target);
        var result = new ReachabilityResult(Mode.CG, entry, target, "CHA", List.of(
                new WitnessPath(1, List.of(entry, target), List.of("first"), "one"),
                new WitnessPath(2, chain, List.of("second"), "two")), 5);
        SwingUtilities.invokeAndWait(() -> {
            I18n.setLang(I18n.Lang.ZH);
            StaticAnalysisWorkbenchPanel panel = new StaticAnalysisWorkbenchPanel();
            panel.setSize(1024, 650);
            panel.selectStudioTab(1);
            panel.loadReachabilityResult(result);
            JTable table = components(panel, JTable.class).filter(t -> t.getColumnCount() == 4)
                    .findFirst().orElseThrow();
            panel.selectWitnessPath(2);
            I18n.toggleLang();
            assertEquals(1, table.getSelectedRow());
            var review = components(panel, AgentReviewPanel.class).findFirst().orElseThrow();
            assertTrue(components(review, JTextArea.class).anyMatch(a -> a.getText().contains("second")));
            JButton show = components(panel, JButton.class).filter(b -> "Show on graph".equals(b.getText()))
                    .findFirst().orElseThrow();
            show.doClick(0);
            assertEquals(chain, panel.getCanvas().getHighlightedPath());
            panel.getCanvas().setSearchText("dispatch");
            panel.getCanvas().selectNextMatch();
            assertEquals(mid, panel.getCanvas().getSelectedNodeId());
            components(panel, JTextField.class).filter(f -> f.getText().equals(target))
                    .findFirst().orElseThrow().setText("");
            assertEquals(0, table.getRowCount());
            assertFalse(show.isEnabled());
            assertTrue(components(review, JTextArea.class).noneMatch(a -> a.getText().contains("second")));
            assertTrue(panel.getCanvas().getHighlightedPath().isEmpty());
            I18n.setLang(I18n.Lang.ZH);
        });
    }

    private static <T> Stream<T> components(Component root, Class<T> type) {
        Stream<Component> all = Stream.of(root);
        Stream<T> here = all.filter(type::isInstance).map(type::cast);
        if (!(root instanceof Container)) return here;
        return Stream.concat(here, Stream.of(((Container) root).getComponents()).flatMap(c -> components(c, type)));
    }
}
