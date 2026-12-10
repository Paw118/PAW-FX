# PAW FX Mobile Scalper v0.3

PAW FX is a starter integration for an Android control dashboard, Node.js bridge, and MetaTrader 4/5 Expert Advisors. It is **not audited or ready for live trading**. Test on demo first.

## Repository layout

- src/main/java/com/pawfx/scalper/MainActivity.kt — Android Jetpack Compose dashboard.
- src/main/AndroidManifest.xml — Android manifest.
- index.js — Node.js + Express + SQLite bridge.
- PAW_FX_MT4_Bridge.mq4 — MT4 EA.
- PAW_FX_MT5_Bridge.mq5 — MT5 EA.
- .github/workflows/ — source ZIP and Android build workflows.

## Strategy (unchanged)

- EMA 5 / EMA 20 crossover on closed candles.
- RSI 14 filter: BUY at/above 52; SELL at/below 48.
- ATR 14 stop distance = 1.5 × ATR; take profit = 1.5R.
- Target risk = 0.5% equity per trade; one EA position per symbol/magic.
- Default spread ceiling = 35 points.
- No martingale, grid, or recovery multiplier.

The strategy is rule-based, not machine learning, and does not guarantee profit.

## v0.3 features

- Server-side daily loss and maximum drawdown circuit breakers.
- EA-side daily loss and drawdown guards as an additional local check.
- Manual risk-lock reset command with an audit event. Reset only after reviewing account history and equity.
- Emergency Stop disarms automation and attempts to close EA positions for the EA magic number on its current chart symbol.
- Android dashboard polls terminal heartbeat, balance, equity, position count, risk metrics, and recent events.
- API bearer-token comparison uses constant-time comparison; JSON size limits, basic rate limiting, and response security headers are enabled.
- The Android app no longer embeds the shared API token in BuildConfig; the operator enters it into the app at runtime. It remains a shared-token starter, not a production identity system.

## Server setup

~~~bash
cp .env.example .env
# Set API_TOKEN to a cryptographically random value of at least 32 characters.
npm install
npm start
~~~

Set DAILY_LOSS_LIMIT_PCT and MAX_DRAWDOWN_PCT deliberately. Defaults are 3% and 10%. Put the service behind HTTPS (for example Caddy or Nginx), firewall the origin, protect the SQLite database, and back up the database. CORS_ORIGIN is optional and should contain only explicitly allowed browser origins; native Android and EA clients do not require browser CORS.

## MT4 / MT5 setup

1. Open the corresponding EA in the matching MetaEditor and compile it.
2. Add the exact HTTPS bridge origin to the terminal's WebRequest allow-list.
3. Set InpBridgeUrl, InpApiToken, and a unique InpTerminalId.
4. Keep InpStartArmed=false and InpStartAuto=false; use the dashboard controls after confirming the demo connection.
5. Verify broker tick value, tick size, contract size, volume step, minimum lot, stop distance, symbol suffix, and account currency.
6. Forward-test each broker/instrument independently.

EA-side daily baseline starts when the EA initializes and rolls at the broker terminal's day boundary. Server-side drawdown high-water data is stored in SQLite. A risk lock remains latched until a manual reset; a reset establishes a new equity baseline and should only be used after a deliberate review.

## Android build

Open the repository root in Android Studio, or use the GitHub Actions workflow to build app-debug.apk. Set the bridge URL in build.gradle for a private test build, or enter it in the app. The API token is entered at runtime and is not compiled into the APK.

## Command behavior

- START: arm the EA; it does not by itself enable auto trading.
- AUTO_ON / AUTO_OFF: enable/disable automated entries.
- STOP: disarm new entries; it does not close open positions.
- CLOSE_ALL: attempts to close positions for the EA magic number on the current chart symbol.
- EMERGENCY_STOP: disarms and attempts to close EA positions for the current chart symbol.
- RESET_RISK: manually clears a latched risk lock and resets the equity baselines. This is not a routine action.

## Known limitations before live use

- Shared bearer token is still used by Android and EAs. Production needs user login, per-terminal credentials, short-lived scoped app tokens, secret rotation, and stronger authorization separation.
- Command queue delivery/acknowledgment is basic; a terminal/network interruption can lose a claimed command. Do not rely on it as a sole emergency mechanism.
- Emergency close is best-effort and symbol/magic scoped; it does not guarantee execution during market closure, disconnection, or broker rejection.
- Risk calculations depend on broker-provided tick data and account equity. Validate them for each instrument and currency. The EA local drawdown peak resets when the EA is restarted; the server high-water record persists.
- MetaEditor compilation and broker-specific forward tests must still be completed. APK CI build must pass before distributing the APK.

No broker login password is requested by this project.

## Lifetime license sales (Midtrans)

The store module supports one-time Lifetime licensing and one active Android device per license.

### Required server environment

- `PAWFX_PRICE_IDR`: product price in whole IDR (example: `150000`; confirm your actual selling price).
- `MIDTRANS_IS_PRODUCTION=false` for Sandbox; set true only after merchant onboarding and testing.
- `MIDTRANS_SERVER_KEY`: Midtrans Server Key, server-side only.
- `MIDTRANS_SIGNATURE_SECRET`: Midtrans Signature Secret Key used to validate notifications.
- `LICENSE_TOKEN_SECRET`: random secret of at least 32 characters, used to sign device access tokens and encrypt stored License Keys.
- `PAWFX_FINISH_URL`: optional customer return URL.

Configure Midtrans Payment Notification URL as `https://YOUR-HTTPS-DOMAIN/api/store/midtrans/notification`.

### Purchase and activation

1. Android calls `POST /api/store/checkout` with buyer email. The server creates a unique order and Snap checkout URL.
2. Buyer pays on Midtrans hosted checkout.
3. Midtrans calls `POST /api/store/midtrans/notification`. The server verifies the notification signature using Signature Secret Key and independently fetches transaction status from Midtrans before issuing a key.
4. Android opens `GET /api/store/order/:orderId` to retrieve order status and License Key after payment. Keep the high-entropy order ID private.
5. Buyer enters the License Key. Android calls `POST /api/license/activate` with the key and Android ID. First successful activation binds it to that one device.
6. The server returns a device-scoped access token. The APK keeps it in memory for the current session; it does not receive the Midtrans Server Key or global Bridge API token.

The Android screen includes Midtrans checkout, Order ID retrieval, and Lifetime activation. Automatic email delivery is not configured yet; buyers must retain their Order ID to recover their key.

### Important before production

- Replace the example price with your confirmed retail price.
- Test Sandbox payments, duplicate notifications, failed payments, wrong signatures, and second-device activation.
- Configure SMTP/email delivery or a customer portal before commercial launch.
- The Bridge still has a legacy operator API token fallback for EA/administration endpoints. Do not distribute that token; production should separate EA credentials from customer app credentials.
- Back up and restrict access to SQLite. License Keys are encrypted at rest using `LICENSE_TOKEN_SECRET`; losing this secret prevents decrypting keys for order retrieval.
- Use a valid HTTPS certificate and firewall. Never place Midtrans Server Key or Signature Secret Key in the APK or Git repository.
- Lifetime describes license expiry only; it does not promise perpetual hosting, updates, broker connectivity, or trading profits.