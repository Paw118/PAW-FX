# Robot Scalping M1 — Android + VPS (prototype demo)

This starter project contains:
- Android Kotlin/Jetpack Compose dashboard (START/STOP, status, risk setting).
- FastAPI VPS backend with a demo-only trading engine.
- EMA(9/21) + RSI(14) signal example on M1 candles.
- Position sizing capped at 1% equity risk, one open position, daily loss stop.
- An adapter boundary for MT5 Python integration or broker APIs.

## Important architecture constraint
An Android APK cannot directly operate every broker. MT5 does not provide a universal public REST trading API. For an MT5 account without an EA, the common bridge is a Windows VPS running the official MT5 desktop terminal plus the Python `MetaTrader5` package. Other brokers require their own official API and authentication adapter. "Multi-broker" means separate adapters, not one universal connection.

This project is deliberately DEMO-ONLY. The included engine simulates orders and does not send real orders. Do not add live execution until the broker adapter, order validation, reconciliation, security review, and extensive demo/forward testing are complete.

## Run backend
Python 3.10+:
```bash
cd backend
python -m venv .venv
# Windows: .venv\Scripts\activate
# macOS/Linux: source .venv/bin/activate
pip install -r requirements.txt
uvicorn app:app --host 0.0.0.0 --port 8000
```
Open `http://localhost:8000/docs`.

For Android emulator, use `http://10.0.2.2:8000/`. For a physical phone, use the VPS LAN/public HTTPS URL. Never expose an unauthenticated trading server to the public internet; add TLS, authentication, firewall allowlists, and secret management first.

## Android
Open `android/` in Android Studio (recent version), sync Gradle, then run on an emulator/device. Set `BASE_URL` in `MainActivity.kt` to your backend URL. For local development the manifest permits cleartext HTTP; production must use HTTPS and remove that allowance.

## Demo test
1. Start backend.
2. Open `/docs`; call `POST /bot/start`.
3. Poll `GET /status`.
4. The engine creates simulated M1 signals/orders only when market candles are supplied to `/market/candles`. The demo endpoint `/demo/tick` generates synthetic candles for UI testing.
5. Stop with `POST /bot/stop`.

## Strategy assumptions
- Buy when EMA9 crosses above EMA21 and RSI is 50–70.
- Sell when EMA9 crosses below EMA21 and RSI is 30–50.
- SL/TP are illustrative ATR multiples (SL 1.5 ATR, TP 1.5R).
- No guarantee of profit. Spread, commission, slippage, execution latency, market gaps, and broker symbol rules can materially change results.
