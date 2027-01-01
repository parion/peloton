#!/usr/bin/env python3
"""Companion for the bike: keeps a second copy of every ride and of the rider settings, and is the link to the phone app.

  python3 companion/server.py            only this computer can reach it (enough over the USB cable)
  python3 companion/server.py --lan      the bike can reach it over Wi-Fi

scripts/install-companion.sh starts it with the computer. Every request and answer is signed with the key in the data
folder (see scripts/pair-companion.sh). Nothing is encrypted, so this belongs on a home network and not on the internet.
With --lan it also answers when the bike calls out to the whole network, so a new address for this computer does not
break the backup. Standard library only.
"""
import argparse, contextlib, hashlib, hmac, json, pathlib, re, secrets, socketserver, sqlite3, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BODY = 20 * 1024 * 1024
STATES_KEPT = 50
DATA = pathlib.Path.home() / ".local/share/switchback"   # outside the project, so cleaning that up cannot take the rides along
SCHEMA = """
CREATE TABLE IF NOT EXISTS rides(id INTEGER PRIMARY KEY, rider TEXT NOT NULL, doc TEXT NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS weights(rider TEXT PRIMARY KEY, kg REAL NOT NULL, at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS states(at INTEGER PRIMARY KEY AUTOINCREMENT, saved INTEGER NOT NULL, doc TEXT NOT NULL);
"""


def load_key(folder, name="key"):
    folder.mkdir(parents=True, exist_ok=True, mode=0o700)
    f = folder / name
    if not f.exists():
        f.touch(mode=0o600)
        f.write_text(secrets.token_hex(32))
    return f.read_text().strip().encode()


def sign(key, *parts):
    return hmac.new(key, "\n".join(parts).encode(), hashlib.sha256).hexdigest()


class Handler(BaseHTTPRequestHandler):
    server_version, sys_version, timeout = "companion", "", 30

    def db(self):
        return contextlib.closing(sqlite3.connect(self.server.file, timeout=10))

    def handle_signed(self):
        length = self.headers.get("Content-Length", "0")
        if not length.isdigit() or int(length) > MAX_BODY:
            return self.send_error(413)
        date, got = self.headers.get("X-Date", ""), self.headers.get("X-Sign", "")
        if not re.fullmatch(r"\d{1,12}", date) or abs(time.time() - int(date)) > 3600:
            return self.send_error(401, "clock")
        body = self.rfile.read(int(length))
        # The phone has a key of its own that opens /v1/phone/ and nothing else, so a lost phone cannot touch the backup.
        key = self.server.phone_key if self.path.startswith("/v1/phone/") else self.server.key
        want = sign(key, self.command, self.path, date, hashlib.sha256(body).hexdigest())
        if not hmac.compare_digest(want.encode(), got.encode("utf-8", "replace")):
            return self.send_error(401)
        try:
            out = self.route(body)
        except (ValueError, KeyError, TypeError):
            return self.send_error(400)
        if out is None:
            return self.send_error(404)
        data = json.dumps(out, separators=(",", ":")).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("X-Sign", sign(key, "answer", self.command, self.path, date, hashlib.sha256(data).hexdigest()))
        self.end_headers()
        self.wfile.write(data)

    do_GET = do_PUT = do_DELETE = handle_signed

    def phone(self, db, body):
        row = db.execute("SELECT doc FROM states ORDER BY at DESC LIMIT 1").fetchone()
        state = json.loads(row[0]) if row else {}
        riders = [{"id": r["id"], "name": r["name"], "sex": state.get("sex_" + r["id"], ""), "kg": float(state.get("kg_" + r["id"]) or state.get("kg") or 79.4)}
                  for r in json.loads(state.get("riders") or "[]")]
        if self.path == "/v1/phone/riders" and self.command == "GET":
            return riders
        m = re.fullmatch(r"/v1/phone/(weight|rides|ride)/(\w{1,40})", self.path)
        if not m:
            return None
        what, arg = m.groups()
        if what == "weight" and self.command == "PUT":
            o = json.loads(body)
            kg, at = float(o["kg"]), int(o["at"])   # at: milliseconds
            if not any(r["id"] == arg for r in riders) or not 30 <= kg <= 200 or not 0 < at < (time.time() + 86400) * 1000:
                raise ValueError("not a weight")
            db.execute("INSERT INTO weights VALUES(?,?,?) ON CONFLICT(rider) DO UPDATE SET kg=excluded.kg, at=excluded.at WHERE excluded.at>=weights.at", (arg, kg, at))
            return {"ok": True}
        if what == "rides" and self.command == "GET":
            rows = db.execute("SELECT id, updated, deleted FROM rides WHERE rider=? ORDER BY id DESC", (arg,)).fetchall()
            return {"rides": [[i, u] for i, u, gone in rows if not gone], "deleted": [i for i, u, gone in rows if gone]}
        if what == "ride" and self.command == "GET" and arg.isascii() and arg.isdigit():
            row = db.execute("SELECT doc FROM rides WHERE id=? AND deleted=0", (int(arg),)).fetchone()
            return json.loads(row[0]) if row else None
        return None

    def route(self, body):
        if self.path.startswith("/v1/phone/"):
            with self.db() as db, db:
                return self.phone(db, body)
        ride = re.fullmatch(r"/v1/rides/(\d{1,16})", self.path)
        with self.db() as db, db:
            if ride and self.command == "PUT":
                doc = json.loads(body)
                if doc["id"] != int(ride[1]) or not isinstance(doc["w"], list):
                    raise ValueError("not this ride")
                db.execute("INSERT INTO rides VALUES(?,?,?,0,?) ON CONFLICT(id) DO UPDATE SET rider=excluded.rider, doc=excluded.doc, deleted=0, updated=excluded.updated",
                           (doc["id"], str(doc.get("user", "")), body.decode(), int(time.time())))
                return {"ok": True}
            if ride and self.command == "DELETE":   # hidden from restores, but kept in case it was a slip
                db.execute("UPDATE rides SET deleted=1, updated=? WHERE id=?", (int(time.time()), int(ride[1])))
                return {"ok": True}
            if self.path == "/v1/state" and self.command == "PUT":
                if not isinstance(json.loads(body), dict):
                    raise ValueError("not settings")
                db.execute("INSERT INTO states(saved, doc) VALUES(?,?)", (int(time.time()), body.decode()))
                db.execute("DELETE FROM states WHERE at NOT IN (SELECT at FROM states ORDER BY at DESC LIMIT ?)", (STATES_KEPT,))
                return {"ok": True}
            if self.path == "/v1/weights" and self.command == "GET":
                return {r: {"kg": kg, "at": at} for r, kg, at in db.execute("SELECT rider, kg, at FROM weights")}
            if self.path == "/v1/export" and self.command == "GET":
                state = db.execute("SELECT doc FROM states ORDER BY at DESC LIMIT 1").fetchone()
                rides = db.execute("SELECT doc FROM rides WHERE deleted=0 ORDER BY id").fetchall()
                return {"rides": [json.loads(r[0]) for r in rides], "state": json.loads(state[0]) if state else {}}
        return None


class Finder(socketserver.BaseRequestHandler):
    """The bike sends "switchback? <random>" to everyone, the phone "switchback-phone? <random>". Only the holder of the key can give the right answer."""
    def handle(self):
        data, sock = self.request
        m = re.fullmatch(rb"switchback(-phone)?\? ([0-9a-f]{32})", data)
        if m:
            port = str(self.server.web_port)
            sock.sendto(f"{port} {sign(self.server.phone_key if m[1] else self.server.key, 'here', m[2].decode(), port)}".encode(), self.client_address)


def make_finder(host, port, web):
    finder = socketserver.UDPServer((host, port), Finder)
    finder.key, finder.phone_key, finder.web_port = web.key, web.phone_key, web.server_address[1]
    return finder


def make_server(host, port, folder):
    server = ThreadingHTTPServer((host, port), Handler)
    server.key, server.phone_key, server.file = load_key(folder), load_key(folder, "phone-key"), folder / "companion.db"
    with contextlib.closing(sqlite3.connect(server.file)) as db, db:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(SCHEMA)
    return server


if __name__ == "__main__":
    a = argparse.ArgumentParser()
    a.add_argument("--lan", action="store_true", help="let other devices on the network connect")
    a.add_argument("--port", type=int, default=8787)
    a.add_argument("--data", type=pathlib.Path, default=DATA)
    o = a.parse_args()
    host = "0.0.0.0" if o.lan else "127.0.0.1"
    web = make_server(host, o.port, o.data)
    if o.lan:
        threading.Thread(target=make_finder(host, o.port, web).serve_forever, daemon=True).start()
    print(f"Companion on {host}:{o.port}, rides in {o.data}", flush=True)
    web.serve_forever()
