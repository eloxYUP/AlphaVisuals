from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
import json, os, secrets, time, threading

PORT = int(os.environ.get("SERVER_PORT") or os.environ.get("PORT") or 25129)
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
FILES_DIR = os.path.join(BASE_DIR, "files")
KEYS_FILE = os.path.join(BASE_DIR, "keys.json")

PREMIUM_AES_KEY = "7a91e4c0b38f52d1a649e073c8b215f4902e7d6c5a18b4f3e20961d7c4a583b2"
FREE_AES_KEY    = "7a91e4c0b38f52d1a649e073c8b215f4902e7d6c5a18b4f3e20961d7c4a583b2"

os.makedirs(FILES_DIR, exist_ok=True)
if not os.path.exists(KEYS_FILE):
    with open(KEYS_FILE, "w", encoding="utf-8") as f:
        json.dump({"ALPHA-TEST-2026": {"hwid": "", "active": True}}, f, indent=2)

PLAYERS = {}
TOKENS = {}
LOCK = threading.Lock()

def cleanup():
    now = time.time()
    for k in [k for k, v in PLAYERS.items() if now - v["updatedAt"] > 12.0]:
        del PLAYERS[k]
    for t in [t for t, exp in TOKENS.items() if now > exp]:
        del TOKENS[t]

class Handler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def send_json(self, code, obj):
        data = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def send_file(self, filename):
        fp = os.path.join(FILES_DIR, filename)
        if not os.path.isfile(fp):
            self.send_response(404)
            self.end_headers()
            return
        sz = os.path.getsize(fp)
        self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(sz))
        self.end_headers()
        with open(fp, "rb") as f:
            while chunk := f.read(65536):
                self.wfile.write(chunk)

    def do_GET(self):
        parsed = urlparse(self.path)
        if parsed.path == "/":
            with LOCK:
                cleanup()
                cnt = len(PLAYERS)
            body = f"AlphaVisuals Server Online | Players: {cnt}".encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write(body)
        elif parsed.path == "/files/alpha-boot.jar":
            self.send_file("alpha-boot.jar")
        elif parsed.path == "/files/free.pak":
            self.send_file("free.pak")
        elif parsed.path == "/files/premium.pak":
            qs = parse_qs(parsed.query)
            tok = (qs.get("token") or [""])[0]
            with LOCK:
                cleanup()
                valid = tok in TOKENS
                if valid:
                    del TOKENS[tok]
            if not valid:
                self.send_response(403)
                self.end_headers()
                return
            self.send_file("premium.pak")
        else:
            self.send_response(404)
            self.end_headers()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(min(length, 16384))
        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception:
            self.send_json(400, {"ok": False})
            return

        if self.path == "/api/auth":
            if not data.get("premium"):
                self.send_json(200, {"ok": True, "aesKey": FREE_AES_KEY})
                return
            key = str(data.get("key", "")).strip()
            hwid = str(data.get("hwid", "")).strip()
            with LOCK:
                with open(KEYS_FILE, "r", encoding="utf-8") as f:
                    keys = json.load(f)
                entry = keys.get(key)
                if not entry or not entry.get("active"):
                    self.send_json(200, {"ok": False, "error": "Неверный ключ лицензии!"})
                    return
                if not entry.get("hwid"):
                    entry["hwid"] = hwid
                    with open(KEYS_FILE, "w", encoding="utf-8") as f:
                        json.dump(keys, f, indent=2)
                elif entry["hwid"] != hwid:
                    self.send_json(200, {"ok": False, "error": "Ключ привязан к другому ПК!"})
                    return
                cleanup()
                tok = secrets.token_hex(24)
                TOKENS[tok] = time.time() + 60.0
            self.send_json(200, {"ok": True, "token": tok, "aesKey": PREMIUM_AES_KEY})
            return

        if self.path == "/api/sync":
            nick = str(data.get("nick", "")).strip().lower()
            server_ip = str(data.get("server", ""))
            if not nick:
                self.send_json(400, {})
                return
            with LOCK:
                PLAYERS[nick] = {
                    "nick": nick,
                    "server": server_ip,
                    "head": str(data.get("head", "")),
                    "wings": str(data.get("wings", "")),
                    "chinaHat": bool(data.get("chinaHat", False)),
                    "hatColor": int(data.get("hatColor", 0xFFF472B6)),
                    "hatRainbow": bool(data.get("hatRainbow", False)),
                    "updatedAt": time.time(),
                }
                cleanup()
                out = [
                    {k: p[k] for k in ("nick", "head", "wings", "chinaHat", "hatColor", "hatRainbow")}
                    for p in PLAYERS.values()
                    if p["nick"] != nick and p["server"] == server_ip
                ]
            self.send_json(200, {"players": out})
            return

        self.send_response(404)
        self.end_headers()

if __name__ == "__main__":
    print(f"[AlphaVisuals Server] Listening on 0.0.0.0:{PORT}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()