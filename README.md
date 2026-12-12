# TestCaseDroid

TestCaseDroid 用 [Soot 4.7.1](https://github.com/soot-oss/soot) 分析编译后的 Java 类和 JAR。可以在 IDEA 风格的 Desktop Full 或 Swing 工作台中浏览调用图、定位已知目标方法、检查参数来源，也可以用 CLI 导出分层报告或单次查询的 JSON 证据。静态分析可离线运行，AI 复核按需启用。

## Desktop Full · Windows x64

在 [GitHub Actions → CI](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) 打开对应提交的成功构建，登录后下载并解压 **desktop-full-windows** 工件。打版本标签后也会在 [Releases](https://github.com/NiceAsiv/TestCaseDroid/releases) 提供独立下载。

- **安装版**：运行 `TestCaseDroid-1.5.0-desktop-full-win-x64.msi`（管理员权限），从开始菜单启动 TestCaseDroid。在 Windows「已安装的应用」中卸载。升级时关闭程序再安装较高版本；同版本的不同 CI 构建先卸载再安装，或使用 ZIP。
- **便携版**：完整解压 `TestCaseDroid-1.5.0-desktop-full-win-x64.zip`，运行 `TestCaseDroid.exe`，保留 DLL、`resources` 和 `locales`。
- **校验**：用 PowerShell `Get-FileHash .\*.msi -Algorithm SHA256` 与同次构建的 `SHA256SUMS.txt` 对照。MSI 未做 Authenticode 签名，哈希校验不等于发布者身份验证。

包内已有 Electron、Vue 界面、Java 21 运行时、Soot 和 OPPO Sans 4.0。常规分析不需要系统 Java、Node.js、Python 或 Graphviz。可选的 [AI 复核](#可选的-ai-复核) 仍需单独配置 Python、mini-swe-agent 与模型服务。

![Desktop Full：菱形调用图中第二条路径高亮](./README.assets/desktop-path.png)

1. 首次启动自动打开「菱形调用图」。进入「可达性」点击「搜索路径」，选中第 2 条，点击「图中定位」查看带编号的四个方法。
2. 从顶栏切到「参数来源与常量」，对比常量与入口参数两种传参路径。选择一行，点击「复核证据」查看将发送的 JSON。只有点击「发送证据并复核」才请求模型。
3. 自己的项目先编译，点击「打开目录」选择编译目录，或「打开 JAR」选择归档。单击树中的方法设为起点；点击左下方的目标方法框后，再从树中选择目标。停止分析会结束 Java 进程并关闭当前工作区。
4. 在「关系图」中选择调用图粒度，或切到 CFG、基本块 CFG、ICFG。节点搜索框中按 Enter 可循环定位，滚轮缩放、拖动画布，右下角可导出 SVG。切换粒度复用调用图快照。工作台限制单次 CG / ICFG 提取最多 1,500 个节点，画布与 SVG 最多显示 300 个节点和 650 条边。需要更多上下文可用 CLI 的 `--reportOutput`。
5. 在「数据流」分析当前起点方法。在「报告」中按调用图快照生成摘要、标准或详细报告，导出 JSON 或 Markdown。
6. 复核已知问题时，在「可达性 → CG 调用链」选择空引用或整数除零，并填写目标方法内的源码行号。界面分别显示方法是否可达和每条路径的条件证据。

![Desktop Full：对照常量和入口参数](./README.assets/desktop-reach.png)

[查看递归图浅色主题](./README.assets/desktop-light.png) · [查看 AI 复核前的证据预览](./README.assets/desktop-review.png)

### 从源码构建 Desktop Full

构建机需要 Windows x64、JDK 21、Maven、Node.js 24 或更新版本和 7-Zip（`7z` 在 PATH 上）。`DESKTOP_JDK` 或 `JAVA_HOME` 应指向 JDK 21 根目录。从干净的源码目录执行：

```powershell
mvn package
cd desktop
npm ci
npm run pack
npm run smoke
npm run archive
npm run msi
node checksums.cjs
```

成品目录、MSI、ZIP 与校验文件输出到仓库的 `target/`。可在打包前设置 `$env:TCD_DESKTOP_STAGE='build-1'` 选择独立子目录，后续步骤保持该变量不变。首次构建会下载 Electron 和按 SHA-256 校验的 WiX 3.14.1 工具。已有成品目录时，前端迭代使用 `npm run refresh`，发布前从干净构建目录重新打包。测试使用独立配置启动 EXE，移除测试进程的系统 Java 路径并运行内置样例，不会调用在线模型。版本升级时同步更新 `pom.xml`、`desktop/package.json` 和 npm 锁文件。

桌面界面在 [desktop/](./desktop/)，由 Electron 主进程启动本地 [Java 分析进程](./src/main/java/TestCaseDroid/visualization/DesktopBridge.java)，通过标准输入输出逐行传递 UTF-8 JSON。Java 端串行运行 Soot 分析，避免多个查询同时重置全局场景。桌面包不启动 HTTP 服务。现有 CLI 与 Swing JAR 可继续独立使用。

## 离线评测中心

在 Desktop Full 选择「评测 → 运行评测」。点击分组可筛选失败项、对照预期与实际结果，导出完整 JSON。无需打开项目或配置模型。命令行同样支持：

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --benchmark target/selfcheck.json
```

| 分组 | 本版检查内容 | 结果边界 |
| --- | --- | --- |
| EngineBench | 现场构建 CHA，检查菱形路径、递归、重载、深度和路径上限等 7 项 | 只覆盖内置样例 |
| EvidenceBench | 比对 284 条 Juliet 归档和 1 项数量检查 | 校验证据一致性，不重跑分析；[重新生成样例](./benchmarks/juliet/README.md) |
| AgentBench | 12 项固定协议用例，包括跨路径误引、伪造行号和遗漏截断 | 不调用模型，不能作为模型准确率 |

报告包含 Java 版本、时间、耗时和逐项差异；失败时 CLI 返回非零退出码。归档中有路径的 213 条里能判定 126 条（59.2%），不能把 87 条未判定算作阴性，也不能拿归档一致性代替独立真实项目验证。

![离线评测中心：分组、归档核验与逐条对照](./README.assets/desktop-benchmark.png)

## 核心能力概览

| 能力 | CLI 参数 / 入口 | 说明 |
| --- | --- | --- |
| **现代 Swing 工作台** | `TestCaseDroid-1.5.0-gui-all.jar` 或 `--visualize` | 一体化桌面分析环境：包/类/方法导航树、CG/CFG/ICFG 交互画布+小地图、路径高亮、Jimple 与数据流检查器 |
| **构建调用图 (CG)** | `--graphType cg` | 支持 `CHA`、`RTA`、`VTA`、`Spark`；对非静态/带参入口自动生成接收者与参数分配桩 |
| **构建控制流图 (CFG)** | `--graphType cfg` / `rcfg` | 支持美化/原始 CFG 导出，GUI 内支持语句级（Statements）与基本块级（Basic Blocks）双视图 |
| **构建过程间图 (ICFG)** | `--graphType icfg` | 识别 `InvokeStmt` 与 `AssignStmt` 调用点，展示调用边（`CALL`）与返回边（`RETURN`） |
| **多模式可达性分析** | `--reachability cg\|cfg\|icfg\|bicfg` | 支持调用图简单路径、方法内语句路径、过程间调用/返回与逆向调用链 |
| **未知源汇点回溯** | `--reachability unknown` | 仅指定目标汇点（Sink），在指定范围内回溯候选根调用链，区分目标实参来自常量、入口参数或未知值 |
| **方法内数据流分析** | `--dataflow` (`-df`) | 输出方法基本块/圈复杂度统计、逐语句 **Live-In / Live-Out 活跃变量**、**Def-Use 到达定值链**与**死存储（Dead Store）标记** |
| **工作区类与方法扫描** | `--scan` (`-sc`) | 自动扫描目录或 JAR 中的所有包、类、修饰符与方法签名 |
| **纯静态类结构提取** | `--classInfo true` (`-ci`) | 纯 Soot 静态提取父类、接口、字段、编译期常量、Jimple IR 与圈复杂度（零反射实例化） |
| **AI 分层报告** | `--reportOutput` (`-ro`) | 输出 UTF-8 JSON 与 Markdown，包含 `summary`、`standard`、`detailed` 三档上下文 |
| **可达性证据与 AI 复核** | `--reachOutput` / `--agent` | 导出全部候选路径，或把选中路径的证据交给 mini-swe-agent 复核 |

调用图支持 `CHA`（默认）、`Spark`、`VTA` 和 `RTA`：

| 算法 | 特点 | 适合场景 |
| --- | --- | --- |
| `CHA` | 快、保守，按类继承层次保留候选实现 | 初次探索、高召回率影响面评估 |
| `Spark` | 基于流不敏感指针分析（自动为实例入口合成分配点），精度高 | 消除未实例化实现类误报、精确追踪多态分派 |
| `VTA` | 基于变量类型传播分析 | 精度与开销折中 |
| `RTA` | 基于可达实例化类型集裁剪 CHA | 快速剔除全程序从未实例化的子类型 |

## Java CLI 与 Swing 的环境和构建

推荐环境：

- **JDK 11+**（支持 JDK 11 / 17 / 21+；内置 Soot `4.7.1` + ASM `9.9.1` 支持现代高版本字节码）
- **Maven 3.8+**
- **Graphviz**（可选；没有 Graphviz 仍会生成 `.dot` 文件，且 GUI 画布自带原生高分屏 PNG 导出）

运行 JUnit 5 测试（无须模型密钥或 Python）：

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
├── TestCaseDroid-1.5.0-cli-all.jar   # CLI，自带 Java 依赖
├── TestCaseDroid-1.5.0-gui.jar       # GUI thin
├── TestCaseDroid-1.5.0-gui-all.jar   # GUI，自带 Java 依赖（双击或直接运行）
└── lib/                              # 两个 thin JAR 共用的运行依赖
```

`thin` 版本运行时需要同目录下的 `lib/`。`all` 版本包含 Java 依赖，但不包含 JRE、Graphviz、Python 或模型服务。

## Swing 静态分析工作台（TestCaseDroid Studio）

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

工作台使用 IntelliJ 浅色与 Darcula 深色主题，内置 **OPPO Sans 4.0**，无须安装系统字体。项目树和节点检查器可折叠。拖入 JAR 或编译目录后，在项目树中搜索并右键选择方法，设为起点或汇点。

![浅色主题，菱形调用图高亮一条路径，右侧显示节点详情](./README.assets/callgraph-explorer.png)

- **关系图**：在 CG、语句 CFG、基本块 CFG 和 ICFG 之间切换。调用图可按包、类、方法或调用点展示。画布搜索后按 Enter 定位下一个匹配，Ctrl + 滚轮缩放，支持横竖排版和 PNG、DOT 导出。
- **可达性**：选择搜索方式、深度与路径上限。单击结果行查看调用链、目标实参来源和可用的 Jimple 语句与行号。「图中定位」会用数字标记路径；若当前图缺少对应节点或边，会单独显示这条路径。
- **数据流**：查看 Jimple、基本块、圈复杂度、活跃变量、Def-Use 和死存储。**报告**页提供三档调用图上下文，和可达性查询的证据 JSON 分开导出。

![可达性，选中从入口参数转发到目标方法的第二条路径](./README.assets/workbench-reach.png)

![Darcula 深色主题，逐语句检查活跃变量、定义与使用](./README.assets/workbench-dark.png)

## 命令行参数

| 短参数 | 长参数 | 说明 |
| --- | --- | --- |
| `-p` | `--path` | 待分析的 classes 目录或 JAR；多个条目使用当前系统的 classpath 分隔符 |
| `-ec` | `--entryClass` | 入口类全限定名（当可通过 `-sms` 推断或使用 `-r unknown` 时可省略） |
| `-sms` | `--sourceMethodSig` | 源/入口方法的 Soot 签名或 IDEA 引用（`Class#method(params)`） |
| `-tms` | `--targetMethodSig` | 目标/汇点方法的 Soot 签名或 IDEA 引用 |
| `-gt` | `--graphType` | `cg`、`cfg`（美化）、`rcfg`（原始）或 `icfg` |
| `-r` | `--reachability` | `cg`、`cfg`、`icfg`、`bicfg` 或 `unknown`（候选根入口 -> 目标汇点） |
| `-cga` | `--callGraphAlgorithm` | `CHA`（默认）、`Spark`、`VTA` 或 `RTA` |
| `-df` | `--dataflow` | 对源方法执行 Jimple、活跃变量、到达定值/Def-Use 与死存储分析 |
| `-sc` | `--scan` | 扫描并列出 `--path` 下所有包、类与方法数量 |
| `-viz` | `--visualize` | 打开现代 Swing 静态分析工作台 |
| `-ro` | `--reportOutput` | AI 报告输出目录；不指定档位时生成推荐的三档报告包 |
| `-dl` | `--detailLevel` | `summary`、`standard` 或 `detailed` |
| `-gr` | `--granularity` | `package`、`class`、`method` 或 `call-site` |
|  | `--maxDepth` | 调用图快照默认 `12`；CLI 可达性 CG / BICFG / unknown 默认 `100` 跳，CFG / ICFG 默认 `10000` 个语句转换 |
|  | `--maxPaths` | 每次可达性查询的结果上限，默认 `100` |
|  | `--reachOutput` | 写出可达性证据 JSON 文件，包含路径及搜索限制 |
|  | `--siteLine` + `--siteCondition` | 仅限 `--reachability cg`；指定目标源码行和 `NULL`（实例调用接收者或数组长度）或 `ZERO`（int 除法或取余的除数） |
|  | `--sbom` | 关联 CycloneDX JSON 清单，列出指定 JAR 的身份核验依据；需 CG、单个 JAR、`--reachOutput` |
|  | `--requireJarHash` | 要求清单中仅有一个组件与整个 JAR 的 SHA-256 匹配；不满足时报告仍导出，CLI 返回 2 |
|  | `--jacoco` | 将 JaCoCo XML 中的方法及源码行覆盖与静态证据并列；需单个 JAR、已知位置查询和 `--reachOutput` |
|  | `--benchmark <文件>` | 独立运行内置离线评测并导出 JSON，无需项目或模型 |
|  | `--agent` | 显式请求 mini-swe-agent 复核，需指定 `--reachability` |
|  | `--agentPath` | 选择要复核的路径编号，从 `1` 开始；默认第一条，无路径时默认仅复核查询摘要 |
|  | `--agentModel` | LiteLLM 的 `provider/model`，也可通过 `MSWEA_MODEL_NAME` 设置 |
|  | `--maxNodes` | 方法节点上限，默认 `2000` |
|  | `--includeLibraries` | 将第三方库/JDK 方法加入快照 |
|  | `--includeConstructors` | 将构造器和类初始化器加入快照 |
| `-mn` | `--methodName` | 模糊搜索方法名，或解析 IDEA 引用 |
| `-ci` | `--classInfo` | 传 `true` 时静态提取类结构、常量字段与方法复杂度 |
| `-h` | `--help` | 显示帮助 |

## 已知漏洞位置的可达性复核

**[CVE-2021-29425 · 下游对照实验](./benchmarks/cve-2021-29425/README.md)**：同一份合成 Java 字节码，在 Commons IO 2.6 与修复版 2.7 都能调用指定 API；另一个入口即便带有 2.6 依赖也没有路径。附 [三组实测证据](./benchmarks/cve-2021-29425/evidence.json)、本地复现脚本和可选的 CloudRouter 模型复核。实验没有验证漏洞触发。

目标方法被调用，不等于有问题的那行代码会执行。比如传入空引用后，目标方法可能先检查参数再返回。用 CG 选择起点和目标，输入与编译版本对应的行号和条件；需要字节码保留行号。CLI 和 Desktop Full 均可导出 JSON：`status` 表示方法可达性，`siteStatus` 汇总条件，`paths[].siteCheck` 给出每条路径的原因。

在 [Juliet Java 1.3 子集实测](./benchmarks/juliet/README.md) 中，71 组样本的 213 条有路径查询中有 42 个正例匹配、84 个修复例已排除，87 个因数组、字段或容器取值未能判定。另有 71 个无路径对照。静态证据只能辅助复核，不能证明漏洞可利用或项目安全。

[复现与示例命令](./benchmarks/juliet/README.md#单条复核) · [逐项结果](./benchmarks/juliet/results.csv) · [JSONL 证据](./benchmarks/juliet/evidence.jsonl)

![Juliet 实测：方法有调用路径，但保护分支排除了第 73 行](./README.assets/desktop-guard.png)

[对照：第 28 行条件匹配](./README.assets/desktop-juliet.png)

### 结合组件清单和测试覆盖复核

打开单个 JAR，在「可达性 → CG 调用链」添加 CycloneDX JSON；选择已知条件后还可添加 JaCoCo XML。如下例，测试调用了目标方法，却在第 14 行前返回。组件只有 Maven 坐标与清单一致，没有文件哈希证明是同一个构建。三个维度独立报告，覆盖记录不会改写静态结论。

![对照组件身份、静态条件及测试覆盖](./README.assets/desktop-evidence.png)

[可运行示例与字段说明](./benchmarks/review/README.md) · [商业产品能力对照与验收建议](./docs/reachability-readiness.md)

## CLI 快速示例

### 1. 从已知目标回溯候选入口并导出证据

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.StaticAnalysisFixtures \
  --reachability unknown --maxDepth 2 --maxPaths 10 \
  --reachOutput sootOutput/evidence.json \
  --targetMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dangerSqlSink(java.lang.String)"
```

同一目标方法有两条路径：`scheduledJobEntry` 传入常量，`httpControllerEntry` 经 `serviceDispatch` 转发入口的第一个参数。可在 `evidence.json` 中对照 `paths[].argumentOrigins`、`methodSignatures` 和 `statementTrace`。

| JSON 状态 | 如何解读 |
| --- | --- |
| `REACHABLE` | 存在静态路径。若 `limits` 非空，仍可能遗漏其他路径。 |
| `NO_PATH_IN_SCOPE` | 当前类路径、入口范围和算法下未找到路径。 |
| `INCONCLUSIVE` | 尚未找到路径，搜索已达上限。检查 `DEPTH`、`PATHS`、`STATES`（最多入队 50,000 个后继状态）。 |

`unknown` 从目标沿应用调用边回溯，候选入口为 `main` 或没有其他应用调用者的方法。孤立的普通目标不算入口。GUI 可勾选「整个工作区」扩大分析范围。`bicfg` 也是按调用边反查，不执行完整的逆向数据流求解。反射、框架回调、缺失的依赖和分析范围都会影响结果。

`CONSTANT` 表示可追溯到常量，`ENTRY_PARAMETER[i]` 表示来自入口第 i 个参数（从 0 开始）。仅跟踪能唯一确定的直接传参、局部赋值和类型转换。定义不唯一或变换复杂时返回 `UNKNOWN`。ICFG 保留语句轨迹，不推断参数来源。**静态可达不代表参数可由外部控制，也不代表漏洞成立。**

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

## 可选的 AI 复核

![复核前预览第 2 条路径的待发送 JSON](./README.assets/workbench-review.png)

在「可达性」中选择一条路径，进入「AI 复核」检查左侧 JSON，输入支持工具调用的模型名，点击「发送证据并复核」。**预览和导出不请求模型**。发送可能产生费用，签名、语句、字符串常量中可能含有敏感信息，请先核对内容和模型服务地址。

模型提交的是结构化建议。[Java 核验器](./src/main/java/TestCaseDroid/agent/ReviewGuard.java)核对路径编号、方法状态、方法顺序、引用行号、位置条件、截断标记、触发未验证标记和建议代码。跨路径引用、擅自断言可利用、未经验证的自由文本等会被拒绝（`INVALID_REVIEW`）。通过后仅由本地模板生成意见，不能覆盖静态结论。核验只能保证与所选证据相符，不能保证分析完整或建议恰当。

使用 Python 3.10+ 安装 [mini-swe-agent 2.4.6](https://pypi.org/project/mini-swe-agent/2.4.6/)。以下为 PowerShell 示例，先在当前终端按提供商要求配置密钥环境变量，再从同一终端启动 GUI：

```powershell
python -m venv target/agent-venv
target/agent-venv/Scripts/python.exe -m pip install mini-swe-agent==2.4.6
$env:TCD_PYTHON = (Resolve-Path target/agent-venv/Scripts/python.exe).Path
$env:MSWEA_MODEL_NAME = "provider/model"  # 替换为实际模型名
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

- `TCD_PYTHON` 指向解释器绝对路径，未设置时使用 `python`。示例中的虚拟环境会被 `mvn clean` 清除，长期使用可建在项目外。兼容端点可通过 `TCD_API_BASE` 指定。
- CLI 复核：在示例 1 的同一条命令末尾追加 `--agent --agentPath 2`。可用 `--agentModel provider/model` 覆盖环境变量。不提供 `--agent` 时只做静态分析。
- 复核进程仅向模型提供查询摘要、所选方法链、实参来源及最多最后 48 条语句，省略量记在 `omittedLeadingStatements`。没有路径时仅复核查询摘要。证据超过 48 KiB 会被拒绝。
- Agent 的工具只接受 `scope`、`methods`、`trace` 和 `submit`，不执行 shell 命令或读取项目文件。最多 6 步，Java 端等待上限 120 秒。可随时停止，失败不影响静态报告。
- 本机集成测试：打包并安装上述依赖后运行 `target/agent-venv/Scripts/python.exe -I tools/test_agent.py`。测试走回环地址的模拟模型服务，不需要真实密钥。可设置 `TCD_TEST_JAR` 指向打包后的 CLI JAR。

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
├── agent/                    # 可选的 mini-swe-agent 复核进程管理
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

项目代码采用 [MIT](./LICENSE)。内置的 OPPO Sans 4.0 字体以原文件随程序提供，适用独立的 [OPPO Sans Fonts License Agreement](./src/main/resources/fonts/OPPO%20Sans%204.0%20License%20Notice.txt)。

OPPO Sans Fonts © 2024 Guangdong OPPO Mobile Telecommunications Corp., Ltd.
