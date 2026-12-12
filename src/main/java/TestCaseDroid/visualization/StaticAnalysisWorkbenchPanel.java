package TestCaseDroid.visualization;

import TestCaseDroid.analysis.dataflow.DataFlowAnalyzer;
import TestCaseDroid.analysis.info.ClassInfo;
import TestCaseDroid.analysis.info.ClassInfoExtractor;
import TestCaseDroid.analysis.info.SignatureSearch;
import TestCaseDroid.analysis.info.WorkspaceScanner;
import TestCaseDroid.analysis.reachability.UnifiedReachabilityAnalyzer;
import TestCaseDroid.analysis.reachability.ReachabilityReport;
import TestCaseDroid.analysis.report.CallGraphAnalysisOptions;
import TestCaseDroid.analysis.report.CallGraphAnalyzer;
import TestCaseDroid.analysis.report.CallGraphDetailLevel;
import TestCaseDroid.analysis.report.CallGraphGranularity;
import TestCaseDroid.analysis.report.CallGraphReportExporter;
import TestCaseDroid.analysis.report.CallGraphSnapshot;
import TestCaseDroid.analysis.report.ControlFlowGraphAnalyzer;
import TestCaseDroid.analysis.report.GraphView;
import TestCaseDroid.analysis.report.GraphViewBuilder;
import TestCaseDroid.analysis.report.InterproceduralCfgAnalyzer;
import TestCaseDroid.config.ClasspathResolver;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * Modern, smear-free, live-bilingual (简体中文 / English) Swing Static Analysis
 * Workbench for TestCaseDroid Studio.
 */
public final class StaticAnalysisWorkbenchPanel extends JPanel {

    public enum StudioGraphMode {
        CALL_GRAPH,
        CFG_UNIT,
        CFG_BLOCK,
        ICFG
    }

    // Header Components (2-Row Spacious Header)
    private final JLabel brandTitleLabel = new JLabel();
    private final JLabel algHeaderLabel = new JLabel();
    private final JComboBox<String> algorithmCombo =
            new JComboBox<>(new String[]{"CHA", "RTA", "VTA", "Spark"});
    private final JButton runPrimaryBtn;
    private final JButton langToggleBtn;
    private final JButton themeToggleBtn;

    private final JLabel pathHeaderLabel = new JLabel();
    private final JTextField workspacePathField = new JTextField("target/classes");
    private final JButton browseBtn;
    private final JButton scanBtn;
    private final JLabel presetHeaderLabel = new JLabel();
    private final JComboBox<WorkspaceScanner.PresetCase> presetCombo = new JComboBox<>();

    // Left Explorer & Scope Controls (Split cleanly so nothing ever clips)
    private final JLabel explorerSectionLabel = new JLabel();
    private final JTextField treeFilterField = new JTextField();
    private final DefaultMutableTreeNode treeRoot = new DefaultMutableTreeNode("Workspace");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(treeRoot);
    private final JTree workspaceTree = new JTree(treeModel);
    private final JButton useSourceBtn = WorkbenchTheme.subtleButton("", null);
    private final JButton useSinkBtn = WorkbenchTheme.subtleButton("", null);
    private final JButton inspectDfQuickBtn = WorkbenchTheme.subtleButton("", null);

    private final JLabel scopeSectionLabel = new JLabel();
    private final JLabel entryClassLabel = new JLabel();
    private final JTextField entryClassField = new SignatureField("TestCaseDroid.test.callgraph.CallGraphExamples", 12);
    private final JLabel sourceMethodLabel = new JLabel();
    private final JTextField sourceMethodField = new SignatureField(
            "<TestCaseDroid.test.callgraph.CallGraphExamples: void diamondEntry()>", 12);
    private final JLabel targetMethodLabel = new JLabel();
    private final JTextField targetMethodField = new SignatureField(
            "<TestCaseDroid.test.callgraph.CallGraphExamples: void diamondSink()>", 12);
    private final JLabel granularityLabel = new JLabel();
    private final JComboBox<CallGraphGranularity> cgGranularityCombo =
            new JComboBox<>(CallGraphGranularity.values());
    private final JLabel maxDepthLabel = new JLabel();
    private final JSpinner maxDepthSpinner = new JSpinner(new SpinnerNumberModel(12, 0, 500, 1));
    private final JLabel maxNodesLabel = new JLabel();
    private final JSpinner maxNodesSpinner = new JSpinner(new SpinnerNumberModel(1500, 20, 50000, 100));
    private final JCheckBox includeLibrariesBox = new JCheckBox();
    private final JCheckBox includeConstructorsBox = new JCheckBox();
    private final JCheckBox includeExceptionEdgesBox = new JCheckBox();

    // Tree Popup Menu Items
    private final JMenuItem menuAnalyzeCg = new JMenuItem();
    private final JMenuItem menuViewCfg = new JMenuItem();
    private final JMenuItem menuViewIcfg = new JMenuItem();
    private final JMenuItem menuInspectJimple = new JMenuItem();
    private final JMenuItem menuSetSource = new JMenuItem();
    private final JMenuItem menuSetSink = new JMenuItem();
    private final JMenuItem menuFindCallers = new JMenuItem();

    // Center Studio Tabs
    private final JTabbedPane centerTabs = new JTabbedPane();
    private final JToggleButton inspectorToggle = new JToggleButton();
    private final JToggleButton projectToggle = new JToggleButton();
    private final AgentReviewPanel agentPanel = new AgentReviewPanel(() -> selectStudioTab(1));
    private final JLabel limitLabel = new JLabel();
    private final JSpinner pathLimit = new JSpinner(new SpinnerNumberModel(100, 1, 1000, 10));
    private final JCheckBox workspaceScope = new JCheckBox();
    private final JButton reviewPath = WorkbenchTheme.subtleButton("", null);
    private final JButton saveEvidence = WorkbenchTheme.subtleButton("", null);
    private final JLabel graphStats = new JLabel();
    private final JLabel nodeName = new JLabel();
    private final JLabel nodeStats = new JLabel();
    private final Runnable languageListener = this::applyLanguageTexts;
    private UnifiedReachabilityAnalyzer.ReachabilityResult reachResult;
    private boolean busy;
    private final CallGraphCanvas canvas = new CallGraphCanvas();
    private final JTextField canvasSearchField = new JTextField(11);
    private final JToggleButton modeCgBtn = new JToggleButton("", true);
    private final JToggleButton modeCfgUnitBtn = new JToggleButton("");
    private final JToggleButton modeCfgBlockBtn = new JToggleButton("");
    private final JToggleButton modeIcfgBtn = new JToggleButton("");
    private final JButton clearPathBtn = WorkbenchTheme.subtleButton("", null);
    private final JButton fitBtn;
    private final JButton resetZoomBtn = WorkbenchTheme.subtleButton("100%", null);
    private final JButton orientBtn;
    private final JCheckBox minimapToggle = new JCheckBox("", true);
    private final JButton exportPngBtn;
    private final JButton exportDotBtn = WorkbenchTheme.subtleButton("DOT", null);
    private StudioGraphMode activeGraphMode = StudioGraphMode.CALL_GRAPH;

    // Tab 2: Reachability & Vulnerability Path Finder
    private final JLabel reachEngineLabel = new JLabel();
    private final JComboBox<UnifiedReachabilityAnalyzer.Mode> reachModeCombo =
            new JComboBox<>(UnifiedReachabilityAnalyzer.Mode.values());
    private final JButton swapSourceSinkBtn = WorkbenchTheme.subtleButton("", null);
    private final JButton findPathsBtn;
    private final JButton highlightOnGraphBtn = WorkbenchTheme.subtleButton("", null);
    private final DefaultTableModel reachTableModel = new DefaultTableModel(
            new Object[]{"#", "Hops", "Argument origins", "Chain"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable reachTable = new JTable(reachTableModel);
    private final JLabel reachTraceHeaderLabel = new JLabel();
    private final JTextArea reachTraceArea = monoArea();
    private final JLabel reachSummaryLabel = new JLabel();
    private List<UnifiedReachabilityAnalyzer.WitnessPath> currentWitnessPaths = Collections.emptyList();

    // Tab 3: Jimple IR & Dataflow Inspector
    private final JLabel dataflowBannerLabel = new JLabel();
    private final JButton analyzeMethodBtn;
    private final JLabel capBlocks = new JLabel();
    private final JLabel capUnits = new JLabel();
    private final JLabel capBranches = new JLabel();
    private final JLabel capLoops = new JLabel();
    private final JLabel capComplexity = new JLabel();
    private final JLabel capDeadStores = new JLabel();
    private final JLabel metricBlocksVal = metricValueLabel("—");
    private final JLabel metricUnitsVal = metricValueLabel("—");
    private final JLabel metricBranchesVal = metricValueLabel("—");
    private final JLabel metricLoopsVal = metricValueLabel("—");
    private final JLabel metricComplexityVal = metricValueLabel("—");
    private final JLabel metricDeadStoresVal = metricValueLabel("—");
    private final JTabbedPane dataflowInnerTabs = new JTabbedPane();
    private final DefaultTableModel dataflowTableModel = new DefaultTableModel(
            new Object[]{"#", "Line", "Kind", "Jimple", "Live-In", "Live-Out", "Def-Use", "Flag"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable dataflowTable = new JTable(dataflowTableModel);
    private final JTextArea rawJimpleArea = monoArea();
    private final JTextArea classStructureArea = monoArea();

    // Tab 4: Overview & AI Report
    private final JLabel capOvNodes = new JLabel();
    private final JLabel capOvEdges = new JLabel();
    private final JLabel capOvCycles = new JLabel();
    private final JLabel capOvUnreachable = new JLabel();
    private final JLabel ovNodesVal = metricValueLabel("0");
    private final JLabel ovEdgesVal = metricValueLabel("0");
    private final JLabel ovCyclesVal = metricValueLabel("0");
    private final JLabel ovUnreachableVal = metricValueLabel("0");
    private final JLabel reportDetailLabel = new JLabel();
    private final JComboBox<CallGraphDetailLevel> reportDetailCombo =
            new JComboBox<>(CallGraphDetailLevel.values());
    private final JButton copyMdBtn = WorkbenchTheme.subtleButton("", null);
    private final JButton exportBundleBtn;
    private final JTextArea aiReportPreviewArea = monoArea();

    // Right Inspector Drawer
    private final JLabel inspectorHeaderLabel = new JLabel();
    private final JTabbedPane inspectorTabs = new JTabbedPane();
    private final JTextArea inspectorDetailsArea = monoArea();
    private final JLabel callersHeaderLabel = new JLabel();
    private final DefaultListModel<String> callersModel = new DefaultListModel<>();
    private final JList<String> callersList = new JList<>(callersModel);
    private final JLabel calleesHeaderLabel = new JLabel();
    private final DefaultListModel<String> calleesModel = new DefaultListModel<>();
    private final JList<String> calleesList = new JList<>(calleesModel);
    private final JTextArea nodeAiContextArea = monoArea();
    private final JButton copyNodeCtxBtn = WorkbenchTheme.subtleButton("", null);

    // Status Bar
    private final JLabel statusLabel = new JLabel();
    private final JProgressBar progressBar = new JProgressBar();
    private final JLabel engineMetaLabel = new JLabel();

    // Styled surface panels tracked for clean Light/Dark re-theming
    private final List<JPanel> surfacePanels = new ArrayList<>();

    // Active State
    private WorkspaceScanner.WorkspaceIndex workspaceIndex;
    private CallGraphSnapshot activeSnapshot;
    private GraphView activeView;

    public StaticAnalysisWorkbenchPanel() {
        this(null, null);
    }

    public StaticAnalysisWorkbenchPanel(String initialClassPath, CallGraphSnapshot initialSnapshot) {
        super(new BorderLayout(0, 0));
        if (initialClassPath != null && !initialClassPath.trim().isEmpty()) {
            workspacePathField.setText(initialClassPath.trim());
        } else if (!new File("target/classes").isDirectory()) {
            workspacePathField.setText("");
            entryClassField.setText("");
            sourceMethodField.setText("");
            targetMethodField.setText("");
        }

        this.runPrimaryBtn = WorkbenchTheme.primaryButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.PLAY, 14, Color.WHITE));
        this.langToggleBtn = WorkbenchTheme.subtleButton("", null);
        this.themeToggleBtn = WorkbenchTheme.subtleButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.THEME, 15, null));
        this.browseBtn = WorkbenchTheme.subtleButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.FOLDER, 14, null));
        this.scanBtn = WorkbenchTheme.subtleButton("", null);
        this.fitBtn = WorkbenchTheme.subtleButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.FIT, 13, null));
        this.orientBtn = WorkbenchTheme.subtleButton(
                "LR/TB", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.LAYOUT, 13, null));
        this.exportPngBtn = WorkbenchTheme.subtleButton(
                "PNG", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.EXPORT, 13, null));
        this.findPathsBtn = WorkbenchTheme.primaryButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.PATH, 14, Color.WHITE));
        this.analyzeMethodBtn = WorkbenchTheme.primaryButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.CODE, 14, Color.WHITE));
        this.exportBundleBtn = WorkbenchTheme.primaryButton(
                "", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.EXPORT, 14, Color.WHITE));

        for (WorkspaceScanner.PresetCase preset : WorkspaceScanner.builtInPresets()) {
            presetCombo.addItem(preset);
        }
        presetCombo.setSelectedIndex(-1);
        presetCombo.setRenderer(new PresetRenderer());
        reachModeCombo.setRenderer(new ReachModeRenderer());
        cgGranularityCombo.setSelectedItem(CallGraphGranularity.METHOD);
        reportDetailCombo.setSelectedItem(CallGraphDetailLevel.STANDARD);

        setOpaque(true);
        setBackground(WorkbenchTheme.palette().appBg);
        add(buildTwoRowHeader(), BorderLayout.NORTH);
        add(buildMainSplitWorkspace(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);

        applyLanguageTexts();
        installInteractions();
        installFileDropSupport();
        I18n.addListener(languageListener);

        positionSignatures();
        if (initialSnapshot != null) {
            loadCallGraphSnapshot(initialSnapshot);
        }
        if (new File(workspacePathField.getText().trim()).exists() && !GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeLater(() -> scanWorkspaceAsync(false));
        }
    }

    @Override public void removeNotify() {
        I18n.removeListener(languageListener);
        agentPanel.stop();
        super.removeNotify();
    }

    @Override public void addNotify() {
        super.addNotify();
        I18n.removeListener(languageListener);
        I18n.addListener(languageListener);
    }

    public CallGraphCanvas getCanvas() {
        return canvas;
    }

    public GraphView getActiveView() {
        return activeView;
    }

    public CallGraphSnapshot getActiveSnapshot() {
        return activeSnapshot;
    }

    public void loadCallGraphSnapshot(CallGraphSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        this.activeSnapshot = snapshot;
        canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
        this.activeGraphMode = StudioGraphMode.CALL_GRAPH;
        this.modeCgBtn.setSelected(true);
        algorithmCombo.setSelectedItem(snapshot.getMetadata().getAlgorithm());
        includeLibrariesBox.setSelected(snapshot.getMetadata().isIncludesLibraries());
        includeConstructorsBox.setSelected(snapshot.getMetadata().isIncludesConstructors());
        maxDepthSpinner.setValue(snapshot.getMetadata().getMaxDepth());
        maxNodesSpinner.setValue(snapshot.getMetadata().getMaxNodes());
        if (snapshot.getMetadata().getClassPath() != null && !snapshot.getMetadata().getClassPath().isEmpty()) {
            workspacePathField.setText(snapshot.getMetadata().getClassPath());
        }
        if (snapshot.getMetadata().getEntryClass() != null) {
            entryClassField.setText(snapshot.getMetadata().getEntryClass());
        }
        if (snapshot.getMetadata().getEntryMethod() != null) {
            sourceMethodField.setText(snapshot.getMetadata().getEntryMethod());
            if (!snapshot.getMetadata().getEntryMethod().equals(WorkspaceScanner.builtInPresets().get(0).getSourceMethodSignature())) {
                targetMethodField.setText("");
            }
        }
        rebuildCallGraphViewFromSnapshot();
        refreshOverviewTab();
        positionSignatures();
    }

    public void loadDataFlowSnapshot(DataFlowAnalyzer.MethodDataFlowSnapshot df, ClassInfo classInfo) {
        entryClassField.setText(df.getClassName());
        sourceMethodField.setText(df.getMethodSignature());
        targetMethodField.setText("");
        positionSignatures();
        populateDataFlowTab(df, classInfo);
    }

    public void loadWorkspaceIndex(WorkspaceScanner.WorkspaceIndex index) {
        this.workspaceIndex = index;
        rebuildExplorerTree();
        if (index != null) {
            statusLabel.setText(I18n.t(
                    String.format("已索引 %d 个包、%d 个类、%d 个方法 (%d ms)",
                            index.getPackages().size(), index.getClasses().size(),
                            index.getMethods().size(), index.getScanDurationMs()),
                    String.format("Indexed %d packages, %d classes, %d methods (%d ms)",
                            index.getPackages().size(), index.getClasses().size(),
                            index.getMethods().size(), index.getScanDurationMs())));
        }
    }

    public void selectStudioTab(int index) {
        if (index >= 0 && index < centerTabs.getTabCount()) {
            centerTabs.setSelectedIndex(index);
        }
    }

    // ────────────────────────── Live Bilingual Localization ──────────────────────────

    public void applyLanguageTexts() {
        brandTitleLabel.setText("TestCaseDroid Studio");
        projectToggle.setText(I18n.t("项目", "Project"));
        inspectorToggle.setText(I18n.t("检查器", "Inspector"));
        workspaceScope.setText(I18n.t("整个工作区", "All classes"));
        reviewPath.setText(I18n.t("AI 复核", "Review"));
        saveEvidence.setText(I18n.t("导出 JSON", "Save JSON"));
        limitLabel.setText(I18n.t("路径上限", "Max paths"));
        agentPanel.localize();
        algHeaderLabel.setText(I18n.t("算法", "Algorithm"));
        runPrimaryBtn.setText(I18n.t("构建图", "Build graph"));
        langToggleBtn.setText(I18n.t("EN", "中文"));
        langToggleBtn.setToolTipText(I18n.t("切换界面语言为英文 (Switch to English)", "Switch UI language to Chinese (切换中文)"));
        themeToggleBtn.setText(WorkbenchTheme.isDark()
                ? I18n.t("浅色主题", "Light Theme")
                : I18n.t("深色主题", "Dark Theme"));

        pathHeaderLabel.setText(I18n.t("工作区", "Workspace"));
        WorkbenchTheme.applyPlaceholder(workspacePathField, I18n.t(
                "选择 target/classes 目录、项目目录或 .jar 文件（支持拖拽）",
                "Path to target/classes, project dir, or .jar (drag & drop supported)"));
        browseBtn.setText(I18n.t("浏览...", "Browse..."));
        scanBtn.setText(I18n.t("扫描类库", "Scan"));
        scanBtn.setToolTipText(I18n.t("扫描并索引工作区中所有包、类与方法", "Scan all packages, classes, and methods"));
        presetHeaderLabel.setText(I18n.t("示例", "Example"));

        explorerSectionLabel.setText(I18n.t("项目结构", "Project"));
        WorkbenchTheme.applyPlaceholder(treeFilterField, I18n.t("搜索类名、方法名或签名...", "Filter classes & methods..."));
        useSourceBtn.setText(I18n.t("设为起点", "-> Source"));
        useSourceBtn.setToolTipText(I18n.t("将选中方法设为入口 / 起点 (Source)", "Use selected method as Entry / Source"));
        useSinkBtn.setText(I18n.t("设为汇点", "-> Sink"));
        useSinkBtn.setToolTipText(I18n.t("将选中方法设为目标汇点 (Sink)", "Use selected method as Target / Sink"));
        inspectDfQuickBtn.setText(I18n.t("数据流", "Dataflow"));
        inspectDfQuickBtn.setToolTipText(I18n.t("分析选中方法的 Jimple IR 与数据流", "Inspect Jimple IR & Dataflow"));

        scopeSectionLabel.setText(I18n.t("运行配置", "Run configuration"));
        entryClassLabel.setText(I18n.t("入口类", "Entry class"));
        sourceMethodLabel.setText(I18n.t("起点方法", "Source"));
        targetMethodLabel.setText(I18n.t("目标方法", "Target"));
        granularityLabel.setText(I18n.t("调用图展示粒度", "CG Granularity"));
        maxDepthLabel.setText(I18n.t("最大深度", "Max Depth"));
        maxNodesLabel.setText(I18n.t("最大节点数", "Max Nodes"));
        includeLibrariesBox.setText(I18n.t("包含 JDK / 第三方库方法", "Include JDK / library methods"));
        includeConstructorsBox.setText(I18n.t("包含构造器 (<init> / <clinit>)", "Include constructors (<init>/<clinit>)"));
        includeExceptionEdgesBox.setText(I18n.t("包含 CFG 异常控制流边", "Include CFG exception edges"));

        menuAnalyzeCg.setText(I18n.t("从该方法构建调用图 (CG)", "Analyze Call Graph from Method"));
        menuViewCfg.setText(I18n.t("查看控制流图 (CFG)", "View Control Flow Graph (CFG)"));
        menuViewIcfg.setText(I18n.t("查看过程间控制流图 (ICFG)", "View Interprocedural CFG (ICFG)"));
        menuInspectJimple.setText(I18n.t("检查 Jimple IR 与数据流", "Inspect Jimple IR & Dataflow"));
        menuSetSource.setText(I18n.t("设为可达性起点 (Source)", "Set as Reachability Source"));
        menuSetSink.setText(I18n.t("设为可达性汇点 (Sink)", "Set as Reachability Sink (Target)"));
        menuFindCallers.setText(I18n.t("反查所有可达此汇点的入口链", "Find All Callers Reaching This Sink"));

        if (centerTabs.getTabCount() == 5) {
            centerTabs.setTitleAt(0, I18n.t("关系图", "Graph"));
            centerTabs.setTitleAt(1, I18n.t("可达性", "Reachability"));
            centerTabs.setTitleAt(2, I18n.t("数据流", "Dataflow"));
            centerTabs.setTitleAt(3, I18n.t("报告", "Reports"));
            centerTabs.setTitleAt(4, I18n.t("AI 复核", "AI review"));
        }

        modeCgBtn.setText("CG");
        modeCfgUnitBtn.setText(I18n.t("CFG 语句", "CFG Stmts"));
        modeCfgBlockBtn.setText(I18n.t("CFG 基本块", "CFG Blocks"));
        modeIcfgBtn.setText("ICFG");
        WorkbenchTheme.applyPlaceholder(canvasSearchField, I18n.t("画布节点检索...", "Highlight node..."));
        clearPathBtn.setText(I18n.t("清除高亮", "Clear Path"));
        fitBtn.setText(I18n.t("自适应", "Fit"));
        orientBtn.setToolTipText(I18n.t("切换水平 (LR) / 垂直 (TB) 分层布局", "Toggle Left-to-Right / Top-to-Bottom layout"));
        minimapToggle.setText(I18n.t("小地图", "Minimap"));

        reachEngineLabel.setText(I18n.t("搜索方式", "Engine"));
        swapSourceSinkBtn.setText(I18n.t("交换", "Swap"));
        findPathsBtn.setText(I18n.t("搜索可达路径", "Find Paths"));
        highlightOnGraphBtn.setText(I18n.t("图中定位", "Show on graph"));
        reachTraceHeaderLabel.setText(I18n.t("调用链与语句证据", "Call chain and evidence"));
        // Rebuilding the model here would clear selection and cancel a review on every theme switch.
        int selected = reachTable.getSelectedRow();
        String[] headers = {"#", I18n.t("跳数", "Hops"), I18n.t("目标实参来源", "Argument origins"),
                I18n.t("调用链", "Call chain")};
        for (int i = 0; i < headers.length; i++) reachTable.getColumnModel().getColumn(i).setHeaderValue(headers[i]);
        reachTable.getTableHeader().repaint();
        reachTable.getColumnModel().getColumn(0).setMaxWidth(50);
        reachTable.getColumnModel().getColumn(1).setMaxWidth(60);
        reachTable.getColumnModel().getColumn(2).setPreferredWidth(160);
        reachTable.getColumnModel().getColumn(2).setMaxWidth(210);
        if (reachResult == null) resetEvidenceControls();
        else {
            updateReachSummary();
            if (selected >= 0) showWitnessDetails(currentWitnessPaths.get(selected));
        }
        if (dataflowTableModel.getRowCount() == 0) {
            dataflowBannerLabel.setText(I18n.t("选择方法以查看 Jimple 和变量定义", "Select a method to inspect its dataflow"));
        }
        analyzeMethodBtn.setText(I18n.t("分析当前源方法", "Analyze Source Method"));
        capBlocks.setText(I18n.t("基本块数", "BASIC BLOCKS"));
        capUnits.setText(I18n.t("Jimple 语句数", "JIMPLE UNITS"));
        capBranches.setText(I18n.t("条件分支", "BRANCHES"));
        capLoops.setText(I18n.t("循环回边", "LOOP EDGES"));
        capComplexity.setText(I18n.t("圈复杂度 CC", "CYCLOMATIC CC"));
        capDeadStores.setText(I18n.t("死存储告警", "DEAD STORES"));
        if (dataflowInnerTabs.getTabCount() == 3) {
            dataflowInnerTabs.setTitleAt(0, I18n.t("变量与定值", "Dataflow"));
            dataflowInnerTabs.setTitleAt(1, "Jimple IR");
            dataflowInnerTabs.setTitleAt(2, I18n.t("类结构", "Class structure"));
        }
        dataflowTableModel.setColumnIdentifiers(new Object[]{
                "#",
                I18n.t("行号", "Line"),
                I18n.t("类型", "Kind"),
                I18n.t("Jimple 语句", "Jimple Statement"),
                "Live-In",
                "Live-Out",
                I18n.t("Def-Use 定值链", "Def-Use Chains"),
                I18n.t("状态", "Status")});
        dataflowTable.getColumnModel().getColumn(0).setMaxWidth(46);
        dataflowTable.getColumnModel().getColumn(1).setMaxWidth(58);
        dataflowTable.getColumnModel().getColumn(2).setPreferredWidth(96);
        dataflowTable.getColumnModel().getColumn(3).setPreferredWidth(335);
        dataflowTable.getColumnModel().getColumn(4).setPreferredWidth(105);
        dataflowTable.getColumnModel().getColumn(5).setPreferredWidth(105);
        dataflowTable.getColumnModel().getColumn(6).setPreferredWidth(205);
        dataflowTable.getColumnModel().getColumn(7).setPreferredWidth(90);

        capOvNodes.setText(I18n.t("可达方法节点", "REACHABLE NODES"));
        capOvEdges.setText(I18n.t("调用边总数", "CALL EDGES"));
        capOvCycles.setText(I18n.t("递归强连通分量", "RECURSIVE CYCLES"));
        capOvUnreachable.setText(I18n.t("未触达应用方法", "UNREACHABLE METHODS"));
        reportDetailLabel.setText(I18n.t("AI 报告详略档位:", "AI Report Detail Level:"));
        copyMdBtn.setText(I18n.t("复制 Markdown 报告", "Copy Markdown"));
        exportBundleBtn.setText(I18n.t("导出完整 AI 报告包...", "Export AI Bundle..."));

        inspectorHeaderLabel.setText(I18n.t("节点检查器", "Inspector"));
        if (inspectorTabs.getTabCount() == 3) {
            inspectorTabs.setTitleAt(0, I18n.t("属性", "Details"));
            inspectorTabs.setTitleAt(1, I18n.t("上下游", "Neighbors"));
            inspectorTabs.setTitleAt(2, I18n.t("上下文", "Context"));
        }
        callersHeaderLabel.setText(I18n.t("上游调用方 / 前驱（双击跳转）", "Incoming Callers / Predecessors (double-click)"));
        calleesHeaderLabel.setText(I18n.t("下游被调方 / 后继（双击跳转）", "Outgoing Callees / Successors (double-click)"));
        copyNodeCtxBtn.setText(I18n.t("复制该节点 AI 上下文", "Copy Node AI Prompt"));

        if (statusLabel.getText() == null || statusLabel.getText().isEmpty()
                || statusLabel.getText().startsWith("Ready") || statusLabel.getText().startsWith("就绪")) {
            statusLabel.setText(I18n.t(
                    "就绪  •  选择类目录或 JAR（支持自动识别 target/classes），点击“开始分析”即可构建视图",
                    "Ready  •  Select a classes folder or JAR and click Run Analysis"));
        }

        refreshGraphStats();
        presetCombo.repaint();
        reachModeCombo.repaint();
        canvas.repaint();
        revalidate();
        repaint();
    }

    // ────────────────────────── UI Construction ──────────────────────────

    private JComponent buildTwoRowHeader() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        JPanel headerWrap = registerSurface(new JPanel(new BorderLayout(0, 8)));
        headerWrap.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, p.border),
                BorderFactory.createEmptyBorder(10, 16, 10, 16)));

        // Row 1: Brand + Primary Actions + Language/Theme Switchers
        JPanel topRow = new JPanel(new BorderLayout(12, 0));
        topRow.setOpaque(false);

        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        brand.setOpaque(false);
        brand.add(new JLabel(WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.BRAND, 30, null)));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        brandTitleLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 16f));
        titles.add(brandTitleLabel);

        brand.add(titles);
        brand.add(projectToggle);
        topRow.add(brand, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        algHeaderLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        actions.add(algHeaderLabel);
        algorithmCombo.setPreferredSize(new Dimension(92, 30));
        actions.add(algorithmCombo);
        actions.add(runPrimaryBtn);
        actions.add(langToggleBtn);
        actions.add(themeToggleBtn);
        topRow.add(actions, BorderLayout.EAST);

        // Row 2: Classpath / JAR input + Browse + Scan + Preset selector
        JPanel pathRow = new JPanel(new GridBagLayout());
        pathRow.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 0, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.weightx = 0;
        pathHeaderLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        pathRow.add(pathHeaderLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        workspacePathField.setPreferredSize(new Dimension(320, 30));
        pathRow.add(workspacePathField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        pathRow.add(browseBtn, gbc);

        gbc.gridx = 3;
        pathRow.add(scanBtn, gbc);

        gbc.gridx = 4;
        gbc.insets = new Insets(0, 8, 0, 6);
        presetHeaderLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        pathRow.add(presetHeaderLabel, gbc);

        gbc.gridx = 5;
        gbc.insets = new Insets(0, 0, 0, 0);
        presetCombo.setPreferredSize(new Dimension(205, 30));
        pathRow.add(presetCombo, gbc);

        headerWrap.add(topRow, BorderLayout.NORTH);
        headerWrap.add(pathRow, BorderLayout.SOUTH);
        return headerWrap;
    }

    private JComponent buildMainSplitWorkspace() {
        centerTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        centerTabs.setMinimumSize(new Dimension(540, 320));
        centerTabs.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12.5f));
        centerTabs.addTab("Graph Studio",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.LAYOUT, 14, null),
                graphWithInspector());
        centerTabs.addTab("Reachability",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.PATH, 14, null),
                buildReachabilityTab());
        centerTabs.addTab("Dataflow",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.CODE, 14, null),
                buildDataflowTab());
        centerTabs.addTab("Overview",
                WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.EXPORT, 14, null),
                buildOverviewTab());

        centerTabs.addTab("AI review", WorkbenchTheme.icon(WorkbenchTheme.VectorIconKind.SEARCH, 14, null), agentPanel);
        JSplitPane mainSplit = collapsibleSplit(buildLeftExplorerSidebar(), centerTabs, projectToggle, true, 306);
        mainSplit.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        return mainSplit;
    }

    private JComponent graphWithInspector() {
        JSplitPane split = collapsibleSplit(buildGraphStudioTab(), buildRightInspector(), inspectorToggle, false, 286);
        split.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                if (split.getWidth() > 0 && split.getWidth() < 900 && inspectorToggle.isSelected()) {
                    inspectorToggle.doClick(0);
                }
            }
        });
        return split;
    }

    private JSplitPane collapsibleSplit(JComponent left, JComponent right, JToggleButton toggle,
                                       boolean leading, int width) {
        JComponent tool = leading ? left : right;
        tool.setPreferredSize(new Dimension(width, 500));
        tool.setMinimumSize(new Dimension(leading ? 264 : 248, 240));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setContinuousLayout(true);
        split.setResizeWeight(leading ? 0 : 1);
        split.setBorder(null);
        if (leading) split.setDividerLocation(width);
        toggle.setSelected(true);
        toggle.addActionListener(e -> {
            boolean show = toggle.isSelected();
            tool.setVisible(show);
            split.setDividerSize(show ? 5 : 0);
            split.setDividerLocation(leading ? (show ? width : 0) : split.getWidth() - (show ? width : 0));
            split.revalidate();
        });
        return split;
    }

    private JComponent buildLeftExplorerSidebar() {
        // Upper pane: Class & Method Tree
        JPanel treeCard = registerSurface(new JPanel(new BorderLayout(0, 6)));
        treeCard.setBorder(BorderFactory.createEmptyBorder(10, 10, 8, 10));

        JPanel treeHeader = new JPanel(new BorderLayout(0, 5));
        treeHeader.setOpaque(false);
        styleSectionHeader(explorerSectionLabel);
        treeHeader.add(explorerSectionLabel, BorderLayout.NORTH);
        treeHeader.add(treeFilterField, BorderLayout.CENTER);
        treeCard.add(treeHeader, BorderLayout.NORTH);

        workspaceTree.setRootVisible(false);
        javax.swing.ToolTipManager.sharedInstance().registerComponent(workspaceTree);
        workspaceTree.setShowsRootHandles(true);
        workspaceTree.setCellRenderer(new ExplorerTreeRenderer());
        JScrollPane treeScroll = new JScrollPane(workspaceTree);
        treeCard.add(treeScroll, BorderLayout.CENTER);

        JPanel quickBtns = new JPanel(new GridLayout(1, 3, 5, 0));
        quickBtns.setOpaque(false);
        quickBtns.add(useSourceBtn);
        quickBtns.add(useSinkBtn);
        quickBtns.add(inspectDfQuickBtn);
        treeCard.add(quickBtns, BorderLayout.SOUTH);

        // Lower pane: Analysis Targets & Scope using GridBagLayout inside JScrollPane (zero clipping!)
        JPanel formPanel = registerSurface(new JPanel(new GridBagLayout()));
        formPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        int row = 0;

        styleSectionHeader(scopeSectionLabel);
        gbc.gridy = row++;
        gbc.insets = new Insets(0, 0, 6, 0);
        formPanel.add(scopeSectionLabel, gbc);

        row = addFormField(formPanel, gbc, row, entryClassLabel, entryClassField);
        row = addFormField(formPanel, gbc, row, sourceMethodLabel, sourceMethodField);
        row = addFormField(formPanel, gbc, row, targetMethodLabel, targetMethodField);
        for (JTextField field : new JTextField[]{entryClassField, sourceMethodField, targetMethodField}) {
            field.setFont(WorkbenchTheme.codeFont(Font.PLAIN, 13));
            field.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusLost(java.awt.event.FocusEvent e) {
                    field.setCaretPosition(field.getText().length());
                }
            });
        }

        JPanel boundsGrid = new JPanel(new GridLayout(1, 2, 8, 0));
        boundsGrid.setOpaque(false);
        boundsGrid.add(labeledControl(maxDepthLabel, maxDepthSpinner));
        boundsGrid.add(labeledControl(maxNodesLabel, maxNodesSpinner));
        gbc.gridy = row++;
        gbc.insets = new Insets(2, 0, 6, 0);
        formPanel.add(boundsGrid, gbc);

        for (JCheckBox cb : new JCheckBox[]{includeLibrariesBox, includeConstructorsBox, includeExceptionEdgesBox}) {
            cb.setOpaque(false);
            cb.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 11.5f));
            gbc.gridy = row++;
            gbc.insets = new Insets(1, 0, 1, 0);
            formPanel.add(cb, gbc);
        }

        // Push form items cleanly to top
        gbc.gridy = row;
        gbc.weighty = 1.0;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        formPanel.add(spacer, gbc);

        JScrollPane scopeScroll = new JScrollPane(formPanel);
        scopeScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        JSplitPane leftSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, treeCard, scopeScroll);
        treeCard.setPreferredSize(new Dimension(290, 300));
        treeCard.setMinimumSize(new Dimension(250, 170));
        scopeScroll.setPreferredSize(new Dimension(290, 350));
        scopeScroll.setMinimumSize(new Dimension(250, 182));
        scopeScroll.getVerticalScrollBar().setUnitIncrement(20);
        leftSplit.setResizeWeight(0.82);
        leftSplit.setContinuousLayout(true);
        leftSplit.setBorder(null);
        return leftSplit;
    }

    private int addFormField(JPanel panel, GridBagConstraints gbc, int row, JLabel label, JComponent field) {
        label.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 11.5f));
        gbc.gridy = row++;
        gbc.weighty = 0;
        gbc.insets = new Insets(2, 0, 2, 0);
        panel.add(label, gbc);

        gbc.gridy = row++;
        gbc.insets = new Insets(0, 0, 5, 0);
        panel.add(field, gbc);
        return row;
    }

    private JComponent labeledControl(JLabel label, JComponent control) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        label.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 11.5f));
        p.add(label, BorderLayout.NORTH);
        p.add(control, BorderLayout.CENTER);
        return p;
    }

    private JComponent buildGraphStudioTab() {
        JPanel tab = new JPanel(new BorderLayout(0, 6));
        tab.setMinimumSize(new Dimension(490, 260));
        tab.setPreferredSize(new Dimension(640, 500));
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(6, 4, 0, 4));

        JPanel hud = registerSurface(new JPanel(new BorderLayout(8, 4)));
        hud.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(WorkbenchTheme.palette().border),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));

        JPanel modeStrip = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        modeStrip.setOpaque(false);
        ButtonGroup bg = new ButtonGroup();
        for (JToggleButton btn : new JToggleButton[]{modeCgBtn, modeCfgUnitBtn, modeCfgBlockBtn, modeIcfgBtn}) {
            btn.setFont(WorkbenchTheme.uiFont(Font.BOLD, 11.5f));
            btn.setFocusPainted(false);
            btn.setMargin(new Insets(4, 8, 4, 8));
            bg.add(btn);
            modeStrip.add(btn);
        }
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        top.add(modeStrip, BorderLayout.WEST);
        top.add(canvasSearchField);
        top.add(inspectorToggle, BorderLayout.EAST);
        hud.add(top, BorderLayout.NORTH);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        tools.setOpaque(false);
        JButton zoomOutBtn = WorkbenchTheme.subtleButton("-", null);
        zoomOutBtn.addActionListener(e -> canvas.setZoom(canvas.getZoom() / 1.18));
        JButton zoomInBtn = WorkbenchTheme.subtleButton("+", null);
        zoomInBtn.addActionListener(e -> canvas.setZoom(canvas.getZoom() * 1.18));
        minimapToggle.setOpaque(false);
        minimapToggle.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 11.5f));

        tools.add(zoomOutBtn);
        tools.add(resetZoomBtn);
        tools.add(zoomInBtn);
        tools.add(fitBtn);
        tools.add(orientBtn);
        hud.add(tools, BorderLayout.EAST);
        hud.add(cgGranularityCombo, BorderLayout.CENTER);
        hud.add(granularityLabel, BorderLayout.WEST);
        tab.add(hud, BorderLayout.NORTH);
        JPanel footer = registerSurface(new JPanel(new BorderLayout(6, 0)));
        footer.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 6));
        footer.add(graphStats, BorderLayout.CENTER);
        JPanel exports = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        exports.setOpaque(false);
        exports.add(clearPathBtn);
        exports.add(minimapToggle);
        exports.add(exportPngBtn);
        exports.add(exportDotBtn);
        footer.add(exports, BorderLayout.EAST);
        tab.add(footer, BorderLayout.SOUTH);
        canvas.setViewTransformListener(this::refreshGraphStats);

        // Pure, standard JScrollPane with SIMPLE_SCROLL_MODE (zero JLayeredPane smearing!)
        JScrollPane scroll = new JScrollPane(canvas);
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        scroll.getViewport().addChangeListener(e -> canvas.repaint());
        scroll.getVerticalScrollBar().setUnitIncrement(26);
        scroll.getHorizontalScrollBar().setUnitIncrement(26);
        tab.add(scroll, BorderLayout.CENTER);
        return tab;
    }

    private JComponent buildReachabilityTab() {
        JPanel tab = new JPanel(new BorderLayout(0, 8));
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(8, 4, 0, 4));

        JPanel bar = registerSurface(new JPanel(new BorderLayout(10, 6)));
        bar.setBorder(WorkbenchTheme.cardBorder());

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        controls.setOpaque(false);
        reachEngineLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        controls.add(reachEngineLabel);
        reachModeCombo.setPreferredSize(new Dimension(214, 30));
        controls.add(reachModeCombo);
        controls.add(workspaceScope);
        controls.add(limitLabel);
        controls.add(pathLimit);
        controls.add(swapSourceSinkBtn);
        controls.add(findPathsBtn);
        workspaceScope.setVisible(false);
        reachModeCombo.addActionListener(e -> {
            boolean unknown = reachModeCombo.getSelectedItem() == UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE;
            workspaceScope.setVisible(unknown);
            updateSourceState();
            swapSourceSinkBtn.setVisible(!unknown);
            bar.revalidate();
        });

        bar.add(controls, BorderLayout.NORTH);
        reachSummaryLabel.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 12f));
        bar.add(reachSummaryLabel, BorderLayout.SOUTH);
        tab.add(bar, BorderLayout.NORTH);

        reachTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        reachTable.getTableHeader().setReorderingAllowed(false);

        JPanel traceCard = registerSurface(new JPanel(new BorderLayout(0, 4)));
        traceCard.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        styleSectionHeader(reachTraceHeaderLabel);
        JPanel traceBar = new JPanel(new BorderLayout());
        traceBar.setOpaque(false);
        traceBar.add(reachTraceHeaderLabel);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        buttons.setOpaque(false);
        buttons.add(saveEvidence);
        buttons.add(highlightOnGraphBtn);
        buttons.add(reviewPath);
        traceBar.add(buttons, BorderLayout.EAST);
        traceCard.add(traceBar, BorderLayout.NORTH);
        saveEvidence.addActionListener(e -> exportEvidence());
        reviewPath.addActionListener(e -> selectStudioTab(4));
        traceCard.add(new JScrollPane(reachTraceArea), BorderLayout.CENTER);

        JScrollPane paths = new JScrollPane(reachTable);
        paths.setColumnHeaderView(reachTable.getTableHeader());
        JSplitPane split = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT, paths, traceCard);
        split.setResizeWeight(0.48);
        split.getTopComponent().setPreferredSize(new Dimension(450, 196));
        traceCard.setPreferredSize(new Dimension(450, 300));
        tab.add(split, BorderLayout.CENTER);
        return tab;
    }

    private JComponent buildDataflowTab() {
        JPanel tab = new JPanel(new BorderLayout(0, 8));
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(8, 4, 0, 4));

        JPanel north = new JPanel(new BorderLayout(0, 8));
        north.setOpaque(false);

        JPanel actionStrip = registerSurface(new JPanel(new BorderLayout(8, 0)));
        actionStrip.setBorder(WorkbenchTheme.cardBorder());
        dataflowBannerLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12f));
        actionStrip.add(dataflowBannerLabel, BorderLayout.CENTER);
        actionStrip.add(analyzeMethodBtn, BorderLayout.EAST);
        north.add(actionStrip, BorderLayout.NORTH);

        JPanel metricsGrid = new JPanel(new GridLayout(1, 6, 8, 0));
        metricsGrid.setOpaque(false);
        metricsGrid.add(kpiCard(capBlocks, metricBlocksVal));
        metricsGrid.add(kpiCard(capUnits, metricUnitsVal));
        metricsGrid.add(kpiCard(capBranches, metricBranchesVal));
        metricsGrid.add(kpiCard(capLoops, metricLoopsVal));
        metricsGrid.add(kpiCard(capComplexity, metricComplexityVal));
        metricsGrid.add(kpiCard(capDeadStores, metricDeadStoresVal));
        north.add(metricsGrid, BorderLayout.CENTER);
        tab.add(north, BorderLayout.NORTH);

        dataflowTable.setFont(WorkbenchTheme.codeFont(Font.PLAIN, 13));
        dataflowTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        dataflowTable.setFillsViewportHeight(true);
        reachTable.setFillsViewportHeight(true);
        dataflowTable.setDefaultRenderer(Object.class, new DataflowRowRenderer());

        JScrollPane statements = new JScrollPane(dataflowTable);
        statements.setColumnHeaderView(dataflowTable.getTableHeader());
        dataflowInnerTabs.addTab("Dataflow Table", statements);
        dataflowInnerTabs.addTab("Raw Jimple IR", new JScrollPane(rawJimpleArea));
        dataflowInnerTabs.addTab("Class Structure", new JScrollPane(classStructureArea));
        tab.add(dataflowInnerTabs, BorderLayout.CENTER);
        return tab;
    }

    private JComponent buildOverviewTab() {
        JPanel tab = new JPanel(new BorderLayout(0, 8));
        tab.setOpaque(false);
        tab.setBorder(BorderFactory.createEmptyBorder(8, 4, 0, 4));

        JPanel kpis = new JPanel(new GridLayout(1, 4, 10, 0));
        kpis.setOpaque(false);
        kpis.add(kpiCard(capOvNodes, ovNodesVal));
        kpis.add(kpiCard(capOvEdges, ovEdgesVal));
        kpis.add(kpiCard(capOvCycles, ovCyclesVal));
        kpis.add(kpiCard(capOvUnreachable, ovUnreachableVal));
        tab.add(kpis, BorderLayout.NORTH);

        JPanel body = registerSurface(new JPanel(new BorderLayout(0, 6)));
        body.setBorder(WorkbenchTheme.cardBorder());

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.setOpaque(false);
        toolbar.add(reportDetailLabel);
        toolbar.add(reportDetailCombo);
        toolbar.add(copyMdBtn);
        toolbar.add(exportBundleBtn);

        body.add(toolbar, BorderLayout.NORTH);
        body.add(new JScrollPane(aiReportPreviewArea), BorderLayout.CENTER);
        tab.add(body, BorderLayout.CENTER);
        return tab;
    }

    private JComponent buildRightInspector() {
        JPanel drawer = registerSurface(new JPanel(new BorderLayout(0, 6)));
        drawer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(WorkbenchTheme.palette().border),
                BorderFactory.createEmptyBorder(8, 8, 8, 8)));
        drawer.setPreferredSize(new Dimension(325, 720));

        styleSectionHeader(inspectorHeaderLabel);
        JPanel heading = new JPanel(new GridLayout(3, 1, 0, 5));
        heading.setOpaque(false);
        nodeName.setFont(WorkbenchTheme.uiFont(Font.BOLD, 15));
        heading.add(inspectorHeaderLabel);
        heading.add(nodeName);
        heading.add(nodeStats);
        drawer.add(heading, BorderLayout.NORTH);

        inspectorTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        inspectorTabs.addTab("Properties", new JScrollPane(inspectorDetailsArea));

        callersList.setCellRenderer(new GraphNodeListRenderer());
        calleesList.setCellRenderer(new GraphNodeListRenderer());
        JSplitPane relSplit = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT,
                wrapListWithHeader(callersHeaderLabel, callersList),
                wrapListWithHeader(calleesHeaderLabel, calleesList));
        relSplit.setResizeWeight(0.5);
        relSplit.setDividerLocation(290);
        inspectorTabs.addTab("Neighbors", relSplit);

        JPanel aiBox = new JPanel(new BorderLayout(0, 6));
        aiBox.setOpaque(false);
        aiBox.add(new JScrollPane(nodeAiContextArea), BorderLayout.CENTER);
        aiBox.add(copyNodeCtxBtn, BorderLayout.SOUTH);
        inspectorTabs.addTab("AI Prompt", aiBox);

        drawer.add(inspectorTabs, BorderLayout.CENTER);
        return drawer;
    }

    private JComponent buildStatusBar() {
        JPanel footer = registerSurface(new JPanel(new BorderLayout(12, 0)));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, WorkbenchTheme.palette().border),
                BorderFactory.createEmptyBorder(6, 14, 6, 14)));

        statusLabel.setFont(WorkbenchTheme.uiFont(Font.PLAIN, 12f));
        footer.add(statusLabel, BorderLayout.CENTER);

        progressBar.setIndeterminate(true);
        progressBar.setPreferredSize(new Dimension(180, 10));
        progressBar.setVisible(false);
        JPanel mid = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 2));
        mid.setOpaque(false);
        mid.add(progressBar);
        footer.add(mid, BorderLayout.WEST);

        engineMetaLabel.setText("Soot 4.7.1    •    Java " + System.getProperty("java.specification.version")
                + "    •    " + (WorkbenchTheme.uiFont(Font.PLAIN, 13).getFamily().contains("OPPO")
                    ? "OPPO Sans 4.0" : "System font"));
        engineMetaLabel.setFont(WorkbenchTheme.codeFont(Font.PLAIN, 11f));
        footer.add(engineMetaLabel, BorderLayout.EAST);
        return footer;
    }

    // ────────────────────────── Interactions & Async Workers ──────────────────────────

    private void installInteractions() {
        runPrimaryBtn.addActionListener(e -> {
            selectStudioTab(0);
            runActiveGraphModeAsync();
        });
        canvasSearchField.addActionListener(e -> canvas.selectNextMatch());
        canvasSearchField.setToolTipText(I18n.t("按回车定位下一个匹配节点", "Enter selects the next match"));
        DocumentListener invalidate = new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { clearEvidence(); }
            @Override public void removeUpdate(DocumentEvent e) { clearEvidence(); }
            @Override public void changedUpdate(DocumentEvent e) { clearEvidence(); }
        };
        for (JTextField field : List.of(sourceMethodField, targetMethodField, workspacePathField, entryClassField)) {
            field.getDocument().addDocumentListener(invalidate);
        }
        algorithmCombo.addActionListener(e -> clearEvidence());
        reachModeCombo.addActionListener(e -> clearEvidence());
        pathLimit.addChangeListener(e -> clearEvidence());
        maxDepthSpinner.addChangeListener(e -> clearEvidence());
        includeLibrariesBox.addActionListener(e -> clearEvidence());
        includeConstructorsBox.addActionListener(e -> clearEvidence());
        workspaceScope.addActionListener(e -> {
            clearEvidence();
            updateSourceState();
        });
        centerTabs.addChangeListener(e -> updateSourceState());
        langToggleBtn.addActionListener(e -> I18n.toggleLang());
        themeToggleBtn.addActionListener(e -> {
            WorkbenchTheme.toggleTheme();
            refreshSurfaceThemeColors();
            applyLanguageTexts();
        });

        browseBtn.addActionListener(e -> browseWorkspace());
        scanBtn.addActionListener(e -> scanWorkspaceAsync(true));

        useSourceBtn.addActionListener(e -> assignSelectedTreeMethod(true));
        useSinkBtn.addActionListener(e -> assignSelectedTreeMethod(false));
        inspectDfQuickBtn.addActionListener(e -> {
            if (assignSelectedTreeMethod(true)) runDataflowAnalysisAsync();
        });

        clearPathBtn.addActionListener(e -> {
            canvas.clearHighlightedPath();
            refreshGraphStats();
        });
        fitBtn.addActionListener(e -> canvas.fitToViewport());
        resetZoomBtn.addActionListener(e -> canvas.resetView());
        orientBtn.addActionListener(e -> canvas.toggleOrientation());
        minimapToggle.addActionListener(e -> canvas.setMinimapVisible(minimapToggle.isSelected()));
        exportPngBtn.addActionListener(e -> exportCanvasPng());
        exportDotBtn.addActionListener(e -> exportCanvasDot());

        swapSourceSinkBtn.addActionListener(e -> {
            String tmp = sourceMethodField.getText();
            sourceMethodField.setText(targetMethodField.getText());
            targetMethodField.setText(tmp);
            positionSignatures();
        });
        findPathsBtn.addActionListener(e -> runReachabilityAsync());
        highlightOnGraphBtn.addActionListener(e -> highlightSelectedWitnessOnGraph());

        analyzeMethodBtn.addActionListener(e -> runDataflowAnalysisAsync());
        copyMdBtn.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new StringSelection(aiReportPreviewArea.getText()), null));
        exportBundleBtn.addActionListener(e -> exportAiBundle());
        copyNodeCtxBtn.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new StringSelection(nodeAiContextArea.getText()), null));

        presetCombo.addActionListener(e -> {
            WorkspaceScanner.PresetCase preset =
                    (WorkspaceScanner.PresetCase) presetCombo.getSelectedItem();
            if (preset != null) {
                try {
                    workspacePathField.setText(ExampleWorkspace.open().toString());
                } catch (IOException ex) {
                    showErrorDialog(I18n.t("示例读取失败", "Example unavailable"), ex);
                    return;
                }
                entryClassField.setText(preset.getEntryClass());
                sourceMethodField.setText(preset.getSourceMethodSignature());
                targetMethodField.setText(preset.getTargetMethodSignature());
                algorithmCombo.setSelectedItem(preset.getRecommendedAlgorithm());
                positionSignatures();
                if (preset.getTitle().equals("Argument origins")) {
                    reachModeCombo.setSelectedItem(UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE);
                    workspaceScope.setSelected(false);
                    selectStudioTab(1);
                } else {
                    reachModeCombo.setSelectedItem(UnifiedReachabilityAnalyzer.Mode.CG);
                    activeGraphMode = StudioGraphMode.CALL_GRAPH;
                    modeCgBtn.setSelected(true);
                    selectStudioTab(0);
                }
                scanWorkspaceAsync(false);
            }
        });

        modeCgBtn.addActionListener(e -> switchGraphMode(StudioGraphMode.CALL_GRAPH));
        modeCfgUnitBtn.addActionListener(e -> switchGraphMode(StudioGraphMode.CFG_UNIT));
        modeCfgBlockBtn.addActionListener(e -> switchGraphMode(StudioGraphMode.CFG_BLOCK));
        modeIcfgBtn.addActionListener(e -> switchGraphMode(StudioGraphMode.ICFG));

        cgGranularityCombo.addActionListener(e -> {
            if (activeGraphMode == StudioGraphMode.CALL_GRAPH && activeSnapshot != null) {
                rebuildCallGraphViewFromSnapshot();
                refreshOverviewTab();
            }
        });
        includeLibrariesBox.addActionListener(e -> refreshCallGraphFilters());
        includeConstructorsBox.addActionListener(e -> refreshCallGraphFilters());
        includeExceptionEdgesBox.addActionListener(e -> {
            if (activeGraphMode == StudioGraphMode.CFG_UNIT || activeGraphMode == StudioGraphMode.CFG_BLOCK) {
                runActiveGraphModeAsync();
            }
        });

        reportDetailCombo.addActionListener(e -> refreshOverviewTab());

        canvasSearchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                canvas.setSearchText(canvasSearchField.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                canvas.setSearchText(canvasSearchField.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                canvas.setSearchText(canvasSearchField.getText());
            }
        });

        treeFilterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                rebuildExplorerTree();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                rebuildExplorerTree();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                rebuildExplorerTree();
            }
        });

        installExplorerTreeMenuAndClicks();

        canvas.setSelectionListener(this::refreshInspectorForNode);
        canvas.setDoubleClickListener(nodeId -> {
            if (!busy && activeGraphMode == StudioGraphMode.CALL_GRAPH && nodeId != null && nodeId.startsWith("<")) {
                sourceMethodField.setText(nodeId);
                entryClassField.setText(DataFlowAnalyzer.extractClassFromSignature(nodeId));
                runDataflowAnalysisAsync();
            }
        });

        reachTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = reachTable.getSelectedRow();
                if (row >= 0 && row < currentWitnessPaths.size()) {
                    showWitnessDetails(currentWitnessPaths.get(row));
                    highlightOnGraphBtn.setEnabled(true);
                    reviewPath.setEnabled(true);
                } else if (!currentWitnessPaths.isEmpty()) {
                    reachTraceArea.setText("");
                    agentPanel.setEvidence(null, 0);
                    highlightOnGraphBtn.setEnabled(false);
                    reviewPath.setEnabled(false);
                }
            }
        });
    }

    private void installExplorerTreeMenuAndClicks() {
        JPopupMenu popup = new JPopupMenu();
        menuAnalyzeCg.addActionListener(e -> {
            if (assignSelectedTreeMethod(true)) {
                modeCgBtn.setSelected(true);
                activeGraphMode = StudioGraphMode.CALL_GRAPH;
                centerTabs.setSelectedIndex(0);
                runActiveGraphModeAsync();
            }
        });
        menuViewCfg.addActionListener(e -> {
            if (assignSelectedTreeMethod(true)) {
                modeCfgUnitBtn.setSelected(true);
                activeGraphMode = StudioGraphMode.CFG_UNIT;
                centerTabs.setSelectedIndex(0);
                runActiveGraphModeAsync();
            }
        });
        menuViewIcfg.addActionListener(e -> {
            if (assignSelectedTreeMethod(true)) {
                modeIcfgBtn.setSelected(true);
                activeGraphMode = StudioGraphMode.ICFG;
                centerTabs.setSelectedIndex(0);
                runActiveGraphModeAsync();
            }
        });
        menuInspectJimple.addActionListener(e -> {
            if (assignSelectedTreeMethod(true)) {
                centerTabs.setSelectedIndex(2);
                runDataflowAnalysisAsync();
            }
        });
        menuSetSource.addActionListener(e -> assignSelectedTreeMethod(true));
        menuSetSink.addActionListener(e -> assignSelectedTreeMethod(false));
        menuFindCallers.addActionListener(e -> {
            if (assignSelectedTreeMethod(false)) {
                reachModeCombo.setSelectedItem(UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE);
                centerTabs.setSelectedIndex(1);
                runReachabilityAsync();
            }
        });

        popup.add(menuAnalyzeCg);
        popup.add(menuViewCfg);
        popup.add(menuViewIcfg);
        popup.add(menuInspectJimple);
        popup.addSeparator();
        popup.add(menuSetSource);
        popup.add(menuSetSink);
        popup.add(menuFindCallers);

        workspaceTree.setComponentPopupMenu(popup);
        workspaceTree.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    workspaceTree.setSelectionPath(workspaceTree.getPathForLocation(e.getX(), e.getY()));
                }
            }
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && assignSelectedTreeMethod(true)) {
                    selectStudioTab(0);
                    runActiveGraphModeAsync();
                }
            }
        });
    }

    private void installFileDropSupport() {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        setDropTarget(new DropTarget(this, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            @SuppressWarnings("unchecked")
            public void drop(DropTargetDropEvent dtde) {
                try {
                    if (busy) {
                        dtde.rejectDrop();
                        return;
                    }
                    dtde.acceptDrop(DnDConstants.ACTION_COPY);
                    if (dtde.getTransferable().isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        List<File> files = (List<File>) dtde.getTransferable()
                                .getTransferData(DataFlavor.javaFileListFlavor);
                        if (!files.isEmpty()) {
                            List<String> paths = new ArrayList<>();
                            for (File f : files) {
                                paths.add(f.getAbsolutePath());
                            }
                            String normalized = ClasspathResolver.normalizeClassPathString(
                                    String.join(File.pathSeparator, paths));
                            workspacePathField.setText(normalized);
                            scanWorkspaceAsync(true);
                        }
                    }
                    dtde.dropComplete(true);
                } catch (Exception ignored) {
                    dtde.dropComplete(false);
                }
            }
        }, true));
    }

    private boolean assignSelectedTreeMethod(boolean asSource) {
        if (busy) return false;
        TreePath path = workspaceTree.getSelectionPath();
        if (path == null) {
            return false;
        }
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object userObj = node.getUserObject();
        if (userObj instanceof WorkspaceScanner.MethodSummary) {
            WorkspaceScanner.MethodSummary ms = (WorkspaceScanner.MethodSummary) userObj;
            if (asSource) {
                entryClassField.setText(ms.getClassName());
                sourceMethodField.setText(ms.getSignature());
                statusLabel.setText(I18n.t("已设为源方法：", "Source set to ") + ms.getIdeaReference());
            } else {
                targetMethodField.setText(ms.getSignature());
                statusLabel.setText(I18n.t("已设为目标汇点：", "Sink set to ") + ms.getIdeaReference());
            }
            positionSignatures();
            return true;
        }
        if (asSource && userObj instanceof WorkspaceScanner.ClassSummary) {
            WorkspaceScanner.ClassSummary cs = (WorkspaceScanner.ClassSummary) userObj;
            entryClassField.setText(cs.getClassName());
            if (!cs.getMethods().isEmpty() && asSource) {
                sourceMethodField.setText(cs.getMethods().get(0).getSignature());
            }
            return true;
        }
        return false;
    }

    private void refreshCallGraphFilters() {
        if (activeGraphMode != StudioGraphMode.CALL_GRAPH || activeSnapshot == null || busy) return;
        boolean needsAnalysis = (includeLibrariesBox.isSelected() && !activeSnapshot.getMetadata().isIncludesLibraries())
                || (includeConstructorsBox.isSelected() && !activeSnapshot.getMetadata().isIncludesConstructors());
        if (needsAnalysis) {
            if (centerTabs.getSelectedIndex() == 0) runActiveGraphModeAsync();
            else statusLabel.setText(I18n.t("点击构建图以加载新增的方法。", "Build graph to load additional methods."));
        } else {
            rebuildCallGraphViewFromSnapshot();
        }
    }

    private void switchGraphMode(StudioGraphMode mode) {
        this.activeGraphMode = mode;
        runActiveGraphModeAsync();
    }

    private String normalizeAndSyncWorkspacePath(String rawPath) {
        String normalized = ClasspathResolver.normalizeClassPathString(rawPath);
        if (!normalized.isEmpty() && !normalized.equals(rawPath)) {
            final String resolvedText = normalized;
            SwingUtilities.invokeLater(() -> workspacePathField.setText(resolvedText));
        }
        return normalized;
    }

    /** Soot has one global scene, including when several workbench windows are open. */
    private abstract static class SootWorker<T, V> extends SwingWorker<T, V> {
        @Override protected final T doInBackground() {
            synchronized (TestCaseDroid.config.SootConfig.class) {
                return analyze();
            }
        }

        protected abstract T analyze();
    }

    private void scanWorkspaceAsync(final boolean notifyOnComplete) {
        final String rawPath = workspacePathField.getText().trim();
        if (rawPath.isEmpty() || !new File(rawPath.split(java.util.regex.Pattern.quote(File.pathSeparator))[0]).exists()) {
            if (notifyOnComplete) {
                JOptionPane.showMessageDialog(this,
                        I18n.t("请选择存在的编译后 classes 目录、项目根目录或 JAR 文件。",
                                "Please select an existing classes directory, project folder, or JAR file."),
                        I18n.t("路径无效", "Invalid Workspace Path"),
                        JOptionPane.WARNING_MESSAGE);
            }
            return;
        }
        clearEvidence();
        if (notifyOnComplete) presetCombo.setSelectedIndex(-1);
        if (notifyOnComplete || presetCombo.getSelectedIndex() >= 0) {
            activeSnapshot = null;
            activeView = null;
            canvas.setGraphView(null);
            inspectorDetailsArea.setText("");
            nodeAiContextArea.setText("");
            callersModel.clear();
            calleesModel.clear();
            nodeStats.setText("");
            nodeName.setText("");
            aiReportPreviewArea.setText("");
            dataflowTableModel.setRowCount(0);
            classStructureArea.setText("");
            rawJimpleArea.setText("");
            for (JLabel metric : List.of(ovNodesVal, ovEdgesVal, ovCyclesVal, ovUnreachableVal, metricBlocksVal,
                    metricBranchesVal, metricComplexityVal, metricLoopsVal, metricUnitsVal, metricDeadStoresVal)) {
                metric.setText("—");
            }
            dataflowBannerLabel.setText("");
            workspaceIndex = null;
            rebuildExplorerTree();
        }
        setBusy(true, I18n.t("正在扫描工作区包、类与方法签名...", "Scanning workspace packages, classes, and method signatures..."));
        new SootWorker<WorkspaceScanner.WorkspaceIndex, Void>() {
            @Override
            protected WorkspaceScanner.WorkspaceIndex analyze() {
                String normalized = normalizeAndSyncWorkspacePath(rawPath);
                return WorkspaceScanner.scan(normalized);
            }

            @Override
            protected void done() {
                try {
                    workspaceIndex = get();
                    rebuildExplorerTree();
                    syncDefaultTargetIfMissingFromWorkspace(workspaceIndex);
                    positionSignatures();
                    setBusy(false, I18n.t(
                            String.format("扫描完成：%d 个包，%d 个类，%d 个方法 (%d ms)",
                                    workspaceIndex.getPackages().size(),
                                    workspaceIndex.getClasses().size(),
                                    workspaceIndex.getMethods().size(),
                                    workspaceIndex.getScanDurationMs()),
                            String.format("Indexed %d packages, %d classes, %d methods (%d ms)",
                                    workspaceIndex.getPackages().size(),
                                    workspaceIndex.getClasses().size(),
                                    workspaceIndex.getMethods().size(),
                                    workspaceIndex.getScanDurationMs())));
                    if (!notifyOnComplete && activeSnapshot == null && !workspaceIndex.getMethods().isEmpty()) {
                        if (presetCombo.getSelectedIndex() >= 0
                                && reachModeCombo.getSelectedItem() == UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE) {
                            runReachabilityAsync();
                        } else {
                            runActiveGraphModeAsync();
                        }
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, I18n.t("扫描已中断。", "Workspace scan interrupted."));
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    setBusy(false, I18n.t("扫描失败：", "Scan failed: ") + cause.getMessage());
                    if (notifyOnComplete) {
                        showErrorDialog(I18n.t("工作区扫描失败", "Workspace scan failed"), cause);
                    }
                }
            }
        }.execute();
    }

    private void syncDefaultTargetIfMissingFromWorkspace(WorkspaceScanner.WorkspaceIndex index) {
        if (index == null || index.getMethods().isEmpty()) {
            return;
        }
        String target = targetMethodField.getText().trim();
        if (target.startsWith("<TestCaseDroid.test.")
                && index.getMethods().stream().noneMatch(m -> m.getSignature().equals(target) || m.getIdeaReference().equals(target))) {
            targetMethodField.setText("");
        }
        String currentSig = sourceMethodField.getText().trim();
        for (WorkspaceScanner.MethodSummary ms : index.getMethods()) {
            if (ms.getSignature().equals(currentSig) || ms.getIdeaReference().equals(currentSig)) {
                return;
            }
        }
        // Pick first main() method, or first concrete non-constructor method
        WorkspaceScanner.MethodSummary chosen = null;
        for (WorkspaceScanner.MethodSummary ms : index.getMethods()) {
            if (ms.isMainMethod()) {
                chosen = ms;
                break;
            }
        }
        if (chosen == null) {
            for (WorkspaceScanner.MethodSummary ms : index.getMethods()) {
                if (ms.isConcrete() && !ms.isConstructor() && !ms.isStaticInitializer()) {
                    chosen = ms;
                    break;
                }
            }
        }
        if (chosen == null) {
            chosen = index.getMethods().get(0);
        }
        entryClassField.setText(chosen.getClassName());
        sourceMethodField.setText(chosen.getSignature());
    }

    private void rebuildExplorerTree() {
        treeRoot.removeAllChildren();
        if (workspaceIndex == null) {
            treeModel.reload();
            return;
        }
        String query = treeFilterField.getText().trim().toLowerCase(Locale.ROOT);
        for (WorkspaceScanner.PackageSummary pkg : workspaceIndex.getPackages()) {
            DefaultMutableTreeNode pkgNode = new DefaultMutableTreeNode(pkg);
            for (WorkspaceScanner.ClassSummary cls : pkg.getClasses()) {
                DefaultMutableTreeNode clsNode = new DefaultMutableTreeNode(cls);
                boolean classMatched = query.isEmpty()
                        || cls.getClassName().toLowerCase(Locale.ROOT).contains(query);
                for (WorkspaceScanner.MethodSummary m : cls.getMethods()) {
                    if (classMatched
                            || m.getMethodName().toLowerCase(Locale.ROOT).contains(query)
                            || m.getSignature().toLowerCase(Locale.ROOT).contains(query)) {
                        clsNode.add(new DefaultMutableTreeNode(m));
                    }
                }
                if (clsNode.getChildCount() > 0 || classMatched) {
                    pkgNode.add(clsNode);
                }
            }
            if (pkgNode.getChildCount() > 0) {
                treeRoot.add(pkgNode);
            }
        }
        treeModel.reload();
        if (!query.isEmpty()) {
            for (int i = 0; i < Math.min(100, workspaceTree.getRowCount()); i++) workspaceTree.expandRow(i);
            return;
        }
        for (int i = 0; i < Math.min(4, workspaceTree.getRowCount()); i++) {
            workspaceTree.expandRow(i);
        }
    }

    private void runActiveGraphModeAsync() {
        final String rawPath = workspacePathField.getText().trim();
        final String rawSource = sourceMethodField.getText().trim();
        final String algorithm = String.valueOf(algorithmCombo.getSelectedItem());
        final int maxDepth = (Integer) maxDepthSpinner.getValue();
        final int maxNodes = (Integer) maxNodesSpinner.getValue();
        final boolean includeLibs = includeLibrariesBox.isSelected();
        final boolean includeCtors = includeConstructorsBox.isSelected();
        final boolean includeExEdges = includeExceptionEdgesBox.isSelected();
        final StudioGraphMode mode = activeGraphMode;

        if (rawPath.isEmpty() || rawSource.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    I18n.t("请填写“类路径 / JAR”与“源 / 入口方法”。",
                            "Classpath and Source / Entry Method are required."),
                    I18n.t("缺少必要输入", "Missing Input"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        final long t0 = System.nanoTime();
        setBusy(true, I18n.t(
                "正在使用 Soot 4.7.1 (" + algorithm + ") 执行 " + mode + " 分析...",
                "Running " + mode + " analysis with Soot 4.7.1 (" + algorithm + ")..."));

        new SootWorker<Object, Void>() {
            @Override
            protected Object analyze() {
                String classPath = normalizeAndSyncWorkspacePath(rawPath);
                String sig = resolveSigOrThrow(rawSource, classPath);
                // Always sync entry class with the resolved source method's declaring class
                // so a stale Entry Class from an earlier preset never causes class-not-found!
                String cls = DataFlowAnalyzer.extractClassFromSignature(sig);
                SwingUtilities.invokeLater(() -> entryClassField.setText(cls));

                switch (mode) {
                    case CFG_UNIT:
                        return ControlFlowGraphAnalyzer.analyze(cls, sig, classPath, false, includeExEdges);
                    case CFG_BLOCK:
                        return ControlFlowGraphAnalyzer.analyze(cls, sig, classPath, true, includeExEdges);
                    case ICFG:
                        return InterproceduralCfgAnalyzer.analyze(
                                cls, sig, classPath, algorithm, Math.min(maxDepth, 8), maxNodes, includeCtors);
                    case CALL_GRAPH:
                    default:
                        CallGraphAnalysisOptions opts = new CallGraphAnalysisOptions()
                                .setMaxDepth(maxDepth)
                                .setMaxNodes(maxNodes)
                                .setIncludeLibraries(includeLibs)
                                .setIncludeConstructors(includeCtors);
                        return CallGraphAnalyzer.analyze(cls, sig, classPath, algorithm, opts);
                }
            }

            @Override
            protected void done() {
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                try {
                    Object res = get();
                    canvas.clearHighlightedPath();
                    if (res instanceof CallGraphSnapshot) {
                        activeSnapshot = (CallGraphSnapshot) res;
                        canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
                        rebuildCallGraphViewFromSnapshot();
                        refreshOverviewTab();
                    } else if (res instanceof ControlFlowGraphAnalyzer.CfgAnalysisResult) {
                        ControlFlowGraphAnalyzer.CfgAnalysisResult cfgRes =
                                (ControlFlowGraphAnalyzer.CfgAnalysisResult) res;
                        activeView = cfgRes.getGraphView();
                        canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
                        canvas.setGraphView(activeView);
                        if (!activeView.getNodes().isEmpty()) {
                            canvas.setSelectedNode(activeView.getNodes().get(0).getId());
                        }
                        populateDataFlowTab(cfgRes.getDataFlow(), null);
                    } else if (res instanceof InterproceduralCfgAnalyzer.IcfgAnalysisResult) {
                        InterproceduralCfgAnalyzer.IcfgAnalysisResult icfgRes =
                                (InterproceduralCfgAnalyzer.IcfgAnalysisResult) res;
                        activeView = icfgRes.getGraphView();
                        canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
                        canvas.setGraphView(activeView);
                        if (!activeView.getNodes().isEmpty()) {
                            canvas.setSelectedNode(activeView.getNodes().get(0).getId());
                        }
                    }
                    int n = activeView == null ? 0 : activeView.getNodes().size();
                    int e = activeView == null ? 0 : activeView.getEdges().size();
                    setBusy(false, I18n.t(
                            String.format("已完成 %s 分析 (%d ms)  •  %d 个节点，%d 条边", mode, ms, n, e),
                            String.format("Completed %s in %d ms  •  %d nodes, %d edges", mode, ms, n, e)));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, I18n.t("分析已中断。", "Analysis interrupted."));
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    setBusy(false, I18n.t("分析失败：", "Analysis failed: ") + cause.getMessage());
                    showErrorDialog(I18n.t("静态分析执行失败", "Static analysis failed"), cause);
                }
            }
        }.execute();
    }

    private void runReachabilityAsync() {
        final UnifiedReachabilityAnalyzer.Mode mode =
                (UnifiedReachabilityAnalyzer.Mode) reachModeCombo.getSelectedItem();
        final String rawPath = workspacePathField.getText().trim();
        final String entryCls = entryClassField.getText().trim();
        final String rawSource = sourceMethodField.getText().trim();
        final String rawTarget = targetMethodField.getText().trim();
        final String algorithm = String.valueOf(algorithmCombo.getSelectedItem());
        final int maxDepth = (Integer) maxDepthSpinner.getValue();
        final int maxPaths = (Integer) pathLimit.getValue();
        final boolean allClasses = workspaceScope.isSelected();
        final boolean libraries = includeLibrariesBox.isSelected();
        final boolean constructors = includeConstructorsBox.isSelected();

        if (rawPath.isEmpty() || rawTarget.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    I18n.t("请填写“类路径 / JAR”与“目标 / 汇点方法 (Sink)”。",
                            "Classpath and Target / Sink Method are required."),
                    I18n.t("缺少可达性参数", "Missing Reachability Input"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        clearEvidence();
        setBusy(true, I18n.t("正在搜索可达见证路径...", "Searching witness paths..."));
        new SootWorker<UnifiedReachabilityAnalyzer.ReachabilityResult, Void>() {
            @Override
            protected UnifiedReachabilityAnalyzer.ReachabilityResult analyze() {
                String classPath = normalizeAndSyncWorkspacePath(rawPath);
                String effectiveEntry = mode == UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE
                        && !allClasses ? entryCls : null;
                return UnifiedReachabilityAnalyzer.analyze(
                        mode, effectiveEntry, rawSource, rawTarget, classPath, algorithm, maxDepth, maxPaths,
                        libraries, constructors, false);
            }

            @Override
            protected void done() {
                try {
                    UnifiedReachabilityAnalyzer.ReachabilityResult res = get();
                    loadReachabilityResult(res);
                    setBusy(false, I18n.t(
                            "可达性分析完成：共发现 " + currentWitnessPaths.size() + " 条路径。",
                            "Reachability finished: " + currentWitnessPaths.size() + " path(s) found."));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, I18n.t("搜索已中断。", "Reachability search interrupted."));
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    setBusy(false, I18n.t("可达性分析失败：", "Reachability failed: ") + cause.getMessage());
                    showErrorDialog(I18n.t("可达性分析失败", "Reachability analysis failed"), cause);
                }
            }
        }.execute();
    }

    private void showWitnessDetails(UnifiedReachabilityAnalyzer.WitnessPath wp) {
        StringBuilder sb = new StringBuilder();
        sb.append(I18n.t("见证路径 #", "Witness Path #")).append(wp.getIndex())
                .append("  (").append(wp.getHopCount()).append(I18n.t(" 跳)\n", " hops)\n"));
        sb.append("    ").append(reachResult.getMode().name()).append("    ").append(reachResult.getAlgorithm()).append("\n\n");
        if (!wp.getArgumentOrigins().isEmpty()) {
            sb.append(I18n.t("目标实参来源  ", "Argument origins  ")).append(origins(wp)).append("\n\n");
        }
        sb.append(I18n.t("方法调用链：\n", "Method Call Chain:\n"));
        int step = 1;
        for (String sig : wp.getMethodSignatures()) {
            sb.append(String.format("  [%d] %s%n", step++, sig));
        }
        if (!wp.getStatementTrace().isEmpty()) {
            sb.append(I18n.t("\nJimple 语句 / 调用点证据：\n", "\nJimple Statement / Call-Site Evidence:\n"));
            for (String stmt : wp.getStatementTrace()) {
                sb.append("  • ").append(stmt).append('\n');
            }
        }
        agentPanel.setEvidence(reachResult, wp.getIndex());
        reachTraceArea.setText(sb.toString());
        reachTraceArea.setCaretPosition(0);
    }

    private void updateSourceState() {
        boolean unknown = (centerTabs.getSelectedIndex() == 1 || centerTabs.getSelectedIndex() == 4)
                && reachModeCombo.getSelectedItem() == UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE;
        sourceMethodField.setVisible(!unknown);
        sourceMethodLabel.setVisible(!unknown);
        entryClassField.setVisible(!unknown || !workspaceScope.isSelected());
        entryClassLabel.setVisible(!unknown || !workspaceScope.isSelected());
        revalidate();
    }

    private void positionSignatures() {
        for (JTextField field : List.of(entryClassField, sourceMethodField, targetMethodField)) {
            field.setToolTipText(field.getText());
            field.setCaretPosition(field.getText().length());
        }
    }

    private void refreshGraphStats() {
        resetZoomBtn.setText(Math.round(canvas.getZoom() * 100) + "%");
        clearPathBtn.setVisible(!canvas.getHighlightedPath().isEmpty());
        graphStats.setText(activeView == null ? "" : activeView.getNodes().size() + I18n.t(" 节点   ", " nodes   ")
                + activeView.getEdges().size() + I18n.t(" 边", " edges"));
    }

    private void clearEvidence() {
        reachResult = null;
        currentWitnessPaths = List.of();
        reachTableModel.setRowCount(0);
        resetEvidenceControls();
        canvas.clearHighlightedPath();
        refreshGraphStats();
    }

    private void resetEvidenceControls() {
        reachSummaryLabel.setText(I18n.t("选择起点和目标方法，或用未知入口回溯查找调用者。",
                "Set source and target, or search backwards from the target."));
        reachTraceArea.setText("");
        agentPanel.setEvidence(null, 0);
        saveEvidence.setEnabled(false);
        reviewPath.setEnabled(false);
        highlightOnGraphBtn.setEnabled(false);
    }

    public void loadReachabilityResult(UnifiedReachabilityAnalyzer.ReachabilityResult result) {
        clearEvidence();
        reachModeCombo.setSelectedItem(result.getMode());
        if (result.getEntryClass() != null) entryClassField.setText(result.getEntryClass());
        if (result.getSourceMethodSignature() != null) sourceMethodField.setText(result.getSourceMethodSignature());
        targetMethodField.setText(result.getTargetMethodSignature());
        workspaceScope.setSelected(result.getEntryClass() == null);
        positionSignatures();
        updateSourceState();
        reachResult = result;
        currentWitnessPaths = result.getPaths();
        for (UnifiedReachabilityAnalyzer.WitnessPath path : currentWitnessPaths) {
            reachTableModel.addRow(new Object[]{path.getIndex(), path.getHopCount(), origins(path), path.getSummary()});
        }
        saveEvidence.setEnabled(true);
        reviewPath.setEnabled(true);
        updateReachSummary();
        if (currentWitnessPaths.isEmpty()) {
            reachTraceArea.setText(ReachabilityReport.json(result));
            reachTraceArea.setCaretPosition(0);
            agentPanel.setEvidence(result, 0);
        } else {
            selectWitnessPath(1);
        }
    }

    /** Select a one-based witness, matching the JSON and CLI numbering. */
    public void selectWitnessPath(int index) {
        if (index < 1 || index > currentWitnessPaths.size()) throw new IllegalArgumentException("Unknown path #" + index);
        reachTable.setRowSelectionInterval(index - 1, index - 1);
        reachTable.scrollRectToVisible(reachTable.getCellRect(index - 1, 0, true));
    }

    private static String origins(UnifiedReachabilityAnalyzer.WitnessPath path) {
        if (path.getArgumentOrigins().isEmpty()) return "—";
        String value = String.join(", ", path.getArgumentOrigins());
        return I18n.isZh() ? value.replace("ENTRY_PARAMETER", "入口参数").replace("CONSTANT", "常量")
                .replace("UNKNOWN", "未知") : value;
    }

    private void updateReachSummary() {
        String status = reachResult.isReachable()
                ? currentWitnessPaths.size() + I18n.t(" 条路径", " paths")
                : reachResult.getLimits().isEmpty() ? I18n.t("范围内未找到路径", "No path in scope")
                : I18n.t("搜索未完成，无法判定", "Inconclusive");
        if (!reachResult.getLimits().isEmpty()) {
            status += I18n.t("    达到上限 ", "    Limited by ") + reachResult.getLimits();
        }
        reachSummaryLabel.setText(status + "    ·    " + reachResult.getDurationMs()
                + I18n.t(" ms    ·    静态路径不能证明漏洞可利用", " ms    ·    Static paths do not prove exploitability"));
        for (int i = 0; i < currentWitnessPaths.size(); i++) {
            reachTableModel.setValueAt(origins(currentWitnessPaths.get(i)), i, 2);
        }
    }

    private void exportEvidence() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("reachability.json"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Files.writeString(chooser.getSelectedFile().toPath(), ReachabilityReport.json(reachResult));
                statusLabel.setText(chooser.getSelectedFile().getAbsolutePath());
            } catch (IOException ex) {
                showErrorDialog(I18n.t("导出失败", "Export failed"), ex);
            }
        }
    }

    private void highlightSelectedWitnessOnGraph() {
        int row = reachTable.getSelectedRow();
        if (row < 0 || busy) return;
        List<String> chain = currentWitnessPaths.get(row).getMethodSignatures();
        if (chain.isEmpty()) return;
        if (!containsChain(chain)) {
            activeView = GraphViewBuilder.witness(chain);
            cgGranularityCombo.setVisible(false);
            granularityLabel.setVisible(false);
            modeCgBtn.setSelected(true);
            activeGraphMode = StudioGraphMode.CALL_GRAPH;
            canvas.setOrientation(CallGraphCanvas.LayoutOrientation.TOP_TO_BOTTOM);
            canvas.setGraphView(activeView);
            statusLabel.setText(I18n.t("仅展示所选路径，点击构建图可恢复完整调用图。",
                    "Showing this path only. Build graph to restore the full graph."));
        }
        centerTabs.setSelectedIndex(0);
        canvas.setHighlightedPath(chain);
        SwingUtilities.invokeLater(canvas::fitToViewport);
    }

    private boolean containsChain(List<String> chain) {
        if (activeView == null || activeView.findNode(chain.get(0)) == null) return false;
        for (int i = 1; i < chain.size(); i++) {
            String from = chain.get(i - 1);
            String to = chain.get(i);
            if (activeView.getEdges().stream().noneMatch(e -> e.getSource().equals(from)
                    && e.getTarget().equals(to))) return false;
        }
        return true;
    }

    private void runDataflowAnalysisAsync() {
        final String rawPath = workspacePathField.getText().trim();
        final String rawSource = sourceMethodField.getText().trim();
        if (rawPath.isEmpty() || rawSource.isEmpty()) {
            return;
        }
        setBusy(true, I18n.t("正在分析方法 Jimple IR、活跃变量与到达定值...",
                "Analyzing Jimple IR, Live Variables & Reaching Definitions..."));
        new SootWorker<Object[], Void>() {
            @Override
            protected Object[] analyze() {
                String classPath = normalizeAndSyncWorkspacePath(rawPath);
                String sig = resolveSigOrThrow(rawSource, classPath);
                String cls = DataFlowAnalyzer.extractClassFromSignature(sig);
                SwingUtilities.invokeLater(() -> entryClassField.setText(cls));
                DataFlowAnalyzer.MethodDataFlowSnapshot df =
                        DataFlowAnalyzer.analyze(cls, sig, classPath);
                ClassInfo ci = ClassInfoExtractor.extractClassInfo(cls, classPath);
                return new Object[]{df, ci};
            }

            @Override
            protected void done() {
                try {
                    Object[] pair = get();
                    DataFlowAnalyzer.MethodDataFlowSnapshot df =
                            (DataFlowAnalyzer.MethodDataFlowSnapshot) pair[0];
                    ClassInfo ci = (ClassInfo) pair[1];
                    populateDataFlowTab(df, ci);
                    centerTabs.setSelectedIndex(2);
                    setBusy(false, I18n.t(
                            "数据流分析完成：" + df.getMethodName() + "（" + df.getUnits().size()
                                    + " 条语句，圈复杂度 CC=" + df.getCyclomaticComplexity() + "）",
                            "Dataflow analyzed for " + df.getMethodName()
                                    + " (" + df.getUnits().size() + " units, CC=" + df.getCyclomaticComplexity() + ")"));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, I18n.t("数据流分析已中断。", "Dataflow analysis interrupted."));
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    setBusy(false, I18n.t("数据流分析失败：", "Dataflow failed: ") + cause.getMessage());
                    showErrorDialog(I18n.t("数据流分析失败", "Dataflow analysis failed"), cause);
                }
            }
        }.execute();
    }

    private void populateDataFlowTab(DataFlowAnalyzer.MethodDataFlowSnapshot df, ClassInfo ci) {
        if (df == null) {
            return;
        }
        dataflowBannerLabel.setText(df.getMethodSignature());
        dataflowBannerLabel.setToolTipText(df.getMethodSignature());
        classStructureArea.setText("");
        metricBlocksVal.setText(String.valueOf(df.getBasicBlockCount()));
        metricUnitsVal.setText(String.valueOf(df.getUnits().size()));
        metricBranchesVal.setText(String.valueOf(df.getBranchCount()));
        metricLoopsVal.setText(String.valueOf(df.getLoopBackEdgeCount()));
        metricComplexityVal.setText(String.valueOf(df.getCyclomaticComplexity()));
        metricDeadStoresVal.setText(String.valueOf(df.getDeadStoreCount()));
        metricDeadStoresVal.setForeground(df.getDeadStoreCount() > 0
                ? WorkbenchTheme.palette().rose : WorkbenchTheme.palette().emerald);

        dataflowTableModel.setRowCount(0);
        for (DataFlowAnalyzer.UnitRow row : df.getUnits()) {
            dataflowTableModel.addRow(new Object[]{
                    row.getIndex(),
                    row.getSourceLine() > 0 ? row.getSourceLine() : "—",
                    row.getKind(),
                    row.getStatement(),
                    String.join(", ", row.getLiveIn()),
                    String.join(", ", row.getLiveOut()),
                    String.join("; ", row.getDefUseLinks()),
                    row.isDeadStore() ? "DEAD STORE" : "OK"
            });
        }
        rawJimpleArea.setText(df.getRawJimple());
        rawJimpleArea.setCaretPosition(0);
        if (ci != null) {
            classStructureArea.setText(ci.toString());
            classStructureArea.setCaretPosition(0);
        }
    }

    private void rebuildCallGraphViewFromSnapshot() {
        if (activeSnapshot == null) {
            return;
        }
        CallGraphGranularity gran = (CallGraphGranularity) cgGranularityCombo.getSelectedItem();
        if (gran == null) {
            gran = CallGraphGranularity.METHOD;
        }
        activeView = GraphViewBuilder.build(
                activeSnapshot,
                gran,
                (Integer) maxDepthSpinner.getValue(),
                includeLibrariesBox.isSelected(),
                includeConstructorsBox.isSelected());
        canvas.setGraphView(activeView);
        if (!activeView.getNodes().isEmpty()) {
            canvas.setSelectedNode(activeView.getNodes().get(0).getId());
        }
    }

    private void refreshOverviewTab() {
        if (activeSnapshot == null) {
            return;
        }
        ovNodesVal.setText(String.valueOf(activeSnapshot.getNodes().size()));
        ovEdgesVal.setText(String.valueOf(activeSnapshot.getEdges().size()));
        ovCyclesVal.setText(String.valueOf(activeSnapshot.getRecursiveComponents().size()));
        ovUnreachableVal.setText(String.valueOf(activeSnapshot.getUnreachableApplicationMethods().size()));

        CallGraphDetailLevel level = (CallGraphDetailLevel) reportDetailCombo.getSelectedItem();
        if (level == null) {
            level = CallGraphDetailLevel.STANDARD;
        }
        CallGraphGranularity gran = (CallGraphGranularity) cgGranularityCombo.getSelectedItem();
        if (gran == null) {
            gran = CallGraphGranularity.METHOD;
        }
        aiReportPreviewArea.setText(CallGraphReportExporter.toMarkdown(
                CallGraphReportExporter.createReport(activeSnapshot, gran, level)));
        aiReportPreviewArea.setCaretPosition(0);
    }

    private void refreshInspectorForNode(String nodeId) {
        if (activeView == null || nodeId == null) {
            return;
        }
        GraphView.Node node = activeView.findNode(nodeId);
        if (node == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        nodeName.setText(node.getDetails().getOrDefault("method", node.getLabel()).toString());
        nodeName.setToolTipText(nodeId);
        nodeStats.setText(I18n.t("深度 ", "Depth ") + node.getDepth() + I18n.t("     入边 ", "     In ")
                + node.getFanIn() + I18n.t("     出边 ", "     Out ") + node.getFanOut());
        sb.append(node.getId()).append("\n\n");
        if (node.isRecursive()) sb.append(I18n.t("递归调用", "Recursive")).append("\n\n");
        for (Map.Entry<String, Object> entry : node.getDetails().entrySet()) {
            if (List.of("signature", "class", "method", "package").contains(entry.getKey())) continue;
            sb.append(entry.getKey()).append("\n").append(entry.getValue()).append("\n\n");
        }
        inspectorDetailsArea.setText(sb.toString());
        inspectorDetailsArea.setCaretPosition(0);

        callersModel.clear();
        calleesModel.clear();
        for (GraphView.Edge e : activeView.getEdges()) {
            if (e.getTarget().equals(nodeId) && !callersModel.contains(e.getSource())) {
                callersModel.addElement(e.getSource());
            }
            if (e.getSource().equals(nodeId) && !calleesModel.contains(e.getTarget())) {
                calleesModel.addElement(e.getTarget());
            }
        }

        CallGraphDetailLevel level = (CallGraphDetailLevel) reportDetailCombo.getSelectedItem();
        nodeAiContextArea.setText(CallGraphReportExporter.nodeContext(
                activeView, nodeId, level == null ? CallGraphDetailLevel.STANDARD : level));
        nodeAiContextArea.setCaretPosition(0);
    }

    // ────────────────────────── Helpers & Renderers ──────────────────────────

    private JPanel registerSurface(JPanel panel) {
        panel.setOpaque(true);
        panel.setBackground(WorkbenchTheme.palette().surface);
        surfacePanels.add(panel);
        return panel;
    }

    private void refreshSurfaceThemeColors() {
        WorkbenchTheme.Palette p = WorkbenchTheme.palette();
        setBackground(p.appBg);
        for (JPanel s : surfacePanels) {
            s.setBackground(p.surface);
        }
        for (JButton b : new JButton[]{runPrimaryBtn, findPathsBtn, analyzeMethodBtn, exportBundleBtn}) {
            WorkbenchTheme.stylePrimaryButton(b);
        }
        updateLabelsThemeRecursively(this, p);
        canvas.repaint();
        repaint();
    }

    private void updateLabelsThemeRecursively(Container root, WorkbenchTheme.Palette p) {
        for (Component c : root.getComponents()) {
            if (c instanceof JLabel && c != metricDeadStoresVal) {
                Font f = c.getFont();
                if (f != null && f.getSize() <= 11 && f.isBold()) {
                    c.setForeground(p.textMuted);
                } else {
                    c.setForeground(p.textPrimary);
                }
            }
            if (c instanceof Container) {
                updateLabelsThemeRecursively((Container) c, p);
            }
        }
        statusLabel.setForeground(p.textSecondary);
        engineMetaLabel.setForeground(p.textMuted);
    }

    private static String resolveSigOrThrow(String raw, String classPath) {
        String value = raw.trim();
        if (value.contains("#")) {
            String resolved = SignatureSearch.getMethodSignatureByIDEARef(value, classPath);
            if (resolved == null) {
                throw new IllegalArgumentException(I18n.t(
                        "无法在指定类路径中解析方法引用：" + value,
                        "Could not resolve IDEA method reference: " + value));
            }
            return resolved;
        }
        if (!value.startsWith("<") || !value.endsWith(">")) {
            throw new IllegalArgumentException(I18n.t(
                    "方法格式需为完整 Soot 签名（<类名: 返回类型 方法(参数)>）或 IDEA 引用（类名#方法(参数)）：" + value,
                    "Method must be a Soot signature (<Class: ret m(args)>) or Class#method(args): " + value));
        }
        return value;
    }

    private void browseWorkspace() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setDialogTitle(I18n.t(
                "选择 classes 目录、项目根目录或 JAR 文件",
                "Select compiled classes directory, project folder, or JAR"));
        File cur = new File(workspacePathField.getText().trim());
        if (cur.exists()) {
            chooser.setSelectedFile(cur);
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            String chosen = chooser.getSelectedFile().getAbsolutePath();
            try {
                chosen = ClasspathResolver.normalizeClassPathString(chosen);
            } catch (RuntimeException ignored) {
            }
            workspacePathField.setText(chosen);
            scanWorkspaceAsync(true);
        }
    }

    private void exportCanvasPng() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("testcasedroid-graph.png"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path p = chooser.getSelectedFile().toPath();
            if (!p.toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
                p = p.resolveSibling(p.getFileName() + ".png");
            }
            try {
                canvas.writePng(p);
                JOptionPane.showMessageDialog(this,
                        I18n.t("PNG 已保存至：\n", "Saved PNG to:\n") + p.toAbsolutePath());
            } catch (IOException ex) {
                showErrorDialog(I18n.t("PNG 导出失败", "PNG export failed"), ex);
            }
        }
    }

    private void exportCanvasDot() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File("testcasedroid-graph.dot"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path p = chooser.getSelectedFile().toPath();
            if (!p.toString().toLowerCase(Locale.ROOT).endsWith(".dot")) {
                p = p.resolveSibling(p.getFileName() + ".dot");
            }
            try {
                canvas.writeDot(p);
                JOptionPane.showMessageDialog(this,
                        I18n.t("DOT 文件已保存至：\n", "Saved DOT to:\n") + p.toAbsolutePath());
            } catch (IOException ex) {
                showErrorDialog(I18n.t("DOT 导出失败", "DOT export failed"), ex);
            }
        }
    }

    private void exportAiBundle() {
        if (activeSnapshot == null) {
            JOptionPane.showMessageDialog(this,
                    I18n.t("请先运行一次调用图分析。", "Run a Call Graph analysis first."));
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle(I18n.t("选择 AI 报告导出目录", "Select AI Report Bundle Directory"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                CallGraphReportExporter.writeAiBundle(chooser.getSelectedFile().toPath(), activeSnapshot);
                JOptionPane.showMessageDialog(this,
                        I18n.t("AI 分层报告包已导出至：\n", "AI bundle exported to:\n")
                                + chooser.getSelectedFile().getAbsolutePath());
            } catch (IOException ex) {
                showErrorDialog(I18n.t("报告导出失败", "AI bundle export failed"), ex);
            }
        }
    }

    private void setBusy(boolean busy, String message) {
        this.busy = busy;
        boolean cg = activeGraphMode == StudioGraphMode.CALL_GRAPH;
        cgGranularityCombo.setVisible(cg);
        cgGranularityCombo.setEnabled(!busy && activeSnapshot != null);
        granularityLabel.setVisible(cg);
        for (JComponent item : List.of(runPrimaryBtn, browseBtn, scanBtn, findPathsBtn, analyzeMethodBtn,
                modeCgBtn, modeCfgUnitBtn, modeCfgBlockBtn, modeIcfgBtn, useSourceBtn, useSinkBtn, inspectDfQuickBtn,
                presetCombo, reachModeCombo, algorithmCombo, pathLimit, workspaceScope, swapSourceSinkBtn,
                maxDepthSpinner, maxNodesSpinner, includeExceptionEdgesBox, includeConstructorsBox, includeLibrariesBox)) {
            item.setEnabled(!busy);
        }
        for (JTextField field : List.of(workspacePathField, sourceMethodField, targetMethodField, entryClassField)) {
            field.setEditable(!busy);
        }
        progressBar.setVisible(busy);
        statusLabel.setText(message);
    }

    private void showErrorDialog(String title, Throwable error) {
        String detail = error == null ? "Unknown error" : (error.getClass().getSimpleName() + ": " + error.getMessage());
        JOptionPane.showMessageDialog(this,
                title + "\n" + detail,
                "TestCaseDroid Studio", JOptionPane.ERROR_MESSAGE);
    }

    private JComponent wrapListWithHeader(JLabel headerLabel, final JList<String> list) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        headerLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 11f));
        p.add(headerLabel, BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    canvas.setSelectedNode(list.getSelectedValue());
                }
            }
        });
        return p;
    }

    private JComponent kpiCard(JLabel captionLabel, JLabel valueLabel) {
        JPanel card = registerSurface(new JPanel(new BorderLayout(0, 4)));
        card.setBorder(WorkbenchTheme.cardBorder());
        captionLabel.setFont(WorkbenchTheme.uiFont(Font.BOLD, 10.5f));
        captionLabel.setForeground(WorkbenchTheme.palette().textMuted);
        card.add(captionLabel, BorderLayout.NORTH);
        card.add(valueLabel, BorderLayout.CENTER);
        return card;
    }

    private static JLabel metricValueLabel(String initial) {
        JLabel l = new JLabel(initial);
        l.setFont(WorkbenchTheme.uiFont(Font.BOLD, 20f));
        l.setForeground(WorkbenchTheme.palette().textPrimary);
        return l;
    }

    private static void styleSectionHeader(JLabel label) {
        label.setFont(WorkbenchTheme.uiFont(Font.BOLD, 12.5f));
        label.setForeground(WorkbenchTheme.palette().textMuted);
    }

    private static JTextArea monoArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(WorkbenchTheme.codeFont(Font.PLAIN, 14f));
        area.setTabSize(2);
        area.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        return area;
    }

    /** Keep complete signatures editable and copyable, even when the sidebar is narrow. */
    private static final class SignatureField extends JTextField {
        SignatureField(String value, int columns) {
            super(value, columns);
        }

        @Override protected void paintComponent(java.awt.Graphics graphics) {
            if (hasFocus() || getFontMetrics(getFont()).stringWidth(getText()) < getWidth() - 18) {
                super.paintComponent(graphics);
                return;
            }
            String value = getText();
            int colon = value.indexOf(": ");
            if (colon >= 0) {
                value = value.substring(colon + 2, value.endsWith(">") ? value.length() - 1 : value.length());
                value = value.substring(value.indexOf(' ') + 1);
            } else if (value.contains("#")) {
                value = value.substring(value.indexOf('#') + 1);
            } else {
                value = value.substring(value.lastIndexOf('.') + 1);
            }
            java.awt.Graphics g = graphics.create();
            try {
                int pad = getInsets().left;
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(getForeground());
                g.setFont(getFont());
                java.awt.FontMetrics fm = g.getFontMetrics();
                int len = value.length();
                while (len > 1 && fm.stringWidth(value.substring(0, len)) > getWidth() - pad * 2 - 14) len--;
                g.drawString(value.substring(0, len) + (len == value.length() ? "" : "…"), pad,
                        (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            } finally {
                g.dispose();
            }
        }

        @Override public String getToolTipText() {
            return getText();
        }
    }

    private static final class PresetRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value == null) l.setText(I18n.t("选择示例", "Select example"));
            if (value instanceof WorkspaceScanner.PresetCase) {
                String en = ((WorkspaceScanner.PresetCase) value).getTitle();
                if (I18n.isZh()) {
                    if (en.equals("Argument origins")) {
                        l.setText("参数来源与常量对照");
                    } else if (en.startsWith("Diamond")) {
                        l.setText("菱形调用图 (Diamond CG)");
                    } else if (en.startsWith("Interface")) {
                        l.setText("接口多态分派 (CHA vs Spark)");
                    } else if (en.startsWith("Mutual")) {
                        l.setText("互递归与环退出 (Recursion)");
                    } else if (en.startsWith("CFG")) {
                        l.setText("循环与分支控制流 (CFG & Dataflow)");
                    } else if (en.startsWith("Multilevel")) {
                        l.setText("多层业务调用链 (Library Service)");
                    } else {
                        l.setText(en);
                    }
                } else {
                    l.setText(en);
                }
            }
            return l;
        }
    }

    private static final class ReachModeRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof UnifiedReachabilityAnalyzer.Mode) {
                UnifiedReachabilityAnalyzer.Mode m = (UnifiedReachabilityAnalyzer.Mode) value;
                if (I18n.isZh()) {
                    switch (m) {
                        case CG:
                            l.setText("CG 调用图");
                            break;
                        case CFG:
                            l.setText("CFG 方法内路径");
                            break;
                        case ICFG:
                            l.setText("ICFG 上下文敏感跨过程路径");
                            break;
                        case BICFG:
                            l.setText("BICFG 逆向调用链");
                            break;
                        case UNKNOWN_SOURCE:
                            l.setText("未知入口回溯");
                            break;
                        default:
                            l.setText(m.getDisplayName());
                    }
                } else {
                    l.setText(m == UnifiedReachabilityAnalyzer.Mode.UNKNOWN_SOURCE ? "Unknown source" : m.getDisplayName());
                }
            }
            return l;
        }
    }

    private static final class ExplorerTreeRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                                                      boolean expanded, boolean leaf, int row, boolean hasFocus) {
            JLabel label = (JLabel) super.getTreeCellRendererComponent(
                    tree, value, sel, expanded, leaf, row, hasFocus);
            WorkbenchTheme.Palette p = WorkbenchTheme.palette();
            if (value instanceof DefaultMutableTreeNode) {
                Object obj = ((DefaultMutableTreeNode) value).getUserObject();
                if (obj instanceof WorkspaceScanner.PackageSummary) {
                    label.setIcon(WorkbenchTheme.badgeIcon("P", p.surfaceAlt, p.textSecondary));
                } else if (obj instanceof WorkspaceScanner.ClassSummary) {
                    WorkspaceScanner.ClassSummary cs = (WorkspaceScanner.ClassSummary) obj;
                    Color bg = cs.isInterfaceClass() ? p.emeraldSoft : (cs.isEnumClass() ? p.violetSoft : p.accentSoft);
                    Color fg = cs.isInterfaceClass() ? p.emerald : (cs.isEnumClass() ? p.violet : p.accent);
                    label.setIcon(WorkbenchTheme.badgeIcon(cs.getKindBadge(), bg, fg));
                } else if (obj instanceof WorkspaceScanner.MethodSummary) {
                    WorkspaceScanner.MethodSummary ms = (WorkspaceScanner.MethodSummary) obj;
                    if (ms.isMainMethod()) {
                        label.setIcon(WorkbenchTheme.badgeIcon("M", p.amberSoft, p.amber));
                    } else {
                        label.setIcon(WorkbenchTheme.badgeIcon("m", p.emeraldSoft, p.emerald));
                    }
                    label.setToolTipText(ms.getSignature());
                }
            }
            return label;
        }
    }

    private final class GraphNodeListRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
            if (activeView != null && value != null) {
                GraphView.Node node = activeView.findNode(value.toString());
                if (node != null) {
                    l.setText(node.getLabel());
                    l.setToolTipText(node.getId());
                }
            }
            return l;
        }
    }

    private static final class DataflowRowRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (c instanceof JComponent) ((JComponent) c).setToolTipText(String.valueOf(value));
            if (!isSelected) {
                Object flag = table.getModel().getValueAt(row, 7);
                if ("DEAD STORE".equals(flag)) {
                    c.setBackground(WorkbenchTheme.palette().roseSoft);
                    c.setForeground(WorkbenchTheme.palette().rose);
                } else {
                    c.setBackground(WorkbenchTheme.palette().surface);
                    c.setForeground(WorkbenchTheme.palette().textPrimary);
                }
            }
            return c;
        }
    }
}
