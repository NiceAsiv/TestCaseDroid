"""Offline end-to-end test. Uses the real mini-swe-agent and a loopback model stub."""
import http.server
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import threading
import unittest


class ModelStub(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.server.calls.append(data)
        n = len(self.server.calls)
        if n < 4:
            command = ["scope", "methods", "trace"][n - 1]
        else:
            sections = [json.loads(m["content"].partition("<output>")[2].rpartition("</output>")[0])
                        for m in data["messages"] if m["role"] == "tool"]
            scope, methods, trace = sections
            prefixes = [re.match(r"^(?:\[\d+\] )?\[L(\d+)\]", line) for line in trace]
            command = "submit " + json.dumps({
                "path": scope["selectedPath"], "status": scope["status"], "methods": methods,
                "lines": [int(m.group(1)) for m in prefixes if m], "site": "NOT_CHECKED",
                "partial": False, "trigger": "NOT_TESTED", "actions": ["CHECK_INPUT"],
            })
        message = {"role": "assistant", "content": None, "tool_calls": [{
            "id": f"id{n}", "type": "function",
            "function": {"name": "bash", "arguments": json.dumps({"command": command})}}]}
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
    def test_review(self):
        root = Path(__file__).resolve().parents[1]
        fixture = "TestCaseDroid.test.callgraph.StaticAnalysisFixtures"
        jar = os.getenv("TCD_TEST_JAR")
        launch = ["-jar", jar] if jar else [
            "-cp", "target/classes" + os.pathsep + "target/lib/*", "TestCaseDroid.TestCaseDroidApplication"]
        with http.server.HTTPServer(("127.0.0.1", 0), ModelStub) as server:
            server.calls = []
            threading.Thread(target=server.serve_forever, daemon=True).start()
            env = dict(os.environ, TCD_PYTHON=sys.executable, OPENAI_API_KEY="dummy-local-test",
                       TCD_API_BASE=f"http://127.0.0.1:{server.server_port}/v1", NO_PROXY="127.0.0.1")
            try:
                output = subprocess.run(
                    ["java", "-Dfile.encoding=UTF-8", *launch, "--path", "target/classes",
                     "--entryClass", fixture, "--reachability", "unknown", "--targetMethodSig",
                     f"<{fixture}: void dangerSqlSink(java.lang.String)>", "--agent", "--agentPath", "2",
                     "--agentModel", "openai/test-model"], cwd=root, env=env, capture_output=True,
                    encoding="utf-8", errors="replace", timeout=160)
            finally:
                server.shutdown()
        self.assertEqual(output.returncode, 0, output.stderr[-1500:])
        self.assertIn("已核对证据字段 · #2", output.stdout)
        self.assertEqual(len(server.calls), 4)
        shared = json.dumps(server.calls)
        self.assertIn("httpControllerEntry", shared)
        self.assertIn("ENTRY_PARAMETER", shared)
        self.assertNotIn("scheduledJobEntry", shared)
        self.assertNotIn("SELECT 1", shared)
        self.assertNotIn("dummy-local-test", shared)
        self.assertNotIn("target/classes", shared)

    def test_no_shell(self):
        import runpy
        bridge = Path(__file__).resolve().parents[1] / "src/main/resources/agent/review.py"
        env = runpy.run_path(str(bridge))["EvidenceEnvironment"]({"methods": [], "trace": []})
        for command in ["pwd", "scope && ls", "submit premature", None, {}]:
            self.assertNotEqual(env.execute({"command": command})["returncode"], 0)


if __name__ == "__main__":
    unittest.main()
