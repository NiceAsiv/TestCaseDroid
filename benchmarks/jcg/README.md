# JCG · 下游入口到目标方法的对照实验

来源：[OPAL Judging Call Graphs 固定提交](https://github.com/opalj/JCG/tree/4737aac8c2652acded1c4505961b6af52d06ceeb/jcg_testcases/src/main/resources/java) · [文档 SHA-256](SHA256SUMS) · [评测代码](../../tools/JcgBenchmark.java) · [逐项结果、路径和提示](results.jsonl)

## 实验单位

选择 8 个专题的全部 61 个 Java 微基准。每例提取 MAIN 和 Java 块，移除标注及其 import，单独用 JDK 11 编译（`--release 8 -g -proc:none`），独立初始化 Soot 4.7.1，不执行样例。各版本的源文档不随仓库分发。实际运行过三轮，CHA 的边与目标不因提示变化。

从每例 main 出发，以注解中的 resolvedTargets / prohibitedTargets 的所有者和方法名定义正负对照。同例同方向同目标去重，只有应用内唯一同名方法纳入分母。这是**方法级投影**，不检查调用点归属或直接边，不能冒充原版 JCG 分数；其他路径碰巧到达也可能计为命中。负对照只用于这些方法组合，不是安全证明。

| 专题 | 正例 | 默认命中 | 含初始化命中 | 负对照 | 未评分 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 动态代理 | 2 | 1 | 1 | 0 | 0 |
| Java 8 接口方法 | 9 | 9 | 9 | 6 | 0 |
| 方法引用与 Lambda | 11 | 11 | 11 | 0 | 0 |
| JVM 回调 | 4 | 1 | 2 | 0 | 1 |
| 非虚调用 | 3 | 3 | 3 | 0 | 2 |
| 反射 | 20 | 4 | 7 | 0 | 0 |
| 静态初始化 | 10 | 2 | 9 | 0 | 0 |
| 虚调用 | 4 | 4 | 4 | 1 | 0 |
| 合计 | 63 | 35 | 46 | 7 | 3 |

两种配置均无误达（0/7），无搜索截断、编译失败或查询异常。未评分为 JVMC4 的库目标和 NVC1、NVC3 的重载目标。结果按查询而非独立项目统计。73 项中 46 个正例和 7 个负例符合扩展配置预期，17 个正例仍未找到，3 项未评分。不要把两者合并成“20 个错误”。

## 调整记录

固定 CHA、最大深度 12、最多 50 条路径、不展开库方法。仅切换是否穿过构造器和静态初始化器，正例命中由 35/63（55.6%）变为 46/63（73.0%），多 11 个；**不是更换引擎或模型带来的提升**。选择该选项会改变分析范围，不代表实际执行。展示第一条 witness；未用警告生成边。

- J0：原先没有自动边界提示。
- J1：空结果遇到被过滤的应用初始化器一律提示，另检测搜索范围内的反射、动态代理、JVM 回调。提示覆盖 28/28 个漏达和 7/7 个负对照，噪声过高。保存为 `broadFilter`。
- J2：仅在现有图上限深、最多检查 4096 条入边，发现应用内被过滤节点与目标有后续关系才提示；不合成新边，也不保证重新查询一定成功。检测其他边界时只读已经访问的应用方法体。提示覆盖 27/28 个漏达和 0/7 个负对照。SI3 隐式初始化未识别；含初始化仍有 16/17 个漏达可提示。此规则针对本组开发和复测，需独立项目验证。反射等 API 在查询范围内出现不代表它调用目标。
- 典型对照 TR9：原图默认无路径，包含类初始化后找到路径；DP1：代理处理器仍未命中；SI3：扩大范围也未命中。提示不代替调用证据。

## 复现

```powershell
mvn test "-Dtest=ScopeBoundaryTest,BenchmarkCenterTest"
mvn dependency:copy-dependencies "-DincludeScope=runtime" "-DoutputDirectory=target/lib"
pwsh -NoProfile -File tools/FetchJcg.ps1
java -Xmx2g "-Dfile.encoding=UTF-8" -cp "target/classes;target/lib/*" tools/JcgBenchmark.java target/jcg-4737aac8
```

新结果位于控制台打印的独立目录。J2 复跑不包含已移除的 J1 历史列。桌面「评测 → JCG」和 CLI `--benchmark` 读取的是归档，不重编译样本。该组只作研究诊断，不计入安装自检。

![JCG 对照与筛选](../../README.assets/desktop-jcg.png)
