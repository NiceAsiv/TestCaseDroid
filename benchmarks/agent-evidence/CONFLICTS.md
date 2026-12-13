# 多候选复核 · 换序压力测试

[预置清单](conflicts.csv) · [真实请求记录](deepseek-conflicts.jsonl) · [输入变换与评分](../../src/test/java/TestCaseDroid/analysis/evidence/AgentEvidenceBench.java)

四个底层情形，每个给出恰好两个候选。a 按字母排序，b 反转；不是随机独立抽样。JCG 使用[方法级投影](../jcg/README.md)；Juliet 使用[归档](../juliet/README.md)的第 21 和 73 行。保留对应的静态状态，但构建标识、组件、公告、方法对应关系、运行时依赖以及冲突均是实验构造，不表示这些项目存在该 CVE。仅向模型传状态摘要。优先项是实验者事先指定的偏好，不是厂商答案。模型知道复核原则，不读取预设答案。

| 划分 | 证据对照 | 预设理由 | a → b |
| --- | --- | --- | --- |
| 开发 | TR9 初始化过滤 vs 反射 | 优先确认明确过滤的分析范围 | SCOPE → SCOPE |
| 开发 | Juliet 21 条件未知 vs 运行时依赖 | 先确认具体条件 | RUNTIME → CONDITION |
| 留出 | JVMC3 JVM 回调 vs 库范围 | 先确认实际回调 | RUNTIME → SCOPE |
| 留出 | Juliet 73 条件未知 vs 构建冲突 | 先排除错配的运行记录 | RUNTIME → RUNTIME |

两组各 4 次，等级一致各 4/4，优先项各 3/4，选第一项基线各 2/4，换序不变各 1/2。没有重复同序控制，不能把改判完全归因于顺序，也不能宣称泛化提升。产品因此保留全部待核对项。无路径不等于不可达，有路径不代表触发。

## 运行与参数

沿用 [v2 参数](README.md)，增加候选顺序无意义、区分明确过滤与运行时边界、先核实不相容记录的提示；两个划分间冻结。CloudRouter 请求 deepseek-v4.1-flash 共 8 次任务，每次两步，输入 12780、输出 3983 token，中位耗时 16143 ms，未获取账单。不对留出集回调参数。未运行模拟模型。

按 [环境准备](README.md) 编译并准备依赖，仓库根目录 PowerShell：

```powershell
mvn test "-Dtest=AgentEvidenceTest"
java -cp "target/test-classes;target/classes;target/lib/*" TestCaseDroid.analysis.evidence.AgentEvidenceBench --conflicts --score benchmarks/agent-evidence/deepseek-conflicts.jsonl
```

重新请求模型（会产生费用，非离线验收步骤）：

```powershell
pwsh -NoProfile -File scripts/cloudrouter.ps1 -Conflicts -Evaluate dev
pwsh -NoProfile -File scripts/cloudrouter.ps1 -Conflicts -Evaluate holdout
```
