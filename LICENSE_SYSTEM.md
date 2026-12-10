# PAW FX automatic license service

This branch adds the server-side foundation for per-customer licenses.

## Plans

- `trial`: 3 days
- `monthly`: 30 days
- `quarterly`: 90 days
- `yearly`: 365 days
- `lifetime`: no expiry

Every license can bind to exactly one Android device. The server stores only a SHA-256 hash of the customer license key and the app access token. The Android device identity is the Android secure ID; a factory reset or OS/vendor identity change may require an admin device reset.

## Required server configuration

Add these values to the server environment (never commit real secrets):

- `API_TOKEN`: existing high-entropy operator/EA token (32+ characters).
- `ADMIN_TOKEN`: separate high-entropy admin token (32+ characters).
- `PAYMENT_WEBHOOK_SECRET`: webhook HMAC secret supplied to the payment adapter (32+ characters).
- `PUBLIC_BASE_URL`: public HTTPS origin, e.g. `https://pawfxmobile.example`.
- Existing `PORT`, `DB_PATH`, `DAILY_LOSS_LIMIT_PCT`, and `MAX_DRAWDOWN_PCT`.

Restart the Node service after changing environment variables. Keep the SQLite database private and back it up.

## Payment webhook contract

The payment provider must call `POST /webhooks/payment` over HTTPS with JSON:

```json
{
  "eventId": "provider-event-unique-id",
  "type": "payment.succeeded",
  "orderId": "provider-order-unique-id",
  "email": "buyer@example.com",
  "plan": "monthly"
}
```

Send `X-PAWFX-Signature: sha256=<hex HMAC-SHA256 of the exact raw request body>`, calculated with `PAYMENT_WEBHOOK_SECRET`.

The server is idempotent by event ID and order ID. After a verified successful-payment event, it creates a unique key and returns it once in the webhook response. **A payment-provider adapter or fulfillment worker must securely deliver that key to the buyer** (for example, through the provider's order-completion email). Configure that delivery before accepting real payments. Do not expose webhook response bodies in public logs.

This is a provider-neutral webhook contract, not a finished checkout integration. A specific payment provider and its credentials are still required to enable checkout and customer delivery.

## App activation API

`POST /api/license/activate` is public but rate-limited. Request:

```json
{ "licenseKey": "PAWFX-...", "deviceId": "Android secure ID" }
```

A successful response returns a per-installation `accessToken`, `licenseId`, plan and expiry. The app must store the access token securely and send both:

- `Authorization: Bearer <accessToken>`
- `X-Device-ID: <same Android secure ID>`

on authenticated `/api/*` calls. Customer app tokens are restricted to terminal IDs beginning `PAWFX-<licenseId>-`. Configure the matching EA terminal ID as `PAWFX-<licenseId>-MT4` or `PAWFX-<licenseId>-MT5`. The operator `API_TOKEN` remains available for EA/operator traffic.

The Android dashboard in this branch still needs its activation screen wired to this endpoint before customer distribution. Until that app-side work and a successful APK build are complete, do not sell or distribute this branch as a finished licensed APK.

## Admin endpoints

Use `Authorization: Bearer <ADMIN_TOKEN>`:

- `GET /admin/licenses` — list recent licenses (never returns raw keys).
- `POST /admin/licenses/:id/revoke` — revoke a license and invalidate its app access token.
- `POST /admin/licenses/:id/reset-device` — clear the one-device binding after verifying the customer's identity.

These endpoints are intended for a private admin tool or restricted server access. Add firewall/IP restrictions and audit logging before production use.

## Production checklist

- Integrate a real payment provider checkout and signed webhook adapter.
- Deliver generated license keys to buyers through a verified fulfillment channel.
- Finish Android activation UI and secure token storage (Android Keystore-backed storage recommended).
- Add admin authentication, audit logs, HTTPS-only deployment, webhook replay monitoring, database backups and restore tests.
- Test duplicate webhooks, expired/revoked keys, second-device activation, device reset, and terminal isolation.
- Keep all trading disabled until MT4/MT5 demo tests pass. This license feature does not certify trading performance or make the EA safe for live funds.
