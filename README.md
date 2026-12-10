# MOBILE SCALPING PRO M1 — XAUUSD ONLY (NO EA)

This is a starter source project containing:
- `android/`: Android app (Kotlin) with a dark candlestick chart and live WebSocket feed.
- `bridge/`: Python FastAPI WebSocket bridge reading a JSON file written by the MT5 custom indicator.
- `mt5/`: MQL5 **custom indicator**, not an Expert Advisor.

## Data flow
MT5 Desktop/VPS custom indicator -> `bridge/data/mt5_signal.json` -> Python WebSocket -> Android app.

The MT5 indicator writes to the MT5 Common Files folder. Copy/symlink that file to `bridge/data/mt5_signal.json`, or configure the bridge to read the Common Files path. Keep the bridge and MT5 on the same VPS/computer for the simplest setup.

## Important
- This project is source code, not a prebuilt/installable APK.
- It does not place, modify, or close trades. No EA and no auto trading.
- The first version uses a lightweight custom Canvas candlestick chart. Feed data must include OHLC bars to draw candles.
- The sample indicator exports the latest M1 candle, EMA values and indicator readings. Extend it with your broker's exact symbol mapping if the symbol is not literally `XAUUSD`.
- Test on a demo account first. Indicator signals are informational, not guaranteed trading outcomes.

## Run bridge
```bash
cd bridge
python -m venv .venv
# Windows: .venv\\Scripts\\activate
source .venv/bin/activate
pip install -r requirements.txt
uvicorn app:app --host 0.0.0.0 --port 8000
```
For remote access, put the bridge behind HTTPS/WSS (reverse proxy) and add authentication/firewall rules. Do not expose port 8000 openly.

## Android build
Open `android/` in Android Studio (recent stable version), let Gradle sync, then Build > Build APK(s).
Set `WS_URL` in `MainActivity.kt` to your secure `wss://` endpoint. The sample defaults to `ws://10.0.2.2:8000/ws` for Android emulator access to a bridge running on the host machine.


## GitHub Actions APK build
Upload this project to `Paw118/Robot-Scalping-M1`. The workflow at
`.github/workflows/android-apk.yml` builds a debug APK on pushes to `main`/`master`.
Download it from the Actions run's Artifacts section. To publish a GitHub Release,
push a version tag such as `v1.0.0`; the workflow attaches the APK to the release.
