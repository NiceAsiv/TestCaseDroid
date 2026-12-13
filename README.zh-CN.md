# TestCaseDroid

[English](./README.md) · **简体中文**

TestCaseDroid 是一个基于 [Soot 4.7.1](https://github.com/soot-oss/soot) 的 Java 字节码静态分析工具，用于复核已知漏洞在下游应用中的可达性。它以编译后的类目录或 JAR 为分析对象，将组件版本、方法调用路径、指定代码位置的条件和运行记录分别呈现，便于审查每项结论的依据与适用范围。

**研究问题：** 当依赖版本落入公告的影响范围时，从下游入口能否到达受影响方法？若存在调用路径，沿该路径传递的值是否满足指定操作的必要条件？前者是方法级可达性问题，后者是代码位置上的条件判定问题。即使两者的答案均为肯定，也不能据此断定漏洞在部署环境中已被触发。

静态分析可离线运行。可选的 Agent 用于在证据不足时提出优先复核项，不参与调用图构建，也不改变静态分析结果。

[快速开始](#快速开始) · [分析方法](#分析方法) · [下游项目复核](#下游项目复核) · [实验设计与结果](#实验设计与结果) · [可选的 AI 复核](#可选的-ai-复核) · [桌面工作台](#桌面工作台) · [命令行参数](#命令行参数)

![Desktop Full：菱形调用图中第二条路径高亮](./README.assets/desktop-path.png)

*图 1　Desktop Full 中的调用路径。高亮部分为从入口到目标的三条静态路径之一，节点编号表示路径内的调用顺序。*

## 快速开始

本文对应 [Maven](./pom.xml) 和 [桌面端](./desktop/package.json) 标记为 `1.5.0` 的开发源码。请从仓库根目录执行以下命令，并使用代码块标明的 Bash 或 PowerShell。

| 获取方式 | 适用范围 |
| --- | --- |
| [Java 持续集成构建](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) | 下载 `java-cli-swing`，包含四个 JAR、共享的 `lib/` 及 SHA-256 校验文件。解压至 `target/` 后可使用下文的启动命令。以 `target/classes` 为输入的示例仍需从源码编译。 |
| [正式发布](https://github.com/NiceAsiv/TestCaseDroid/releases) | [v1.4.0](https://github.com/NiceAsiv/TestCaseDroid/releases/tag/v1.4.0) 的 CLI 和 Swing 请参照[该版本说明](https://github.com/NiceAsiv/TestCaseDroid/blob/v1.4.0/README.md)。本文中的部分选项仅适用于后续源码。 |
| [Windows 持续集成构建](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) | 选择与所需提交一致的 `desktop-full-windows` 工件，内含 [Desktop Full](#desktop-full) 的 MSI、ZIP 和校验文件。工件有保留期限，不等同于正式发行版。 |
| 当前源码 | 复现本文的公告关联、JCG 对照与 Agent 协议时，建议从同一提交构建并保留提交号；版本号相同的不同构建也可能存在功能差异。 |

### 构建与测试

命令行工具（CLI）和 Swing 工作台需要 JDK 11 或更高版本，建议使用 Maven 3.8+。[CI](./.github/workflows/ci.yml) 在 Windows 和 Ubuntu 上使用 JDK 11、17 执行 `mvn clean verify`。运行 JUnit 5 测试不依赖 Python、模型服务或密钥。Graphviz 仅用于将 DOT 转为 PNG；未安装时仍可生成 DOT 文件，Swing 画布也可独立导出 PNG。

```bash
mvn clean package
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --help
```

Maven 执行测试并生成以下文件，第二条命令显示 CLI 参数。若仅需运行测试，可执行 `mvn clean test`。

```text
target/
├── TestCaseDroid-1.5.0.jar           # CLI thin
├── TestCaseDroid-1.5.0-cli-all.jar   # CLI，自带 Java 依赖
├── TestCaseDroid-1.5.0-gui.jar       # GUI thin
├── TestCaseDroid-1.5.0-gui-all.jar   # GUI，自带 Java 依赖（双击或直接运行）
└── lib/                              # 两个 thin JAR 共用的运行依赖
```

`thin` 版本运行时需要同目录下的 `lib/`。`all` 版本包含 Java 依赖，但不包含 JRE、Graphviz、Python 或模型服务。[发行归档流程](./.github/workflows/release.yml)将 Maven 生成的 CLI 精简包重命名为 `TestCaseDroid-<版本>-cli.jar`，并将外部依赖单独打包为 `TestCaseDroid-<版本>-dependencies.zip`。详见[制品清单](./RELEASING.md)。

### 复现多路径查询

以下示例在内置的 [CallGraphExamples](./src/main/java/TestCaseDroid/test/callgraph/CallGraphExamples.java) 中查询从入口 `diamondEntry()` 到目标 `diamondSink()` 的简单路径。

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --reachability cg \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --targetMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondSink()"
```

预期输出 `REACHABLE`、`limits=[]` 和 `Found 3 paths`。其中两条经不同分支进入 `shared()`，另一条经 `direct()` 直接到达目标。该示例用于检查搜索过程能否保留共享后缀的不同路径。

<details>
<summary>查看命令行输出与调用图</summary>

![CLI 输出：成功找到三条调用路径](./README.assets/cli-three-paths.png)

![菱形调用图：两条分支在 shared 节点汇合，另一条经 direct 到达目标](./README.assets/callgraph-diamond.png)

</details>

## 分析方法

### 调用图与有界搜索

给定类路径、入口集合及调用图构建算法，令 *G = (V, E)* 为方法级调用图（Call Graph，CG）。节点集合 *V* 表示方法，边集合 *E* 表示方法间可能的有向调用关系。对入口 *s* 与目标 *t*，CG 查询在给定预算内枚举从 *s* 到 *t* 的简单路径。路径是图上的可达性证据；分支条件、多态分派和运行时绑定可能使其中的某些边无法在一次执行中同时出现。

| 算法 | 确定候选调用目标的依据 |
| --- | --- |
| CHA（默认） | 根据类继承层次与方法签名解析候选实现。 |
| RTA | 结合可达代码中的实例化类型约束候选实现。 |
| VTA | 根据变量间的类型传播关系约束接收者类型。 |
| Spark | 根据指针分析得到的接收者可能指向的对象集合解析分派。 |

对于实例入口和含引用参数的入口，[Soot 配置](./src/main/java/TestCaseDroid/config/SootConfig.java)可合成接收者与参数分配点。合成对象是分析假设，不代表应用实际创建了这些对象。比较算法时，应固定构建产物、类路径、入口、库方法与初始化方法的纳入规则，以及搜索预算。

可达性报告的 `status` 与 `limits` 应结合解读：

| `status` | 判定依据 |
| --- | --- |
| `REACHABLE` | 至少找到一条静态路径。若 `limits` 非空，返回的路径集合可能不完整。 |
| `NO_PATH_IN_SCOPE` | 搜索未触及预算上限，在当前分析范围内未找到路径。结论不适用于范围外的代码。 |
| `INCONCLUSIVE` | 尚未找到路径，且搜索已受预算限制。 |

[搜索预算](./src/main/java/TestCaseDroid/analysis/reachability/SearchBudget.java)分别记录深度（`DEPTH`）、路径数（`PATHS`）和入队状态数（`STATES`，上限 50,000）。CG 查询未找到路径时，报告还可提示初始化方法被过滤、反射、动态代理或 JVM 回调。提示本身不会向图中添加调用边。可通过 `--includeConstructors` 或桌面端「包含初始化后重查」检验初始化过滤对结果的影响。

### 候选入口与实参来源

若仅已知目标，可使用 `unknown` 沿应用调用边回溯。候选入口为 `main` 或没有其他应用调用者的方法；孤立的普通目标不视为入口。工作台可选择「整个工作区」扩大分析范围。`bicfg` 同样沿调用边反查，不执行完整的逆向数据流求解。

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.StaticAnalysisFixtures \
  --reachability unknown --maxDepth 2 --maxPaths 10 \
  --reachOutput sootOutput/evidence.json \
  --targetMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dangerSqlSink(java.lang.String)"
```

在生成的 `sootOutput/evidence.json` 中，对照各路径的 `methodSignatures`、`statementTrace` 和 `argumentOrigins`。该样例有两条路径：`scheduledJobEntry` 传入常量（`CONSTANT`），`httpControllerEntry` 经 `serviceDispatch` 转发入口的第一个参数（`ENTRY_PARAMETER[0]`）。

实参来源分析仅跟踪可唯一确定的直接传参、局部赋值和类型转换。存在多个可能定义或复杂值变换时，结果为 `UNKNOWN`。入口参数不必然来自外部输入。过程间控制流图（ICFG）查询保留语句轨迹，不推断实参来源。

### 指定位置的条件判定

在 CG 查询中同时指定 `--siteLine` 和 `--siteCondition`，可进一步检查目标方法中的特定操作。字节码须保留与所用源码版本对应的行号。当前支持两类条件：

- `NULL`：实例调用的接收者或读取长度的数组引用为空。
- `ZERO`：`int` 除法或取余运算的除数为零。

[条件分析器](./src/main/java/TestCaseDroid/analysis/reachability/KnownSite.java)在 `paths[].siteCheck` 中记录逐条路径的判定依据，并按以下规则汇总为 `siteStatus`：

| `siteStatus` | 判定依据 |
| --- | --- |
| `MATCH` | 至少一条路径的静态证据与指定条件匹配。 |
| `EXCLUDED_ON_PATHS` | 已找到路径，搜索未截断，且所有返回路径均可排除指定条件。 |
| `INCONCLUSIVE` | 未发现匹配，且存在未判定的路径或搜索截断。 |
| `NO_PATH_IN_SCOPE` | 当前范围内未找到通往目标方法的路径，搜索未截断。 |

例如，[Juliet 对照样例](./benchmarks/juliet/README.md#单条复核)中的目标方法可达，但保护分支使第 73 行的操作不会沿所示路径执行。因此，方法级结果为 `REACHABLE`，位置级结果为 `EXCLUDED_ON_PATHS`。另见[第 28 行条件匹配的对照](./README.assets/desktop-juliet.png)。

![Juliet 实测：方法有调用路径，但保护分支排除了第 73 行](./README.assets/desktop-guard.png)

*图 2　方法级可达性与位置级条件判定的差异。*

## 下游项目复核

### 版本对照与方法关联

以 [Apache Solr 与 Log4j Core 的历史版本对照](./benchmarks/solr-history/README.md)为例。两个下游版本均包含读取事件时间戳的普通跨组件调用，但其依赖版本与 CVE-2021-44228 公告的匹配结果不同。所用公告快照未提供可用于关联的受影响方法签名，因而不能将该普通调用解释为漏洞路径。

| 下游版本 | Log4j Core | 与公告版本范围的关系 | 公告复核结果 |
| --- | --- | --- | --- |
| Solr 8.11.0 | 2.14.1 | 范围内，缺少受影响方法的映射 | [`REVIEW_REQUIRED`](./benchmarks/solr-history/8.11.0/review.json) |
| Solr 8.11.1 | 2.16.0 | 不在所列范围内 | [`NO_IN_RANGE_CANDIDATE`](./benchmarks/solr-history/8.11.1/review.json) |

以下 PowerShell 命令使用仓库中的软件物料清单（SBOM）和公告快照，离线复现版本对照，不需要下载或运行 Solr。表中链接为基于发布包归档的报告。目录重放仅用于核对版本和复核状态，不会生成相同的 JAR 身份信息。

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path benchmarks/solr-history/8.11.0 `
  --cve CVE-2021-44228 --sbom benchmarks/solr-history/8.11.0/dependencies.cdx.json `
  --advisoryFile benchmarks/solr-history/reviewed-subset.json --advisoryReport target/solr-review.json
```

将命令中的两个 `8.11.0` 替换为 `8.11.1`，并指定新的输出文件，即可复现另一组对照。两组均未提供方法查询，因此当前源码生成的报告均为 `evidenceLevel: NO_LINK`、`trigger: NOT_TESTED`。早期归档未包含 `evidenceLevel` 字段，复现时应按字段含义比较结果。

在 Desktop Full 中，打开下游应用的 JAR 或编译目录，进入「CVE 复核」，填写编号并选择 CycloneDX JSON，然后选择离线公告或「查询 GitHub」。普通「可达性」查询仅将 CVE 编号用作标签。若需要关联方法证据，按以下顺序执行：

1. **核对组件**：工具读取 JAR 内嵌的 Maven 元数据及显式提供的 CycloneDX 坐标，不解析构建脚本。目录输入需附清单。版本比较仅支持简单数字版本及比较表达式，歧义或无法比较的版本保留为待核对项。
2. **保存静态查询**：在同一下游 JAR 上指定已知入口、目标及 `--reachability cg --cve <编号> --reachOutput <查询.json>`。仅有公告编号时，工具不会推测受影响的方法签名。
3. **关联证据**：在 `--advisoryReport` 命令中加入 `--staticEvidence <查询.json>`，或在桌面端完成查询后返回「CVE 复核」重新对照。[关联规则](./src/main/java/TestCaseDroid/analysis/evidence/DownstreamReview.java)要求 CVE 编号与下游 JAR 的 SHA-256 一致、候选版本无歧义，且适用公告列出的完整 Soot 签名与查询目标一致。匹配不验证报告签发者、方法的组件归属或运行时实际加载的构建。

公告报告中的 `status` 表示复核状态，与静态查询中的同名字段含义不同。`REVIEW_REQUIRED` 表示 `gaps` 中仍有待补充的证据；`SCOPED_EVIDENCE` 表示在当前规则下已关联证据；`NO_IN_RANGE_CANDIDATE` 仅适用于已核对的清单与版本范围。

| 公告报告的 `evidenceLevel` | 可支持的结论 |
| --- | --- |
| `NO_LINK` | 公告与下游方法查询之间尚未建立可核验的关联。 |
| `NO_PATH_IN_SCOPE` / `INCONCLUSIVE` | 已建立方法关联，但当前范围内未发现路径，或搜索因预算限制而未完成。 |
| `STATIC_PATH` | 已关联的目标存在静态路径。 |
| `REPORTED_CHAIN` | 用户提供的单次调用记录与一条已关联的静态路径吻合。 |

**网络行为**：`--advisoryReport` 需要新的输出路径。省略 `--advisoryFile` 时，工具向 [GitHub 公告 API](https://docs.github.com/en/rest/security-advisories/global-advisories) 发送 CVE 编号及固定筛选条件，不上传项目。离线输入为 GitHub 格式的公告数组，报告记录文件摘要但不认证来源。模型请求需另行授权。

<details>
<summary>查看完整签名匹配示例（虚构编号与受控样例，非 Solr 结果）</summary>

![独立 CVE 复核面板](./README.assets/desktop-case.png)

</details>

<details>
<summary>查看 Solr 历史样例：普通时间戳调用与离线公告对照</summary>

![Solr 普通时间戳方法的静态查询，不是漏洞路径](./README.assets/desktop-solr-chain.png)

![Solr 8.11.1 与离线公告对照](./README.assets/desktop-solr-case.png)

</details>

### 组件身份与运行证据

分析单个 JAR 时，可在「可达性 → CG 调用链」中导入以下材料。各类证据回答不同的问题，导入后不改写静态路径或条件判定。

| 材料 | 核对内容 | 解释边界 |
| --- | --- | --- |
| CycloneDX JSON | 组件坐标及可用的 SHA-256 | 仅有坐标一致，不能确认是同一构建。 |
| JaCoCo XML | 已知位置查询中的方法与行覆盖 | 方法覆盖不意味着指定行被执行；覆盖数据也不能证明多条语句属于同一次调用。 |
| [单次调用记录](./benchmarks/review/README.md#单次调用记录) | 同一份记录声明的 JAR 摘要、端点和完整方法序列 | 序列一致不能证明实参取值或触发条件。 |

在[受控样例](./benchmarks/review/README.md)中，测试进入了目标方法，但在第 14 行前返回。若应用依赖反射、依赖注入或配置选择实现，可标记「依赖运行时绑定」（`--runtimeDependent`），并在补充调用记录后重新查询。

![对照组件身份、静态条件及测试覆盖](./README.assets/desktop-evidence.png)

*图 3　组件身份、静态条件与行覆盖的独立对照。另见[同次调用记录的核对界面](./README.assets/desktop-invocation.png)和[验收建议](./docs/reachability-readiness.md)。*

## 实验设计与结果

以下结果取自仓库内的归档实验。各实验的分析单位分别为方法对、位置查询和复核任务，标签定义与分母不同，不合并计算总体准确率。

### 实验一：初始化方法对路径检出的影响

[OPAL Judging Call Graphs（JCG）子集](./benchmarks/jcg/README.md)包含 8 个专题的 61 个 Java 微基准。将调用点标注投影为从 `main` 到指定方法的可达性查询，得到 73 个目标，其中正例 63 个、负对照 7 个；另有 2 个重载歧义目标和 1 个库目标不纳入评分。该投影不验证特定调用点的直接边，不能与原始 JCG 得分等同。

固定 CHA、最大深度 12、每次最多 50 条路径，均不展开库方法，仅改变构造器与静态初始化器的纳入规则。

| 分析范围 | 正例中找到路径 | 正例中未找到路径 | 负对照中找到路径 |
| --- | ---: | ---: | ---: |
| 默认排除初始化方法 | 35/63（55.6%） | 28/63 | 0/7 |
| 纳入初始化方法 | 46/63（73.0%） | 17/63 | 0/7 |

扩大范围后新增 11 个命中，其中 7 个来自静态初始化专题。该差异来自分析范围的变化。默认配置下，边界提示覆盖了 28 个未命中正例中的 27 个，但提示不计为命中。参见[逐项路径与边界提示](./benchmarks/jcg/results.jsonl)。

![JCG 对照：筛选未命中正例与未评分目标](./README.assets/desktop-jcg.png)

*图 4　JCG 默认配置与包含初始化方法的配置对照。*

### 实验二：已知条件的判定覆盖率

[NIST SARD Juliet Java 1.3 子集](./benchmarks/juliet/README.md)选取 CWE-476 和 CWE-369 共 71 组样例。每组包含一个正例、两个修复例及一个另行构造的无路径对照，共 284 次查询。实验使用 CHA，最大深度 12，每次最多 100 条路径，不穿越库方法或构造器。

| 样例类型 | 方法可达 | 条件匹配 | 条件排除 | 条件未判定 |
| --- | ---: | ---: | ---: | ---: |
| 正例 | 71 | 42 | 0 | 29 |
| 修复实参 | 71 | 0 | 42 | 29 |
| 增加保护分支 | 71 | 0 | 42 | 29 |
| 合计 | 213 | 42 | 84 | 87 |

全部 142 个修复例仍存在方法级路径。以有路径的查询为分母，条件判定覆盖率为 **126/213（59.2%）**，其中 42 次匹配、84 次排除。其余 87 次查询涉及尚未解析的数组元素、对象字段或容器取值，不能计为阴性。另有 71 个无路径对照，未纳入条件判定的分母。参见[逐项标签与结果](./benchmarks/juliet/results.csv)和[原始证据](./benchmarks/juliet/evidence.jsonl)。

### 实验三：Agent 的优先复核项选择

[AgentEvidence](./benchmarks/agent-evidence/README.md)以构建、公告和查询的组合为单位，包含 28 个离线协议场景。下表另列通过 CloudRouter 请求 `deepseek-v4.1-flash` 的归档结果。评价指标为复核优先项与实验者预设标签的一致次数，基线规则为始终选择列表首项。

| 实验 | 任务数 | 模型与预设一致 | 首项基线与预设一致 |
| --- | ---: | ---: | ---: |
| [初始对照](./benchmarks/agent-evidence/deepseek-v2.jsonl) | 5 | 5/5 | 5/5 |
| [双候选换序对照](./benchmarks/agent-evidence/CONFLICTS.md) | 8 | 6/8 | 4/8 |

初始对照中只有一个任务具有多个候选项。换序实验采用 4 个基础情形，每个情形分别以两种顺序呈现同一对候选项。8 次提交的证据等级均通过核验，但仅 2 组在换序后保持相同选择。由于样本相关、缺少同序重复对照，不能将选择变化完全归因于顺序，也不能据此确认模型具有稳定增益。参见[请求记录](./benchmarks/agent-evidence/deepseek-conflicts.jsonl)和[参数调整记录](./benchmarks/agent-evidence/README.md#参数记录)。

### 外部有效性与复现范围

微基准和同源代码变体不能代表生产系统的依赖结构与部署配置。Agent 实验中的部分组件映射和证据冲突为人工构造，优先项未经过独立专家盲评。复现实验时，应分别记录构建摘要、分析配置、样本选择与模型参数，避免将协议一致性解释为实际漏洞识别能力。

[Commons IO 版本与入口对照](./benchmarks/cve-2021-29425/README.md)提供另一组受控实验：固定合成下游代码，同一入口在 2.6 与 2.7 上均可到达指定 API；更换入口后，即使依赖 2.6，查询范围内也未发现路径。该实验仅检验版本与路径两个维度，未验证漏洞触发。参见[三组归档证据](./benchmarks/cve-2021-29425/evidence.json)。

### 离线自检

在 Desktop Full 选择「评测 → 运行评测」，可按分组查看预期值与观测值、筛选失败项并导出 JSON。也可执行：

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --benchmark target/selfcheck.json
```

| 分组 | 检查内容 | 结果边界 |
| --- | --- | --- |
| EngineBench | 现场构建 CHA，执行多路径、递归、重载及搜索上限等 7 项检查 | 仅覆盖内置样例 |
| EvidenceBench | 比对 284 条 Juliet 归档并检查总数 | 校验证据一致性，不重新运行 Juliet 分析 |
| AgentBench | 12 项协议检查，包括跨路径引用、伪造行号和遗漏截断标记 | 不调用模型 |
| JCG | 对照 73 个目标在两种配置下的归档结果 | 不计入安装自检 |

报告记录 Java 版本、执行时间、耗时与逐项差异。前三组中任一检查失败时，CLI 返回非零退出码。当前归档的 JCG 分组中，`failed: 20` 包含扩展范围后仍未命中的 17 个正例和 3 个未评分目标；这 20 项不参与顶层 `passed` 判定。

## 可选的 AI 复核

### 分工与核验机制

静态查询报告中的 `triage` 记录分流理由与优先路径。出现搜索截断、位置条件未判定、构建身份冲突或运行时绑定证据不足等情形时，可请求 Agent 选择优先核对的事项。模型的任务是从已有证据缺口中选择一项，而非补全不存在的调用边或判定漏洞已触发。

CLI、Swing 与 Desktop Full 共用同一套 Agent。[Python 适配器](./src/main/resources/agent/mini_swe_adapter.py)复用 mini-swe-agent 2.4.6 的 [DefaultAgent 控制循环](https://github.com/SWE-agent/mini-swe-agent/blob/main/docs/advanced/control_flow.md)；[Java 宿主](./src/main/java/TestCaseDroid/agent/MiniSweAgent.java)负责子进程、超时与结果核验。两者通过管道通信，不需要本地 HTTP 服务。

| 复核任务 | 可调用的只读工具 | 输入范围 |
| --- | --- | --- |
| 单次路径查询 | `scope`、`methods`、`trace`，必要时提供 `investigation` | 查询摘要、所选方法链、实参来源、位置条件和末尾至多 48 条语句。无路径时仅提供摘要。 |
| 下游公告对照 | `advisory`、`downstream`、`static_evidence`、`runtime_evidence` | 公告摘要、组件坐标与版本、方法关联与路径统计、运行证据状态。 |

[JavaReviewTools](./src/main/java/TestCaseDroid/agent/JavaReviewTools.java) 为每次复核建立独立会话。`capabilities()` 列出可用工具，`execute(name)` 每次返回一组证据。读取完成后才开放 `submit_review`；`finish(...)` 核验提交，`audit()` 返回工具调用顺序。工具不提供 Shell 执行或项目文件读取能力。

[路径核验器](./src/main/java/TestCaseDroid/agent/ReviewGuard.java)检查路径编号、方法顺序、行号、条件、搜索限制和建议代码等字段。公告复核还检查证据等级及优先项是否与现有缺口一致。跨路径引用、虚构行号或擅自修改触发结论的提交会被拒绝（`INVALID_REVIEW`）。通过核验后，Java 按本地模板生成意见。**核验保证的是提交内容与所选证据的一致性，不能保证证据完整或建议最优。**

### 配置与数据边界

使用 Python 3.10+ 安装 [mini-swe-agent 2.4.6](https://pypi.org/project/mini-swe-agent/2.4.6/)。以下为 PowerShell 示例，先在当前终端按提供商要求配置密钥环境变量，再从同一终端启动 GUI：

```powershell
python -m venv target/agent-venv
target/agent-venv/Scripts/python.exe -m pip install mini-swe-agent==2.4.6
$env:TCD_PYTHON = (Resolve-Path target/agent-venv/Scripts/python.exe).Path
$env:MSWEA_MODEL_NAME = "provider/model"
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

`TCD_PYTHON` 指向解释器绝对路径，未设置时使用 `python`。示例中的虚拟环境会被 `mvn clean` 清除，长期使用可建在项目外。兼容端点可通过 `TCD_API_BASE` 指定。

直接运行 Java 不会自动读取仓库的 `.env`。若要复现 CloudRouter 实验，参照 [配置模板](./.env.example)设置本地 `.env`，再按 [AgentEvidence 说明](./benchmarks/agent-evidence/README.md)使用 [PowerShell 脚本](./scripts/cloudrouter.ps1)。脚本将凭据传给子进程。请勿提交密钥或将其写入命令行。

- **桌面端**：选择一条路径，在「AI 复核」中预览 JSON，确认后点击「发送证据并复核」。公告任务则在「CVE 复核」中预览四组摘要，按需选择「发送摘要并复核」。
- **CLI**：在[候选入口查询](#候选入口与实参来源)末尾追加 `--agent --agentPath 2`，可复核第二条路径。若仅在存在疑点时授权复核，使用 `--agentIfNeeded`。两者互斥，均未指定时不请求模型。`--agentModel provider/model` 可覆盖环境变量。
- **数据与费用**：预览与导出不调用模型。实际发送可能产生费用，方法签名、语句和字符串常量可能包含敏感信息。发送前应核对内容和服务地址。输入不含原始附件、附件哈希或其他路径，省略的前部语句数量见 `omittedLeadingStatements`。
- **资源限制与失败处理**：证据包上限 48 KiB，每次复核最多 6 步，Java 等待上限 120 秒。建议使用 `--reachOutput` 先保存静态结果。服务不可用、超时或建议未通过核验时，静态报告仍可用，CLI 返回退出码 4。

![复核前预览第 2 条路径的待发送 JSON](./README.assets/workbench-review.png)

*图 5　路径复核前的 JSON 预览。参见 [Solr 版本对照与普通路径的两次独立复核记录](./benchmarks/solr-history/README.md#deepseek-实测)。*

<details>
<summary>Java 集成与离线协议测试</summary>

宿主可调用 `MiniSweAgent.run(model, packet, true)` 取得结构化回执，包括已核验字段、工具顺序、耗时和可用的 token 计数。仅传入应用生成的最小证据包，不直接传入外部报告。回执可能包含方法签名，公开前需脱敏。

下列命令仅检查原生工具调用的输入边界，不请求模型。模型评测及参数见 [AgentEvidence 复现说明](./benchmarks/agent-evidence/README.md)。

```powershell
target/agent-venv/Scripts/python.exe -I tools/test_agent.py AgentTest.test_no_shell AgentTest.test_invalid_native_calls
```

</details>

## 桌面工作台

### Desktop Full

Windows x64 用户可从 [GitHub Actions → CI](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) 选择对应提交的成功构建，登录后下载并解压 `desktop-full-windows` 工件。已发布版本及其附件见 [Releases](https://github.com/NiceAsiv/TestCaseDroid/releases)。以下文件名以 1.5.0 为例。

- **安装版**：运行 `TestCaseDroid-1.5.0-desktop-full-win-x64.msi`（管理员权限），从开始菜单启动 TestCaseDroid。在 Windows「已安装的应用」中卸载。升级时关闭程序再安装较高版本；同版本的不同 CI 构建先卸载再安装，或使用 ZIP。
- **便携版**：完整解压 `TestCaseDroid-1.5.0-desktop-full-win-x64.zip`，运行 `TestCaseDroid.exe`，保留 DLL、`resources` 和 `locales`。
- **校验**：用 PowerShell `Get-FileHash .\*.msi -Algorithm SHA256` 与同次构建的 `SHA256SUMS.txt` 对照。MSI 未做 Authenticode 签名，哈希校验不等于发布者身份验证。

Desktop Full 包含 Electron、Vue 界面、Java 21 运行时、Soot 和 OPPO Sans 4.0。常规分析无须另行安装 Java、Node.js、Python 或 Graphviz。可选的 [AI 复核](#可选的-ai-复核) 仍需单独配置 Python、mini-swe-agent 与模型服务。

[Vue 界面](./desktop/)由 Electron 承载。主进程启动本地 [Java 分析进程](./src/main/java/TestCaseDroid/visualization/DesktopBridge.java)，通过标准输入输出逐行交换 UTF-8 JSON。Java 端串行运行 Soot 查询，避免并发重置全局场景。桌面端不启动 HTTP 服务。

**操作示例**：首次启动后，在「菱形调用图 → 可达性」中选择「搜索路径」，选择第二条路径并点击「图中定位」。切换至「参数来源与常量」，可对照两条路径的实参来源。选择「复核证据」可预览 JSON。

![Desktop Full：对照常量和入口参数](./README.assets/desktop-reach.png)

*图 6　两条静态路径上的常量与入口参数。另见[浅色主题下的递归图](./README.assets/desktop-light.png)与[复核前的证据预览](./README.assets/desktop-review.png)。*

- **加载项目**：使用「打开目录」选择编译目录，或通过「打开 JAR」选择归档。单击方法树中的方法设置起点，选中左下方目标方法框后再从树中指定目标。停止分析会结束 Java 进程并关闭当前工作区。
- **查看图结构**：「关系图」支持调用图、语句级与基本块级控制流图（CFG）以及 ICFG。按 Enter 循环定位匹配节点，滚轮缩放，拖动画布，可导出 SVG。切换调用图粒度会复用同一快照。
- **复核条件**：在「可达性 → CG 调用链」中选择条件并填写目标行号，分别查看方法级状态与逐路径判定。「数据流」分析当前起点方法，「报告」按调用图快照生成分层报告。

Desktop Full 默认深度为 12、路径上限为 100，可将路径上限调至 1–500。与 CLI 比较时应显式对齐深度与路径预算。工作台单次 CG 或 ICFG 提取上限为 1,500 个节点，画布与 SVG 最多显示 300 个节点、650 条边。需要更多上下文时可使用 CLI 的 `--reportOutput`。视图裁剪和可达性查询截断应分别检查。

<details>
<summary>从源码构建 Desktop Full（Windows x64）</summary>

构建机需要 Windows x64、JDK 21、Maven、Node.js 24（与 CI 一致）和 7-Zip（`7z` 可通过 PATH 调用）。`DESKTOP_JDK` 或 `JAVA_HOME` 应指向 JDK 21 根目录。从干净的源码目录执行：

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

打包目录、MSI、ZIP 与校验文件位于仓库的 `target/`。可在打包前设置 `$env:TCD_DESKTOP_STAGE='build-1'` 选择独立子目录，后续步骤保持该变量不变。首次构建会下载 Electron 和按 SHA-256 校验的 WiX 3.14.1 工具。已有成品目录时，前端迭代使用 `npm run refresh`，发布前从干净构建目录重新打包。`npm run smoke` 通过独立用户配置启动 EXE，使用内置运行时检查样例。默认不请求模型。完整的 [Windows 工作流](./.github/workflows/desktop.yml)还构建 `RatioDemo`，通过 `TCD_REVIEW_JAR` 启用证据复核测试，并在 CI 中执行安装、升级与卸载检查。版本升级时同步更新 `pom.xml`、`desktop/package.json` 和 npm 锁文件。

</details>

### Swing 工作台

TestCaseDroid Studio 可作为独立 Java 应用运行：

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

也可在启动时指定项目与入口方法：

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.CallGraphExamples \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()"
```

工作台使用 IntelliJ 浅色与 Darcula 深色主题，内置 OPPO Sans 4.0，无须安装系统字体。项目树和节点检查器可折叠。拖入 JAR 或编译目录后，在项目树中搜索并右键选择方法，设为起点或汇点。

<details>
<summary>查看 Swing 的图浏览、路径定位与数据流界面</summary>

![浅色主题，菱形调用图高亮一条路径，右侧显示节点详情](./README.assets/callgraph-explorer.png)

- **关系图**：在 CG、语句 CFG、基本块 CFG 和 ICFG 之间切换。调用图可按包、类、方法或调用点展示。画布搜索后按 Enter 定位下一个匹配，Ctrl + 滚轮缩放，支持横竖排版和 PNG、DOT 导出。
- **可达性**：选择搜索方式、深度与路径上限。单击结果行查看调用链、目标实参来源和可用的 Jimple 语句与行号。「图中定位」会用数字标记路径；若当前图缺少对应节点或边，会单独显示这条路径。
- **数据流**：查看 Jimple、基本块、圈复杂度、活跃变量、Def-Use 和死存储。「报告」页提供三种详细程度的调用图报告，与单次查询的证据 JSON 分开导出。

![可达性，选中从入口参数转发到目标方法的第二条路径](./README.assets/workbench-reach.png)

![Darcula 深色主题，逐语句检查活跃变量、定义与使用](./README.assets/workbench-dark.png)

</details>

## 命令行参数

### 图分析与报告导出

`--graphType` 用于构建图，`--reachability` 用于查询路径。CFG 表示单个方法内的控制转移；ICFG 进一步表示跨方法的调用边（`CALL`）和返回边（`RETURN`），可识别独立调用语句以及赋值语句中的调用点。

以下示例分析 [StaticAnalysisFixtures](./src/main/java/TestCaseDroid/test/callgraph/StaticAnalysisFixtures.java) 中的单个方法，输出 Jimple 中间表示、基本块、圈复杂度、活跃变量、到达定值、定义与使用关系（Def-Use）及死存储标记。

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dataflowTarget(int)" \
  --dataflow
```

以下命令从同一调用图快照生成 UTF-8 JSON 和 Markdown 报告，与 `--reachOutput` 的单次查询证据相互独立：

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --reportOutput sootOutput/reports
```

| 默认报告 | 聚合粒度 | 主要用途 |
| --- | --- | --- |
| `summary` | `package` | 概览包间关系及图规模 |
| `standard` | `method` | 核对方法签名与调用关系 |
| `detailed` | `call-site` | 复核调用点及其上下文 |

指定 `--detailLevel` 或 `--granularity` 时仅生成一份报告。只指定粒度时，详细程度默认为 `standard`；只指定详细程度时，粒度默认为 `method`。解读前应检查报告所含节点、边与快照总量的差异。

### 输入、图与静态查询

| 短参数 | 长参数 | 说明 |
| --- | --- | --- |
| `-p` | `--path` | 待分析的 classes 目录或 JAR；多个条目使用当前系统的 classpath 分隔符 |
| `-ec` | `--entryClass` | 入口类全限定名（当可通过 `-sms` 推断或使用 `-r unknown` 时可省略） |
| `-sms` | `--sourceMethodSig` | 源/入口方法的 Soot 签名或 IDEA 引用（`Class#method(params)`） |
| `-tms` | `--targetMethodSig` | 目标/汇点方法的 Soot 签名或 IDEA 引用 |
| `-gt` | `--graphType` | `cg`、`cfg`（格式化）、`rcfg`（原始）或 `icfg` |
| `-r` | `--reachability` | `cg`、`cfg`、`icfg`、`bicfg` 或 `unknown`（回溯候选入口） |
| `-cga` | `--callGraphAlgorithm` | `CHA`（默认）、`Spark`、`VTA` 或 `RTA` |
| `-df` | `--dataflow` | 对源方法执行 Jimple、活跃变量、到达定值/Def-Use 与死存储分析 |
| `-sc` | `--scan` | 列出扫描到的类、各类的方法数及工作区汇总 |
| `-mn` | `--methodName` | 模糊搜索方法名，或解析 IDEA 引用 |
| `-ci` | `--classInfo` | 传 `true` 时静态提取类结构、常量字段与方法复杂度 |
|  | `--maxDepth` | 调用图快照默认 `12`；CLI 可达性 CG / BICFG / unknown 默认 `100` 跳，CFG / ICFG 默认 `10000` 个语句转换 |
|  | `--maxPaths` | 每次可达性查询的结果上限，默认 `100` |
|  | `--reachOutput` | 写出可达性证据 JSON 文件，包含路径及搜索限制 |
|  | `--maxNodes` | 方法节点上限，默认 `2000` |
|  | `--includeLibraries` | 在调用图快照和 CG 查询中纳入库方法 |
|  | `--includeConstructors` | 在调用图快照和 CG 查询中纳入构造器与类初始化器 |
| `-ro` | `--reportOutput` | 调用图报告目录；未指定详细程度和粒度时生成三份报告 |
| `-dl` | `--detailLevel` | `summary`、`standard` 或 `detailed` |
| `-gr` | `--granularity` | `package`、`class`、`method` 或 `call-site` |
| `-viz` | `--visualize` | 打开 Swing 静态分析工作台 |
|  | `--benchmark <文件>` | 独立运行内置离线评测并导出 JSON，无需项目或模型 |
| `-h` | `--help` | 显示帮助 |

### 证据、公告与模型复核

| 短参数 | 长参数 | 说明 |
| --- | --- | --- |
|  | `--siteLine` + `--siteCondition` | 仅限 `--reachability cg`；指定目标源码行和 `NULL`（实例调用接收者或数组长度）或 `ZERO`（int 除法或取余的除数） |
|  | `--sbom` | CycloneDX JSON。用于公告对照，或在单个 JAR 的 CG 查询中配合 `--reachOutput` 核对组件身份 |
|  | `--requireJarHash` | 要求清单中仅有一个组件与整个 JAR 的 SHA-256 匹配；不满足时报告仍导出，CLI 返回 2 |
|  | `--jacoco` | 将 JaCoCo XML 中的方法及源码行覆盖与静态证据并列；需单个 JAR、已知位置查询和 `--reachOutput` |
|  | `--runtimeDependent` | 标记需要运行时绑定证据的查询 |
|  | `--invocation <文件>` | 单条脱敏栈 JSON，要求单个 JAR、CG 和 `--reachOutput` |
|  | `--cve CVE-YYYY-NNNN` | 静态查询仅作为标签；配合 `--advisoryReport` 对照下游清单与公告 |
|  | `--advisoryReport <文件>` | 结合 `--path`、`--cve` 和可选清单生成公告对照报告，输出文件须不存在 |
|  | `--advisoryFile <文件>` | 为公告对照提供离线 GitHub 公告数组；未指定时在线查询 |
|  | `--staticEvidence <文件>` | 为公告对照提供同一下游 JAR、同一 CVE 的既有 CG 查询报告 |
|  | `--agentIfNeeded` | 授权仅在存疑时发送所选路径证据或公告摘要；与 `--agent` 互斥 |
|  | `--agent` | 显式请求 mini-swe-agent 复核，需指定 `--reachability` |
|  | `--agentPath` | 路径编号从 `1` 开始；手动模式默认首条，按需模式使用 `triage` 中的优先路径。无路径时省略此参数，仅复核摘要 |
|  | `--agentModel` | LiteLLM 的 `provider/model`，也可通过 `MSWEA_MODEL_NAME` 设置 |

## 项目结构

```text
src/main/java/TestCaseDroid/
├── agent/                    # Agent 进程管理、只读工具与复核结果核验
├── analysis/
│   ├── benchmark/            # 离线自检与归档评测
│   ├── evidence/             # 组件、公告、覆盖与调用记录的关联
│   ├── dataflow/             # 活跃变量、到达定值/Def-Use 与死存储分析
│   ├── info/                 # 工作区扫描器、纯静态类结构提取与签名解析
│   ├── reachability/         # CG / CFG / ICFG / 逆向 / 未知源统一可达性引擎
│   └── report/               # 调用图/CFG/ICFG 视图构建与分层报告导出
├── config/SootConfig.java    # Soot 4.7.1 隔离场景、算法与非静态入口合成桩配置
├── graph/                    # DOT / PNG 图构建与导出工具
├── test/callgraph/           # 多路径、递归、重载、多态分派及数据流样例
├── utils/                    # DOT、文件与 Soot 辅助工具
├── visualization/            # Swing 工作台与 Desktop Full 进程桥接
└── TestCaseDroidApplication.java
```

[内置调用图样例](./src/main/java/TestCaseDroid/test/callgraph/)还包括互递归、重载、接口多态分派和带参数的实例入口，用于比较不同分派策略下的结果。实验数据与复现说明见 [benchmarks/](./benchmarks/)，独立评测程序见 [tools/](./tools/)。

## 许可协议

项目代码采用 [MIT](./LICENSE)。内置的 OPPO Sans 4.0 字体以原文件随程序提供，适用独立的 [OPPO Sans Fonts License Agreement](./src/main/resources/fonts/OPPO%20Sans%204.0%20License%20Notice.txt)。

OPPO Sans Fonts © 2024 Guangdong OPPO Mobile Telecommunications Corp., Ltd.
