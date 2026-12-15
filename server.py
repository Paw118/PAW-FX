#!/usr/bin/env python3
"""PAW FX GOLD read-only MT5 bridge. Keep this service behind HTTPS/VPN."""
import json
import os
import threading
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TOKEN = os.environ.get("PAWFX_BRIDGE_TOKEN", "")
HOST = os.environ.get("PAWFX_BRIDGE_HOST", "127.0.0.1")
PORT = int(os.environ.get("PAWFX_BRIDGE_PORT", "8787"))
_lock = threading.Lock()
_latest = None

if len(TOKEN) < 32:
    raise SystemExit("Set PAWFX_BRIDGE_TOKEN to a random secret of at least 32 characters.")

class Handler(BaseHTTPRequestHandler):
    server_version = "PAWFXBridge/2.0"

    def log_message(self, fmt, *args):
        # Avoid logging authorization headers or account payloads.
        print("%s - %s" % (self.address_string(), fmt % args))

    def _headers(self, status=200):
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.end_headers()

    def _json(self, status, obj):
        body = json.dumps(obj, separators=(",", ":")).encode("utf-8")
        self._headers(status)
        self.wfile.write(body)

    def _authorized(self):
        supplied = self.headers.get("Authorization", "")
        return supplied == "Bearer " + TOKEN

    def do_OPTIONS(self):
        self._headers(204)

    def do_GET(self):
        if self.path == "/health":
            return self._json(200, {"ok": True, "service": "PAW FX GOLD MT5 Bridge"})
        if self.path != "/api/status":
            return self._json(404, {"error": "not_found"})
        if not self._authorized():
            return self._json(401, {"error": "unauthorized"})
        with _lock:
            data = dict(_latest) if _latest else None
        if data is None:
            return self._json(200, {"connected": False, "message": "Waiting for MT5 EA heartbeat"})
        age = (datetime.now(timezone.utc) - datetime.fromisoformat(data["received_at"])).total_seconds()
        data["connected"] = age <= 20
        data["heartbeat_age_seconds"] = round(age, 1)
        return self._json(200, data)

    def do_POST(self):
        global _latest
        if self.path != "/api/mt5/heartbeat":
            return self._json(404, {"error": "not_found"})
        if not self._authorized():
            return self._json(401, {"error": "unauthorized"})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0 or length > 16384:
                return self._json(413, {"error": "invalid_payload_size"})
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            required = ("terminal_connected", "symbol", "bid", "ask", "balance", "equity")
            if not isinstance(payload, dict) or any(k not in payload for k in required):
                return self._json(400, {"error": "missing_required_fields"})
            for key in ("bid", "ask", "balance", "equity"):
                payload[key] = float(payload[key])
            payload["received_at"] = datetime.now(timezone.utc).isoformat()
            with _lock:
                _latest = payload
            return self._json(200, {"ok": True})
        except (ValueError, UnicodeDecodeError, json.JSONDecodeError):
            return self._json(400, {"error": "invalid_json"})

if __name__ == "__main__":
    print(f"PAW FX GOLD Bridge listening on http://{HOST}:{PORT}")
    print("READ-ONLY telemetry API; do not expose directly to the public internet.")
    ThreadingHTTPServer((HOST, PORT), Handler).serve_forever()
