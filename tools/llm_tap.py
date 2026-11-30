# -*- coding: utf-8 -*-
"""llm_tap.py —— 夹在模组和模型之间的记录代理：原样转发，同时把每次请求/响应完整落盘。

用法：python tools/llm_tap.py [监听端口=8081] [上游=http://127.0.0.1:8080]
然后把模组 config 的 endpoint 指到 http://127.0.0.1:8081/v1。
每次请求写一个文件到 <系统临时目录>/llm_tap/<序号>-<时间>.txt，并在 index.log 记一行摘要。
"""
import json
import os
import sys
import tempfile
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8081
UP = (sys.argv[2] if len(sys.argv) > 2 else "http://127.0.0.1:8080").rstrip("/")
OUT = os.path.join(tempfile.gettempdir(), "llm_tap")
os.makedirs(OUT, exist_ok=True)
seq_path = os.path.join(OUT, "seq")
seq = int(open(seq_path).read() or 0) if os.path.exists(seq_path) else 0


def clean(s):
    return s.replace("\\n", "\n").replace('\\"', '"')


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def do_POST(self):
        global seq
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n)
        req = urllib.request.Request(UP + self.path, data=body, method="POST",
                                     headers={"Content-Type": "application/json"})
        t = time.time()
        try:
            resp = urllib.request.urlopen(req, timeout=600)
            status, data = resp.status, resp.read()
        except urllib.error.HTTPError as e:
            status, data = e.code, e.read()
        ms = int((time.time() - t) * 1000)
        try:
            j = json.loads(body)
            msgs = j.get("messages", [])
            r = json.loads(data)
            ch = (r.get("choices") or [{}])[0]
            m = ch.get("message", {}) or {}
            content = m.get("content")
            reasoning = m.get("reasoning_content")
            calls = m.get("tool_calls")
            usage = r.get("usage", {})
            seq += 1
            with open(seq_path, "w") as f:
                f.write(str(seq))
            name = "%04d-%s.txt" % (seq, time.strftime("%H%M%S"))
            with open(os.path.join(OUT, name), "w", encoding="utf-8") as f:
                f.write("=== %s  %d ms  finish=%s  tokens=%s ===\n" % (
                    time.strftime("%H:%M:%S"), ms, ch.get("finish_reason"),
                    json.dumps(usage, ensure_ascii=False)))
                kind = "DECISION" if "tools" in j else "CHAT"
                for msg in msgs:
                    f.write("\n--- [%s] %s ---\n%s\n" % (kind, msg.get("role"), msg.get("content")))
                f.write("\n--- RAW CONTENT ---\n%r\n" % content)
                if reasoning:
                    f.write("--- REASONING ---\n%s\n" % reasoning)
                if calls:
                    f.write("--- TOOL_CALLS ---\n%s\n" % json.dumps(calls, ensure_ascii=False))
            head = (content or "").replace("\n", " ")[:70] if content else ""
            with open(os.path.join(OUT, "index.log"), "a", encoding="utf-8") as f:
                f.write("%s #%d %s %dms out=%s | %s%s\n" % (
                    time.strftime("%H:%M:%S"), seq, kind, ms, usage.get("completion_tokens"), head,
                    "" if not calls else " | TOOL " + json.dumps(calls, ensure_ascii=False)[:260]))
            print("#%d %s %dms" % (seq, kind, ms), flush=True)
        except Exception as e:
            with open(os.path.join(OUT, "index.log"), "a", encoding="utf-8") as f:
                f.write("%s ERROR %s status=%s\n" % (time.strftime("%H:%M:%S"), e, status))
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    print("llm_tap: %d -> %s" % (PORT, UP), flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
