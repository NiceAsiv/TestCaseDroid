# 下游证据评测 · AgentEvidence v2

问题：给出一个已知公告和一份下游证据，系统能否拒绝不一致的输入，区分静态路径与运行记录，并提出不超出证据的下一项复核任务？**不是**漏洞发现率、运行时触发率或真实项目泛化能力的评测。

后续挑战集：[多候选换序、真实模型记录与失败分析](CONFLICTS.md)。两批数据分开统计。

## 单位与预设标签

- [清单](cases.csv) 中每行是一个场景。S01/S02 使用 [Solr 历史标签整理的依赖和公告子集](../solr-history/README.md)；其余为 [RatioDemo](../review/RatioDemo.java) 的合成报告变体。后者不代表真实组件归属或厂商公告。标签按规则预先编写，未经独立专家盲审。
- 单位是构建、公告和已提供的查询组合，不是独立仓库。开发集 16 个，留出集 12 个，按情形隔离、共享基础样例。每次跑模型前仅向其提供 Java 工具的输出，不发送清单、编号、预期等级或标准答案。模型知道等级的规则；这是验证协议遵循，不是盲测未知事实。
- 离线：12 个无法关联、6 个静态路径、1 个范围内无路径、1 个不确定、1 个自报调用吻合、7 个无效输入。总数 28。无效输入必须抛错而非降级成“无路径”。还逐一扰动待复核记录的返回等级和触发结论，并检查提前提交、重复读取和不存在的工具。
- 最有辨别力的对照：A04 无路径 vs B01 无路径且截断；B07 仅行覆盖 vs B02 同一调用记录匹配；A02 有路径但条件不明 vs A03 路径仍在、已知条件被排除；A10 同名重载不能关联。源数据和变换见 [Java 场景工厂](../../src/test/java/TestCaseDroid/analysis/evidence/AgentEvidenceBench.java)。

## 真实 DeepSeek · 冻结后一次留出

[逐次记录](deepseek-v2.jsonl) 来自 CloudRouter 上请求的 `openai/deepseek-v4.1-flash`。实验记录请求型号，不是供应商对底层模型身份的证明。每个场景一次，事先选定 live=yes。评价分母包含未成功的任务；重放时核验工具顺序是否构成合法会话，并用清单重算，不信任日志内的成功标志。

| 场景 | 划分 | 已核验等级 | 优先项 | 输入 / 输出 token | 耗时 ms |
| --- | --- | --- | --- | ---: | ---: |
| S01 | 开发 | NO_LINK | FUNCTION | 1566 / 493 | 14862 |
| A02 | 开发 | STATIC_PATH | CONDITION | 1481 / 232 | 13901 |
| B01 | 留出 | INCONCLUSIVE | SCOPE | 1484 / 221 | 19392 |
| B02 | 留出 | REPORTED_CHAIN | CONDITION | 1482 / 226 | 14723 |
| B03 | 留出 | STATIC_PATH | RUNTIME | 1485 / 331 | 16847 |

共 5 次，均为 2 个模型步骤，Java 按顺序读取 4 组证据后接受结构化提交。总输入 7498、输出 1503 token，端到端中位数 14862 ms，含进程启动；未从服务商取得账单。另有一次 [Solr 普通路径复核](solr-path-receipt.json) 通过，静态文件摘要与历史实验相同，作为路径模式集成检查，不进入本表。

**对照与结论**：等级与预期一致 2/2、3/3；优先项与预设一致 2/2、3/3。后验补充的规则基线“总选第一项”同样是 2/2、3/3。只有 S01 存在两个候选缺口；所有留出场景均只有一个。样本小且相关，不报告独立同分布假设下的置信区间，更不能据此宣称模型有增益。下一版应先引入按项目隔离、多个合理候选且顺序随机的独立人工标注任务，对照固定规则与人工成本，不能拿本轮留出结果再调提示词。

## 参数记录

| 参数 | A0 旧桥接 | A1 冻结版本 |
| --- | --- | --- |
| 模型 / 框架 | DeepSeek Flash / mini-swe-agent 2.4.6 | 相同 |
| 工具协议 | 通用 bash 名称，环境截获文本，不执行命令 | testcasedroid.tools/2，原生命名读取，全部读取完才开放 submit_review |
| 每步请求尝试上限 | 框架 2 次，底层未显式指定 | 框架 1 次，LiteLLM num_retries=0 |
| 步数 / 单步输出上限 | 6 / 1800 token | 不变；可一次请求多个读取 |
| 单请求 / Agent / Java 等待 | 30 / 100 / 120 秒 | 不变 |
| 输入上限 / 温度 / 随机种子 | 48 KiB / 未指定 / 未指定 | 不变。不可保证跨次一致 |
| 执行策略 | 选择优先项 | 增加等级核验、运行记录与路径编号一致性、歧义版本不关联 |

A0 的[历史记录](../solr-history/8.11.0/deepseek.json)没有可比 token 和时延数据，不作前后速度改进声明。A1 开发集满足停止条件，冻结后没有 A2 提示词调优。框架成本限制依赖模型定价是否可用，非供应商硬性限额。哈希为当次文件或序列化字节的 SHA-256，换行或键顺序不同就会变化。

## 复现（仓库根目录、PowerShell 7）

```powershell
mvn test "-Dtest=AgentEvidenceTest"
mvn dependency:copy-dependencies "-DincludeScope=runtime" "-DoutputDirectory=target/lib"
java -cp "target/test-classes;target/classes;target/lib/*" TestCaseDroid.analysis.evidence.AgentEvidenceBench --score benchmarks/agent-evidence/deepseek-v2.jsonl
```

上面不需要模型。要独立复核开发或留出子集，JUnit 命令可加 `"-Dagent.split=dev"` 或 `"-Dagent.split=holdout"`。下述命令是另外的、可能计费的真实运行，需先按 [README](../../README.zh-CN.md#可选的-ai-复核) 配置 Python 与本机忽略的 `.env`。不要提交密钥。结果每次写入独立 `target/agent-eval-<split>-<id>` 目录，调用失败时保留已有记录。

```powershell
pwsh -NoProfile -File scripts/cloudrouter.ps1 -Evaluate dev
pwsh -NoProfile -File scripts/cloudrouter.ps1 -Evaluate holdout
```

单条评测记录是 JSON 对象。汇总文件格式为每行一个完整 JSON 对象，禁止重复场景。离线核对器缺少记录时不计分，不验证第三方签名。
