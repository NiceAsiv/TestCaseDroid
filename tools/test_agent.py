"""Legacy loopback transport regression only. Not an evaluation of model behavior."""
import http.server
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import unittest


class ModelStub(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.server.calls.append(data)
        n = len(self.server.calls)
        commands = ["scope", "methods", "trace"]
        if self.server.investigate == "case":
            commands = ["downstream", "advisory", "static_evidence", "runtime_evidence"]
        elif self.server.investigate:
            commands.append("investigation")
        tools = {t["function"]["name"] for t in data["tools"]}
        if n <= len(commands):
            assert tools == set(commands[n - 1:])
            command = commands[n - 1]
        else:
            assert tools == {"submit_review"}
            sections = [json.loads(m["content"].partition("<output>")[2].rpartition("</output>")[0])
                        for m in data["messages"] if m["role"] == "tool"]
            if self.server.investigate == "case":
                return self.respond(n, "submit_review", {
                    "cve": sections[1]["cve"], "priority": "FUNCTION", "trigger": "NOT_TESTED",
                    "evidenceLevel": "NO_LINK"})
            scope, methods, trace = sections[:3]
            prefixes = [re.match(r"^(?:\[\d+\] )?\[L(\d+)\]", line) for line in trace]
            answer = {
                "path": scope["selectedPath"], "status": scope["status"], "methods": methods,
                "lines": [int(m.group(1)) for m in prefixes if m], "site": "NOT_CHECKED",
                "partial": False, "trigger": "NOT_TESTED", "actions": ["CHECK_INPUT"],
            }
            if self.server.investigate:
                answer["priority"] = sections[3]["gaps"][0]
                answer["actions"] = ["CHECK_BINDING"]
            return self.respond(n, "submit_review", answer)
        self.respond(n, command)

    def respond(self, n, command, args=None):
        message = {"role": "assistant", "content": None, "tool_calls": [{
            "id": f"id{n}", "type": "function",
            "function": {"name": command, "arguments": json.dumps(args or {})}}]}
        response = {"id": f"r{n}", "model": "test-model", "object": "chat.completion", "created": 1,
                    "choices": [{"index": 0, "message": message, "finish_reason": "tool_calls"}],
                    "usage": {"prompt_tokens": 4, "completion_tokens": 5, "total_tokens": 9}}
        body = json.dumps(response).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


class AgentTest(unittest.TestCase):
    def run_review(self, flags, investigate=False, unavailable=False):
        root = Path(__file__).resolve().parents[1]
        fixture = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures"
        jar = os.getenv("TCD_TEST_JAR")
        launch = ["-jar", jar] if jar else [
            "-cp", "target/classes" + os.pathsep + "target/lib/*", "TestCaseDroid.TestCaseDroidApplication"]
        downstream = investigate == "case"
        query = [] if downstream else ["--path", "target/classes", "--entryClass", fixture,
            "--reachability", "unknown", "--targetMethodSig",
            f"<{fixture}: void dangerSqlSink(java.lang.String)>", "--agentPath", "2"]
        with http.server.HTTPServer(("127.0.0.1", 0), ModelStub) as server:
            server.calls = []
            server.investigate = investigate
            threading.Thread(target=server.serve_forever, daemon=True).start()
            env = dict(os.environ, TCD_PYTHON=sys.executable, OPENAI_API_KEY="dummy-local-test",
                       TCD_API_BASE=f"http://127.0.0.1:{server.server_port}/v1", NO_PROXY="127.0.0.1")
            if unavailable:
                env["TCD_PYTHON"] = str(root / "target" / "no-such-python-for-test")
            try:
                output = subprocess.run(
                    ["java", "-Dfile.encoding=UTF-8", *launch, *query, *flags,
                     "--agentModel", "openai/test-model"], cwd=root, env=env, capture_output=True,
                    encoding="utf-8", errors="replace", timeout=160)
            finally:
                server.shutdown()
        self.assertEqual(output.returncode, 4 if unavailable else 0, output.stderr[-1500:])
        if unavailable:
            self.assertIn("Static result unchanged", output.stderr)
            self.assertNotIn("no-such-python-for-test", output.stderr)
        return output.stdout, server.calls

    def test_unavailable_agent_preserves_report(self):
        with tempfile.TemporaryDirectory() as folder:
            report = Path(folder) / "result.json"
            _, calls = self.run_review(["--agentIfNeeded", "--runtimeDependent", "--reachOutput", str(report)],
                                       unavailable=True)
            self.assertEqual(calls, [])
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["status"], "REACHABLE")
            self.assertEqual(data["triage"]["route"], "AGENT_REVIEW")
            self.assertEqual(data["triage"]["trigger"], "NOT_TESTED")

    def test_downstream_case_tools(self):
        base = "benchmarks/solr-history/"
        with tempfile.TemporaryDirectory() as folder:
            report = str(Path(folder) / "report.json")
            output, calls = self.run_review(["--path", base + "8.11.0", "--agentIfNeeded",
                "--cve", "CVE-2021-44228", "--advisoryFile", base + "reviewed-subset.json",
                "--sbom", base + "8.11.0/dependencies.cdx.json", "--advisoryReport", report], "case")
            self.assertEqual(len(calls), 5)
            self.assertIn("优先核对：FUNCTION", output)
            self.assertIn("downstream → advisory → static_evidence → runtime_evidence", output)
            self.assertNotIn("solr-history", json.dumps(calls))
            self.assertNotIn("Sha256", json.dumps(calls))

    def test_uncertain_only(self):
        output, calls = self.run_review(["--agentIfNeeded"])
        self.assertIn("STATIC_ONLY", output)
        self.assertEqual(calls, [])
        output, calls = self.run_review(["--agentIfNeeded", "--runtimeDependent"], True)
        self.assertIn("优先核对：DYNAMIC_DISPATCH", output)
        self.assertIn("已核对证据字段 · #2", output)
        self.assertEqual(len(calls), 5)
        self.assertNotIn("scheduledJobEntry", json.dumps(calls))

    def test_review(self):
        output, calls = self.run_review(["--agent"])
        self.assertIn("已核对证据字段 · #2", output)
        self.assertEqual(len(calls), 4)
        shared = json.dumps(calls)
        self.assertIn("httpControllerEntry", shared)
        self.assertIn("ENTRY_PARAMETER", shared)
        self.assertNotIn("scheduledJobEntry", shared)
        self.assertNotIn("SELECT 1", shared)
        self.assertNotIn("dummy-local-test", shared)
        self.assertNotIn("target/classes", shared)

    def test_no_shell(self):
        import runpy
        bridge = Path(__file__).resolve().parents[1] / "src/main/resources/agent/mini_swe_adapter.py"
        adapter = runpy.run_path(str(bridge))
        with self.assertRaises(ValueError):
            adapter["EvidenceEnvironment"](["bash"])
        env = adapter["EvidenceEnvironment"](["scope", "methods", "trace"])
        for command in ["pwd", "scope && ls", "submit_review", None, "bash"]:
            with self.assertRaises(ValueError):
                env.execute({"tool": command, "args": {}})

    def test_invalid_native_calls(self):
        import runpy
        from types import SimpleNamespace
        bridge = Path(__file__).resolve().parents[1] / "src/main/resources/agent/mini_swe_adapter.py"
        adapter = runpy.run_path(str(bridge))
        env = adapter["EvidenceEnvironment"](["scope", "methods", "trace"])

        def tool(name, args="{}", uid="call_1"):
            return SimpleNamespace(id=uid, function=SimpleNamespace(name=name, arguments=args))

        for invalid in [[], [tool("bash")], [tool("submit_review")], [tool("scope", "[]")],
                        [tool("trace", '{"file":"other"}')], [tool("scope"), tool("methods")],
                        [tool("scope"), tool("scope", uid="2")]]:
            with self.assertRaises(ValueError):
                adapter["parse_calls"](invalid, env.available())
        actions = adapter["parse_calls"]([tool("trace"), tool("scope", uid="2")], env.available())
        self.assertEqual(["trace", "scope"], [a["tool"] for a in actions])
        env.seen.update(env.names)
        self.assertEqual(["submit_review"], [t["function"]["name"] for t in env.available()])


if __name__ == "__main__":
    unittest.main()
