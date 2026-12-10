require("dotenv").config();
const express = require("express");
const cors = require("cors");
const Database = require("better-sqlite3");

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "32kb" }));
app.use(cors({ origin: process.env.CORS_ORIGIN || "*" }));

const TOKEN = process.env.API_TOKEN;
if (!TOKEN || TOKEN.length < 32 || TOKEN.includes("REPLACE_WITH")) {
  console.error("Set API_TOKEN to a random secret of at least 32 characters.");
  process.exit(1);
}
const db = new Database(process.env.DB_PATH || "./pawfx.sqlite");
db.pragma("journal_mode = WAL");
db.exec(`
CREATE TABLE IF NOT EXISTS terminals (
  terminal_id TEXT PRIMARY KEY, platform TEXT NOT NULL, account TEXT,
  status_json TEXT NOT NULL DEFAULT '{}', last_seen INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS commands (
  id INTEGER PRIMARY KEY AUTOINCREMENT, terminal_id TEXT NOT NULL,
  command TEXT NOT NULL, created_at INTEGER NOT NULL, claimed INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS events (
  id INTEGER PRIMARY KEY AUTOINCREMENT, terminal_id TEXT NOT NULL,
  event_json TEXT NOT NULL, created_at INTEGER NOT NULL
);
`);

function auth(req, res, next) {
  const header = req.get("authorization") || "";
  const supplied = header.startsWith("Bearer ") ? header.slice(7) : "";
  // Constant-time comparison for equal-length tokens.
  const a = Buffer.from(supplied), b = Buffer.from(TOKEN);
  const crypto = require("crypto");
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    return res.status(401).json({ ok: false, error: "unauthorized" });
  }
  next();
}
const validId = s => typeof s === "string" && /^[A-Za-z0-9_-]{3,40}$/.test(s);
const now = () => Math.floor(Date.now() / 1000);

app.get("/health", (_req, res) => res.json({ ok: true, service: "PAW FX Trading Bridge", time: now() }));
app.use("/api", auth);

app.post("/api/terminal/heartbeat", (req, res) => {
  const { terminalId, platform, account, status } = req.body || {};
  if (!validId(terminalId) || !["MT4", "MT5"].includes(platform)) return res.status(400).json({ ok:false, error:"invalid terminal/platform" });
  const safeStatus = JSON.stringify(status && typeof status === "object" ? status : {});
  db.prepare(`INSERT INTO terminals(terminal_id,platform,account,status_json,last_seen)
    VALUES(?,?,?,?,?) ON CONFLICT(terminal_id) DO UPDATE SET
    platform=excluded.platform, account=excluded.account, status_json=excluded.status_json, last_seen=excluded.last_seen`)
    .run(terminalId, platform, String(account || "").slice(0,80), safeStatus, now());
  res.json({ ok:true, serverTime:now() });
});

app.get("/api/terminal/:id/commands", (req, res) => {
  if (!validId(req.params.id)) return res.status(400).json({ ok:false, error:"invalid terminal id" });
  const rows = db.prepare("SELECT id,command FROM commands WHERE terminal_id=? AND claimed=0 ORDER BY id LIMIT 10").all(req.params.id);
  if (rows.length) {
    const ids = rows.map(x => x.id);
    const q = `UPDATE commands SET claimed=1 WHERE id IN (${ids.map(()=>"?").join(",")})`;
    db.prepare(q).run(...ids);
  }
  res.json({ ok:true, commands:rows });
});

app.post("/api/terminal/:id/command-result", (req, res) => {
  const { commandId, result } = req.body || {};
  if (!validId(req.params.id) || !Number.isInteger(commandId)) return res.status(400).json({ok:false,error:"invalid request"});
  db.prepare("INSERT INTO events(terminal_id,event_json,created_at) VALUES(?,?,?)")
    .run(req.params.id, JSON.stringify({ type:"command_result", commandId, result:String(result || "").slice(0,300) }), now());
  res.json({ok:true});
});

app.post("/api/terminal/:id/event", (req, res) => {
  if (!validId(req.params.id)) return res.status(400).json({ok:false,error:"invalid terminal id"});
  const event = JSON.stringify(req.body || {}).slice(0,4000);
  db.prepare("INSERT INTO events(terminal_id,event_json,created_at) VALUES(?,?,?)").run(req.params.id,event,now());
  res.json({ok:true});
});

app.get("/api/status", (_req, res) => {
  const terminals = db.prepare("SELECT terminal_id,platform,account,status_json,last_seen FROM terminals ORDER BY terminal_id").all()
    .map(t => ({ terminalId:t.terminal_id, platform:t.platform, account:t.account, status:JSON.parse(t.status_json), lastSeen:t.last_seen, online: now()-t.last_seen < 45 }));
  res.json({ok:true,terminals});
});

app.post("/api/command", (req, res) => {
  const { terminalId, command } = req.body || {};
  const allowed = ["START","STOP","AUTO_ON","AUTO_OFF","CLOSE_ALL"];
  if (!validId(terminalId) || !allowed.includes(command)) return res.status(400).json({ok:false,error:"invalid command"});
  const info = db.prepare("SELECT terminal_id FROM terminals WHERE terminal_id=?").get(terminalId);
  if (!info) return res.status(404).json({ok:false,error:"terminal has not checked in"});
  const result = db.prepare("INSERT INTO commands(terminal_id,command,created_at) VALUES(?,?,?)").run(terminalId,command,now());
  res.json({ok:true,commandId:Number(result.lastInsertRowid),queued:true});
});

app.get("/api/events", (req,res) => {
  const id = req.query.terminalId;
  if (id && !validId(id)) return res.status(400).json({ok:false,error:"invalid terminal id"});
  const rows = id
    ? db.prepare("SELECT id,terminal_id,event_json,created_at FROM events WHERE terminal_id=? ORDER BY id DESC LIMIT 100").all(id)
    : db.prepare("SELECT id,terminal_id,event_json,created_at FROM events ORDER BY id DESC LIMIT 100").all();
  res.json({ok:true,events:rows.map(x=>({...x,event:JSON.parse(x.event_json)}))});
});

const port = Number(process.env.PORT || 8080);
app.listen(port, () => console.log(`PAW FX bridge listening on ${port}`));
