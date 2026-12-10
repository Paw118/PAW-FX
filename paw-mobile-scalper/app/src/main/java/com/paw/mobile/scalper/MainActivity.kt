package com.paw.mobile.scalper

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val Bg = Color(0xFF080B12)
private val Panel = Color(0xFF111827)
private val Green = Color(0xFF00E5A0)
private val Purple = Color(0xFF9B7BFF)
private val Muted = Color(0xFF94A3B8)
private val Red = Color(0xFFFF5577)

data class Candle(val time: String, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double = 0.0)
data class Analysis(val ema5: Double, val ema20: Double, val ema50: Double, val rsi: Double, val macd: Double, val signal: Double, val atr: Double, val momentum: Double, val side: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 18)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 18)
        setContent { PawApp { uri -> readCandles(uri) } }
    }

    private fun readCandles(uri: Uri): List<Candle> {
        val stream = contentResolver.openInputStream(uri) ?: return emptyList()
        val lines = BufferedReader(InputStreamReader(stream)).use { it.readLines() }.filter { it.isNotBlank() }
        if (lines.size < 3) return emptyList()
        val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        val first = lines.first().split(delimiter).map { it.trim().lowercase().replace("\"", "") }
        val hasHeader = first.any { it in listOf("open", "high", "low", "close") }
        val header = if (hasHeader) first else listOf("time", "open", "high", "low", "close", "volume")
        fun index(vararg names: String, fallback: Int): Int = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } } ?: fallback
        val oi = index("open", fallback = 1); val hi = index("high", fallback = 2)
        val li = index("low", fallback = 3); val ci = index("close", fallback = 4)
        val ti = index("time", "date", "timestamp", fallback = 0); val vi = index("volume", fallback = 5)
        return lines.drop(if (hasHeader) 1 else 0).mapNotNull { line ->
            val p = line.split(delimiter).map { it.trim().replace("\"", "") }
            fun num(i: Int) = p.getOrNull(i)?.replace(",", ".")?.toDoubleOrNull()
            val o = num(oi); val h = num(hi); val l = num(li); val c = num(ci)
            if (o == null || h == null || l == null || c == null || h < l) null
            else Candle(p.getOrNull(ti).orEmpty(), o, h, l, c, num(vi) ?: 0.0)
        }.takeLast(5000)
    }
}

@Composable
private fun PawApp(loadCsv: (Uri) -> List<Candle>) {
    var candles by remember { mutableStateOf(emptyList<Candle>()) }
    var fileName by remember { mutableStateOf("Belum ada file CSV") }
    var lot by remember { mutableStateOf("0.01") }
    var platform by remember { mutableStateOf("MT5") }
    var timeframe by remember { mutableStateOf("M1") }
    var note by remember { mutableStateOf("Import candle CSV untuk memulai analisis.") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { loadCsv(uri) }.onSuccess {
                candles = it
                fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "CSV terpilih"
                note = if (it.size >= 60) "Data berhasil dimuat. Sinyal dihitung dari candle terakhir." else "Data dimuat, tetapi minimal 60 candle disarankan untuk EMA 50."
            }.onFailure { note = "Gagal membaca CSV: ${it.message}" }
        }
    }
    val a = remember(candles) { analyze(candles) }
    val last = candles.lastOrNull()
    val sl = if (last != null && a != null) a.atr * 1.5 else 0.0
    val tp = sl * 1.5
    val signalColor = when (a?.side) { "BUY" -> Green; "SELL" -> Red; else -> Purple }

    MaterialTheme(colorScheme = darkColorScheme(primary = Green, background = Bg, surface = Panel)) {
        Column(Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PAW", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Text("MOBILE SCALPER PRO", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black)
                    Text("CSV MARKET ANALYZER  •  OFFLINE", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                Box(Modifier.border(1.dp, Green.copy(alpha = .5f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("LOCAL MODE", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("MT4", "MT5").forEach { item ->
                    FilterChip(selected = platform == item, onClick = { platform = item }, label = { Text(item) })
                }
                Spacer(Modifier.weight(1f))
                listOf("M1", "M5", "M15", "H1").forEach { item ->
                    FilterChip(selected = timeframe == item, onClick = { timeframe = item }, label = { Text(item) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("LIVE STATUS", if (candles.isEmpty()) "NO DATA" else "IMPORTED", if (candles.isEmpty()) Purple else Green, Modifier.weight(1f))
                MetricCard("CANDLES", candles.size.toString(), Color.White, Modifier.weight(1f))
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MARKET SIGNAL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(timeframe, color = Purple, fontWeight = FontWeight.Bold)
                    }
                    Text(a?.side ?: "WAIT", color = signalColor, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Text(note, color = Muted, fontSize = 12.sp)
                    if (last != null) Text("Last close  ${fmt(last.close)}", color = Color.White, fontSize = 14.sp)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("PRICE ACTION", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (candles.size >= 2) PriceChart(candles.takeLast(80)) else Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) { Text("Chart akan tampil setelah CSV diimpor", color = Muted, fontSize = 12.sp) }
                }
            }
            Text("INDICATOR MATRIX", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricCard("EMA 5", a?.ema5?.let(::fmt) ?: "--", Green, Modifier.weight(1f))
                MetricCard("EMA 20", a?.ema20?.let(::fmt) ?: "--", Purple, Modifier.weight(1f))
                MetricCard("EMA 50", a?.ema50?.let(::fmt) ?: "--", Color.White, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricCard("RSI 14", a?.rsi?.let { "%.1f".format(it) } ?: "--", Color.White, Modifier.weight(1f))
                MetricCard("MACD", a?.macd?.let(::fmt) ?: "--", Purple, Modifier.weight(1f))
                MetricCard("MOMENTUM", a?.momentum?.let(::fmt) ?: "--", Green, Modifier.weight(1f))
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("RISK PLANNER  •  ESTIMASI", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Lot size", color = Color.White, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = lot, onValueChange = { lot = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) }, modifier = Modifier.width(110.dp), singleLine = true)
                    }
                    ValueRow("Stop loss distance", if (sl > 0) fmt(sl) else "--")
                    ValueRow("Take profit distance", if (tp > 0) fmt(tp) else "--")
                    Text("SL = 1.5 × ATR(14), TP = 1.5R. Ini jarak harga indikatif, bukan order.", color = Muted, fontSize = 10.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { picker.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel")) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Bg)) { Text("IMPORT CSV", fontWeight = FontWeight.Black) }
                OutlinedButton(onClick = { candles = emptyList(); fileName = "Belum ada file CSV"; note = "Data lokal dihapus dari tampilan." }) { Text("CLEAR") }
            }
            Text(fileName, color = Muted, fontSize = 10.sp)
            Text("Tidak ada koneksi internet, EA, bridge, API, atau eksekusi transaksi. Profit/drawdown akun broker tidak tersedia dalam mode offline.", color = Muted, fontSize = 10.sp)
            Text("PAW MOBILE SCALPER PRO  •  v1.0.0", color = Purple, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(value, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row { Text(label, color = Muted, modifier = Modifier.weight(1f), fontSize = 12.sp); Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
}

@Composable
private fun PriceChart(data: List<Candle>) {
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val lo = data.minOf { it.low }; val hi = data.maxOf { it.high }; val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val step = size.width / max(1, data.size - 1)
        val path = Path()
        data.forEachIndexed { i, c ->
            val x = i * step
            val y = size.height - (((c.close - lo) / span).toFloat() * size.height)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Green, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        for (i in 1..3) drawLine(Muted.copy(alpha = .13f), Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4), 1.dp.toPx())
    }
}

private fun analyze(data: List<Candle>): Analysis? {
    if (data.size < 50) return null
    val closes = data.map { it.close }
    fun ema(period: Int): List<Double> {
        val k = 2.0 / (period + 1)
        val out = MutableList(closes.size) { closes.first() }
        for (i in 1 until closes.size) out[i] = closes[i] * k + out[i - 1] * (1 - k)
        return out
    }
    val e5 = ema(5); val e20 = ema(20); val e50 = ema(50)
    val gains = mutableListOf<Double>(); val losses = mutableListOf<Double>()
    for (i in max(1, data.size - 14) until data.size) {
        val d = closes[i] - closes[i - 1]; gains += max(0.0, d); losses += max(0.0, -d)
    }
    val avgGain = gains.average(); val avgLoss = losses.average()
    val rsi = if (avgLoss == 0.0) 100.0 else 100 - 100 / (1 + avgGain / avgLoss)
    val e12 = ema(12); val e26 = ema(26); val macdSeries = closes.indices.map { e12[it] - e26[it] }
    val macdSignal = mutableListOf<Double>()
    val kSignal = 2.0 / 10.0
    macdSeries.forEachIndexed { i, value ->
        macdSignal += if (i == 0) value else value * kSignal + macdSignal[i - 1] * (1 - kSignal)
    }
    val signal = macdSignal.last()
    val atrValues = data.indices.drop(1).takeLast(14).map { i ->
        max(data[i].high - data[i].low, max(abs(data[i].high - data[i - 1].close), abs(data[i].low - data[i - 1].close)))
    }
    val atr = atrValues.average()
    val momentum = closes.last() - closes[max(0, closes.lastIndex - 10)]
    val side = when {
        e5.last() > e20.last() && e20.last() > e50.last() && rsi >= 52 && macdSeries.last() > 0 -> "BUY"
        e5.last() < e20.last() && e20.last() < e50.last() && rsi <= 48 && macdSeries.last() < 0 -> "SELL"
        else -> "WAIT"
    }
    return Analysis(e5.last(), e20.last(), e50.last(), rsi, macdSeries.last(), signal, atr, momentum, side)
}

private fun fmt(v: Double): String = if (v == 0.0) "0" else String.format("%,.5f", v)
