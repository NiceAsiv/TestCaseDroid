# Juliet Java 1.3：已知位置可达性验证

问题分两层：入口能否到达指定方法？沿这条调用链，已知行的操作数是否满足指定条件？这里仅做带标签的静态验证，不执行样本，不连接模型，不从项目中自动发现漏洞。

## 本次实测

[逐项标签和判定（CSV）](results.csv) · [逐项证据（JSONL）](evidence.jsonl) · [固定样本选择与评测程序](../../tools/JulietBenchmark.java)

运行环境：Windows x64、JDK 11、Soot 4.7.1、CHA。284 个入口签名作为同一 Soot 场景的根，逐个查询；最大深度 12，每个查询最多 100 条路径，不穿越库方法或构造器。本次没有触发搜索上限。

| 已指定条件 | 正例匹配 / 正例 | 修复例排除 / 修复例 | 无路径对照 / 对照 | 未判定（正 / 修复） |
| --- | ---: | ---: | ---: | ---: |
| CWE-476 空引用 | 28 / 47 | 56 / 94 | 47 / 47 | 19 / 38 |
| CWE-369 整数除法或取余的除数为零 | 14 / 24 | 28 / 48 | 24 / 24 | 10 / 20 |
| 合计 | 42 / 71 | 84 / 142 | 71 / 71 | 29 / 58 |

- 只看方法是否可达：213 个有路径，71 个无路径，均符合预期。但如果直接把“方法可达”当成“条件匹配”，会把 142 个修复例全部判成正例。
- 加入指定条件后：42 个正例匹配，42 个因实参不符排除，42 个因目标方法内保护分支排除。其余 87 个均为 `UNRESOLVED_OPERAND`：数组元素（66）、对象字段（67）、容器（72–74）。没有把它们计为安全或计入正确数。
- 排除额外的无路径对照，实际判定覆盖率为 126/213（59.2%）；含对照是 197/284（69.4%）。已判定部分未观察到误报或错误排除；若把未判定正例视为漏检，正例覆盖为 42/71（59.2%）。样本变体高度相似，这不是实战准确率或独立留出集。

## 样本定义

原始来源：[NIST SARD · Juliet Test Suite for Java v1.3](https://samate.nist.gov/SARD/test-suites/111)。归档 SHA-256：`d985f4177c2bcd7b03455a05c1c8f2e755f55c9eb250accd052f05f877347e60`。只取 193 个 Java 文件（含 3 个支持文件）与编译用的 servlet-api.jar，不是全量测试。

- 数据类型：CWE-476 的 String、Integer、StringBuilder、int_array，以及 CWE-369 的 int_zero_divide、int_zero_modulo。选择跨方法传递的 41、51–54、66、67、71–74、81；上游不存在 int_array_66，共 71 组。
- 每组取 3 个带标签的入口到对应目标操作：`bad` 为正例，`goodG2B` 修复实参，`goodB2G` 增加保护分支。另设 `control`：从同组 `good()` 到坏分支目标的无路径对照，**不是 NIST 额外提供的独立样本**。
- 评测程序按固定模板提取预标注操作行和目标方法，方法名和角色用于生成查询与评分，不作为引擎的判定规则。CSV 第 n 条数据对应 JSONL 第 n 行。

## 复现（仓库根目录，PowerShell）

使用 JDK 11+，首次需要获取数据；已有相同归档可跳过下载。程序先校验完整哈希，再以固定清单读取文件，使用 `javac --release 11 -g -proc:none` 编译。每次运行会在 `target` 下创建独立目录。

```powershell
mvn package
curl.exe -fL "https://samate.nist.gov/SARD/downloads/test-suites/2017-10-01-juliet-test-suite-for-java-v1-3.zip" --output target/juliet-java-1.3.zip
java "-Dfile.encoding=UTF-8" -cp "target/classes;target/lib/*" tools/JulietBenchmark.java target/juliet-java-1.3.zip
# 用上述 Saved ... to 行中的实际目录替换下方示例
$julietRun = 'target/juliet-123456789'
.\tools\VerifyJuliet.ps1 $julietRun
jar cf target/juliet-selected.jar -C "$julietRun/classes" .
```

`VerifyJuliet.ps1` 将逐行比较仓库快照和新结果，并检查 JSONL 的端点、行号、原因和搜索限制。改进算法后如有差异，请检查变化原因再更新快照。Linux/macOS 运行 Java 源文件时把 classpath 分隔符 `;` 改成 `:`。不要直接运行样本 JAR。

### 单条复核

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path target/juliet-selected.jar --reachability cg `
  --sourceMethodSig "<testcases.CWE476_NULL_Pointer_Dereference.CWE476_NULL_Pointer_Dereference__String_41: void bad()>" `
  --targetMethodSig "<testcases.CWE476_NULL_Pointer_Dereference.CWE476_NULL_Pointer_Dereference__String_41: void badSink(java.lang.String)>" `
  --siteLine 28 --siteCondition NULL --reachOutput target/juliet-one.json
```

打开 Desktop Full → 打开 JAR → 选择 `target/juliet-selected.jar` → 在项目树中搜 `__String_41:`。点击起点方法，再点「目标方法」框并从树中选目标。在「可达性」中选择 CG、空引用，输入行号后搜索：

| 起点 → 目标 | 源码行 | 预期 |
| --- | ---: | --- |
| bad → badSink | 28 | 方法可达，条件匹配 |
| goodG2B → goodG2BSink | 52 | 方法可达，接收者非空 |
| goodB2G → goodB2GSink | 73 | 方法可达，保护分支排除 |
| bad → badSink | 1 | 行号不对应任何操作，证据不足 |

![同一组中的正例：第 28 行条件匹配](../../README.assets/desktop-juliet.png)

![同一组中的修复例：第 73 行未进入](../../README.assets/desktop-guard.png)

已打包 Desktop Full 时，可以在仓库根目录设置 `$env:TCD_JULIET_JAR = (Resolve-Path target/juliet-selected.jar).Path`，再运行 `npm.cmd --prefix desktop run smoke` 自动验证桌面端。

## 如何读结论

`status` 是方法级结果，`siteStatus` 是各路径已知条件的汇总。每个 `paths[].siteCheck` 包含条件、行号、状态和原因。存在匹配路径则为 `MATCH`；无匹配且有未判定路径或触及搜索上限则为 `INCONCLUSIVE`；其余区分 `EXCLUDED_ON_PATHS` 和 `NO_PATH_IN_SCOPE`。

目前仅检查指定行唯一的实例调用接收者、数组长度操作或 int 除法/取余的除数。支持常量、唯一局部定义、跨方法参数、Integer 装箱/拆箱与目标方法内部分等值分支。行号缺失、操作或调用点不唯一、目标含异常处理等情形保守返回未判定。没有完整建模调用者路径条件、异常、反射、外部输入或运行环境。匹配不证明漏洞可触发；无路径或排除也不代表整个项目安全。
