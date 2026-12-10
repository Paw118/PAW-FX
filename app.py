from datetime import datetime, timezone, date
from typing import Optional
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
import math, random

app = FastAPI(title="Robot Scalping M1 Demo API", version="0.1.0")

class Settings(BaseModel):
    symbol: str = "EURUSD"
    risk_percent: float = Field(default=1.0, ge=0.1, le=1.0)
    max_daily_loss_percent: float = Field(default=2.0, ge=0.5, le=5.0)
    max_positions: int = Field(default=1, ge=1, le=1)
    demo_mode: bool = True

class Candle(BaseModel):
    time: str
    open: float
    high: float
    low: float
    close: float

class CandleRequest(BaseModel):
    symbol: str
    candles: list[Candle]

class DemoEngine:
    def __init__(self):
        self.running = False
        self.settings = Settings()
        self.equity = 100.0
        self.day_start_equity = 100.0
        self.day = date.today()
        self.positions = []
        self.last_signal = "WAIT"
        self.last_message = "Ready — demo only"
        self.last_price = None
        self.last_order = None
        self.closed_pnl = 0.0

    def status(self):
        return {
            "running": self.running, "mode": "DEMO ONLY",
            "equity": round(self.equity, 2),
            "daily_pnl": round(self.equity - self.day_start_equity, 2),
            "daily_loss_limit_pct": self.settings.max_daily_loss_percent,
            "risk_percent": self.settings.risk_percent,
            "symbol": self.settings.symbol,
            "open_positions": len(self.positions),
            "last_signal": self.last_signal,
            "last_message": self.last_message,
            "last_price": self.last_price,
            "last_order": self.last_order
        }

engine = DemoEngine()

def ema(values, period):
    if len(values) < period: return []
    k = 2 / (period + 1)
    out = [sum(values[:period]) / period]
    for v in values[period:]:
        out.append(v * k + out[-1] * (1-k))
    return out

def rsi(values, period=14):
    if len(values) < period + 1: return None
    gains, losses = [], []
    for a, b in zip(values[-period-1:-1], values[-period:]):
        d = b-a
        gains.append(max(d, 0)); losses.append(max(-d, 0))
    avg_g, avg_l = sum(gains)/period, sum(losses)/period
    if avg_l == 0: return 100.0
    return 100 - (100 / (1 + avg_g/avg_l))

def atr(candles, period=14):
    if len(candles) < period + 1: return None
    trs = []
    for prev, cur in zip(candles[-period-1:-1], candles[-period:]):
        trs.append(max(cur.high-cur.low, abs(cur.high-prev.close), abs(cur.low-prev.close)))
    return sum(trs)/len(trs)

def evaluate(candles):
    closes = [c.close for c in candles]
    fast, slow = ema(closes, 9), ema(closes, 21)
    rv, av = rsi(closes), atr(candles)
    if len(fast) < 2 or len(slow) < 2 or rv is None or av is None:
        return "WAIT", None, None, "Need at least 22+ candles"
    # Align EMA arrays to the same last two candle positions.
    # Compute direct EMAs on full history for clean crossover alignment.
    def ema_full(vals, p):
        k=2/(p+1); e=sum(vals[:p])/p; arr=[None]*(p-1)+[e]
        for x in vals[p:]:
            e=x*k+e*(1-k); arr.append(e)
        return arr
    f, s = ema_full(closes,9), ema_full(closes,21)
    if f[-2] is None or s[-2] is None: return "WAIT", None, av, "Insufficient history"
    if f[-2] <= s[-2] and f[-1] > s[-1] and 50 <= rv <= 70:
        return "BUY", rv, av, "EMA9 crossed above EMA21; RSI filter passed"
    if f[-2] >= s[-2] and f[-1] < s[-1] and 30 <= rv <= 50:
        return "SELL", rv, av, "EMA9 crossed below EMA21; RSI filter passed"
    return "WAIT", rv, av, "No confirmed crossover"

def reset_day_if_needed():
    if engine.day != date.today():
        engine.day = date.today()
        engine.day_start_equity = engine.equity

def process_candles(symbol, candles):
    reset_day_if_needed()
    if not engine.running:
        return {"signal":"WAIT", "message":"Bot is stopped"}
    daily_loss = max(0.0, engine.day_start_equity-engine.equity)
    if daily_loss >= engine.day_start_equity * engine.settings.max_daily_loss_percent/100:
        engine.running = False
        engine.last_message = "Daily loss limit reached — bot stopped"
        return {"signal":"HALT", "message":engine.last_message}
    if engine.positions:
        engine.last_message = "One-position limit active; waiting for exit logic"
        return {"signal":"WAIT", "message":engine.last_message}
    signal, rv, av, msg = evaluate(candles)
    price = candles[-1].close
    engine.last_price = price
    engine.last_signal = signal
    engine.last_message = msg
    if signal in ("BUY","SELL") and av:
        sl_distance = 1.5 * av
        risk_cash = engine.equity * engine.settings.risk_percent / 100
        # Generic units are illustrative; real brokers need contract-size/tick-value conversion.
        units = risk_cash / sl_distance if sl_distance > 0 else 0
        if units <= 0 or not math.isfinite(units):
            engine.last_message = "Position size invalid; order skipped"
            return {"signal":"WAIT","message":engine.last_message}
        if signal == "BUY":
            sl, tp = price-sl_distance, price+3.0*av
        else:
            sl, tp = price+sl_distance, price-3.0*av
        order = {"symbol":symbol,"side":signal,"entry":price,"stop_loss":sl,
                 "take_profit":tp,"risk_cash":risk_cash,"units_demo":units,
                 "created_at":datetime.now(timezone.utc).isoformat()}
        engine.positions.append(order)
        engine.last_order = order
        engine.last_message = "SIMULATED DEMO order created; no broker order was sent"
        return {"signal":signal,"message":engine.last_message,"order":order}
    return {"signal":signal,"message":msg,"rsi":rv}

@app.get("/")
def root():
    return {"service":"Robot Scalping M1 API","mode":"DEMO ONLY","docs":"/docs"}

@app.get("/status")
def status():
    return engine.status()

@app.post("/settings")
def set_settings(settings: Settings):
    if not settings.demo_mode:
        raise HTTPException(400, "This starter build is demo-only.")
    if engine.running:
        raise HTTPException(409, "Stop the bot before changing settings.")
    engine.settings = settings
    return engine.status()

@app.post("/bot/start")
def start():
    if not engine.settings.demo_mode:
        raise HTTPException(400, "Live trading is disabled in this build.")
    engine.running = True
    engine.last_message = "Running in simulation mode"
    return engine.status()

@app.post("/bot/stop")
def stop():
    engine.running = False
    engine.last_message = "Stopped by user"
    return engine.status()

@app.post("/market/candles")
def market_candles(req: CandleRequest):
    if len(req.candles) < 25:
        raise HTTPException(400, "Send at least 25 completed M1 candles.")
    return process_candles(req.symbol, req.candles)

@app.post("/demo/tick")
def demo_tick():
    # Synthetic data is only for checking app/backend connectivity, not strategy validation.
    base = engine.last_price or 1.0850
    candles=[]
    price=base
    for i in range(60):
        o=price
        price += random.uniform(-0.00035,0.00035)
        h=max(o,price)+random.uniform(0,0.0001)
        l=min(o,price)-random.uniform(0,0.0001)
        candles.append(Candle(time=str(i),open=o,high=h,low=l,close=price))
    result=process_candles(engine.settings.symbol,candles)
    return {"status":engine.status(),"tick":result}

@app.post("/demo/close")
def demo_close():
    if not engine.positions:
        return {"message":"No simulated position","status":engine.status()}
    # Manual demo close at current mark; P/L intentionally omitted because contract specs are unknown.
    engine.positions.clear()
    engine.last_message="Simulated position manually cleared; P/L not calculated"
    return {"message":engine.last_message,"status":engine.status()}
