# PAW FX GOLD PRO V2 — MT5 Bridge (READ-ONLY)

This first bridge milestone sends telemetry from MT5 Desktop on Windows VPS to the Android app backend. It does **not** send trading commands and does not open, modify, or close positions.

## Files
- `server.py`: small Python API, listens on localhost only.
- `../mt5/PAW_FX_MT5_Bridge_READONLY.mq5`: MT5 Expert Advisor that posts heartbeat telemetry.

## 1. Start the API on Windows VPS
Install Python 3.10+ on the VPS. Copy this repository to the VPS, then open PowerShell in the `bridge` folder.

Generate a long random token:
```powershell
$bytes = New-Object byte[] 48
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$env:PAWFX_BRIDGE_TOKEN = [Convert]::ToBase64String($bytes)
$env:PAWFX_BRIDGE_HOST = "127.0.0.1"
$env:PAWFX_BRIDGE_PORT = "8787"
python .\server.py
```
Keep the token private. Save it in a password manager; do not paste it into public issues or screenshots.

The API intentionally binds to `127.0.0.1`. Do not change it to `0.0.0.0` and do not open port 8787 directly to the internet.

## 2. Publish it securely
Provide HTTPS access through a private VPN such as Tailscale, or a properly configured HTTPS reverse proxy/tunnel such as Cloudflare Tunnel with Access policy. The public hostname must forward to `http://127.0.0.1:8787`. Do not expose the Python server directly. Keep bearer-token authentication enabled.

## 3. Install the read-only EA in MT5 Desktop
1. In MT5 Desktop choose **File → Open Data Folder**.
2. Open `MQL5/Experts` and copy `PAW_FX_MT5_Bridge_READONLY.mq5` there.
3. Open MetaEditor, compile the EA, and attach it to the broker's Gold chart (for example XAUUSDm), preferably M5.
4. In EA inputs set `BridgeBaseURL` to your HTTPS hostname (without a trailing slash) and `BridgeToken` to the same token used by the API.
5. In MT5 **Tools → Options → Expert Advisors**, enable WebRequest and add the exact HTTPS hostname to the allowed URL list.
6. Confirm the EA prints `heartbeat OK` in the Experts tab.

This connector only reports the chart symbol and account telemetry. It has no trade execution functions.

## 4. Verify API
From a trusted machine:
```powershell
Invoke-RestMethod -Uri "https://YOUR-BRIDGE-DOMAIN/health"
$headers = @{ Authorization = "Bearer YOUR_TOKEN" }
Invoke-RestMethod -Uri "https://YOUR-BRIDGE-DOMAIN/api/status" -Headers $headers
```
The status endpoint reports `connected: true` only while a heartbeat has arrived in the last 20 seconds.

## Security and next step
- Never send your MT5 master/investor password, account number, or broker credentials to the Android app or bridge.
- Use a demo account during testing.
- Protect the VPS with Windows updates, firewall, strong login and MFA.
- This milestone has no remote order endpoint. Trading controls must be designed and tested separately with explicit risk limits and independent safeguards.
