# 一次查询，三种独立证据

这是一组无害的可复现实验，分别检查「分析的是哪一个构建」「静态调用链说明什么」「测试观察到了什么」。不需要模型、服务器、SCA 令牌或字节码插桩就能读入已有报告。不会执行被分析的 JAR。

## 运行

在仓库根目录使用 JDK 11+：

```powershell
mvn package
javac -g -proc:none --release 11 -d target/review-classes benchmarks/review/RatioDemo.java
jar cf target/ratio-demo.jar -C target/review-classes . -C benchmarks/review META-INF
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path target/ratio-demo.jar --reachability cg `
  --sourceMethodSig "<example.RatioDemo: int skipped()>" `
  --targetMethodSig "<example.RatioDemo: int ratio(int,boolean)>" `
  --siteLine 14 --siteCondition ZERO --jacoco benchmarks/review/skipped.xml `
  --sbom benchmarks/review/inventory.cdx.json --reachOutput target/review-skipped.json
```

在 Desktop Full 中打开 `ratio-demo.jar`，选择 `skipped()` 为起点、`ratio(int,boolean)` 为目标，进入「可达性 → CG 调用链」，选择整数除零和行号 14，添加上面两份证据文件后搜索。将起点与覆盖报告同时改成 `normal()` 和 `normal.xml` 比较。附加文件不进入 AI 复核输入；导出仍可能含代码常量和内部组件名。

| 入口 / JaCoCo 报告 | 静态方法可达 | 静态已知条件 | 测试中方法有覆盖 | 第 14 行执行 / 未执行指令 |
| --- | --- | --- | --- | --- |
| normal / [normal.xml](normal.xml) | 是 | 除数非零 | 是 | 4 / 0 |
| skipped / [skipped.xml](skipped.xml) | 是 | 除数非零 | 是 | 0 / 4 |

两个报告来自同一 [RatioDemo.java](RatioDemo.java) 的两次运行（JDK 11、JaCoCo 0.8.6，分别不传参数和传入 `skip`，去掉机器会话标识并增加换行）。[示例清单](inventory.cdx.json) 为人工构造的 CycloneDX 兼容样例，不是厂商实测报告，也未对接商业服务。

## 证据规则

- 仅支持单个普通 JAR。清单与覆盖报告各限 16 MiB，本地解析。查询前后计算并核对 JAR 的 SHA-256。报告中的 `reviewEvidence` 保存制品、清单和 XML 各自的摘要，默认不输出其本地路径。哈希一致不验证清单来源或签名。
- `--sbom` 读取 CycloneDX 1.3–1.7 JSON 的 metadata.component 和 components（含嵌套），不是完整规范校验器。按整个文件 SHA-256 找到唯一项为 `HASH_MATCH`；没有唯一哈希时，使用 JAR 的 pom.properties 对照简单 Maven PURL 或 group/name/version。仅坐标一致为 `COORDINATE_ONLY`，同坐标但哈希不符为 `HASH_MISMATCH`。多候选、多份内嵌坐标、无元数据分别返回歧义或无法核验。不会由文件名、某个子依赖或依赖树推断真实调用关系。
- `--requireJarHash` 必须配合 `--sbom`。严格模式只接受唯一哈希一致，否则先导出证据，再返回 2。参数或报告解析错误不属于策略判定；CI 应拒绝所有非零退出码。示例清单不含哈希，因此按预期不通过。成功也只代表制品身份检查通过，并非漏洞审计通过。
- `--jacoco` 需同时提供已知行和条件。用 JAR 中的类、源码文件、行号表及 JVM 方法描述符核对 JaCoCo 包、类、重载和行。重复模块、缺调试信息、找不到目标等都单列状态。XML 默认没有可信构建绑定，`buildIdentity=UNVERIFIED`；不同构建、同一行包含多条指令或多类共用源文件都可能导致归因偏差。即使有覆盖，也不能证明同一路径、传参或异常出现过；未观察到不是不可达。[JaCoCo 计数语义](https://www.jacoco.org/jacoco/trunk/doc/counters.html)
- 有关输入格式可参考 [CycloneDX JSON](https://cyclonedx.org/docs/1.6/json/)、[OpenSCA 导出实现](https://github.com/XmirrorSecurity/OpenSCA-cli/blob/master/cmd/format/cyclonedx.go)。不需要复制或运行第三方 SCA 程序。
