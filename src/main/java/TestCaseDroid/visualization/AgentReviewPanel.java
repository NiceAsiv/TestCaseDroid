package TestCaseDroid.visualization;

import TestCaseDroid.agent.MiniSweAgent;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer.ReachabilityResult;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;

import static TestCaseDroid.visualization.I18n.t;

/** No model call happens on selection, tab activation or startup. */
final class AgentReviewPanel extends JPanel {
    private final JTextArea preview = viewer();
    private final JTextArea review = viewer();
    private final JTextField model = new JTextField(GraphicsEnvironment.isHeadless() ? "" : System.getenv("MSWEA_MODEL_NAME"));
    private final JLabel evidenceTitle = new JLabel();
    private final JLabel answerTitle = new JLabel();
    private final JLabel status = new JLabel();
    private final JButton run = WorkbenchTheme.primaryButton("", null);
    private final JButton cancel = WorkbenchTheme.subtleButton("", null);
    private final JButton copy = WorkbenchTheme.subtleButton("", null);
    private final JButton paths = WorkbenchTheme.subtleButton("", null);
    private SwingWorker<String, Void> worker;
    private String packet = "";
    private int index;

    AgentReviewPanel(Runnable selectPaths) {
        super(new BorderLayout(0, 10));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel bar = new JPanel(new BorderLayout(10, 0));
        JLabel title = new JLabel("mini-swe-agent");
        title.setFont(WorkbenchTheme.uiFont(Font.BOLD, 15));
        bar.add(title, BorderLayout.WEST);
        bar.add(model, BorderLayout.CENTER);
        JPanel controls = new JPanel(new GridLayout(1, 2, 6, 0));
        controls.add(cancel);
        controls.add(run);
        bar.add(controls, BorderLayout.EAST);
        add(bar, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                column(evidenceTitle, preview, paths), column(answerTitle, review, copy));
        split.setResizeWeight(0.46);
        split.setDividerSize(10);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        paths.addActionListener(e -> selectPaths.run());
        cancel.addActionListener(e -> stop());
        run.addActionListener(e -> start());
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(review.getText()), null));
        setEvidence(null, 0);
    }

    private static JTextArea viewer() {
        JTextArea area = new JTextArea();
        area.setFont(WorkbenchTheme.codeFont(Font.PLAIN, 14));
        area.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        area.setTabSize(2);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        return area;
    }

    private static JPanel column(JLabel label, JTextArea area, JButton button) {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        JPanel top = new JPanel(new BorderLayout());
        top.add(label);
        top.add(button, BorderLayout.EAST);
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(area));
        panel.setPreferredSize(new Dimension(320, 420));
        panel.setMinimumSize(new Dimension(220, 160));
        return panel;
    }

    void localize() {
        WorkbenchTheme.stylePrimaryButton(run);
        WorkbenchTheme.applyPlaceholder(model, t("模型  provider/model", "Model  provider/model"));
        run.setText(t("发送证据并复核", "Send for review"));
        cancel.setText(t("停止", "Stop"));
        copy.setText(t("复制结果", "Copy"));
        paths.setText(t("选择路径", "Select path"));
        evidenceTitle.setText(t("发送预览", "Evidence") + (index > 0 ? "  #" + index : ""));
        answerTitle.setText(t("AI 复核意见", "AI review"));
        if (worker == null) {
            status.setText(t("仅在点击发送后向所选模型提供左侧证据，可能产生费用。需要 Python 与 mini-swe-agent 2.4.6。",
                    "Sending the preview to this model may incur costs. Requires Python and mini-swe-agent 2.4.6."));
        }
        if (packet.isEmpty()) {
            preview.setText(t("先在「可达性」中运行搜索。选中一条路径后，可在这里检查即将发送的签名、行号和语句。",
                    "Run a reachability search and select a path to preview signatures, lines and statements here."));
        }
        if (!copy.isEnabled() && worker == null) {
            review.setText(t("复核内容包括参数来源、路径证据、分析局限和验证建议。\n\n"
                            + "模型只能查询左侧证据，不能执行终端命令。请先检查语句中是否包含敏感信息。",
                    "Review argument origins, path evidence, limitations and verification steps.\n\n"
                            + "The agent has no shell. Check the preview for sensitive literals before sending."));
        }
    }

    void setEvidence(ReachabilityResult result, int pathIndex) {
        String next = result == null ? "" : ReachabilityReport.agentInput(result, pathIndex);
        if (result != null && next.equals(packet)) return;
        stop();
        index = pathIndex;
        packet = next;
        preview.setText(packet);
        preview.setCaretPosition(0);
        copy.setEnabled(false);
        localize();
        refreshButtons();
    }

    private void refreshButtons() {
        boolean large = packet.getBytes(StandardCharsets.UTF_8).length > MiniSweAgent.MAX_BYTES;
        run.setEnabled(worker == null && !packet.isEmpty() && !large);
        if (large) status.setText(t("证据超过 48 KiB，请选择较短路径。", "Over 48 KiB. Choose a shorter path."));
        model.setEnabled(worker == null);
        cancel.setEnabled(worker != null);
    }

    void stop() {
        if (worker == null) return;
        worker.cancel(true);
        worker = null;
        refreshButtons();
        status.setText(t("已停止本次复核", "Review stopped"));
    }

    private void start() {
        final String selectedModel = model.getText().trim();
        if (selectedModel.isEmpty()) {
            status.setText(t("请填写模型名称，例如 provider/model", "Specify a provider/model first."));
            model.requestFocusInWindow();
            return;
        }
        final String evidence = packet;
        final boolean chinese = I18n.isZh();
        copy.setEnabled(false);
        review.setText("");
        status.setText(t("正在复核选中证据，最长等待 120 秒…", "Reviewing selected evidence, timeout 120s…"));
        worker = new SwingWorker<>() {
            @Override protected String doInBackground() throws Exception {
                return MiniSweAgent.review(selectedModel, evidence, chinese);
            }

            @Override protected void done() {
                if (worker != this) return;
                worker = null;
                refreshButtons();
                try {
                    review.setText(get());
                    review.setCaretPosition(0);
                    copy.setEnabled(true);
                    status.setText(selectedModel + t("  ·  请结合原始证据核对结论", "  ·  Verify against the evidence"));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    status.setText(t("复核失败，静态结果已保留", "Review failed. Static evidence retained."));
                    review.setText(ex.getCause().getMessage());
                }
            }
        };
        refreshButtons();
        worker.execute();
    }
}
