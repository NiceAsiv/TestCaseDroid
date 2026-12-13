# TestCaseDroid

**English** · [简体中文](./README.zh-CN.md)

TestCaseDroid analyzes compiled Java classes and JARs with [Soot 4.7.1](https://github.com/soot-oss/soot). It helps reviewers assess whether a known vulnerability in a dependency is relevant to a downstream application.

A version match raises two distinct questions: **Can an application entry point reach the affected method? If so, do the values passed along that path satisfy a necessary condition at the relevant operation?** TestCaseDroid reports static paths, site conditions, component identity, and observations from a particular run separately. Even a path with a matching condition does not establish that a deployment triggered the vulnerability.

Static analysis runs offline. An optional agent can prioritize missing evidence. It neither constructs call edges nor changes the static findings.

[Quick start](#quick-start) · [Methods](#methods) · [Downstream review](#downstream-review) · [Evaluation](#evaluation) · [Optional AI review](#optional-ai-review) · [Desktop interfaces](#desktop-interfaces) · [CLI reference](#cli-reference)

![Desktop Full showing the second path through a diamond-shaped call graph](./README.assets/desktop-path.png)

*Figure 1. One of three paths between the selected methods. Numbers indicate call order along the highlighted path.*

## Quick start

This guide describes the development tree, versioned `1.5.0` in [Maven](./pom.xml) and the [desktop manifest](./desktop/package.json). Run the examples from the repository root in the indicated shell.

| Distribution | Which instructions to use |
| --- | --- |
| [Java CI builds](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) | Extract `java-cli-swing` for all four JARs, the shared `lib/` directory, and SHA-256 checksums. Extract to `target/` to use the launch commands below. The built-in bytecode examples also need `target/classes` from a source build. |
| [GitHub Releases](https://github.com/NiceAsiv/TestCaseDroid/releases) | For the CLI and Swing builds of [v1.4.0](https://github.com/NiceAsiv/TestCaseDroid/releases/tag/v1.4.0), use the [versioned README](https://github.com/NiceAsiv/TestCaseDroid/blob/v1.4.0/README.md). Some options below require newer source. |
| [Windows CI builds](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml) | The `desktop-full-windows` artifact for a given commit contains the [Desktop Full](#desktop-full) MSI, ZIP, and checksums. CI artifacts expire and are distinct from tagged releases. |
| Source checkout | To reproduce advisory linking, JCG comparisons, or agent experiments, build from the same revision and record its commit ID. Different builds may share a version number. |

### Build and test

The CLI and Swing require JDK 11 or later. Maven 3.8+ is recommended. [CI](./.github/workflows/ci.yml) runs `mvn clean verify` on Windows and Ubuntu with JDKs 11 and 17. JUnit 5 tests require neither Python nor model credentials. Graphviz is optional: without it, DOT output and Swing's built-in PNG export remain available.

```bash
mvn clean package
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --help
```

Maven runs the tests and produces the following files. The second command lists the CLI options. Use `mvn clean test` to run the tests without packaging.

```text
target/
├── TestCaseDroid-1.5.0.jar           # CLI, external dependencies
├── TestCaseDroid-1.5.0-cli-all.jar   # CLI, bundled Java dependencies
├── TestCaseDroid-1.5.0-gui.jar       # Swing, external dependencies
├── TestCaseDroid-1.5.0-gui-all.jar   # Swing, bundled Java dependencies
└── lib/                              # Shared by the two thin JARs
```

Keep `lib/` next to each thin JAR. The `-all.jar` files do not include a Java runtime, Graphviz, Python, or a model service. The [release workflow](./.github/workflows/release.yml) renames the thin CLI JAR to `TestCaseDroid-<version>-cli.jar` and packages the external libraries as `TestCaseDroid-<version>-dependencies.zip`. See the [artifact inventory](./RELEASING.md).

### Reproduce a multi-path query

Query the built-in [CallGraphExamples](./src/main/java/TestCaseDroid/test/callgraph/CallGraphExamples.java) fixture for simple paths from `diamondEntry()` to `diamondSink()`.

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --reachability cg \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --targetMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondSink()"
```

Expected output: `REACHABLE`, `limits=[]`, and `Found 3 paths`. Two branches converge at `shared()`; the third reaches the target through `direct()`. This example tests whether the search preserves distinct paths that share a suffix.

<details>
<summary>CLI output and call graph</summary>

![CLI output listing three paths](./README.assets/cli-three-paths.png)

![Two branches converge at shared while a third goes through direct](./README.assets/callgraph-diamond.png)

</details>

## Methods

### Call graphs and bounded search

For a given classpath, set of entry points, and dispatch algorithm, let *G = (V, E)* be a call graph (CG). Its vertices represent methods and its directed edges represent possible calls. For source *s* and target *t*, a CG query enumerates simple paths from *s* to *t* within a search budget. Branch predicates, dispatch choices, and runtime bindings can prevent a sequence of graph edges from occurring in a single execution.

| Algorithm | Basis for resolving candidate callees |
| --- | --- |
| CHA (default) | Class hierarchy and method signatures |
| RTA | Types instantiated in reachable code |
| VTA | Type propagation between variables |
| Spark | Points-to sets for receiver objects |

For instance entry points or reference parameters, the [Soot configuration](./src/main/java/TestCaseDroid/config/SootConfig.java) can synthesize allocation sites. These objects are modeling assumptions. To compare algorithms, hold the artifact, classpath, entry points, library and initializer settings, and search budget constant.

Interpret the query's `status` together with `limits`:

| `status` | Interpretation |
| --- | --- |
| `REACHABLE` | At least one static path was found. Nonempty `limits` indicate that other paths may be missing. |
| `NO_PATH_IN_SCOPE` | No path was found in the modeled scope, and no budget limit was reached. This does not exclude paths outside that scope. |
| `INCONCLUSIVE` | A budget limit was reached before the search found a path. |

The [search budget](./src/main/java/TestCaseDroid/analysis/reachability/SearchBudget.java) tracks depth (`DEPTH`), path count (`PATHS`), and queued states (`STATES`, maximum 50,000). An empty CG result may flag filtered initializers, reflection, dynamic proxies, or JVM callbacks. These diagnostics do not create edges. Repeat the query with `--includeConstructors` to isolate the effect of initializer filtering.

### Candidate entries and argument origins

When only the target is known, `unknown` traverses application calls backward to find `main` or methods with no other application callers. An isolated non-main target is not itself a candidate. The workbench can extend the search to the entire workspace. The `bicfg` mode also follows callers backward; it does not solve a general backward data-flow problem.

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.StaticAnalysisFixtures \
  --reachability unknown --maxDepth 2 --maxPaths 10 \
  --reachOutput sootOutput/evidence.json \
  --targetMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dangerSqlSink(java.lang.String)"
```

Compare `methodSignatures`, `statementTrace`, and `argumentOrigins` across the two paths in `sootOutput/evidence.json`. The `scheduledJobEntry` path supplies a constant (`CONSTANT`); `httpControllerEntry` forwards its first parameter (`ENTRY_PARAMETER[0]`) through `serviceDispatch`.

Origin tracking follows unambiguous argument passing, local assignments, and casts. Multiple possible definitions or complex transformations yield `UNKNOWN`. An entry parameter need not be externally controlled. Interprocedural control-flow graph (ICFG) queries retain statement traces without inferring argument origins.

### Conditions at a known site

For a CG query, provide both `--siteLine` and `--siteCondition`. The bytecode must retain line numbers that correspond to the source revision under review. Two conditions are supported:

- `NULL`: the receiver of an instance call or the array reference in a length operation is null.
- `ZERO`: the divisor of an `int` division or remainder operation is zero.

The [site checker](./src/main/java/TestCaseDroid/analysis/reachability/KnownSite.java) records each decision in `paths[].siteCheck` and aggregates the results as follows:

| `siteStatus` | Interpretation |
| --- | --- |
| `MATCH` | At least one path has static evidence consistent with the specified condition. |
| `EXCLUDED_ON_PATHS` | The search found paths and was not truncated. Every returned path excludes the condition. |
| `INCONCLUSIVE` | No match was found, and at least one path was unresolved or the search was truncated. |
| `NO_PATH_IN_SCOPE` | The search found no path to the method and was not truncated. |

In the [Juliet example](./benchmarks/juliet/README.md#单条复核), a guard prevents the operation at line 73 from executing along the displayed path. The method is `REACHABLE`, yet the condition is `EXCLUDED_ON_PATHS`. Compare the [matching condition at line 28](./README.assets/desktop-juliet.png).

![Juliet query in which a guard excludes the operation at line 73](./README.assets/desktop-guard.png)

*Figure 2. Reaching a method and satisfying the condition at a particular statement are separate findings.*

## Downstream review

### Version comparison and method linkage

The [Apache Solr and Log4j Core case study](./benchmarks/solr-history/README.md) compares two historical releases. Both contain an ordinary cross-component call that reads an event timestamp. Only one dependency version falls within the recorded range for CVE-2021-44228. The advisory snapshot lacks an affected-method signature for this comparison, so the timestamp call cannot serve as a path to an affected method.

| Downstream release | Log4j Core | Version comparison | Advisory report |
| --- | --- | --- | --- |
| Solr 8.11.0 | 2.14.1 | In range; affected method not mapped | [`REVIEW_REQUIRED`](./benchmarks/solr-history/8.11.0/review.json) |
| Solr 8.11.1 | 2.16.0 | Outside the listed range | [`NO_IN_RANGE_CANDIDATE`](./benchmarks/solr-history/8.11.1/review.json) |

Replay the version comparison offline with the bundled software bill of materials (SBOM) and advisory snapshot. This command does not require downloading or running Solr. The linked reports were archived from release JARs; replaying the inventory directory does not reproduce their JAR identity fields.

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --path benchmarks/solr-history/8.11.0 `
  --cve CVE-2021-44228 --sbom benchmarks/solr-history/8.11.0/dependencies.cdx.json `
  --advisoryFile benchmarks/solr-history/reviewed-subset.json --advisoryReport target/solr-review.json
```

Replace both occurrences of `8.11.0` with `8.11.1` and choose a new output filename for the second run. Neither query supplies method evidence, so both current reports have `evidenceLevel: NO_LINK` and `trigger: NOT_TESTED`. The archived reports predate the `evidenceLevel` field.

In Desktop Full, open the **downstream application**, select **CVE review** (CVE 复核), enter the identifier, and select a CycloneDX JSON file. Choose an offline snapshot or query GitHub. In an ordinary reachability query, the CVE identifier is only a label.

1. **Check the inventory.** The tool reads embedded Maven metadata and supplied CycloneDX coordinates, not build scripts. Directories require an inventory. Only simple numeric versions and comparison expressions are supported. Ambiguous or unparseable versions remain open questions.
2. **Save a static query.** On the same downstream JAR, specify a known source and target with `--reachability cg --cve <id> --reachOutput <query.json>`. A CVE identifier alone does not determine an affected method.
3. **Link the evidence.** Add `--staticEvidence <query.json>` to the advisory command, or rerun the comparison in Desktop Full. The [linkage rules](./src/main/java/TestCaseDroid/analysis/evidence/DownstreamReview.java) require the same CVE and downstream JAR SHA-256, unambiguous version evidence, and an exact match between the full Soot signature in an applicable advisory and the query target. These checks do not authenticate the report issuer, establish method ownership, or identify the artifact loaded at runtime.

The advisory report's `status` describes the review, not the path search. `REVIEW_REQUIRED` identifies unresolved items in `gaps`. `SCOPED_EVIDENCE` means the evidence was linked under the current rules. `NO_IN_RANGE_CANDIDATE` applies only to the supplied inventory and ranges.

| Advisory `evidenceLevel` | Supported conclusion |
| --- | --- |
| `NO_LINK` | The advisory has not been linked to a downstream method query. |
| `NO_PATH_IN_SCOPE` / `INCONCLUSIVE` | The method was linked, but the search found no path in scope or was incomplete. |
| `STATIC_PATH` | The linked method has a static path. |
| `REPORTED_CHAIN` | A user-supplied record of one invocation agrees with a linked static path. |

**Network access:** `--advisoryReport` requires a new output path. Without `--advisoryFile`, it sends the CVE and fixed filters to the [GitHub advisory API](https://docs.github.com/en/rest/security-advisories/global-advisories), not the project. Offline input is an array of GitHub-format advisories. The report records its digest without authenticating the source. Model access requires separate authorization.

<details>
<summary>Exact signature match using a fictional identifier and a controlled fixture</summary>

![CVE review panel for the controlled example, not Solr](./README.assets/desktop-case.png)

</details>

<details>
<summary>Historical Solr examples: ordinary timestamp call and offline advisory comparison</summary>

![Static query for an ordinary Solr timestamp method, not a vulnerability path](./README.assets/desktop-solr-chain.png)

![Solr 8.11.1 compared with the offline advisory snapshot](./README.assets/desktop-solr-case.png)

</details>

### Component identity and runtime observations

For a single JAR, the CG query accepts the following evidence. Each source addresses a different question; none overrides a static path or site decision.

| Evidence | What is compared | Limitation |
| --- | --- | --- |
| CycloneDX JSON | Coordinates and available SHA-256 values | Coordinates alone do not identify a build. |
| JaCoCo XML | Method and line coverage for a known-site query | Method coverage does not imply execution of the line. Aggregate coverage does not establish a single invocation. |
| [Single-invocation record](./benchmarks/review/README.md#单次调用记录) | Reported JAR digest, endpoints, and complete method sequence in one record | A matching sequence does not establish argument values or trigger conditions. |

In the [controlled example](./benchmarks/review/README.md), a test enters the target method but returns before line 14. For reflection, dependency injection, or configuration-dependent dispatch, mark the query with `--runtimeDependent` and repeat it when an invocation record becomes available.

![Component identity, site conditions, and line coverage displayed separately](./README.assets/desktop-evidence.png)

*Figure 3. Three independent sources of evidence. See also the [single-invocation view](./README.assets/desktop-invocation.png) and [acceptance criteria](./docs/reachability-readiness.md).*

## Evaluation

The following experiments use archived results. They measure different outcomes over method pairs, site queries, and review tasks. Combining them into one accuracy figure would obscure those differences.

### Experiment 1: Effect of initializer inclusion

The [OPAL Judging Call Graphs (JCG) subset](./benchmarks/jcg/README.md) contains 61 Java microbenchmarks across eight topics. Projecting call-site annotations onto reachability from `main` yields 73 targets: 63 positives, seven negative controls, two ambiguous overloads, and one library target. The last three are unscored. This projection does not test direct edges at the annotated call sites and is not the original JCG metric.

Both configurations use CHA, a maximum depth of 12, at most 50 paths per query, and no library traversal. Only traversal through constructors and static initializers varies.

| Scope | Positives reached | Positives missed | Negative controls reached |
| --- | ---: | ---: | ---: |
| Initializers excluded (default) | 35/63 (55.6%) | 28/63 | 0/7 |
| Initializers included | 46/63 (73.0%) | 17/63 | 0/7 |

The broader scope recovered 11 positives, seven in the static-initialization group. Under the default configuration, boundary diagnostics flagged 27 of the 28 misses. A diagnostic does not count as a recovered path. See [per-query paths and diagnostics](./benchmarks/jcg/results.jsonl).

![JCG comparison filtered to missed positives and unscored targets](./README.assets/desktop-jcg.png)

*Figure 4. Default and initializer-inclusive queries on the same JCG targets.*

### Experiment 2: Coverage of site-condition decisions

The [NIST SARD Juliet Java 1.3 subset](./benchmarks/juliet/README.md) covers 71 groups from CWE-476 and CWE-369. Each group contributes one positive, two repaired variants, and one additional no-path control constructed for this study: 284 queries in total. The configuration uses CHA, depth 12, at most 100 paths per query, and no library or constructor traversal.

| Variant | Method reached | Condition matched | Condition excluded | Unresolved |
| --- | ---: | ---: | ---: | ---: |
| Positive | 71 | 42 | 0 | 29 |
| Repaired argument | 71 | 0 | 42 | 29 |
| Added guard | 71 | 0 | 42 | 29 |
| Total | 213 | 42 | 84 | 87 |

All 142 repaired variants still had a method-level path. Among queries with paths, **126/213 (59.2%)** yielded a definite site decision: 42 matches and 84 exclusions. The remaining 87 involved unresolved array elements, fields, or container values. They are not negatives. The denominator excludes the 71 no-path controls. See [labels and decisions](./benchmarks/juliet/results.csv) and [raw evidence](./benchmarks/juliet/evidence.jsonl).

### Experiment 3: Prioritizing evidence gaps

[AgentEvidence](./benchmarks/agent-evidence/README.md) defines 28 offline protocol cases, each combining a build, an advisory, and a query. Separately, the table below summarizes archived requests for `deepseek-v4.1-flash` via CloudRouter. The outcome is agreement with a priority specified in advance by the evaluators. The baseline always chooses the first item.

| Experiment | Tasks | Model agreement | First-item agreement |
| --- | ---: | ---: | ---: |
| [Initial comparison](./benchmarks/agent-evidence/deepseek-v2.jsonl) | 5 | 5/5 | 5/5 |
| [Two candidates in reversed order](./benchmarks/agent-evidence/CONFLICTS.md) | 8 | 6/8 | 4/8 |

Only one initial task offered more than one candidate. In the second experiment, four scenarios each appeared twice with the candidate order reversed. All eight submissions passed evidence-level validation, but the model selected the same priority in only two of four pairs. These observations are dependent, and there were no same-order repetitions. They establish neither a causal order effect nor a reliable model advantage. See the [request log](./benchmarks/agent-evidence/deepseek-conflicts.jsonl) and [parameter history](./benchmarks/agent-evidence/README.md#参数记录).

### External validity and reproducibility

Related code variants and microbenchmarks do not represent the dependency graphs or deployment configurations of production systems. Some component mappings and evidence conflicts were constructed for evaluation. Priorities were not independently assessed under blinded conditions. Record build digests, analysis settings, sample selection, and model parameters when reproducing these results. Passing the protocol checks does not measure real-world vulnerability detection.

The [Commons IO version and entry-point comparison](./benchmarks/cve-2021-29425/README.md) holds a synthetic downstream program constant. The same entry reaches the designated API with versions 2.6 and 2.7; a different entry has no path in scope even with 2.6. These [three archived observations](./benchmarks/cve-2021-29425/evidence.json) distinguish version scope from reachability without testing a trigger.

### Offline self-check

In Desktop Full, select **Evaluation → Run** (评测 → 运行评测) to filter failures, compare expected and observed results, and export JSON. The CLI equivalent is:

```powershell
java -jar target/TestCaseDroid-1.5.0-cli-all.jar --benchmark target/selfcheck.json
```

| Suite | Procedure | Interpretation |
| --- | --- | --- |
| EngineBench | Builds a CHA graph and runs seven checks covering multiple paths, recursion, overloads, and search limits | Built-in fixtures only |
| EvidenceBench | Compares 284 archived Juliet records and checks the record count | Checks consistency; does not rerun Juliet |
| AgentBench | Runs 12 protocol checks including wrong-path references, invented lines, and omitted truncation | No model calls |
| JCG | Replays 73 targets under two configurations | Excluded from the installation verdict |

The report records the Java version, timestamp, elapsed time, and individual differences. A failure in any of the first three suites gives a nonzero exit code. In the current JCG archive, `failed: 20` comprises 17 positives still missed after including initializers and three unscored targets. Neither group affects the top-level `passed` field.

## Optional AI review

### Responsibilities and validation

The static report's `triage` object records why a review may be useful and which path to inspect first. Search truncation, unresolved site conditions, build mismatches, or missing runtime bindings may warrant follow-up. The agent selects an existing evidence gap for review. It cannot add edges or declare that a vulnerability was triggered.

The CLI, Swing, and Desktop Full use a single agent. The [Python adapter](./src/main/resources/agent/mini_swe_adapter.py) retains the [DefaultAgent loop](https://github.com/SWE-agent/mini-swe-agent/blob/main/docs/advanced/control_flow.md) from mini-swe-agent 2.4.6. The [Java host](./src/main/java/TestCaseDroid/agent/MiniSweAgent.java) manages the subprocess, timeouts, and validation. The two communicate through pipes, without a local HTTP server.

| Task | Read-only tools | Scope |
| --- | --- | --- |
| Path review | `scope`, `methods`, `trace`, and optionally `investigation` | Query summary, one method sequence, argument origins, site check, and at most the last 48 statements. Summary only when no path was found. |
| Advisory review | `advisory`, `downstream`, `static_evidence`, `runtime_evidence` | Advisory summary, component coordinates and versions, method linkage, path statistics, and runtime evidence status |

[JavaReviewTools](./src/main/java/TestCaseDroid/agent/JavaReviewTools.java) creates an isolated session per review. `capabilities()` lists available tools and `execute(name)` returns one evidence group. The agent can call `submit_review` only after reading every required group. Java validates the submission with `finish(...)` and exposes the call order through `audit()`. No tool grants shell or project-file access.

The [path validator](./src/main/java/TestCaseDroid/agent/ReviewGuard.java) checks the path index, method order, lines, conditions, search limits, and recommendation codes. Advisory review checks the evidence level and selected gap. Cross-path references, fabricated lines, and assertions of a verified trigger are rejected (`INVALID_REVIEW`). Java renders accepted findings from local templates. Validation checks consistency with the selected evidence, not completeness or optimality.

### Configuration and data handling

Install [mini-swe-agent 2.4.6](https://pypi.org/project/mini-swe-agent/2.4.6/) with Python 3.10+. Set the credential environment variable required by your provider in the same PowerShell session. Replace `provider/model` with a model that supports tool calls.

```powershell
python -m venv target/agent-venv
target/agent-venv/Scripts/python.exe -m pip install mini-swe-agent==2.4.6
$env:TCD_PYTHON = (Resolve-Path target/agent-venv/Scripts/python.exe).Path
$env:MSWEA_MODEL_NAME = "provider/model"
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

`TCD_PYTHON` selects an interpreter by absolute path and defaults to `python`. The example environment is removed by `mvn clean`; keep persistent environments outside `target/`. Set `TCD_API_BASE` for a compatible custom endpoint.

Launching Java directly does not load the repository's `.env`. For CloudRouter experiments, use the [configuration template](./.env.example) and the [PowerShell helper](./scripts/cloudrouter.ps1) as described in [AgentEvidence](./benchmarks/agent-evidence/README.md). The helper passes credentials to its child process. Do not commit secrets or put them in command arguments.

- **Desktop:** Preview the selected path under AI 复核 before choosing 发送证据并复核. For an advisory, inspect the four summaries under CVE 复核 before choosing 发送摘要并复核.
- **CLI:** Append `--agent --agentPath 2` to the [candidate-entry query](#candidate-entries-and-argument-origins) to review the second path. Use `--agentIfNeeded` instead for conditional review. The options are mutually exclusive. Neither is enabled by default. Override the model with `--agentModel provider/model`.
- **Privacy and cost:** Preview and export make no model requests. A submission may incur charges and disclose signatures, statements, or string literals. Verify the payload and endpoint first. Raw attachments, their hashes, and other paths are omitted. `omittedLeadingStatements` counts statements omitted from the start of a trace.
- **Limits and failures:** The evidence packet is limited to 48 KiB, the agent to six steps, and the Java wait to 120 seconds. Use `--reachOutput` to save static findings before review. If the service fails, times out, or returns an invalid submission, the CLI exits with code 4 and the saved report remains available.

![Preview of the JSON for the second path before sending it to a model](./README.assets/workbench-review.png)

*Figure 5. Path-review payload. See the [separate Solr advisory and ordinary-path review records](./benchmarks/solr-history/README.md#deepseek-实测).*

<details>
<summary>Java integration and offline protocol tests</summary>

`MiniSweAgent.run(model, packet, true)` returns validated fields, tool order, elapsed time, and token counts when available. Supply only the application's minimized packet, never an entire external report. Redact signatures from receipts before publication.

The following tests check tool-input boundaries without calling a model. See [AgentEvidence](./benchmarks/agent-evidence/README.md) for the separate model evaluation.

```powershell
target/agent-venv/Scripts/python.exe -I tools/test_agent.py AgentTest.test_no_shell AgentTest.test_invalid_native_calls
```

</details>

## Desktop interfaces

### Desktop Full

For Windows x64, sign in to [GitHub Actions → CI](https://github.com/NiceAsiv/TestCaseDroid/actions/workflows/ci.yml), open a successful run for the desired commit, and extract `desktop-full-windows`. Consult [Releases](https://github.com/NiceAsiv/TestCaseDroid/releases) for tagged assets. The filenames below illustrate a 1.5.0 development build.

- **Installer:** Run `TestCaseDroid-1.5.0-desktop-full-win-x64.msi` with administrator privileges. Launch from the Start menu and uninstall from Installed apps. Close the application before upgrading. For another CI build with the same version, uninstall first or use the ZIP.
- **Portable:** Extract all of `TestCaseDroid-1.5.0-desktop-full-win-x64.zip` and run `TestCaseDroid.exe`. Keep the DLLs, `resources`, and `locales` together.
- **Verification:** Compare `Get-FileHash .\*.msi -Algorithm SHA256` with `SHA256SUMS.txt` from the same build. The MSI lacks an Authenticode signature. A matching hash alone does not authenticate the publisher.

Desktop Full bundles Electron, Vue, a Java 21 runtime, Soot, and OPPO Sans 4.0. Local analysis needs no separate Java, Node.js, Python, or Graphviz installation. [Optional AI review](#optional-ai-review) still requires Python, mini-swe-agent, and a model service.

Electron hosts the [Vue interface](./desktop/) and starts a local [Java worker](./src/main/java/TestCaseDroid/visualization/DesktopBridge.java). The processes exchange newline-delimited UTF-8 JSON over standard streams. The worker serializes queries to avoid concurrent resets of Soot's global state. There is no local HTTP server.

**Walkthrough:** The current desktop UI uses Chinese labels. In the diamond example, open Reachability (可达性), run Search paths (搜索路径), select the second path, and locate it on the graph (图中定位). Switch to 参数来源与常量 to compare the argument origins. Use 复核证据 to preview the JSON.

![Desktop Full comparing a constant with a forwarded entry parameter](./README.assets/desktop-reach.png)

*Figure 6. Argument origins on two paths. See the [recursive graph in light mode](./README.assets/desktop-light.png) and [review preview](./README.assets/desktop-review.png).*

- **Open a build.** Choose 打开目录 for a compiled directory or 打开 JAR for an archive. Select the source in the method tree. Focus the target field at the lower left and select its method. Stopping analysis terminates the Java worker and closes the workspace.
- **Explore graphs.** The graph tab (关系图) offers CG, statement and basic-block control-flow graphs (CFG), and ICFG. Press Enter to cycle through matches, scroll to zoom, drag to pan, or export SVG. Changing CG granularity reuses the current snapshot.
- **Inspect conditions.** Under 可达性 → CG 调用链, enter a condition and target line. Inspect method status separately from the per-path decisions. The data-flow tab analyzes the source method; the reports tab uses a CG snapshot.

Desktop Full starts at depth 12 and a path limit of 100 (adjustable from 1 to 500). Set both explicitly when comparing desktop and CLI results. CG and ICFG extraction are capped at 1,500 nodes. The canvas and SVG display at most 300 nodes and 650 edges. Use CLI `--reportOutput` for additional context. Display clipping and search truncation are independent.

<details>
<summary>Build Desktop Full from source on Windows x64</summary>

Use JDK 21, Maven, Node.js 24 (as in CI), and 7-Zip with `7z` on PATH. Point `DESKTOP_JDK` or `JAVA_HOME` to a Windows x64 JDK 21. Start in a clean checkout:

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

The application directory, MSI, ZIP, and checksums go under `target/`. For a separate staging directory, set `$env:TCD_DESKTOP_STAGE='build-1'` before packaging and keep it set. The initial build downloads Electron and verifies the SHA-256 of WiX 3.14.1. Use `npm run refresh` for UI changes in an existing staging tree and a fresh build for distribution.

`npm run smoke` starts the packaged application with an isolated profile and its bundled runtime. It does not request model inference by default. The full [Windows workflow](./.github/workflows/desktop.yml) also builds `RatioDemo`, enables evidence checks via `TCD_REVIEW_JAR`, and exercises installation, upgrade, and removal in CI. Keep `pom.xml`, `desktop/package.json`, and the npm lockfile in sync when changing versions.

</details>

### Swing workbench

Run TestCaseDroid Studio as a standalone Java application:

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar
```

Or specify a workspace and entry method at startup:

```bash
java -jar target/TestCaseDroid-1.5.0-gui-all.jar \
  --path target/classes \
  --entryClass TestCaseDroid.test.callgraph.CallGraphExamples \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()"
```

Swing offers IntelliJ Light and Darcula themes, bundled OPPO Sans 4.0, and collapsible project and inspector panes. Drop a compiled directory or JAR onto the workbench, search the method tree, and right-click to select source and target methods.

<details>
<summary>Swing graph, reachability, and data-flow views</summary>

![Selected call path and node inspector in the light theme](./README.assets/callgraph-explorer.png)

- **Graph:** Switch between CG, statement CFG, basic-block CFG, and ICFG. Group calls by package, class, method, or call site. Use Enter to cycle through matches and Ctrl + scroll to zoom. Both layout orientations and PNG/DOT export are available.
- **Reachability:** Set the mode and budgets, then select a path to inspect argument origins and available Jimple statements and line numbers. The graph numbers the selected path or displays it separately if nodes or edges are missing.
- **Data flow:** Inspect Jimple, basic blocks, cyclomatic complexity, live variables, def-use chains, and dead stores. Call-graph reports are separate from query evidence JSON.

![Reachability query showing a forwarded entry parameter on path two](./README.assets/workbench-reach.png)

![Statement-level data flow in the Darcula theme](./README.assets/workbench-dark.png)

</details>

## CLI reference

### Graph analysis and report export

Use `--graphType` to construct a graph and `--reachability` to query paths. A CFG represents intraprocedural transfers of control. An ICFG adds interprocedural `CALL` and `RETURN` edges for both standalone invocations and calls within assignments.

This example analyzes one method in [StaticAnalysisFixtures](./src/main/java/TestCaseDroid/test/callgraph/StaticAnalysisFixtures.java). It reports Jimple intermediate representation, basic blocks, cyclomatic complexity, live variables, reaching definitions, def-use relationships, and dead stores.

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.StaticAnalysisFixtures#dataflowTarget(int)" \
  --dataflow
```

The next command generates UTF-8 JSON and Markdown from one call-graph snapshot, independently of the single-query evidence emitted by `--reachOutput`.

```bash
java -jar target/TestCaseDroid-1.5.0-cli-all.jar \
  --path target/classes \
  --sourceMethodSig "TestCaseDroid.test.callgraph.CallGraphExamples#diamondEntry()" \
  --reportOutput sootOutput/reports
```

| Default report | Granularity | Primary use |
| --- | --- | --- |
| `summary` | `package` | Examine dependencies between packages and overall graph size |
| `standard` | `method` | Inspect method signatures and call relationships |
| `detailed` | `call-site` | Review individual call sites in context |

Setting either `--detailLevel` or `--granularity` produces one report. If only granularity is specified, detail defaults to `standard`; if only detail is specified, granularity defaults to `method`. Compare the number of included nodes and edges with the snapshot totals before drawing conclusions.

### Inputs, graphs, and queries

| Short | Option | Meaning |
| --- | --- | --- |
| `-p` | `--path` | Compiled classes directory or JAR. Separate classpath entries with the platform's classpath separator. |
| `-ec` | `--entryClass` | Fully qualified entry class. Optional when inferred from `-sms` or for `-r unknown`. |
| `-sms` | `--sourceMethodSig` | Source method as a Soot signature or IDEA reference (`Class#method(params)`). |
| `-tms` | `--targetMethodSig` | Target method in either notation. |
| `-gt` | `--graphType` | `cg`, `cfg` (formatted), `rcfg` (raw), or `icfg`. |
| `-r` | `--reachability` | `cg`, `cfg`, `icfg`, `bicfg`, or `unknown` (candidate entry points). |
| `-cga` | `--callGraphAlgorithm` | `CHA` (default), `Spark`, `VTA`, or `RTA`. |
| `-df` | `--dataflow` | Analyze live variables, reaching definitions, def-use chains, and dead stores in the source method. |
| `-sc` | `--scan` | List classes, method counts per class, and workspace totals. |
| `-mn` | `--methodName` | Search by method name or resolve an IDEA reference. |
| `-ci` | `--classInfo` | Pass `true` to extract class structure, constant fields, and method complexity. |
| | `--maxDepth` | Defaults: 12 for CG snapshots; 100 hops for CLI CG, BICFG, and unknown-entry queries; 10,000 statement transitions for CFG and ICFG. |
| | `--maxPaths` | Maximum paths per query, default 100. |
| | `--reachOutput` | Save paths, search bounds, and review context as JSON. |
| | `--maxNodes` | Maximum method nodes in a snapshot, default 2,000. |
| | `--includeLibraries` | Include library methods in CG snapshots and CG queries. |
| | `--includeConstructors` | Include constructors and static initializers in CG snapshots and CG queries. |
| `-ro` | `--reportOutput` | Call-graph report directory. Without detail or granularity options, export all three reports. |
| `-dl` | `--detailLevel` | `summary`, `standard`, or `detailed`. |
| `-gr` | `--granularity` | `package`, `class`, `method`, or `call-site`. |
| `-viz` | `--visualize` | Launch the Swing workbench. |
| | `--benchmark <file>` | Run the offline self-check and export JSON. No project or model required. |
| `-h` | `--help` | Print usage. |

### Evidence, advisories, and model review

| Short | Option | Meaning |
| --- | --- | --- |
| | `--siteLine` + `--siteCondition` | Target source line and condition (`NULL` or `ZERO`); requires `--reachability cg`. |
| | `--sbom` | CycloneDX JSON for an advisory comparison or for component identity checks in a single-JAR CG query with `--reachOutput`. |
| | `--requireJarHash` | Require exactly one SBOM component matching the entire JAR's SHA-256. On failure, save the report and exit with code 2. |
| | `--jacoco` | JaCoCo XML for a single-JAR known-site CG query with `--reachOutput`. |
| | `--runtimeDependent` | Mark a query as dependent on runtime binding evidence. |
| | `--invocation <file>` | A single redacted stack record in JSON. Requires one JAR, CG, and `--reachOutput`. |
| | `--cve CVE-YYYY-NNNN` | Label a static query, or identify the advisory for `--advisoryReport`. |
| | `--advisoryReport <file>` | Compare `--path`, `--cve`, and an optional inventory. The output must not exist. |
| | `--advisoryFile <file>` | Supply an offline GitHub advisory array instead of querying the service. |
| | `--staticEvidence <file>` | Supply an existing CG report for the same downstream JAR and CVE. |
| | `--agentIfNeeded` | Authorize conditional review of selected path evidence or advisory summaries. Incompatible with `--agent`. |
| | `--agent` | Explicitly request mini-swe-agent review. Requires `--reachability`. |
| | `--agentPath` | One-based path index. Manual review defaults to the first path; conditional review uses the priority in `triage`. Omit for summary-only review when no path exists. |
| | `--agentModel` | LiteLLM `provider/model`; defaults to `MSWEA_MODEL_NAME`. |

## Repository layout

```text
src/main/java/TestCaseDroid/
├── agent/                    # Process management, read-only tools, and validation
├── analysis/
│   ├── benchmark/            # Self-checks and archived benchmark replay
│   ├── dataflow/             # Liveness, reaching definitions, and dead stores
│   ├── evidence/             # Components, advisories, coverage, and invocation records
│   ├── info/                 # Workspace scanning, class metadata, and signatures
│   ├── reachability/         # Forward, reverse, and unknown-entry queries
│   └── report/               # Graph views and multi-level reports
├── config/SootConfig.java    # Scene configuration, dispatch, and synthetic entry points
├── graph/                    # DOT and PNG export
├── test/callgraph/           # Graph and data-flow fixtures
├── utils/                    # File, graph, and Soot helpers
├── visualization/            # Swing workbench and Desktop Full bridge
└── TestCaseDroidApplication.java
```

The [built-in fixtures](./src/main/java/TestCaseDroid/test/callgraph/) also cover mutual recursion, overloads, interface dispatch, and instance methods with arguments. See [benchmarks/](./benchmarks/) for data and reproduction notes and [tools/](./tools/) for standalone evaluation programs.

## License

The source code is available under the [MIT License](./LICENSE). The unmodified OPPO Sans 4.0 files are distributed under the separate [OPPO Sans Fonts License Agreement](./src/main/resources/fonts/OPPO%20Sans%204.0%20License%20Notice.txt).

OPPO Sans Fonts © 2024 Guangdong OPPO Mobile Telecommunications Corp., Ltd.
