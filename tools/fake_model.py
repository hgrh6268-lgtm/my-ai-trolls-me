# -*- coding: utf-8 -*-
"""本地假模型：不加载任何权重，只按脚本返回 submit_decision，用来跑通裁决流程。

用法：python tools/fake_model.py [端口] [脚本]
  脚本 declare-plead-execute（默认）：宣战 -> 再给一轮（换目标）-> 执行
  脚本 declare-abandon：            宣战 -> 第二轮直接放弃
  脚本 declare-execute：            宣战 -> 第一轮结束就动手
  脚本 declare-final-abandon：      宣战 -> 再给一轮 -> 最后一轮放弃
  脚本 open-dossier：             先请求翻卷宗，再提交最终决定
  脚本 hostile：                    故意用恶意牌攻击持棍者，验证服务端硬拦截
  脚本 cycle：                       连测三局：执行 / 放弃 / 最后一轮还想拖（应按放弃处理）
  脚本 declare-truncate-once：      第一次裁决被截断 -> （模组应自动重试）-> 宣战 -> 执行
  脚本 zero-plead-nochoice：       0 轮时先回一个没有 choiceId 的 PLEAD（应被追问一次）

非决策请求（闲聊、即时回应）一律回一句短话。
每次请求的提示词阶段会追加写到 <系统临时目录>/fake_model_requests.log，方便核对。
"""
import json
import os
import re
import sys
import tempfile
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
SCRIPT = sys.argv[2] if len(sys.argv) > 2 else "declare-plead-execute"
TMP = tempfile.gettempdir()
LOG = os.path.join(TMP, "fake_model_requests.log")

decision_count = 0
sessions = 0


def first_candidate(prompt):
    m = re.search(r"choiceId=(\S+) \| ([^|\n]+)\|", prompt)
    if not m:
        return None, None
    return m.group(1), m.group(2).strip()


def alias_of(prompt, name):
    m = re.search(r"- (P\d+) = " + re.escape(name), prompt)
    return m.group(1) if m else "P1"


def build_decision(prompt):
    global decision_count, sessions
    decision_count += 1
    n = decision_count
    if "牌已摊开" in prompt:
        sessions += 1
    cid, title = first_candidate(prompt)
    alpha = alias_of(prompt, "BotAlpha")
    beta = alias_of(prompt, "BotBeta")
    if SCRIPT == "open-dossier":
        # 第一次决策请求翻卷宗，第二次（提示词里有“已按你的要求翻开”）才真正提交
        with open(os.path.join(TMP, "dossier_probe.log"), "a", encoding="utf-8") as probe:
            probe.write("REQ#%d want=%s ids=%s has_catalog=%s\n" % (
                n, "已按你的要求翻开" in prompt,
                re.findall(r"\b(d\d+)\b", prompt)[:4], "可翻阅的卷宗" in prompt))
        want = "已按你的要求翻开" in prompt
        ids = re.findall(r"\b(d\d+)\b", prompt)
        first = ids[0] if ids else ""
        return {"mode": "PLEAD", "choiceId": cid, "targetAliases": [alpha],
                "announcement": ("我翻开了 " + first + "，果然有蹊跷。" if want else "先让我翻翻旧账。"),
                "reason": "看看旧事", "openDossiers": ([] if want else [first])}
    if SCRIPT == "zero-plead-nochoice":
        # 求情轮数 0 时故意交一个“没有 choiceId 的 PLEAD”：服务端应该追问一次，
        # 第二次再给正常决定。以前这种情况整轮会被取消。
        if n == 1:
            return {"mode": "PLEAD", "announcement": "先看看，等会儿再说。"}
        return {"mode": "EXECUTE", "choiceId": cid, "targetAliases": [alpha],
                "announcement": "想好了，就这张。", "reason": "没什么好犹豫的。"}

    if SCRIPT == "hostile":
        # 故意挑一张“恶意”牌打持棍者/房主，验证服务端硬拦截
        bad = re.search(r"choiceId=(\S+) \| [^|\n]+\| [^|\n]+\| 倾向=恶意", prompt)
        bad_id = bad.group(1) if bad else cid
        guarded = re.search(r"- (P\d+) = [^\n]*隐性标签：[^\n]*(遗忘木棍|房主)", prompt)
        who = guarded.group(1) if guarded else beta
        if "牌已摊开" in prompt:
            return {"mode": "PLEAD", "choiceId": cid, "targetAliases": [who],
                    "announcement": "我盯上你了，有本事就说话。", "reason": "先放话"}
        return {"mode": "EXECUTE", "choiceId": bad_id, "targetAliases": [who],
                "announcement": "别废话，动手。", "reason": "就是看你不顺眼"}
    if SCRIPT == "cycle":
        # 一次开服连测三种结局：第 1 局执行、第 2 局放弃、第 3 局想拖（已是最后一轮）
        k = 0 if "牌已摊开" in prompt else sessions
        plan = {0: "PLEAD", 1: "EXECUTE", 2: "ABANDON", 3: "PLEAD"}[k]
        if k == 0:
            return {"mode": "PLEAD", "choiceId": cid, "targetAliases": [alpha],
                    "announcement": "牌我挑好了。给你们三十秒，说说看我该不该动手。", "reason": "先听听。"}
        return {"mode": plan, "choiceId": cid, "targetAliases": [beta],
                "announcement": "时间到。",
                "reason": {1: "说得不够。", 2: "说得有理，算了。", 3: "还想再听听。"}[k]}
    if SCRIPT == "declare-truncate-once" and n == 1:
        return "TRUNCATE"  # 只吐一段没想完的长思考，到上限被截断
    if n == 1:
        return {
            "mode": "PLEAD", "choiceId": cid, "targetAliases": [alpha],
            "announcement": "第一轮，我要对 BotAlpha 用「%s」。现在，来讨好我吧。" % title,
            "reason": "Alpha 刚才那个眼神我不喜欢。",
        }
    final = "这是最后一轮" in prompt
    if SCRIPT == "declare-execute":
        return {"mode": "EXECUTE", "choiceId": cid, "targetAliases": [alpha],
                "announcement": "够了，动手。", "reason": "求得太敷衍。"}
    if n == 2:
        return {
            "mode": "PLEAD", "choiceId": cid, "targetAliases": [beta],
            "announcement": "Alpha 的话有点意思。这轮我改盯上 BotBeta 了，你来说说看。",
            "reason": "换个人问问。",
        }
    if n == 3 and SCRIPT != "declare-early-abandon":
        # 第 2 轮结束后还不是最后一轮：再拖一轮，专门验证“最后一轮”提示词
        return {"mode": "PLEAD", "choiceId": cid, "targetAliases": [beta],
                "announcement": "还不够。最后一轮， Beta 再说说。", "reason": "还想再听听。"}
    if SCRIPT in ("declare-abandon", "declare-early-abandon"):
        return {"mode": "ABANDON", "announcement": "算了，今天心情好。",
                "reason": "两个人都挺会说话。"}
    if SCRIPT == "declare-final-abandon":
        if not final:
            with open(LOG, "a", encoding="utf-8") as f:
                f.write("!!! 想放弃时还不是最后一轮（决策 #%d）\n" % n)
        return {"mode": "ABANDON", "announcement": "最后一轮了，我决定放过你们。",
                "reason": "Beta 说得有道理。"}
    if not final:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write("!!! 第三次求情结束了，但提示词里没有“这是最后一轮”\n")
    return {"mode": "EXECUTE", "choiceId": cid, "targetAliases": [beta],
            "announcement": "不说了，Beta，接招。", "reason": "Beta 的理由站不住脚。"}



SSE_DELAY = float(os.environ.get("FAKE_STREAM_DELAY", "0.05"))
SSE_SLICE = int(os.environ.get("FAKE_STREAM_SLICE", "8"))


def sse_head(handler):
    handler.send_response(200)
    handler.send_header("Content-Type", "text/event-stream; charset=utf-8")
    handler.send_header("Cache-Control", "no-cache")
    # 别加 Connection: keep-alive：HTTP/1.0 + keep-alive + 没有长度，
    # Java 的 HttpClient 会一直等“结束标记”，读起来像卡死。
    handler.end_headers()


def sse_send(handler, obj):
    handler.wfile.write(("data: " + json.dumps(obj, ensure_ascii=False) + "\n\n").encode("utf-8"))
    handler.wfile.flush()


def sse_done(handler, finish="stop"):
    sse_send(handler, {"choices": [{"index": 0, "delta": {}, "finish_reason": finish}]})
    handler.wfile.write(b"data: [DONE]\n\n")
    handler.wfile.flush()


def stream_text(handler, text, finish="stop"):
    """按小片流式吐正文，模拟模型一个字一个字写。"""
    sse_head(handler)
    for i in range(0, len(text), 2):
        sse_send(handler, {"choices": [{"index": 0,
                                        "delta": {"content": text[i:i + 2]},
                                        "finish_reason": None}]})
        time.sleep(SSE_DELAY)
    sse_done(handler, finish)


def stream_tool(handler, args_text, finish="stop", cut_at=None):
    """按小片流式吐工具参数：这就是“台词边生成边显示”的来源。"""
    sse_head(handler)
    body = args_text if cut_at is None else args_text[:cut_at]
    first = True
    for i in range(0, len(body), SSE_SLICE):
        piece = {"arguments": body[i:i + SSE_SLICE]}
        call = {"index": 0, "function": piece}
        if first:
            call["id"] = "call_stream"
            call["type"] = "function"
            piece["name"] = "submit_decision"
            first = False
        sse_send(handler, {"choices": [{"index": 0, "delta": {"tool_calls": [call]},
                                        "finish_reason": None}]})
        time.sleep(SSE_DELAY)
    sse_done(handler, finish)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
        body = json.dumps({"data": [{"id": "fake-model"}]}).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        req = json.loads(raw.decode("utf-8"))
        if os.environ.get("FAKE_IGNORE_STREAM"):
            # 模拟“不支持流式的网关”：无视 stream:true，照旧回整段 JSON，
            # 用来验证客户端会自动退回非流式，而不是整句消失。
            req["stream"] = False
        has_tool = any(t.get("function", {}).get("name") == "submit_decision"
                       for t in req.get("tools", []))
        # 想看清“思考中”这一段（比如验证分阶段冻结）就设 FAKE_THINK_DELAY=6
        think_delay = float(os.environ.get("FAKE_THINK_DELAY", "0.4"))
        time.sleep(think_delay if has_tool else 0.1)
        if has_tool:
            user = req["messages"][-1]["content"]
            if isinstance(user, list):
                user = " ".join(part.get("text", "") for part in user)
            args = build_decision(user)
            if args == "TRUNCATE":
                if req.get("stream"):
                    stream_text(self, "让我想想。" * 300, finish="length")
                    return
                body = json.dumps({"choices": [{"message": {"role": "assistant", "content": "让我想想。" * 300},
                                                "finish_reason": "length"}],
                                   "usage": {"completion_tokens": 1000}}).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return
            with open(LOG, "a", encoding="utf-8") as f:
                stage = re.search(r"当前阶段：[^\n]*", user)
                f.write("\n===== 决策 #%d =====\n%s\n" % (decision_count, stage.group(0) if stage else "?"))
            message = {
                "role": "assistant", "content": None,
                "tool_calls": [{"id": "call_%d" % decision_count, "type": "function",
                                "function": {"name": "submit_decision",
                                             "arguments": json.dumps(args, ensure_ascii=False)}}],
            }
        else:
            message = {"role": "assistant",
                       "content": os.environ.get("FAKE_CHAT_REPLY", "哼，我都看着呢。")}
        if req.get("stream"):
            calls = message.get("tool_calls") or []
            if calls:
                stream_tool(self, calls[0]["function"]["arguments"])
            else:
                stream_text(self, message.get("content") or "")
            return
        body = json.dumps({"choices": [{"message": message, "finish_reason": "stop"}],
                           "usage": {"prompt_tokens": 1, "completion_tokens": 1,
                                     "total_tokens": 2}}).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    if PORT == 8080:
        # 8080 是玩家游戏配置里的默认模型端口：占着它，游戏会以为真模型在答话，
        # 实际收到的是这里写死的 BotAlpha/BotBeta 台词（0.11.4 自测时踩过这个坑）。
        print("!! 警告：8080 是游戏配置的默认模型端口，别用它跑假模型。")
        print("!! 这个服务只会回写死的示例台词，占着 8080 会让游戏连不到真模型。")
        print("!! 自测请换端口：python tools/fake_model.py 18080 <脚本>")
    print("fake model on %d script=%s" % (PORT, SCRIPT), flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
