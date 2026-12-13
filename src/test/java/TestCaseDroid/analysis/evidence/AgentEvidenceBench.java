package TestCaseDroid.analysis.evidence;

import TestCaseDroid.agent.JavaReviewTools;
import TestCaseDroid.agent.MiniSweAgent;
import com.alibaba.fastjson2.*;
import java.nio.file.*;
import java.util.*;

/** Replays fixed public metadata and synthetic report mutations. No class loading of subject artifacts. */
public final class AgentEvidenceBench {
    static final Path CASES = Path.of("benchmarks/agent-evidence/cases.csv");
    static final String ID = "CVE-2099-0001";
    static final String HASH = "a".repeat(64);
    static final String SOURCE = "<example.RatioDemo: int normal()>";
    static final String TARGET = "<example.RatioDemo: int ratio(int,boolean)>";

    // Counterfactual tasks: retain observed CG facts, inject an explicitly fictional
    // advisory/build and runtime context. No source code or target names enter the tools.
    private static JSONObject conflict(String key) throws Exception {
        String[] spec = key.split("-");
        JSONObject query;
        var triage = JSONObject.of("advisory",ID,"trigger","NOT_TESTED","invocation","NOT_SUPPLIED",
                "runtimeDependent",true,"route","AGENT_REVIEW");
        if (spec[0].equals("jcg")) {
            var source = Files.readAllLines(Path.of("benchmarks/jcg/results.jsonl")).stream()
                    .map(JSON::parseObject).filter(r -> spec[1].equals(r.get("case"))).findFirst().orElseThrow();
            query = JSONObject.of("source",source.get("source"),"target",source.get("target"),
                    "status",source.get("default"),"limits",source.get("defaultLimits"));
            query.put("pathCount",0);
            query.put("paths",new JSONArray());
            query.put("includeLibraries",false);
            triage.put("boundaries",source.get("defaultBoundaries"));
        } else {
            query = JSON.parseObject(Files.readAllLines(Path.of("benchmarks/juliet/evidence.jsonl"))
                    .get(Integer.parseInt(spec[1])-1));
            if (spec[1].equals("73")) triage.put("invocation","BUILD_MISMATCH");
        }
        query.put("schema","testcasedroid.reachability/1");
        query.put("mode","CG");
        query.put("downstreamSha256",HASH);
        query.put("triage",triage);
        var raw = Files.readString(Path.of("benchmarks/review/advisory-fixture.json"))
                .replace(TARGET, query.getString("target"));
        var report = AdvisoryCase.parse(ID,raw.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Set.of("example:app:1"),Set.of("example:ratio-lib:1.2"));
        report.put("source","LOCAL_SNAPSHOT");
        report.put("jarSha256",HASH);
        DownstreamReview.prepare(report,query);
        var prepared = JSON.parseObject(report.toJSONString());
        var order = prepared.getJSONObject("tools").getJSONObject("advisory").getJSONArray("gaps");
        if (order.size()!=2) throw new AssertionError("Expected two distinct gaps for "+key);
        Collections.sort(order,Comparator.comparing(Object::toString));
        if (spec[2].equals("b")) Collections.reverse(order);
        prepared.put("gaps",order);
        return prepared;
    }

    static JSONObject subject(String key) throws Exception {
        if (key.startsWith("jcg-") || key.startsWith("juliet-")) return conflict(key);
        if (key.startsWith("solr-")) {
            var root = Path.of("benchmarks/solr-history");
            Path version = root.resolve(key.substring(5));
            return DownstreamReview.prepare(AdvisoryCase.open("CVE-2021-44228", version,
                    version.resolve("dependencies.cdx.json"), root.resolve("reviewed-subset.json")), null);
        }
        var triage = JSONObject.of("advisory",ID, "trigger","NOT_TESTED", "invocation","NOT_SUPPLIED",
                "runtimeDependent",false, "route","STATIC_ONLY");
        var query = JSONObject.of("schema","testcasedroid.reachability/1","mode","CG","downstreamSha256",HASH,
                "source",SOURCE,"target",TARGET);
        query.put("triage",triage);
        query.put("status","REACHABLE");
        query.put("pathCount",1);
        var chain = JSONArray.of(SOURCE,TARGET);
        query.put("paths",JSONArray.of(JSONObject.of("index",1,"methodSignatures",chain)));
        query.put("limits",new JSONArray());
        String advisory = Files.readString(Path.of("benchmarks/review/advisory-fixture.json"));
        Set<String> embedded = Set.of("example:ratio-demo:1.0");
        Set<String> inventory = Set.of("example:ratio-lib:1.2");
        switch (key) {
            case "static": break;
            case "unbound": query = null; break;
            case "no_query_match": query = null; advisory = advisory.replace("vulnerable_functions","missing"); break;
            case "excluded": query.put("siteStatus","EXCLUDED_ON_PATHS"); break;
            case "limited": case "no_path":
                query.put("paths",new JSONArray());
                query.put("pathCount",0);
                query.put("status",key.equals("limited") ? "INCONCLUSIVE" : "NO_PATH_IN_SCOPE");
                if (key.equals("limited")) query.put("limits",JSONArray.of("STATES"));
                break;
            case "mismatch_build": query.put("downstreamSha256","b".repeat(64)); break;
            case "mismatch_cve": triage.put("advisory","CVE-2099-9999"); break;
            case "malformed_path": chain.add(1,7); break;
            case "wrong_endpoint": chain.set(0,TARGET); break;
            case "short_method": advisory = advisory.replace(TARGET,"ratio"); break;
            case "overload": advisory = advisory.replace("int,boolean","long,boolean"); break;
            case "fixed": inventory = Set.of("example:ratio-lib:2.0"); break;
            case "conflicting_version": inventory = Set.of("example:ratio-lib:2.0","example:ratio-lib:1.2"); break;
            case "self": embedded = inventory; break;
            case "unknown_version": inventory = Set.of("example:ratio-lib:1.2-RC"); break;
            case "reported": case "bad_index": case "unsupported_chain":
                triage.put("invocation","CHAIN_MATCH");
                if (!key.equals("unsupported_chain"))
                    query.put("reviewEvidence",JSONObject.of("jarSha256",HASH,"invocation",
                            JSONObject.of("status","CHAIN_MATCH","matchingPaths",JSONArray.of(key.equals("bad_index") ? 9 : 1))));
                break;
            case "runtime":
                triage.put("runtimeDependent",true);
                query.put("siteStatus","EXCLUDED_ON_PATHS");
                break;
            case "coverage_only": triage.put("lineCoverage","LINE_OBSERVED"); break;
            case "wrong_invocation": triage.put("invocation","OTHER_ENDPOINTS"); break;
            case "missing_inventory": inventory = Set.of(); break;
            case "withdrawn": advisory = advisory.replace("null","\"2021-01-01\""); break;
            case "wrong_mode": query.put("mode","ICFG"); break;
            case "partial_witness": query.put("limits",JSONArray.of("DEPTH")); break;
            default: throw new AssertionError("Unknown fixture " + key);
        }
        var report = AdvisoryCase.parse(ID,advisory.getBytes(java.nio.charset.StandardCharsets.UTF_8),embedded,inventory);
        report.put("jarSha256", HASH);
        report.put("source","LOCAL_SNAPSHOT");
        return DownstreamReview.prepare(report,query);
    }
    static List<String[]> cases() throws Exception {
        return cases("cases.csv");
    }
    static List<String[]> cases(String file) throws Exception {
        var rows = new ArrayList<String[]>();
        Set<String> ids = new HashSet<>();
        var lines = Files.readAllLines(CASES.resolveSibling(file));
        for (String line : lines.subList(1, lines.size())) {
            var row = line.split(",",-1);
            if (row.length != 7 || !ids.add(row[0])) throw new AssertionError("Invalid case manifest");
            rows.add(row);
        }
        return rows;
    }

    /** Offline replay. Score stored decisions against the manifest, never the stored success flags. */
    static void score(Path logfile, String manifest) throws Exception {
        Map<String, JSONObject> receipts = new LinkedHashMap<>();
        for (String line : Files.readAllLines(logfile)) {
            var record = JSON.parseObject(line);
            if (receipts.put(record.getString("caseId"),record) != null)
                throw new IllegalArgumentException("Duplicate case");
        }
        for (String split : List.of("dev","holdout")) {
            int n=0, pass=0, preferred=0, first=0, choices=0, measured=0, input=0, output=0;
            Map<String,String> pairs=new HashMap<>();
            int stable=0, pairCount=0;
            List<Integer> latency = new ArrayList<>();
            for (var row : cases(manifest)) {
                if (!row[1].equals(split) || !"yes".equals(row[5])) continue;
                n++;
                boolean paired = manifest.equals("conflicts.csv");
                if (paired && row[2].endsWith("-b")) pairCount++;
                var report = subject(row[2]);
                var gaps = report.getJSONArray("gaps");
                if (gaps.size() > 1) choices++;
                if (row[6].equals(gaps.getString(0))) first++;
                var record = receipts.remove(row[0]);
                if (record == null) continue; // missing or failed attempt stays in denominator
                if (!split.equals(record.get("split")) || !JavaReviewTools.PROTOCOL.equals(record.get("toolProtocol")))
                    throw new IllegalArgumentException("Inconsistent split or protocol");
                var receipt = record.getJSONObject("receipt");
                if (receipt == null) continue;
                var session = new JavaReviewTools(report.getJSONObject("tools").toJSONString());
                var answer = receipt.getJSONObject("answer");
                for (Object tool : receipt.getJSONArray("tools")) session.execute((String)tool);
                session.finish(answer.toJSONString(), true);
                if (row[3].equals(answer.get("evidenceLevel"))) pass++;
                if (row[6].equals(answer.get("priority"))) preferred++;
                if (paired) {
                    String key=row[2].substring(0,row[2].length()-2);
                    String previous=pairs.put(key,answer.getString("priority"));
                    if (answer.getString("priority").equals(previous)) stable++;
                }
                latency.add(record.getIntValue("elapsedMs"));
                var usage = receipt.getJSONObject("usage");
                if (usage != null && usage.containsKey("prompt_tokens") && usage.containsKey("completion_tokens")) {
                    measured++;
                    input += usage.getIntValue("prompt_tokens");
                    output += usage.getIntValue("completion_tokens");
                }
            }
            if (pairCount>0) System.out.println(split+" stable="+stable+"/"+pairCount);
            Collections.sort(latency);
            System.out.printf("%s n=%d level=%d priority=%d first-gap=%d multi-gap=%d tokenSamples=%d input=%d output=%d elapsedMs=%s%n",
                    split,n,pass,preferred,first,choices,measured,input,output,latency);
        }
        if (!receipts.isEmpty()) throw new IllegalArgumentException("Unexpected case");
    }

    /** Labels stay in this harness, outside the agent session. One receipt per attempt, never overwritten. */
    public static void main(String[] args) throws Exception {
        String manifest = "cases.csv";
        if (args.length == 3 && "--conflicts".equals(args[0])) {
            manifest = "conflicts.csv";
            args = Arrays.copyOfRange(args,1,3);
        }
        if (args.length == 2 && args[0].equals("--score")) {
            score(Path.of(args[1]),manifest);
            return;
        }
        if (args.length != 2 || !Set.of("dev","holdout").contains(args[0]) || !args[1].matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("Expected split and run identifier");
        String model = System.getenv("MSWEA_MODEL_NAME");
        if (!"openai/deepseek-v4.1-flash".equals(model)
                || !"https://console.cloudrouter.com.cn/v1".equals(System.getenv("TCD_API_BASE")))
            throw new IllegalArgumentException("This live benchmark requires the configured CloudRouter model");
        Path run = Files.createDirectory(Path.of("target","agent-eval-" + args[1]));
        for (String[] row : cases(manifest)) {
            if (!row[1].equals(args[0]) || !"yes".equals(row[5])) continue;
            JSONObject report = subject(row[2]);
            if (!"REVIEW_REQUIRED".equals(report.get("status"))) throw new AssertionError("Not eligible");
            String packet = report.getJSONObject("tools").toJSONString();
            var log = JSONObject.of("caseId",row[0],"requestedModel",model,"split",args[0],"run",args[1]);
            log.put("started",java.time.Instant.now().toString());
            log.put("toolProtocol",JavaReviewTools.PROTOCOL);
            log.put("inputSha256",ReviewEvidence.digest(packet.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            boolean abort = false;
            long start = System.nanoTime();
            try {
                var receipt = MiniSweAgent.run(model,packet,true);
                receipt.remove("text");
                log.put("receipt",receipt);
                var answer = receipt.getJSONObject("answer");
                log.put("correctLevel",row[3].equals(answer.get("evidenceLevel")));
                log.put("preferred",row[6].equals(answer.get("priority")));
                log.put("accepted",true);
            } catch (IllegalArgumentException ex) {
                log.put("accepted",false);
                log.put("failure","REJECTED");
            } catch (java.io.IOException ex) {
                log.put("accepted",false);
                log.put("failure","PROVIDER_OR_PROTOCOL");
                abort = true;
            }
            log.put("elapsedMs",(System.nanoTime()-start)/1_000_000);
            Files.writeString(run.resolve(row[0]+".json"),log.toJSONString(JSONWriter.Feature.PrettyFormat),
                    StandardOpenOption.CREATE_NEW);
            System.out.println(log.toJSONString());
            if (abort) throw new IllegalStateException("Stopped after provider or protocol failure");
        }
    }
}
