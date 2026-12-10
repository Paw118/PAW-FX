package com.mobilescalpingpro.m1

import android.app.Activity
import android.os.Bundle
import android.graphics.*
import android.view.View
import android.widget.*
import okhttp3.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    // Emulator URL only. For a real phone, replace with your secured VPS endpoint (wss://).
    private val WS_URL = "ws://10.0.2.2:8000/ws"
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private lateinit var status: TextView
    private lateinit var signal: TextView
    private lateinit var levels: TextView
    private lateinit var metrics: TextView
    private lateinit var chart: CandleChart
    private val candles = mutableListOf<DoubleArray>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(Color.rgb(10, 16, 26))
        }
        fun text(value: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply { text=value; textSize=size; setTextColor(color); setPadding(4,8,4,8) }

        page.addView(text("MOBILE SCALPING PRO M1", 21f))
        page.addView(text("XAUUSD  •  GOLD  •  M1  •  SIGNAL MONITOR", 13f, Color.LTGRAY))
        status = text("● DISCONNECTED", 13f, Color.YELLOW); page.addView(status)
        signal = text("WAITING FOR SIGNAL", 19f, Color.LTGRAY); page.addView(signal)
        chart = CandleChart(this)
        page.addView(chart, LinearLayout.LayoutParams(-1, 0, 1f))
        levels = text("ENTRY  —     SL  —     TP1  —     TP2  —     TP3  —", 12f)
        page.addView(levels)
        metrics = text("EMA 9/21/50/200  •  RSI —  MACD —  ADX —  ATR —", 12f, Color.LTGRAY)
        page.addView(metrics)
        setContentView(page)
        connect()
    }

    private fun connect() {
        val request = Request.Builder().url(WS_URL).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runOnUiThread { status.text = "● CONNECTED TO SERVER"; status.setTextColor(Color.GREEN) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                runOnUiThread { render(JSONObject(text)) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread { status.text = "● CONNECTION ERROR"; status.setTextColor(Color.RED) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                runOnUiThread { status.text = "● DISCONNECTED"; status.setTextColor(Color.YELLOW) }
        })
    }

    private fun render(data: JSONObject) {
        if (data.optString("status") != "CONNECTED") {
            status.text = data.optString("message", "WAITING FOR MT5")
            return
        }
        val sig = data.optString("signal", "WAIT")
        signal.text = "SIGNAL: $sig"
        signal.setTextColor(when(sig) { "BUY" -> Color.rgb(40,220,130); "SELL" -> Color.rgb(255,80,80); else -> Color.LTGRAY })
        levels.text = "ENTRY ${fmt(data,"entry")}   SL ${fmt(data,"sl")}   TP1 ${fmt(data,"tp1")}   TP2 ${fmt(data,"tp2")}   TP3 ${fmt(data,"tp3")}"
        metrics.text = "EMA 9 ${fmt(data,"ema9")}  21 ${fmt(data,"ema21")}  50 ${fmt(data,"ema50")}  200 ${fmt(data,"ema200")}\nRSI ${fmt(data,"rsi")}  MACD ${fmt(data,"macd")}  ADX ${fmt(data,"adx")}  ATR ${fmt(data,"atr")}"
        candles.clear()
        val arr: JSONArray = data.optJSONArray("bars") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val b = arr.getJSONObject(i)
            candles.add(doubleArrayOf(b.optDouble("o"), b.optDouble("h"), b.optDouble("l"), b.optDouble("c")))
        }
        chart.setBars(candles.toList())
    }
    private fun fmt(o: JSONObject, key: String) =
        if(o.optDouble(key,0.0)==0.0) "—" else String.format("%.2f",o.optDouble(key))

    override fun onDestroy() {
        socket?.close(1000, "app closed")
        client.dispatcher.executorService.shutdown()
        super.onDestroy()
    }
}

class CandleChart(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bars: List<DoubleArray> = emptyList()
    fun setBars(data: List<DoubleArray>) { bars=data; invalidate() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(13,21,33))
        if (bars.isEmpty()) {
            paint.color=Color.LTGRAY; paint.textSize=34f
            canvas.drawText("Waiting for XAUUSD M1 data…", 24f, height/2f, paint)
            return
        }
        val visible=bars.takeLast(55)
        val lo=visible.minOf { it[2] }; val hi=visible.maxOf { it[1] }
        val range=max(hi-lo,0.00001)
        val top=24f; val bottom=height-28f
        val step=width.toFloat()/visible.size
        val scale=(bottom-top)/range
        for ((i,b) in visible.withIndex()) {
            val x=(i+0.5f)*step
            val yH=bottom-((b[1]-lo)*scale).toFloat()
            val yL=bottom-((b[2]-lo)*scale).toFloat()
            val yO=bottom-((b[0]-lo)*scale).toFloat()
            val yC=bottom-((b[3]-lo)*scale).toFloat()
            val up=b[3]>=b[0]
            paint.color=if(up) Color.rgb(40,210,130) else Color.rgb(245,75,85)
            paint.strokeWidth=2f; canvas.drawLine(x,yH,x,yL,paint)
            val bodyTop=min(yO,yC); val bodyBottom=max(yO,yC)
            canvas.drawRect(x-step*0.28f,bodyTop,x+step*0.28f,max(bodyBottom,bodyTop+2f),paint)
        }
    }
}
