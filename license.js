const crypto = require("crypto");

const PLANS = Object.freeze({
  trial: 3,
  monthly: 30,
  quarterly: 90,
  yearly: 365,
  lifetime: null
});
const now = () => Math.floor(Date.now() / 1000);
const sha256 = value => crypto.createHash("sha256").update(value).digest("hex");
const safeEqual = (a, b) => {
  const x = Buffer.from(String(a || ""));
  const y = Buffer.from(String(b || ""));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
};
const makeKey = () => {
  const raw = crypto.randomBytes(20).toString("hex").toUpperCase();
  return "PAWFX-" + raw.match(/.{1,5}/g).join("-");
};
const makeAccessToken = () => crypto.randomBytes(32).toString("base64url");

function registerLicenseSystem(app, db, config) {
  const adminToken = config.adminToken || "";
  const webhookSecret = config.webhookSecret || "";
  const publicBaseUrl = (config.publicBaseUrl || "").replace(/\/$/, "");

  db.exec(`
    CREATE TABLE IF NOT EXISTS licenses (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      order_id TEXT NOT NULL UNIQUE,
      customer_email TEXT NOT NULL,
      plan TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'active',
      license_hash TEXT NOT NULL UNIQUE,
      device_id TEXT,
      access_token_hash TEXT,
      expires_at INTEGER,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS payment_events (
      event_id TEXT PRIMARY KEY,
      order_id TEXT NOT NULL,
      received_at INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_licenses_status ON licenses(status, expires_at);
  `);

  const findAccess = db.prepare("SELECT id, status, expires_at, device_id FROM licenses WHERE access_token_hash=?");
  function validateAccessToken(token, deviceId) {
    if (!token || !deviceId) return false;
    const row = findAccess.get(sha256(token));
    if (!row || row.status !== "active") return false;
    if (row.expires_at !== null && row.expires_at < now()) return false;
    return !!row.device_id && safeEqual(row.device_id, deviceId) ? row : null;
  }

  // Payment-provider adapters must forward the exact raw request body and HMAC-SHA256 signature.
  app.post("/webhooks/payment", (req, res) => {
    if (!webhookSecret || !req.rawBody) return res.status(503).json({ ok: false, error: "payment webhook is not configured" });
    const supplied = String(req.get("x-pawfx-signature") || "").replace(/^sha256=/, "");
    const expected = crypto.createHmac("sha256", webhookSecret).update(req.rawBody).digest("hex");
    if (!safeEqual(supplied.toLowerCase(), expected)) return res.status(401).json({ ok: false, error: "invalid webhook signature" });

    const { eventId, type, orderId, email, plan } = req.body || {};
    if (typeof eventId !== "string" || !/^[A-Za-z0-9_.:-]{4,120}$/.test(eventId) ||
        type !== "payment.succeeded" || typeof orderId !== "string" ||
        !/^[A-Za-z0-9_.:-]{3,120}$/.test(orderId) ||
        typeof email !== "string" || email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ||
        !Object.prototype.hasOwnProperty.call(PLANS, plan)) {
      return res.status(400).json({ ok: false, error: "invalid payment event" });
    }

    const existingEvent = db.prepare("SELECT event_id FROM payment_events WHERE event_id=?").get(eventId);
    if (existingEvent) return res.json({ ok: true, duplicate: true });
    const existingOrder = db.prepare("SELECT id FROM licenses WHERE order_id=?").get(orderId);
    if (existingOrder) {
      db.prepare("INSERT OR IGNORE INTO payment_events(event_id,order_id,received_at) VALUES(?,?,?)").run(eventId, orderId, now());
      return res.json({ ok: true, duplicate: true });
    }

    const licenseKey = makeKey();
    const createdAt = now();
    const days = PLANS[plan];
    const expiresAt = days === null ? null : createdAt + days * 86400;
    const insert = db.transaction(() => {
      db.prepare(`INSERT INTO licenses(order_id,customer_email,plan,status,license_hash,expires_at,created_at,updated_at)
        VALUES(?,?,?,'active',?,?,?,?)`).run(orderId, email.toLowerCase(), plan, sha256(licenseKey), expiresAt, createdAt, createdAt);
      db.prepare("INSERT INTO payment_events(event_id,order_id,received_at) VALUES(?,?,?)").run(eventId, orderId, createdAt);
    });
    try {
      insert();
    } catch (error) {
      if (String(error.message).includes("UNIQUE")) return res.json({ ok: true, duplicate: true });
      throw error;
    }
    // The payment adapter is responsible for securely delivering this one-time key to the buyer.
    res.status(201).json({ ok: true, orderId, plan, expiresAt, licenseKey, deliveryRequired: true,
      activationUrl: publicBaseUrl ? publicBaseUrl + "/activate" : undefined });
  });

  const activationAttempts = new Map();
  app.post("/api/license/activate", (req, res) => {
    const ip = req.ip || "unknown";
    const current = activationAttempts.get(ip) || { count: 0, start: Date.now() };
    if (Date.now() - current.start > 60000) { current.count = 0; current.start = Date.now(); }
    current.count += 1;
    activationAttempts.set(ip, current);
    if (current.count > 12) return res.status(429).json({ ok: false, error: "too many activation attempts" });

    const { licenseKey, deviceId } = req.body || {};
    if (typeof licenseKey !== "string" || licenseKey.length < 20 || licenseKey.length > 80 ||
        typeof deviceId !== "string" || !/^[A-Za-z0-9._:-]{8,128}$/.test(deviceId)) {
      return res.status(400).json({ ok: false, error: "license key and device id are required" });
    }
    const row = db.prepare("SELECT * FROM licenses WHERE license_hash=?").get(sha256(licenseKey.trim().toUpperCase()));
    if (!row || row.status !== "active") return res.status(403).json({ ok: false, error: "license is invalid or disabled" });
    if (row.expires_at !== null && row.expires_at < now()) {
      db.prepare("UPDATE licenses SET status='expired',updated_at=? WHERE id=?").run(now(), row.id);
      return res.status(403).json({ ok: false, error: "license expired" });
    }
    if (row.device_id && !safeEqual(row.device_id, deviceId)) {
      return res.status(409).json({ ok: false, error: "license is already activated on another device", deviceLimit: 1 });
    }
    const accessToken = makeAccessToken();
    db.prepare("UPDATE licenses SET device_id=COALESCE(device_id,?),access_token_hash=?,updated_at=? WHERE id=?")
      .run(deviceId, sha256(accessToken), now(), row.id);
    res.json({ ok: true, accessToken, licenseId: row.id, plan: row.plan, expiresAt: row.expires_at, deviceLimit: 1 });
  });

  app.post("/api/license/check", (req, res) => {
    const deviceId = String(req.get("x-device-id") || "");
    const token = String((req.get("authorization") || "").replace(/^Bearer\s+/i, ""));
    if (!validateAccessToken(token, deviceId)) return res.status(403).json({ ok: false, error: "license inactive or device mismatch" });
    const row = findAccess.get(sha256(token));
    res.json({ ok: true, status: "active", expiresAt: row.expires_at, deviceLimit: 1 });
  });

  app.use("/admin/licenses", (req, res, next) => {
    const supplied = String((req.get("authorization") || "").replace(/^Bearer\s+/i, ""));
    if (!adminToken || !safeEqual(supplied, adminToken)) return res.status(401).json({ ok: false, error: "admin unauthorized" });
    next();
  });
  app.get("/admin/licenses", (_req, res) => {
    const rows = db.prepare("SELECT id,order_id,customer_email,plan,status,device_id,expires_at,created_at,updated_at FROM licenses ORDER BY id DESC LIMIT 500").all();
    res.json({ ok: true, licenses: rows });
  });
  app.post("/admin/licenses/:id/revoke", (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isInteger(id) || id < 1) return res.status(400).json({ ok: false, error: "invalid license id" });
    const result = db.prepare("UPDATE licenses SET status='revoked',access_token_hash=NULL,updated_at=? WHERE id=?").run(now(), id);
    if (!result.changes) return res.status(404).json({ ok: false, error: "license not found" });
    res.json({ ok: true, revoked: true });
  });
  app.post("/admin/licenses/:id/reset-device", (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isInteger(id) || id < 1) return res.status(400).json({ ok: false, error: "invalid license id" });
    const result = db.prepare("UPDATE licenses SET device_id=NULL,access_token_hash=NULL,updated_at=? WHERE id=? AND status='active'").run(now(), id);
    if (!result.changes) return res.status(404).json({ ok: false, error: "active license not found" });
    res.json({ ok: true, deviceReset: true });
  });

  return { validateAccessToken };
}

module.exports = { registerLicenseSystem };
