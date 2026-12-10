package com.mobilescalpingpro.m1

import android.app.Activity
import android.os.Bundle
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    private val WS_URL = "ws://10.0.2.2:8000/ws" // Emulator only. Real phones need a reachable secure wss:// server.
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var levels: TextView
    private lateinit var metrics: TextView
    private lateinit var chart: CandleChart
    private lateinit var startButton: TextView
    private lateinit var autoTrade: Switch
    private lateinit var logText: TextView
    private val candles = mutableListOf<DoubleArray>()
    private var selectedPlatform = "MT5"
    private var monitoring = false
    private val green = Color.rgb(0, 230, 118)
    private val bg = Color.rgb(7, 12, 20)
    private val card = Color.rgb(19, 29, 42)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 20)
            setBackgroundColor(bg)
        }
        fun txt(value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(3, 5, 3, 5)
            }
        fun panel(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 12, 14, 12)
            background = GradientDrawable().apply {
                setColor(card)
                cornerRadius = 22f
                setStroke(1, Color.rgb(35, 85, 75))
            }
        }
        fun button(value: String, color: Int = green, textColor: Int = Color.BLACK): TextView =
            txt(value, 14f, textColor, true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = 18f
                }
                setPadding(14, 12, 14, 12)
            }

        page.addView(txt("PAW FX  |  AI TRADING ROBOT", 21f, green, true))
        page.addView(txt("XAUUSD ONLY  •  GOLD  •  M1", 12f, Color.LTGRAY))
        status = txt("● CONNECTING TO SERVER…", 12f, Color.YELLOW, true)
        page.addView(status)

        val hero = panel()
        hero.addView(txt("◈  PAW FX AI CORE  ◈", 17f, green, true))
        hero.addView(txt("       ╔══════════════════╗\n       ║     ◉  AI  ◉      ║\n       ║   CYBER ROBOT     ║\n       ╚══════════════════╝", 20f, Color.rgb(120, 255, 190), true))
        hero.addView(txt("● READY                         POWERED BY PAW FX", 11f, green, true))
        page.addView(hero)

        val platforms = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val mt4 = button("MT4", Color.rgb(35, 48, 61), Color.WHITE)
        val mt5 = button("MT5  ✓", green, Color.BLACK)
        platforms.addView(mt4, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(3, 12, 5, 8) })
        platforms.addView(mt5, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(5, 12, 3, 8) })
        mt4.setOnClickListener {
            selectedPlatform = "MT4"
            mt4.text = "MT4  ✓"; mt4.setTextColor(Color.BLACK); mt4.background = greenDrawable()
            mt5.text = "MT5"; mt5.setTextColor(Color.WHITE); mt5.background = darkDrawable()
            logText.text = "Selected MT4. Trading connection is not configured yet."
        }
        mt5.setOnClickListener {
            selectedPlatform = "MT5"
            mt5.text = "MT5  ✓"; mt5.setTextColor(Color.BLACK); mt5.background = greenDrawable()
            mt4.text = "MT4"; mt4.setTextColor(Color.WHITE); mt4.background = darkDrawable()
            logText.text = "Selected MT5. Trading connection is not configured yet."
        }
        page.addView(platforms)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val remove = button("✕ REMOVE", Color.rgb(48, 35, 48), Color.rgb(255, 130, 150))
        startButton = button("▶  START", Color.rgb(0, 230, 118), Color.BLACK)
        val symbols = button("⌁ SYMBOLS", Color.rgb(35, 48, 61), Color.WHITE)
        actions.addView(remove, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(2, 8, 4, 8) })
        actions.addView(startButton, LinearLayout.LayoutParams(0, -2, 1.25f).apply { setMargins(4, 8, 4, 8) })
        actions.addView(symbols, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4, 8, 2, 8) })
        page.addView(actions)
        startButton.setOnClickListener {
            monitoring = !monitoring
            startButton.text = if (monitoring) "Ⅱ  STOP" else "▶  START"
            status.text = if (monitoring) "● SIGNAL MONITOR ACTIVE" else "● MONITOR PAUSED"
            status.setTextColor(if (monitoring) green else Color.YELLOW)
            logText.text = if (monitoring) "Signal monitoring started. No orders are sent." else "Signal monitoring paused."
        }
        remove.setOnClickListener {
            candles.clear()
            chart.setBars(emptyList())
            signal.text = "WAITING FOR SIGNAL"
            logText.text = "Chart display cleared."
        }
        symbols.setOnClickListener {
            logText.text = "Available symbol: XAUUSD (Gold) • Timeframe: M1"
        }

        val logsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logsButton = button("☷  LOGS", Color.rgb(35, 48, 61), Color.WHITE)
        logsRow.addView(logsButton, LinearLayout.LayoutParams(-2, -2))
        logsButton.setOnClickListener { logText.visibility = if (logText.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        page.addView(logsRow)
        logText = txt("Waiting for connection…", 11f, Color.LTGRAY)
        page.addView(logText)

        val chartPanel = panel()
        chartPanel.addView(txt("PAW FX TRADING SUITE", 17f, green, true))
        chartPanel.addView(txt("YOUR TRADING ROBOT. NOW ON ANDROID.", 11f, Color.LTGRAY, true))
        signal = txt("WAITING FOR SIGNAL", 16f, Color.LTGRAY, true)
        chartPanel.addView(signal)
        chart = CandleChart(this)
        chartPanel.addView(chart, LinearLayout.LayoutParams(-1, 330))
        levels = txt("ENTRY —    SL —    TP1 —    TP2 —    TP3 —", 11f)
        chartPanel.addView(levels)
        metrics = txt("EMA 9/21/50/200 • RSI — • MACD — • ADX — • ATR —", 11f, Color.LTGRAY)
        chartPanel.addView(metrics)
        page.addView(chartPanel)

        autoTrade = Switch(this).apply {
            text = "AUTO-TRADE: OFF"
            setTextColor(Color.WHITE)
            isChecked = false
            setOnCheckedChangeListener { _, checked ->
                text = if (checked) "AUTO-TRADE: ON (UI ONLY)" else "AUTO-TRADE: OFF"
                logText.text = if (checked) "Display toggle only. Automated order execution is not connected." else "Auto-trade display toggle off."
            }
        }
        page.addView(autoTrade)
        page.addView(txt("AUTOMATED SCALPER • LOW LATENCY", 11f, green, true))
        page.addView(txt("Telemetry  ▰▰▰▱▱     XAUUSD / M1     PAW FX", 10f, Color.LTGRAY))

        scroll.addView(page)
        setContentView(scroll)
        connect()
    }

    private fun greenDrawable() = GradientDrawable().apply { setColor(green); cornerRadius = 18f }
    private fun darkDrawable() = GradientDrawable().apply { setColor(Color.rgb(35, 48, 61)); cornerRadius = 18f }

    private fun connect() {
        val request = Request.Builder().url(WS_URL).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runOnUiThread { status.text = "● CONNECTED TO DATA SERVER"; status.setTextColor(green) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                runOnUiThread { render(JSONObject(text)) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread { status.text = "● SERVER NOT CONNECTED"; status.setTextColor(Color.YELLOW); logText.text = "Connection unavailable: " + (t.message ?: "unknown error") }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                runOnUiThread { status.text = "● DISCONNECTED"; status.setTextColor(Color.YELLOW) }
            }
        })
    }

    private fun render(data: JSONObject) {
        if (data.optString("status") != "CONNECTED") {
            status.text = data.optString("message", "WAITING FOR MT5")
            return
        }
        val sig = data.optString("signal", "WAIT")
        signal.text = "SIGNAL: " + sig
        signal.setTextColor(when (sig) {
            "BUY" -> green
            "SELL" -> Color.rgb(255, 80, 90)
            else -> Color.LTGRAY
        })
        levels.text = "ENTRY " + fmt(data, "entry") + "   SL " + fmt(data, "sl") +
            "   TP1 " + fmt(data, "tp1") + "   TP2 " + fmt(data, "tp2") + "   TP3 " + fmt(data, "tp3")
        metrics.text = "EMA 9 " + fmt(data, "ema9") + " 21 " + fmt(data, "ema21") +
            " 50 " + fmt(data, "ema50") + " 200 " + fmt(data, "ema200") +
            "\nRSI " + fmt(data, "rsi") + " MACD " + fmt(data, "macd") +
            " ADX " + fmt(data, "adx") + " ATR " + fmt(data, "atr")
        candles.clear()
        val arr: JSONArray = data.optJSONArray("bars") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val b = arr.getJSONObject(i)
            candles.add(doubleArrayOf(b.optDouble("o"), b.optDouble("h"), b.optDouble("l"), b.optDouble("c")))
        }
        chart.setBars(candles.toList())
    }

    private fun fmt(o: JSONObject, key: String): String =
        if (o.optDouble(key, 0.0) == 0.0) "—" else String.format("%.2f", o.optDouble(key))

    override fun onDestroy() {
        socket?.close(1000, "app closed")
        client.dispatcher.executorService.shutdown()
        super.onDestroy()
    }
}

class CandleChart(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bars: List<DoubleArray> = emptyList()
    fun setBars(data: List<DoubleArray>) { bars = data; invalidate() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(13, 21, 33))
        if (bars.isEmpty()) {
            paint.color = Color.LTGRAY
            paint.textSize = 30f
            canvas.drawText("Waiting for XAUUSD M1 data…", 20f, height / 2f, paint)
            return
        }
        val visible = bars.takeLast(55)
        val lo = visible.minOf { it[2] }
        val hi = visible.maxOf { it[1] }
        val range = max(hi - lo, 0.00001)
        val top = 24f
        val bottom = height - 28f
        val step = width.toFloat() / visible.size
        val scale = (bottom - top) / range
        for ((i, b) in visible.withIndex()) {
            val x = (i + 0.5f) * step
            val yH = bottom - ((b[1] - lo) * scale).toFloat()
            val yL = bottom - ((b[2] - lo) * scale).toFloat()
            val yO = bottom - ((b[0] - lo) * scale).toFloat()
            val yC = bottom - ((b[3] - lo) * scale).toFloat()
            paint.color = if (b[3] >= b[0]) Color.rgb(40, 210, 130) else Color.rgb(245, 75, 85)
            paint.strokeWidth = 2f
            canvas.drawLine(x, yH, x, yL, paint)
            val bodyTop = min(yO, yC)
            val bodyBottom = max(yO, yC)
            canvas.drawRect(x - step * 0.28f, bodyTop, x + step * 0.28f, max(bodyBottom, bodyTop + 2f), paint)
        }
    }
}
