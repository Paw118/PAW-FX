# PAW FX Mobile Scalper — Starter Project

This is a source-code starter kit for an Android control panel, MT4 EA, MT5 EA, and Node.js bridge.
It is **not a finished or audited live-trading product**. Run in demo mode first.

## Architecture

Android app <-> HTTPS Node bridge <-> MT4/MT5 Expert Advisors

Each terminal runs its own EA and polls the bridge. The Android app sends commands to a named terminal.
The EA must be attached to a chart and the bridge URL must be added to the terminal's WebRequest allow-list.

## Contents

- `android/` — Kotlin Android app starter (Jetpack Compose)
- `server/` — Node.js + Express bridge with SQLite persistence and bearer-token auth
- `mt4/PAW_FX_MT4_Bridge.mq4` — MT4 Expert Advisor (MQL4)
- `mt5/PAW_FX_MT5_Bridge.mq5` — MT5 Expert Advisor (MQL5)
- `docs/` — setup and safety notes

## Important limitations

1. The included bridge uses a shared API token configured by the operator. For production, use per-terminal credentials, HTTPS, token rotation, rate limiting, audit logs, and a hardened deployment.
2. The starter EA polls for commands and reports status. Broker-specific symbol suffixes, contract sizing, volume steps, execution modes, and filling policies must be validated on the target broker.
3. Strategy logic is deliberately conservative and basic: EMA(5)/EMA(20) crossover with RSI(14) filter; ATR(14) determines stop distance. It does not use machine learning and does not guarantee profit.
4. The 0.5% risk calculation estimates lot size from account equity and stop distance. Validate tick value/tick size behavior for each broker/instrument before live use.
5. The server's SQLite database and credentials must be protected. Do not expose the bridge directly to the public internet without HTTPS, firewalling, authentication hardening, and operational monitoring.
6. Android START only arms the EA; AUTO-TRADE is a separate setting. STOP disarms new entries. It does not forcibly close existing broker positions.

## Server setup

```bash
cd server
cp .env.example .env
npm install
npm start
```

Set a long random `API_TOKEN` and `PORT`. Put the bridge behind a TLS reverse proxy (e.g. Caddy/Nginx).
Health check: `GET /health`

## MT4 / MT5 setup

1. Compile the relevant `.mq4` or `.mq5` file in MetaEditor.
2. In terminal settings, allow WebRequest for the exact HTTPS bridge origin, e.g. `https://bridge.example.com`.
3. Set `InpBridgeUrl` to `https://bridge.example.com`.
4. Set `InpApiToken` to the same token configured on the server.
5. Set unique `InpTerminalId` values, e.g. `PAWFX-MT4-01` and `PAWFX-MT5-01`.
6. Attach EA to a chart. Start on a demo account.
7. Check the Experts and Journal tabs for errors.

## Android setup

Open `android/` in Android Studio. Configure `BuildConfig.BRIDGE_BASE_URL` and `BuildConfig.API_TOKEN` for a test build.
**Do not ship a permanent shared API token inside a public APK.** Production should use a login flow that exchanges credentials for short-lived, scoped tokens.

## Command behavior

- `START`: arm the EA for new signals.
- `STOP`: disarm new entries; existing positions remain managed by broker SL/TP.
- `AUTO_ON` / `AUTO_OFF`: enable/disable automated entries.
- `CLOSE_ALL`: closes positions for the EA magic number on the EA's current symbol only. Use with extreme caution and test on demo.

No real broker login/password is requested by this project.
