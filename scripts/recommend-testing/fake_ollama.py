"""Ollama ปลอมสำหรับทดสอบ error path — โหมดอ่านจากไฟล์ mode.txt ทุก request: ok | slow | malformed | http500 | notfound"""
import http.server, json, os, sys, time

MODE_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "mode.txt")


class H(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        mode = open(MODE_FILE).read().strip()
        if mode == "slow":
            time.sleep(8)
        if mode == "malformed":
            body, code = b'{"message": {"role": "assistant", "content": "cut', 200
        elif mode == "http500":
            body, code = b'{"error":"model runner crashed"}', 500
        elif mode == "notfound":
            body, code = b'{"error":"model \'qwen3.5:9b\' not found"}', 404
        else:
            body = json.dumps({"message": {"role": "assistant", "content": "- ตอบปกติจาก fake"},
                               "done": True, "done_reason": "stop"}).encode()
            code = 200
        try:
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, *a):
        pass


http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
