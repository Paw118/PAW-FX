import asyncio, json, os
from pathlib import Path
from fastapi import FastAPI, WebSocket, WebSocketDisconnect

app = FastAPI(title="MOBILE SCALPING PRO M1 Signal Bridge")
DATA_FILE = Path(os.getenv("MT5_JSON_FILE", "data/mt5_signal.json"))

@app.get("/health")
async def health():
    return {"status": "ok", "data_file": str(DATA_FILE), "exists": DATA_FILE.exists()}

@app.websocket("/ws")
async def websocket_feed(ws: WebSocket):
    await ws.accept()
    last_payload = None
    try:
        while True:
            try:
                payload = DATA_FILE.read_text(encoding="utf-8")
                # Validate JSON before forwarding to clients.
                obj = json.loads(payload)
                if payload != last_payload:
                    await ws.send_json(obj)
                    last_payload = payload
            except FileNotFoundError:
                await ws.send_json({"status": "WAITING_FOR_MT5", "message": "Waiting for MT5 indicator data"})
            except (json.JSONDecodeError, OSError) as exc:
                await ws.send_json({"status": "DATA_ERROR", "message": str(exc)})
            await asyncio.sleep(0.5)
    except WebSocketDisconnect:
        return
