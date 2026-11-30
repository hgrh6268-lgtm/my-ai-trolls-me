# -*- coding: utf-8 -*-
"""stub_api.py —— 测试用的假云端接口：校验 Bearer Key，提供 chat 与 audio/speech。

用法：python tools/stub_api.py [端口=8081] [期望的Key=test-key]
- POST /v1/chat/completions：Key 正确返回一句固定补全；错误返回 401。
- POST /v1/audio/speech：Key 正确返回 1 秒 16k 单声道 WAV；错误 401。
每次请求把方法和 Authorization 头写到 <系统临时目录>/stub_api.log。
"""
import io
import json
import os
import struct
import sys
import tempfile
import time
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8081
KEY = sys.argv[2] if len(sys.argv) > 2 else "test-key"
LOG = os.path.join(tempfile.gettempdir(), "stub_api.log")


def wav_bytes(seconds=1.0, rate=16000):
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(b"\x00\x00" * int(rate * seconds))
    return buf.getvalue()


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _auth(self):
        auth = self.headers.get("Authorization", "")
        with open(LOG, "a", encoding="utf-8") as f:
            f.write("%s %s %s auth=%r len=%s\n" % (
                time.strftime("%H:%M:%S"), self.path, self.command, auth,
                self.headers.get("Content-Length")))
        return auth == "Bearer " + KEY

    def _json(self, code, obj):
        data = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n) if n else b""
        ok = self._auth()
        if not ok:
            self._json(401, {"error": {"message": "invalid api key"}})
            return
        if self.path.endswith("/chat/completions"):
            self._json(200, {
                "choices": [{"finish_reason": "stop",
                             "message": {"role": "assistant", "content": "连接成功"}}],
                "usage": {"prompt_tokens": 10, "completion_tokens": 4},
            })
            return
        if self.path.endswith("/audio/speech"):
            data = wav_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "audio/wav")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        self._json(404, {"error": {"message": "not found"}})


if __name__ == "__main__":
    print("stub_api on %d, key=%s" % (PORT, KEY), flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
