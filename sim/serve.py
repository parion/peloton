#!/usr/bin/env python3
"""Runs the bike's screens in a browser with a pretend bike: python3 sim/serve.py, then open http://localhost:8000"""
import functools, http.server, json, pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
ASSETS, SIM = ROOT / "app/assets", ROOT / "sim"


class Handler(http.server.SimpleHTTPRequestHandler):
    def reply(self, body, kind):
        self.send_response(200)
        self.send_header("Content-Type", kind + "; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path in ("/", "/index.html"):
            html = (ASSETS / "index.html").read_text("utf-8")
            return self.reply(html.replace('<script src="setup.js">', '<script src="/sim/bike.js"></script><script src="setup.js">', 1).encode(), "text/html")
        if path == "/sim/bike.js":
            return self.reply((SIM / "bike.js").read_bytes(), "text/javascript")
        if path == "/modules/index.js":   # Build.java writes the same line into the app
            ids = sorted(p.parent.name for p in ASSETS.glob("modules/*/module.js"))
            return self.reply(f"window.MODULES={json.dumps(ids)};\n".encode(), "text/javascript")
        super().do_GET()

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()


if __name__ == "__main__":
    print("Simulator: http://localhost:8000")
    http.server.ThreadingHTTPServer(("127.0.0.1", 8000), functools.partial(Handler, directory=str(ASSETS))).serve_forever()
