# TestCaseDroid

TestCaseDroid 是一个基于 [Soot 4.7.1](https://github.com/soot-oss/soot) 构建的现代化 Java 程序静态分析与可视化工作台，支持调用图（CG）、控制流图（CFG）、过程间控制流图（ICFG）、正/逆向与未知源漏洞路径可达性分析、方法内数据流分析（活跃变量 / 到达定值 / 死存储检测），并提供基于 **FlatLaf** 的浅色/深色双主题 Swing 桌面 IDE 工作台。

## 核心能力概览

| 能力 | CLI 参数 / 入口 | 说明 |
| --- | --- | --- |
| **现代 Swing 工作台** | `TestCaseDroid-1.5.0-gui-all.jar` 或 `--visualize` | 一体化桌面分析环境：包/类/方法导航树、CG/CFG/ICFG 交互画布+小地图、路径高亮、Jimple 与数据流检查器 |
| **构建调用图 (CG)** | `--graphType cg` | 支持 `CHA`、`RTA`、`VTA`、`Spark`；对非静态/带参入口自动生成接收者与参数分配桩 |
| **构建控制流图 (CFG)** | `--graphType cfg` / `rcfg` | 支持美化/原始 CFG 导出，GUI 内支持语句级（Statements）与基本块级（Basic Blocks）双视图 |
| **构建过程间图 (ICFG)** | `--graphType icfg` | 完整识别 `InvokeStmt` 与 `AssignStmt` 调用点，精确连接调用边（`CALL`）与返回边（`RETURN`） |
| **多模式可达性分析** | `--reachability cg\|cfg\|icfg\|bicfg` | 支持调用图简单路径、方法内语句路径、上下文敏感过程间路径及逆向回溯 |
| **未知源汇点回溯** | `--reachability unknown` | 仅指定目标汇点（Sink），自动搜索所有可达的应用入口/根调用链（漏洞影响面与可达性定位） |
| **方法内数据流分析** | `--dataflow` (`-df`) | 输出方法基本块/圈复杂度统计、逐语句 **Live-In / Live-Out 活跃变量**、**Def-Use 到达定值链**与**死存储（Dead Store）标记** |
| **工作区类与方法扫描** | `--scan` (`-sc`) | 自动扫描目录或 JAR 中的所有包、类、修饰符与方法签名 |
| **纯静态类结构提取** | `--classInfo true` (`-ci`) | 纯 Soot 静态提取父类、接口、字段、编译期常量、Jimple IR 与圈复杂度（零反射实例化） |
| **AI 分层报告** | `--reportOutput` (`-ro`) | 输出 UTF-8 JSON 与 Markdown，包含 `summary`、`standard`、`detailed` 三档上下文 |

调用图支持 `CHA`（默认）、`Spark`、`VTA` 和 `RTA`：

| 算法 | 特点 | 适合场景 |
| --- | --- | --- |
| `CHA` | 快、保守，按类继承层次保留候选实现 | 初次探索、高召回率影响面评估 |
| `Spark` | 基于流不敏感指针分析（自动为实例入口合成分配点），精度高 | 消除未实例化实现类误报、精确追踪多态分派 |
| `VTA` | 基于变量类型传播分析 | 精度与开销折中 |
| `RTA` | 基于可达实例化类型集裁剪 CHA | 快速剔除全程序从未实例化的子类型 |

## 环境与构建

推荐环境：

- **JDK 11+**（支持 JDK 11 / 17 / 21+；内置 Soot `4.7.1` + ASM `9.9.1` 支持现代高版本字节码）
- **Maven 3.8+**
- **Graphviz**（可选；没有 Graphviz 仍会生成 `.dot` 文件，且 GUI 画布自带原生高分屏 PNG 导出）

运行全部单元测试（53 项 JUnit 5 测试）：

```bash
mvn clean test
```

打包 CLI/GUI、thin/all 四种 JAR：

```bash
mvn clean package
```

产物位于：

```text
target/
├── TestCaseDroid-1.5.0.jar           # CLI thin
├── TestCaseDroid-1.5.0-cli-all.jar   # CLI，自带全部依赖
├── TestCaseDroid-1.5.0-gui.jar       # GUI thin
├── TestCaseDroid-1.5.0-gui-all.jar   # GUI，自带全部依赖（双击或直接运行）
└── lib/                              # 两个 thin JAR 共用的运行依赖
```

## 现代 Swing 静态分析工作台（TestCaseDroid Studio）

直接启动一体化桌面工作台：

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

也可以携带命令行参数直接加载指定项目与入口方法：

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.CallGraphExamples \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()"
```

![浅色主题工作台：左侧包/类/方法树与分析域配置，中央交互式贝塞尔图画布（含见证路径分步高亮与实时缩略小地图），右侧节点详情与上下游跳转](./README.assets/callgraph-explorer.png)

![深色主题工作台：方法内 Jimple IR、逐语句活跃变量（Live-In/Live-Out）、Def-Use 定值链与死存储高亮检查器](./README.assets/workbench-dark.png)

工作台核心特性：

- **FlatLaf 现代浅色 / 深色双主题**：右上角一键切换主题，支持文件/目录直接拖拽（Drag & Drop）加载与内置典型案例（Quick Presets）一键体验；
- **工作区包/类/方法树浏览器**：自动扫描全部类与方法签名，支持模糊检索与右键快捷操作（分析调用图、查看 CFG/ICFG、检查 Jimple 数据流、设为起点 Source / 汇点 Sink、一键反查所有可达入口）；
- **多模式 Graph Studio 画布**：一键切换 `Call Graph`、`CFG (Stmts)`、`CFG (Blocks)`、`ICFG`，内置重心启发式（Barycenter）交叉最小化布局、水平（`LR`）/ 垂直（`TB`）方向切换、`Ctrl + 滚轮` 光标中心缩放、拖拽平移与**右下角交互式缩略小地图（Minimap）**；
- **可达性与未知源漏洞路径追踪**：支持 `CG` / `CFG` / `ICFG` / `Backward ICFG` / `Unknown Source (All Entries -> Sink)` 五种引擎，点击任意见证路径即可在画布上以 `1..N` 步骤徽标高亮整条链路；
- **Jimple IR 与数据流检查器**：展示方法基本块、分支、循环回边、圈复杂度与死存储指标卡片，逐语句对照查看 `Live-In`、`Live-Out`、`Def-Use` 链及 `DEAD STORE` 告警。

## 命令行参数

| 短参数 | 长参数 | 说明 |
| --- | --- | --- |
| `-p` | `--path` | 待分析的 classes 目录或 JAR；多个条目使用当前系统的 classpath 分隔符 |
| `-ec` | `--entryClass` | 入口类全限定名（当可通过 `-sms` 推断或使用 `-r unknown` 时可省略） |
| `-sms` | `--sourceMethodSig` | 源/入口方法的 Soot 签名或 IDEA 引用（`Class#method(params)`） |
| `-tms` | `--targetMethodSig` | 目标/汇点方法的 Soot 签名或 IDEA 引用 |
| `-gt` | `--graphType` | `cg`、`cfg`（美化）、`rcfg`（原始）或 `icfg` |
| `-r` | `--reachability` | `cg`、`cfg`、`icfg`、`bicfg` 或 `unknown`（任意入口 -> 目标汇点） |
| `-cga` | `--callGraphAlgorithm` | `CHA`（默认）、`Spark`、`VTA` 或 `RTA` |
| `-df` | `--dataflow` | 对源方法执行 Jimple、活跃变量、到达定值/Def-Use 与死存储分析 |
| `-sc` | `--scan` | 扫描并列出 `--path` 下所有包、类与方法数量 |
| `-viz` | `--visualize` | 打开现代 Swing 静态分析工作台 |
| `-ro` | `--reportOutput` | AI 报告输出目录；不指定档位时生成推荐的三档报告包 |
| `-dl` | `--detailLevel` | `summary`、`standard` 或 `detailed` |
| `-gr` | `--granularity` | `package`、`class`、`method` 或 `call-site` |
|  | `--maxDepth` | 提取深度上限，默认 `12` |
|  | `--maxNodes` | 方法节点上限，默认 `2000` |
|  | `--includeLibraries` | 将第三方库/JDK 方法加入快照 |
|  | `--includeConstructors` | 将构造器和类初始化器加入快照 |
| `-mn` | `--methodName` | 模糊搜索方法名，或解析 IDEA 引用 |
| `-ci` | `--classInfo` | 传 `true` 时静态提取类结构、常量字段与方法复杂度 |
| `-h` | `--help` | 显示帮助 |

## CLI 快速示例

### 1. 未知源方法汇点回溯（查找所有能到达危险 Sink 的入口链路）

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.StaticAnalysisFixtures \
  --reachability unknown \
  --targetMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dangerSqlSink(java.lang.String)"
```

### 2. 方法内数据流分析（Live Variables + Def-Use + Dead Store）

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dataflowTarget(int)" \
  --dataflow
```

### 3. 查询 CG 菱形多路径

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --reachability cg \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --targetMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondSink()"
```

![CLI 输出：成功找到三条调用路径](./README.assets/cli-three-paths.png)

### 4. 生成面向 AI 的三档分层报告包

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --reportOutput sootOutput/reports
```

## 内置调用图样例

仓库内置 `CallGraphExamples` 与 `StaticAnalysisFixtures` 两套无外部依赖的标准静态分析基准样例：

- **菱形汇合（Diamond）**：保留共享汇合节点后的多条独立简单路径；
- **互递归环（Mutual Recursion）**：有界终止并准确识别强连通分量与退出边；
- **方法重载（Overload）**：精确区分参数签名；
- **跨过程接口多态分派（CHA vs Spark/RTA）**：对比保守类层次分析与指针/实例化裁剪精度；
- **非静态带参实例入口（Synthetic Allocation Harness）**：验证 `Spark`/`VTA`/`RTA` 对实例入口接收者与引用参数的分派解析。

![菱形调用图：三条路径在 shared 节点汇合](./README.assets/callgraph-diamond.png)

## 项目结构

```text
src/main/java/TestCaseDroid/
├── analysis/
│   ├── dataflow/             # 活跃变量、到达定值/Def-Use 与死存储分析
│   ├── info/                 # 工作区扫描器、纯静态类结构提取与签名解析
│   ├── reachability/         # CG / CFG / ICFG / 逆向 / 未知源统一可达性引擎
│   └── report/               # 调用图/CFG/ICFG 视图构建与 AI 分层报告导出
├── config/SootConfig.java    # Soot 4.7.1 隔离场景、算法与非静态入口合成桩配置
├── graph/                    # DOT / PNG 图构建与导出工具
├── test/callgraph/           # 内置静态分析与数据流标准测试靶场
├── utils/                    # DOT、文件与 Soot 辅助工具
├── visualization/            # FlatLaf 现代浅/深色 Swing 静态分析工作台
└── TestCaseDroidApplication.java
```

## License

[MIT](./LICENSE)
