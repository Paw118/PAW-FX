# PAW MOBILE SCALPER PRO

Standalone Android CSV chart analyzer. This project is deliberately separate from the legacy bridge/EA project in the repository.

## Scope
- No EA, API, bridge, network permission, broker login, or order execution.
- Import OHLCV candle CSV from device storage (Android document picker).
- EMA 5/20/50, RSI 14, MACD 12/26/9, momentum, ATR 14.
- Rule-based BUY / SELL / WAIT analysis on the latest imported candle.
- Suggested SL/TP and manually editable lot-size display; no order is sent.
- Local-only session metrics. Profit/drawdown are not broker account metrics.

## CSV format
Header is recommended. Accepted columns (case-insensitive): time/date/timestamp, open, high, low, close, volume. Required: open, high, low, close. Comma- or semicolon-separated files are supported. Prices use decimal point. Rows should be oldest to newest and represent closed candles. Timeframe is selected/displayed by the user; imported data is not streamed.

## Build
Open this folder in Android Studio with JDK 17, or run:
`gradle :app:assembleDebug`
APK output: `app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions workflow in the parent repository builds this standalone project.
