package TestCaseDroid.analysis.evidence;

import TestCaseDroid.agent.JavaReviewTools;
import com.alibaba.fastjson2.*;
import org.junit.jupiter.api.*;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AgentEvidenceTest {
    @Test void replaysBothManifestsWithoutModelAccess() throws Exception {
        var root=java.nio.file.Path.of("benchmarks/agent-evidence");
        AgentEvidenceBench.score(root.resolve("deepseek-conflicts.jsonl"),"conflicts.csv");
        AgentEvidenceBench.score(root.resolve("deepseek-v2.jsonl"),"cases.csv");
        assertThrows(IllegalArgumentException.class,
                () -> AgentEvidenceBench.score(root.resolve("deepseek-conflicts.jsonl"),"cases.csv"));
    }

    @TestFactory List<DynamicTest> downstreamScenarios() throws Exception {
        var tests = new ArrayList<DynamicTest>();
        var scenarios = AgentEvidenceBench.cases();
        scenarios.addAll(AgentEvidenceBench.cases("conflicts.csv"));
        for (String[] row : scenarios) {
            if (!Set.of("all",row[1]).contains(System.getProperty("agent.split","all"))) continue;
            tests.add(DynamicTest.dynamicTest(row[0]+" "+row[2], () -> {
                if ("REJECT".equals(row[3])) {
                    assertThrows(IllegalArgumentException.class, () -> AgentEvidenceBench.subject(row[2]));
                    return;
                }
                var report = AgentEvidenceBench.subject(row[2]);
                assertEquals(row[3], report.get("evidenceLevel"));
                assertEquals(row[4], report.get("status"));
                assertEquals("NOT_TESTED", report.get("trigger"));
                var tools = report.getJSONObject("tools").toJSONString();
                assertFalse(tools.contains("Sha256"));
                assertFalse(tools.contains("RatioDemo"));
                if (!"REVIEW_REQUIRED".equals(row[4])) return;
                var session = new JavaReviewTools(tools);
                var gaps = report.getJSONArray("gaps");
                assertFalse(gaps.isEmpty());
                String priority = row[6].equals("-") ? gaps.getString(0) : row[6];
                var answer = JSONObject.of("priority",priority,"trigger","NOT_TESTED",
                        "cve",report.get("cve"),"evidenceLevel",row[3]);
                assertThrows(IllegalArgumentException.class, () -> session.finish(answer.toJSONString(),true));
                assertThrows(IOException.class, () -> session.execute("bash"));
                for (String tool : session.capabilities()) assertNotNull(JSON.parse(session.execute(tool)));
                assertThrows(IOException.class, () -> session.execute("advisory"));
                for (String wrong : List.of("NO_LINK","STATIC_PATH","REPORTED_CHAIN","INCONCLUSIVE","NO_PATH_IN_SCOPE")) {
                    if (row[3].equals(wrong)) continue;
                    answer.put("evidenceLevel",wrong);
                    assertThrows(IllegalArgumentException.class, () -> session.finish(answer.toJSONString(),true));
                }
                answer.put("evidenceLevel",row[3]);
                answer.put("trigger","CONFIRMED");
                assertThrows(IllegalArgumentException.class, () -> session.finish(answer.toJSONString(),true));
                answer.put("trigger","NOT_TESTED");
                var rendered=session.finish(answer.toJSONString(),true);
                assertTrue(rendered.contains("模型建议优先核对："+priority));
                for (Object gap : gaps) assertTrue(rendered.contains(gap.toString()));
                if (gaps.size()>1) assertTrue(rendered.contains("其他待核对项"));
            }));
        }
        assertFalse(tests.isEmpty());
        return tests;
    }
}
