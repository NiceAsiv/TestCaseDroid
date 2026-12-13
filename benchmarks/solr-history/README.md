# Apache Solr → Log4j Core：历史下游对照

[Solr 维护方公告](https://solr.apache.org/security-news.html#apache-solr-affected-by-apache-log4j-cve-2021-44228)把 Solr 7.4.0–7.7.3、8.0.0–8.11.0 列为受影响版本，并说明 8.11.1 升级了相关依赖。此处只对照该历史公告，不建议今天部署任一旧版。[Log4j 公告](https://logging.apache.org/security.html#CVE-2021-44228)明确区分 API 与 Core。

| 下游发布版 | 原始依赖 | Log4j 版本 | 对照 CVE-2021-44228 |
| --- | --- | --- | --- |
| Solr 8.11.0 | [solr/core/ivy.xml](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.0/solr/core/ivy.xml) | [2.14.1](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.0/lucene/ivy-versions.properties#L213) | 命中版本范围，方法未确认 |
| Solr 8.11.1 | [solr/core/ivy.xml](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.1/solr/core/ivy.xml) | [2.16.0](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.1/lucene/ivy-versions.properties#L213) | 不命中已列范围 |

## 确实存在的普通跨组件调用

```text
Solr LogWatcher.getHistory(...)
  → getTimestamp(event)                         // 依赖实际实现
    → Log4j2Watcher.getTimestamp(LogEvent)       // 若是 Log4j2Watcher
      → Log4j Core LogEvent.getTimeMillis()
```

- 8.11.0：[调用处](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.0/solr/core/src/java/org/apache/solr/logging/LogWatcher.java#L91) · [实现](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.0/solr/core/src/java/org/apache/solr/logging/log4j2/Log4j2Watcher.java)
- 8.11.1：[调用处](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.1/solr/core/src/java/org/apache/solr/logging/LogWatcher.java#L91) · [实现](https://github.com/apache/lucene-solr/blob/releases/lucene-solr/8.11.1/solr/core/src/java/org/apache/solr/logging/log4j2/Log4j2Watcher.java)

这是人工核对两个发布标签得到的时间戳读取关系，不是 Soot 自动生成的漏洞路径，也没有采集任何服务的运行记录。两个版本都有这条普通调用，不能把它当成 CVE 对应函数。维护方确认版本受影响、项目依赖 Core、特定调用可达、实际触发是四个不同的问题。

## 真实发布包的字节码对照

从 Maven Central 获取下表的两个 `solr-core`，对照官方校验值后仅分析字节码，未启动 Solr。未将第三方 JAR 纳入仓库。

| 版本 | 本地 SHA-256 | 公告与依赖清单对照 | 普通方法的 CHA 查询 |
| --- | --- | --- | --- |
| [8.11.0](https://repo.maven.apache.org/maven2/org/apache/solr/solr-core/8.11.0/) | `1d4e5d702a6ff1814295a22c59e1fb17d334e5598315f8d593d9073460e2c028` | [复核报告](8.11.0/review.json) | [静态路径](8.11.0/timestamp.json) |
| [8.11.1](https://repo.maven.apache.org/maven2/org/apache/solr/solr-core/8.11.1/) | `c4cb8adf64004990990b33f45a9078c9ddcb184f23ebf35f77bd24f8a0897a63` | [复核报告](8.11.1/review.json) | [静态路径](8.11.1/timestamp.json) |

`javap -c` 显示两版均有以下调用。前两跳属于 Solr，最后一跳是对 Log4j Core 接口的引用，需区分虚调用、接口引用和运行时分派：

```text
LogWatcher.getHistory(long, AtomicBoolean)
  49: invokevirtual   getTimestamp(Object)     // 实现取决于接收者
Log4j2Watcher.getTimestamp(Object)              // 编译器桥接
   5: invokevirtual   getTimestamp(LogEvent)
Log4j2Watcher.getTimestamp(LogEvent)
   1: invokeinterface LogEvent.getTimeMillis()
```

两份静态查询都以 Solr 自己的 `getTimestamp(LogEvent)` 为终点。最后的接口引用另由字节码确认，不是 Soot 证明执行了哪个具体实现。深度、搜索状态上限以及不完整的依赖环境会限制分析，找到的路径不代表完整枚举。未将这条普通调用作为 CVE 方法提交。版本判断来自各自的依赖清单，单个 Solr JAR 不能替代清单。

实测两份 JAR 均返回 1 条两跳路径，同时报告 `DEPTH`、`STATES` 和 `DYNAMIC_DISPATCH`。此步骤未调用外部模型，模型复核另见下文。下图为对照版本 8.11.1 的实际界面。

![Solr 的普通时间戳调用](../../README.assets/desktop-solr-chain.png)

![Solr 8.11.1 对照离线公告](../../README.assets/desktop-solr-case.png)

## 离线重放

两份 CycloneDX 是从发布标签提取的最小依赖子集，不是厂商签名 SBOM。公告快照只保留 [GHSA-jfh8-c2jp-5v3q](https://github.com/advisories/GHSA-jfh8-c2jp-5v3q) 中与该坐标相关的三段 Maven 范围。未列出方法签名，不能据此还原漏洞函数。下列命令只核对清单，不下载或运行旧版 Solr。

```powershell
foreach ($v in '8.11.0','8.11.1') {
  $root = "benchmarks/solr-history/$v"
  java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path $root --cve CVE-2021-44228 `
    --sbom "$root/dependencies.cdx.json" --advisoryFile benchmarks/solr-history/reviewed-subset.json `
    --advisoryReport "target/solr-$v.json"
}
```

输出文件须为新路径。8.11.0 预期 `REVIEW_REQUIRED`，缺少函数映射和方法级下游证据；8.11.1 预期 `NO_IN_RANGE_CANDIDATE`。两组 `trigger` 均为 `NOT_TESTED`。

### 用真实构建复核普通方法

在项目根目录执行。上面是清单重放；下面需要自行准备与表中 SHA-256 一致的文件，放在 `target`，不需要运行第三方服务。两个输出各自独立，**不要**用下面的时间戳路径当成公告函数。仓库内 JSON 仅调整了缩进。

```powershell
foreach ($v in '8.11.0','8.11.1') {
  $jar = "target/solr-core-$v.jar"
  $fixture = "benchmarks/solr-history/$v"
  $expected = (Get-Content -Raw "$fixture/review.json" | ConvertFrom-Json).jarSha256
  if ((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $expected) { throw "Wrong build: $v" }
  java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path $jar --cve CVE-2021-44228 `
    --sbom "$fixture/dependencies.cdx.json" --advisoryFile benchmarks/solr-history/reviewed-subset.json `
    --advisoryReport "target/solr-build-$v.json"
  java -Xmx2g -jar target/TestCaseDroid-1.5.0-cli-all.jar --path $jar `
    --sourceMethodSig '<org.apache.solr.logging.LogWatcher: org.apache.solr.common.SolrDocumentList getHistory(long,java.util.concurrent.atomic.AtomicBoolean)>' `
    --targetMethodSig '<org.apache.solr.logging.log4j2.Log4j2Watcher: long getTimestamp(org.apache.logging.log4j.core.LogEvent)>' `
    --reachability cg --maxDepth 3 --maxPaths 5 --runtimeDependent --reachOutput "target/solr-method-$v.json"
}
```

## DeepSeek 实测

本次通过 CloudRouter 实际请求 `openai/deepseek-v4.1-flash`，使用 Python mini-swe-agent 2.4.6 与 Java 工具。下表分开记录两次复核，非模拟模型。见[脱敏实测记录](8.11.0/deepseek.json)。记录为 Java 验证后本地生成的摘要，不是模型原文、供应商签名或准确率评估。

| 独立输入 | 实际读取的 Java 工具 | 本次优先项 |
| --- | --- | --- |
| Solr 8.11.0、CVE-2021-44228 公告子集与下游清单 | `advisory → downstream → static_evidence → runtime_evidence` | `FUNCTION`：公告未提供可核对的完整签名，保留待复核 |
| 同一 JAR 的普通时间戳调用，未绑定 CVE | `scope → methods → trace → investigation` | `SEARCH_LIMIT`：确认分析范围，另核实实际运行时绑定。Java 核对路径、行号 91/45、截断和建议 |

第二次的原始静态 JSON 和不调用模型时逐字节一致。模型只在已有证据缺口中选择优先项，顺序和建议可能变化。两个结果均不证明运行时触发。

在仓库根目录按 [AI 复核说明](../../README.zh-CN.md#可选的-ai-复核) 配置 Python，参照 `.env.example` 配置本机 `.env`，准备上述 8.11.0 公开 JAR，按[评测复现](../agent-evidence/README.md)编译源码并准备 `target/lib`。下列两项复核都需要联网、可能产生费用，**分别**发送依赖摘要与普通路径证据。脚本不会自动切换到模拟服务。

```powershell
pwsh -NoProfile -File scripts/cloudrouter.ps1 -CheckModel
pwsh -NoProfile -File scripts/cloudrouter.ps1 -ReviewSolr
pwsh -NoProfile -File scripts/cloudrouter.ps1 -ReviewTimestamp
```

每次复核使用新的 `target/solr-deepseek-<id>.json`，成功后同目录另存 `*.receipt.json`，其中包含请求模型、时间、静态文件摘要和 Java 校验后的工具记录。切勿提交私有凭据。
