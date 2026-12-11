import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/health":
            self.respond(200, {"status": "ok"})
        else:
            self.respond(404)

    def do_POST(self):
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            while line := self.rfile.readline():
                size = int(line.split(b";", 1)[0], 16)
                if size == 0:
                    break
                self.rfile.read(size + 2)
        else:
            self.rfile.read(int(self.headers.get("Content-Length", 0)))

        if self.path in ("/check_message", "/check_file"):
            self.respond(200, {"status": "ok", "explanation": "Local development stub"})
        elif self.path == "/api/bot/auth/login":
            self.respond(200, {"token": "local-dev-token"})
        elif self.path == "/api/bot/notification/any":
            self.respond(204)
        else:
            self.respond(404)

    def respond(self, status, payload=None):
        body = json.dumps(payload).encode() if payload is not None else b""
        self.send_response(status)
        if body:
            self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
