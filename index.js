require("dotenv").config();
const express = require("express");
const cors = require("cors");
const Database = require("better-sqlite3");
const crypto = require("crypto");

const app = express();
app.disable("x-powered-by");
app.use((req,res,next) => {
  res.setHeader("X-Content-Type-Options","nosniff");
  res.setHeader("Referrer-Policy","no-referrer");
  res.setHeader("Cache-Control","no-store");
  next();
});
app.use(express.json({ limit:"32kb", verify:(req,_res,buf)=>{ req.rawBody=Buffer.from(buf); } }));
app.use(cors({ origin: process.env.CORS_ORIGIN ? process.env.CORS_ORIGIN.split(",").map(x=>x.trim()) : false }));

const TOKEN = process.env.API_TOKEN || "";
if (TOKEN.length < 32 || TOKEN.includes("REPLACE_WITH")) {
  console.error("Set API_TOKEN to a random secret of at least 32 characters.");
  process.exit(1);
}
const DAILY_LOSS_LIMIT_PCT = Number(process.env.DAILY_LOSS_LIMIT_PCT || 3);
const MAX_DRAWDOWN_PCT = Number(process.env.MAX_DRAWDOWN_PCT || 10);
if (!(DAILY_LOSS_LIMIT_PCT > 0 && DAILY_LOSS_LIMIT_PCT <= 50) ||
    !(MAX_DRAWDOWN_PCT > 0 && MAX_DRAWDOWN_PCT <= 80)) {
  console.error("Invalid risk limit configuration.");
  process.exit(1);
}
const db = new Database(process.env.DB_PATH || "./pawfx.sqlite");
db.pragma("journal_mode = WAL");
db.pragma("foreign_keys = ON");
db.exec(`
CREATE TABLE IF NOT EXISTS terminals (
  terminal_id TEXT PRIMARY KEY, platform TEXT NOT NULL, account TEXT,
  status_json TEXT NOT NULL DEFAULT '{}', last_seen INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS commands (
  id INTEGER PRIMARY KEY AUTOINCREMENT, terminal_id TEXT NOT NULL,
  command TEXT NOT NULL, created_at INTEGER NOT NULL, claimed INTEGER NOT NULL DEFAULT 0,
  FOREIGN KEY(terminal_id) REFERENCES terminals(terminal_id)
);
CREATE TABLE IF NOT EXISTS events (
  id INTEGER PRIMARY KEY AUTOINCREMENT, terminal_id TEXT NOT NULL,
  event_json TEXT NOT NULL, created_at INTEGER NOT NULL,
  FOREIGN KEY(terminal_id) REFERENCES terminals(terminal_id)
);
CREATE TABLE IF NOT EXISTS risk_state (
  terminal_id TEXT PRIMARY KEY, day_key TEXT NOT NULL,
  day_start_equity REAL NOT NULL, high_water_equity REAL NOT NULL,
  risk_locked INTEGER NOT NULL DEFAULT 0, lock_reason TEXT NOT NULL DEFAULT '',
  updated_at INTEGER NOT NULL,
  FOREIGN KEY(terminal_id) REFERENCES terminals(terminal_id)
);
CREATE INDEX IF NOT EXISTS idx_commands_pending ON commands(terminal_id,claimed,id);
CREATE INDEX IF NOT EXISTS idx_events_terminal ON events(terminal_id,id);
`);

const { registerLicenseSystem } = require("./license");
const licenseSystem = registerLicenseSystem(app, db, {
  adminToken: process.env.ADMIN_TOKEN || "",
  webhookSecret: process.env.PAYMENT_WEBHOOK_SECRET || "",
  publicBaseUrl: process.env.PUBLIC_BASE_URL || ""
});

const now = () => Math.floor(Date.now()/1000);
const utcDay = () => new Date().toISOString().slice(0,10);
const validId = s => typeof s === "string" && /^[A-Za-z0-9_-]{3,40}$/.test(s);
function auth(req,res,next) {
  const header=req.get("authorization")||"";
  const supplied=header.startsWith("Bearer ")?header.slice(7):"";
  const a=Buffer.from(supplied), b=Buffer.from(TOKEN);
  const operatorOk=a.length===b.length && crypto.timingSafeEqual(a,b);
  const deviceId=String(req.get("x-device-id")||"");
  if(!operatorOk) {
    const license=licenseSystem.validateAccessToken(supplied,deviceId);
    if(!license) return res.status(401).json({ok:false,error:"unauthorized or license inactive"});
    req.license=license;
  }
  next();
}
const windows = new Map();
function rateLimit(max, windowMs) {
  return (req,res,next) => {
    const key=req.ip+":"+req.path, t=Date.now(), old=windows.get(key)||{start:t,count:0};
    if(t-old.start>windowMs){old.start=t;old.count=0;}
    old.count++; windows.set(key,old);
    if(old.count>max) return res.status(429).json({ok:false,error:"rate limit exceeded"});
    next();
  };
}
function getRisk(terminalId) {
  return db.prepare("SELECT * FROM risk_state WHERE terminal_id=?").get(terminalId) ||
    {risk_locked:0,lock_reason:"",day_start_equity:0,high_water_equity:0};
}
function updateRisk(terminalId,equity) {
  if(!Number.isFinite(equity)||equity<=0) return getRisk(terminalId);
  const day=utcDay(), t=now();
  let r=getRisk(terminalId);
  if(!r.day_key) {
    db.prepare("INSERT INTO risk_state(terminal_id,day_key,day_start_equity,high_water_equity,updated_at) VALUES(?,?,?,?,?)")
      .run(terminalId,day,equity,equity,t);
    return getRisk(terminalId);
  }
  const dayStart=r.day_key===day?r.day_start_equity:equity;
  const high=Math.max(r.high_water_equity||equity,equity);
  let locked=!!r.risk_locked, reason=r.lock_reason||"";
  if(!locked && r.day_key===day && dayStart>0 && ((dayStart-equity)/dayStart*100)>=DAILY_LOSS_LIMIT_PCT) {
    locked=true; reason="DAILY_LOSS_LIMIT";
  }
  if(!locked && high>0 && ((high-equity)/high*100)>=MAX_DRAWDOWN_PCT) {
    locked=true; reason="MAX_DRAWDOWN";
  }
  db.prepare(`INSERT INTO risk_state(terminal_id,day_key,day_start_equity,high_water_equity,risk_locked,lock_reason,updated_at)
    VALUES(?,?,?,?,?,?,?) ON CONFLICT(terminal_id) DO UPDATE SET
    day_key=excluded.day_key,day_start_equity=excluded.day_start_equity,
    high_water_equity=excluded.high_water_equity,risk_locked=excluded.risk_locked,
    lock_reason=excluded.lock_reason,updated_at=excluded.updated_at`)
    .run(terminalId,day,dayStart,high,locked?1:0,reason,t);
  return getRisk(terminalId);
}
function riskView(r,equity) {
  const dailyPct=r.day_start_equity>0&&equity>0?(equity-r.day_start_equity)/r.day_start_equity*100:0;
  const ddPct=r.high_water_equity>0&&equity>0?(r.high_water_equity-equity)/r.high_water_equity*100:0;
  return {locked:!!r.risk_locked,reason:r.lock_reason||"",dailyPnlPct:Number(dailyPct.toFixed(2)),
    drawdownPct:Number(ddPct.toFixed(2)),dailyLossLimitPct:DAILY_LOSS_LIMIT_PCT,maxDrawdownPct:MAX_DRAWDOWN_PCT};
}

app.get("/health",(_req,res)=>res.json({ok:true,service:"PAW FX Trading Bridge",time:now(),version:"0.3.0"}));
app.use("/api",rateLimit(180,60000),auth);

app.post("/api/terminal/heartbeat",(req,res)=>{
  const {terminalId,platform,account,status}=req.body||{};
  if(!validId(terminalId)||!["MT4","MT5"].includes(platform)) return res.status(400).json({ok:false,error:"invalid terminal/platform"});
  const safeStatus=status&&typeof status==="object"?status:{};
  const equity=Number(safeStatus.equity);
  db.prepare(`INSERT INTO terminals(terminal_id,platform,account,status_json,last_seen) VALUES(?,?,?,?,?)
    ON CONFLICT(terminal_id) DO UPDATE SET platform=excluded.platform,account=excluded.account,
    status_json=excluded.status_json,last_seen=excluded.last_seen`)
    .run(terminalId,platform,String(account||"").slice(0,80),JSON.stringify(safeStatus),now());
  let risk=updateRisk(terminalId,equity);
  if(safeStatus.riskLocked===true && !risk.risk_locked) {
    db.prepare("UPDATE risk_state SET risk_locked=1,lock_reason='EA_LOCAL_RISK_GUARD',updated_at=? WHERE terminal_id=?")
      .run(now(),terminalId);
    risk=getRisk(terminalId);
  }
  res.json({ok:true,serverTime:now(),risk:riskView(risk,equity)});
});

app.get("/api/terminal/:id/commands",(req,res)=>{
  if(!validId(req.params.id)) return res.status(400).json({ok:false,error:"invalid terminal id"});
  const terminal=db.prepare("SELECT status_json FROM terminals WHERE terminal_id=?").get(req.params.id);
  if(!terminal) return res.status(404).json({ok:false,error:"terminal not registered"});
  const rows=db.prepare("SELECT id,command FROM commands WHERE terminal_id=? AND claimed=0 ORDER BY id LIMIT 10").all(req.params.id);
  if(rows.length) db.prepare(`UPDATE commands SET claimed=1 WHERE id IN (${rows.map(()=>"?").join(",")})`).run(...rows.map(x=>x.id));
  const equity=Number(JSON.parse(terminal.status_json||"{}").equity||0);
  const risk=updateRisk(req.params.id,equity);
  res.json({ok:true,commands:rows,riskLocked:!!risk.risk_locked,riskReason:risk.lock_reason||""});
});

app.post("/api/terminal/:id/command-result",(req,res)=>{
  const {commandId,result}=req.body||{};
  if(!validId(req.params.id)||!Number.isInteger(commandId)||commandId<1) return res.status(400).json({ok:false,error:"invalid request"});
  const command=db.prepare("SELECT id FROM commands WHERE id=? AND terminal_id=?").get(commandId,req.params.id);
  if(!command) return res.status(404).json({ok:false,error:"command not found"});
  db.prepare("INSERT INTO events(terminal_id,event_json,created_at) VALUES(?,?,?)")
    .run(req.params.id,JSON.stringify({type:"command_result",commandId,result:String(result||"").slice(0,300)}),now());
  res.json({ok:true});
});

app.post("/api/terminal/:id/event",(req,res)=>{
  if(!validId(req.params.id)) return res.status(400).json({ok:false,error:"invalid terminal id"});
  db.prepare("INSERT INTO events(terminal_id,event_json,created_at) VALUES(?,?,?)")
    .run(req.params.id,JSON.stringify(req.body||{}).slice(0,4000),now());
  res.json({ok:true});
});

app.get("/api/status",(_req,res)=>{
  const licensePrefix=req.license ? "PAWFX-"+req.license.id+"-" : null;
  const terminals=db.prepare("SELECT terminal_id,platform,account,status_json,last_seen FROM terminals ORDER BY terminal_id").all()
    .filter(t=>!licensePrefix || t.terminal_id.startsWith(licensePrefix))
    .map(t=>{
      const status=JSON.parse(t.status_json||"{}"), risk=getRisk(t.terminal_id), equity=Number(status.equity||0);
      return {terminalId:t.terminal_id,platform:t.platform,account:t.account,status,lastSeen:t.last_seen,
        online:now()-t.last_seen<45,risk:riskView(risk,equity)};
    });
  res.json({ok:true,terminals});
});

app.post("/api/command",rateLimit(30,60000),(req,res)=>{
  const {terminalId,command}=req.body||{};
  const allowed=["START","STOP","AUTO_ON","AUTO_OFF","CLOSE_ALL","EMERGENCY_STOP","RESET_RISK"];
  if(!validId(terminalId)||!allowed.includes(command)) return res.status(400).json({ok:false,error:"invalid command"});
  if(req.license && !terminalId.startsWith("PAWFX-"+req.license.id+"-"))
    return res.status(403).json({ok:false,error:"terminal is outside this license"});
  const terminal=db.prepare("SELECT terminal_id,status_json FROM terminals WHERE terminal_id=?").get(terminalId);
  if(!terminal) return res.status(404).json({ok:false,error:"terminal has not checked in"});
  if(command==="RESET_RISK") {
    const equity=Number(JSON.parse(terminal.status_json||"{}").equity||0);
    if(!Number.isFinite(equity)||equity<=0) return res.status(409).json({ok:false,error:"valid terminal equity is required before resetting risk"});
    db.prepare(`INSERT INTO risk_state(terminal_id,day_key,day_start_equity,high_water_equity,risk_locked,lock_reason,updated_at)
      VALUES(?,?,?,?,0,'MANUAL_RESET',?) ON CONFLICT(terminal_id) DO UPDATE SET
      day_key=excluded.day_key,day_start_equity=excluded.day_start_equity,high_water_equity=excluded.high_water_equity,
      risk_locked=0,lock_reason='MANUAL_RESET',updated_at=excluded.updated_at`)
      .run(terminalId,utcDay(),equity,equity,now());
    db.prepare("INSERT INTO events(terminal_id,event_json,created_at) VALUES(?,?,?)")
      .run(terminalId,JSON.stringify({type:"risk_reset",equity,warning:"manual reset requested by app"}),now());
  }
  const risk=getRisk(terminalId);
  if(risk.risk_locked && ["START","AUTO_ON"].includes(command))
    return res.status(423).json({ok:false,error:"risk protection is locked",riskReason:risk.lock_reason});
  const result=db.prepare("INSERT INTO commands(terminal_id,command,created_at) VALUES(?,?,?)").run(terminalId,command,now());
  res.json({ok:true,commandId:Number(result.lastInsertRowid),queued:true});
});

app.get("/api/events",(req,res)=>{
  const id=req.query.terminalId;
  if(id&&!validId(id)) return res.status(400).json({ok:false,error:"invalid terminal id"});
  const licensePrefix=req.license ? "PAWFX-"+req.license.id+"-" : null;
  if(licensePrefix && id && !id.startsWith(licensePrefix)) return res.status(403).json({ok:false,error:"terminal is outside this license"});
  const rows=id?db.prepare("SELECT id,terminal_id,event_json,created_at FROM events WHERE terminal_id=? ORDER BY id DESC LIMIT 100").all(id)
    :db.prepare("SELECT id,terminal_id,event_json,created_at FROM events ORDER BY id DESC LIMIT 100").all();
  res.json({ok:true,events:rows.map(x=>({...x,event:JSON.parse(x.event_json)}))});
});

const port=Number(process.env.PORT||8080);
app.listen(port,()=>console.log(`PAW FX Trading Bridge v0.3 listening on ${port}`));
