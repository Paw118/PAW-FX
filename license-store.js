const crypto = require("crypto");

module.exports = function installLicenseStore(app, db) {
  const price = Number(process.env.PAWFX_PRICE_IDR || 0);
  const serverKey = process.env.MIDTRANS_SERVER_KEY || "";
  const signatureSecret = process.env.MIDTRANS_SIGNATURE_SECRET || "";
  const production = process.env.MIDTRANS_IS_PRODUCTION === "true";
  const tokenSecret = process.env.LICENSE_TOKEN_SECRET || "";
  const apiBase = production ? "https://api.midtrans.com" : "https://api.sandbox.midtrans.com";
  const snapBase = production ? "https://app.midtrans.com" : "https://app.sandbox.midtrans.com";
  const ready = () => {
    if (!Number.isSafeInteger(price) || price < 1000 || !serverKey || !signatureSecret || tokenSecret.length < 32) {
      throw new Error("Store is not configured. Set price, Midtrans keys, and LICENSE_TOKEN_SECRET.");
    }
  };

  db.exec(\`
    CREATE TABLE IF NOT EXISTS store_orders (
      order_id TEXT PRIMARY KEY, email TEXT NOT NULL, amount INTEGER NOT NULL,
      status TEXT NOT NULL DEFAULT 'pending', snap_token TEXT, redirect_url TEXT,
      license_hash TEXT, license_delivered INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS licenses (
      license_hash TEXT PRIMARY KEY, order_id TEXT NOT NULL UNIQUE,
      status TEXT NOT NULL DEFAULT 'active', created_at INTEGER NOT NULL,
      FOREIGN KEY(order_id) REFERENCES store_orders(order_id)
    );
    CREATE TABLE IF NOT EXISTS license_devices (
      device_id TEXT PRIMARY KEY, license_hash TEXT NOT NULL UNIQUE,
      access_token_hash TEXT NOT NULL UNIQUE, activated_at INTEGER NOT NULL,
      last_seen INTEGER NOT NULL, active INTEGER NOT NULL DEFAULT 1,
      FOREIGN KEY(license_hash) REFERENCES licenses(license_hash)
    );
    CREATE INDEX IF NOT EXISTS idx_store_orders_status ON store_orders(status);
  \`);

  const sha = value => crypto.createHash("sha256").update(value).digest("hex");
  const timingEqual = (a,b) => {
    const x=Buffer.from(a||""), y=Buffer.from(b||"");
    return x.length===y.length && crypto.timingSafeEqual(x,y);
  };
  const encryptionKey = crypto.createHash("sha256").update(tokenSecret).digest();
  const encryptKey = value => { const iv=crypto.randomBytes(12), cipher=crypto.createCipheriv("aes-256-gcm",encryptionKey,iv); const data=Buffer.concat([cipher.update(value,"utf8"),cipher.final()]); return [iv.toString("base64url"),cipher.getAuthTag().toString("base64url"),data.toString("base64url")].join("."); };
  const decryptKey = value => { const [iv,tag,data]=value.split("."); const decipher=crypto.createDecipheriv("aes-256-gcm",encryptionKey,Buffer.from(iv,"base64url")); decipher.setAuthTag(Buffer.from(tag,"base64url")); return Buffer.concat([decipher.update(Buffer.from(data,"base64url")),decipher.final()]).toString("utf8"); };
  const makeLicense = () => {
    const raw=crypto.randomBytes(20).toString("hex").toUpperCase();
    return "PAWFX-" + raw.match(/.{1,5}/g).join("-");
  };
  const makeAccessToken = deviceId => {
    const payload=Buffer.from(JSON.stringify({sub:deviceId,iat:Date.now()})).toString("base64url");
    const sig=crypto.createHmac("sha256",tokenSecret).update(payload).digest("base64url");
    return payload+"."+sig;
  };
  const verifyAccessToken = token => {
    const parts=String(token||"").split(".");
    if(parts.length!==2) return null;
    const expected=crypto.createHmac("sha256",tokenSecret).update(parts[0]).digest("base64url");
    if(!timingEqual(parts[1],expected)) return null;
    try { return JSON.parse(Buffer.from(parts[0],"base64url").toString("utf8")); } catch { return null; }
  };
  const authenticateLicenseToken = token => {
    const payload=verifyAccessToken(token);
    if(!payload || !payload.sub) return false;
    const row=db.prepare(\`SELECT d.device_id FROM license_devices d
      JOIN licenses l ON l.license_hash=d.license_hash
      WHERE d.device_id=? AND d.access_token_hash=? AND d.active=1 AND l.status='active'\`)
      .get(payload.sub,sha(token));
    if(row) db.prepare("UPDATE license_devices SET last_seen=? WHERE device_id=?").run(Math.floor(Date.now()/1000),row.device_id);
    return !!row;
  };

  app.post("/api/store/checkout", async (req,res) => {
    try {
      ready();
      const email=String(req.body?.email||"").trim().toLowerCase();
      if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length>254)
        return res.status(400).json({ok:false,error:"valid email required"});
      const orderId="PAWFX-"+Date.now()+"-"+crypto.randomBytes(10).toString("hex");
      const t=Math.floor(Date.now()/1000);
      db.prepare("INSERT INTO store_orders(order_id,email,amount,created_at,updated_at) VALUES(?,?,?,?,?)")
        .run(orderId,email,price,t,t);
      const auth=Buffer.from(serverKey+":").toString("base64");
      const response=await fetch(snapBase+"/snap/v1/transactions",{
        method:"POST",headers:{Authorization:"Basic "+auth,Accept:"application/json","Content-Type":"application/json"},
        body:JSON.stringify({
          transaction_details:{order_id:orderId,gross_amount:price},
          customer_details:{email},
          item_details:[{id:"PAWFX-LIFETIME",price,quantity:1,name:"PAW FX Mobile Scalper Lifetime"}],
          callbacks:{finish:process.env.PAWFX_FINISH_URL||undefined}
        })
      });
      const data=await response.json();
      if(!response.ok || !data.token || !data.redirect_url) {
        db.prepare("UPDATE store_orders SET status='failed',updated_at=? WHERE order_id=?").run(t,orderId);
        return res.status(502).json({ok:false,error:"Midtrans checkout could not be created"});
      }
      db.prepare("UPDATE store_orders SET snap_token=?,redirect_url=?,updated_at=? WHERE order_id=?")
        .run(data.token,data.redirect_url,t,orderId);
      res.json({ok:true,orderId,redirectUrl:data.redirect_url,amount:price,currency:"IDR"});
    } catch(e) { res.status(503).json({ok:false,error:e.message}); }
  });

  app.post("/api/store/midtrans/notification", async (req,res) => {
    try {
      ready();
      const n=req.body||{};
      const orderId=String(n.order_id||"");
      const row=db.prepare("SELECT * FROM store_orders WHERE order_id=?").get(orderId);
      if(!row) return res.status(404).json({ok:false,error:"unknown order"});
      const expected=crypto.createHash("sha512")
        .update(orderId+String(n.status_code||"")+String(n.gross_amount||"")+signatureSecret).digest("hex");
      if(!timingEqual(expected,String(n.signature_key||"")))
        return res.status(401).json({ok:false,error:"invalid Midtrans signature"});
      const auth=Buffer.from(serverKey+":").toString("base64");
      const check=await fetch(apiBase+"/v2/"+encodeURIComponent(orderId)+"/status",{
        headers:{Authorization:"Basic "+auth,Accept:"application/json"}
      });
      const status=await check.json();
      if(!check.ok) return res.status(502).json({ok:false,error:"Midtrans status verification failed"});
      const settled=status.transaction_status==="settlement" ||
        (status.transaction_status==="capture" && status.fraud_status==="accept");
      const failed=["deny","cancel","expire"].includes(status.transaction_status);
      const t=Math.floor(Date.now()/1000);
      if(settled && Number(status.gross_amount)===row.amount) {
        const current=db.prepare("SELECT license_hash FROM store_orders WHERE order_id=?").get(orderId);
        if(!current.license_hash) {
          const key=makeLicense(), hash=sha(key);
          db.transaction(()=>{
            db.prepare("UPDATE store_orders SET status='paid',license_hash=?,updated_at=? WHERE order_id=? AND license_hash IS NULL")
              .run(hash,t,orderId);
            db.prepare("INSERT OR IGNORE INTO licenses(license_hash,order_id,created_at) VALUES(?,?,?)").run(hash,orderId,t);
            db.prepare("UPDATE store_orders SET status='paid',updated_at=? WHERE order_id=?").run(t,orderId);
          })();
          // The raw key is intentionally not returned from the webhook. It is revealed once through the order retrieval endpoint.
          db.prepare("UPDATE store_orders SET license_hash=? WHERE order_id=?").run(hash,orderId);
          db.prepare("UPDATE store_orders SET status='paid' WHERE order_id=?").run(orderId);
          db.prepare("INSERT OR REPLACE INTO store_orders(order_id,email,amount,status,snap_token,redirect_url,license_hash,license_delivered,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)")
            .run(orderId,row.email,row.amount,"paid",row.snap_token,row.redirect_url,hash,0,row.created_at,t);
          db.prepare("INSERT OR IGNORE INTO licenses(license_hash,order_id,created_at) VALUES(?,?,?)").run(hash,orderId,t);
          db.prepare("INSERT OR REPLACE INTO store_orders(order_id,email,amount,status,snap_token,redirect_url,license_hash,license_delivered,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)")
            .run(orderId,row.email,row.amount,"paid",row.snap_token,row.redirect_url,hash,0,row.created_at,t);
          db.prepare("INSERT OR IGNORE INTO license_key_delivery(order_id,license_key) VALUES(?,?)").run(orderId,encryptKey(key));
        }
      } else if(failed) {
        db.prepare("UPDATE store_orders SET status=?,updated_at=? WHERE order_id=? AND status!='paid'")
          .run(status.transaction_status,t,orderId);
      }
      res.json({ok:true});
    } catch(e) { res.status(500).json({ok:false,error:"notification processing failed"}); }
  });

  db.exec("CREATE TABLE IF NOT EXISTS license_key_delivery (order_id TEXT PRIMARY KEY, license_key TEXT NOT NULL, FOREIGN KEY(order_id) REFERENCES store_orders(order_id))");

  app.get("/api/store/order/:orderId", (req,res) => {
    const id=String(req.params.orderId||"");
    const row=db.prepare("SELECT order_id,status,amount,redirect_url FROM store_orders WHERE order_id=?").get(id);
    if(!row) return res.status(404).json({ok:false,error:"order not found"});
    const key=db.prepare("SELECT license_key FROM license_key_delivery WHERE order_id=?").get(id);
    res.json({ok:true,orderId:row.order_id,status:row.status,amount:row.amount,
      redirectUrl:row.redirect_url,licenseKey:key?.license_key?decryptKey(key.license_key):null});
  });

  app.post("/api/license/activate", (req,res) => {
    try {
      ready();
      const key=String(req.body?.licenseKey||"").trim().toUpperCase();
      const deviceId=String(req.body?.deviceId||"");
      if(!/^PAWFX-(?:[A-F0-9]{5}-){7}[A-F0-9]{5}$/.test(key) ||
         !/^[A-Za-z0-9_-]{8,128}$/.test(deviceId))
        return res.status(400).json({ok:false,error:"invalid license key or device id"});
      const hash=sha(key);
      const license=db.prepare("SELECT status FROM licenses WHERE license_hash=?").get(hash);
      if(!license || license.status!=="active") return res.status(403).json({ok:false,error:"license invalid or inactive"});
      const bound=db.prepare("SELECT device_id FROM license_devices WHERE license_hash=? AND active=1").get(hash);
      if(bound && bound.device_id!==deviceId) return res.status(409).json({ok:false,error:"license already activated on another device"});
      const token=makeAccessToken(deviceId), t=Math.floor(Date.now()/1000);
      db.prepare(\`INSERT INTO license_devices(device_id,license_hash,access_token_hash,activated_at,last_seen,active)
        VALUES(?,?,?,?,?,1) ON CONFLICT(device_id) DO UPDATE SET
        license_hash=excluded.license_hash,access_token_hash=excluded.access_token_hash,last_seen=excluded.last_seen,active=1\`)
        .run(deviceId,hash,sha(token),t,t);
      res.json({ok:true,license:"lifetime",deviceLimit:1,accessToken:token});
    } catch(e) { res.status(503).json({ok:false,error:"license service unavailable"}); }
  });

  app.get("/api/license/status", (req,res) => {
    const token=(req.get("authorization")||"").replace(/^Bearer\s+/i,"");
    const payload=verifyAccessToken(token);
    if(!payload || !authenticateLicenseToken(token)) return res.status(401).json({ok:false,error:"license authentication required"});
    res.json({ok:true,license:"lifetime",deviceLimit:1,active:true});
  });

  return authenticateLicenseToken;
};
