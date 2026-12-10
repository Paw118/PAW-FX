package com.pawfx.scalper

import android.os.Bundle
import android.provider.Settings
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Bg = Color(0xFF0D1112)
private val Panel = Color(0xFF10191A)
private val Panel2 = Color(0xFF07110F)
private val Neon = Color(0xFF1FD184)
private val Purple = Color(0xFFB64CFF)
private val Cyan = Color(0xFF22C7F2)
private val Muted = Color(0xFF9AA6A8)
private val client = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .callTimeout(10, TimeUnit.SECONDS)
    .build()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PawFxScreen() }
    }
}

private fun apiCall(base: String, token: String, path: String, payload: JSONObject? = null): JSONObject {
    val builder = Request.Builder()
        .url(base.trimEnd('/') + path)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
    if (payload != null) builder.post(payload.toString().toRequestBody("application/json".toMediaType()))
    else builder.get()
    client.newCall(builder.build()).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: ${body.take(180)}")
        return JSONObject(body)
    }
}

@Composable
fun PawFxScreen() {
    var platform by remember { mutableStateOf("MT5") }
    var terminalId by remember { mutableStateOf("PAWFX-MT5-01") }
    var bridgeUrl by remember { mutableStateOf(BuildConfig.BRIDGE_BASE_URL) }
    var token by remember { mutableStateOf("") }
    var licenseKey by remember { mutableStateOf("") }
    var buyerEmail by remember { mutableStateOf("") }
    var orderId by remember { mutableStateOf("") }
    val context = LocalContext.current
    var showToken by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Masukkan HTTPS Bridge URL dan API Token untuk menghubungkan terminal.") }
    var busy by remember { mutableStateOf(false) }
    var terminal by remember { mutableStateOf(JSONObject()) }
    var risk by remember { mutableStateOf(JSONObject()) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    var tab by remember { mutableStateOf("Dashboard") }
    var showSymbols by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun command(name: String) {
        if (!bridgeUrl.startsWith("https://") || token.isBlank()) {
            message = "Gunakan HTTPS Bridge URL yang aktif dan isi API Token."
            return
        }
        busy = true
        scope.launch {
            message = withContext(Dispatchers.IO) {
                try {
                    val body = JSONObject().put("terminalId", terminalId).put("command", name)
                    val result = apiCall(bridgeUrl, token, "/api/command", body)
                    "Perintah $name masuk antrean (ID ${result.optInt("commandId")})."
                } catch (e: Exception) { "Gagal: ${e.message}" }
            }
            busy = false
        }
    }

    LaunchedEffect(bridgeUrl, token, terminalId) {
        if (token.isNotBlank() && bridgeUrl.startsWith("https://")) {
            while (true) {
                try {
                    val pair = withContext(Dispatchers.IO) {
                        val s = apiCall(bridgeUrl, token, "/api/status")
                        val e = apiCall(bridgeUrl, token, "/api/events?terminalId=$terminalId")
                        s to e
                    }
                    val terminals = pair.first.optJSONArray("terminals") ?: JSONArray()
                    var selected = JSONObject()
                    for (i in 0 until terminals.length()) {
                        val item = terminals.optJSONObject(i) ?: continue
                        if (item.optString("terminalId") == terminalId) { selected = item; break }
                    }
                    terminal = selected
                    risk = selected.optJSONObject("risk") ?: JSONObject()
                    val eventArray = pair.second.optJSONArray("events") ?: JSONArray()
                    logs = (0 until minOf(eventArray.length(), 8)).mapNotNull { i ->
                        val item = eventArray.optJSONObject(i) ?: return@mapNotNull null
                        "${item.optString("created_at")}  ${item.optJSONObject("event")?.toString()?.take(110) ?: "Event"}"
                    }
                    message = if (selected.length() == 0) "Terminal belum mengirim heartbeat."
                        else if (selected.optBoolean("online")) "Terminal online • data diperbarui"
                        else "Terminal offline • heartbeat terlambat"
                } catch (e: Exception) {
                    message = "Belum terhubung: ${e.message}"
                }
                delay(5000)
            }
        }
    }

    val status = terminal.optJSONObject("status") ?: JSONObject()
    val online = terminal.optBoolean("online")
    val locked = risk.optBoolean("locked") || status.optBoolean("riskLocked")

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Neon, secondary = Cyan,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Neon, CircleShape))
                Spacer(Modifier.width(9.dp))
                Text("PAW FX MOBILE SCALPER", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("●  ◉  ▰", color = Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))

            // Hero artwork panel: vector-like robot badge built from native Compose shapes/text.
            Box(
                Modifier.fillMaxWidth().height(300.dp)
                    .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = Neon)
                    .border(1.5.dp, Neon, RoundedCornerShape(24.dp))
                    .background(Panel2, RoundedCornerShape(24.dp)).padding(14.dp)
            ) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✦  PAW FX  ✦", color = Neon, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.size(150.dp).border(3.dp, Neon.copy(alpha = 0.8f), CircleShape)
                            .background(Color(0xFF10241D), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("🐾", fontSize = 78.sp)
                    }
                    Text("PAW FX", color = Color.White, fontSize = 35.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("MOBILE SCALPER v0.3", color = Neon, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text("MT4 / MT5 LIVE CONTROL", color = Muted, fontSize = 12.sp, letterSpacing = 1.5.sp)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (online) "● ONLINE" else "● READY", color = if (online) Neon else Neon, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.weight(1f))
                        Surface(color = Color(0xFF111820), shape = RoundedCornerShape(30.dp)) {
                            Text("powered by pawfxmobile", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Neon, fontSize = 10.sp)
                        }
                    }
                }
                Text("✧        ✧       ✧", Modifier.align(Alignment.TopCenter).padding(top = 45.dp), color = Purple.copy(alpha = 0.75f))
            }

            Spacer(Modifier.height(14.dp))
            if (tab == "Bot") {
                Card(
                    Modifier.fillMaxWidth().border(1.dp, Neon.copy(alpha = 0.8f), RoundedCornerShape(24.dp)),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth().background(Color(0xFF182326), RoundedCornerShape(30.dp)).padding(4.dp)) {
                            listOf("MT4", "MT5").forEach { p ->
                                Box(
                                    Modifier.weight(1f).background(if (platform == p) Neon else Color.Transparent, RoundedCornerShape(28.dp))
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(p, color = if (platform == p) Color(0xFF07110D) else Muted, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.fillMaxWidth().wrapContentWidth())
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("MT4", "MT5").forEach { p ->
                                TextButton(onClick = {
                                    platform = p
                                    terminalId = if (p == "MT4") "PAWFX-MT4-01" else "PAWFX-MT5-01"
                                }) { Text("Select $p", color = if (platform == p) Neon else Muted, fontSize = 10.sp) }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                            OutlinedButton(onClick = { command("STOP") }, shape = RoundedCornerShape(18.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Muted)) { Text("■  STOP", color = Color.White, fontSize = 11.sp) }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Button(
                                    onClick = { command("START") }, enabled = !busy && !locked,
                                    modifier = Modifier.size(154.dp).shadow(14.dp, CircleShape, ambientColor = Purple)
                                        .border(3.dp, Purple, CircleShape),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF075B36), contentColor = Neon)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("▶", fontSize = 36.sp)
                                        Text(if (busy) "WAIT" else "START", fontSize = 21.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                            OutlinedButton(onClick = { showSymbols = true }, shape = RoundedCornerShape(18.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Muted)) { Text("☷  SYMBOLS", color = Color.White, fontSize = 11.sp) }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { showLogs = true }, shape = RoundedCornerShape(28.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Muted)) { Text("☷  LOGS", color = Color.White, fontWeight = FontWeight.Bold) }
                        Text("Terminal ID: $terminalId", color = Muted, fontSize = 10.sp)
                        Text(message, color = if (online) Neon else Muted, fontSize = 10.sp, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("PAW FX  •  YOUR TRADING ROBOT", color = Neon, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Text("YOUR TRADING ROBOT. NOW ON ANDROID.", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("PAW FX Mobile Scalper memberi kendali atas robot trading MT4/MT5 dari Android. Hubungkan Bridge HTTPS untuk memantau terminal dan mengirim perintah.", color = Color.LightGray, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Metric("BALANCE", status.optDouble("balance", 0.0))
                            Metric("EQUITY", status.optDouble("equity", 0.0))
                            Metric("POSITIONS", status.optDouble("positions", 0.0))
                        }
                        Text("EA: ${if (status.optBoolean("armed")) "ARMED" else "STOPPED"} • AUTO: ${if (status.optBoolean("auto")) "ON" else "OFF"}", color = Muted, fontSize = 11.sp)
                        Text("Daily P/L: ${risk.optDouble("dailyPnlPct", 0.0)}% • Drawdown: ${risk.optDouble("drawdownPct", 0.0)}%", color = Muted, fontSize = 11.sp)
                        Text("Limit harian: ${risk.optDouble("dailyLossLimitPct", 3.0)}% • Max DD: ${risk.optDouble("maxDrawdownPct", 10.0)}%", color = Muted, fontSize = 10.sp)
                        if (locked) Text("RISK LOCKED: ${risk.optString("reason", "EA risk guard")}", color = Color(0xFFFF7777), fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { command("AUTO_ON") }, enabled = !busy && !locked, modifier = Modifier.weight(1f)) { Text("AUTO ON", color = Neon) }
                    OutlinedButton(onClick = { command("AUTO_OFF") }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("AUTO OFF", color = Muted) }
                    OutlinedButton(onClick = { command("EMERGENCY_STOP") }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("E-STOP", color = Color(0xFFFF6666)) }
                }
                OutlinedButton(onClick = { command("CLOSE_ALL") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("CLOSE EA POSITIONS", color = Color(0xFFFFC46B))
                }
            } else if (tab == "Dashboard") {
                StatusPanel(online, status, risk, locked)
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("API TOKEN", color = Neon, fontWeight = FontWeight.Bold)
                        OutlinedTextField(bridgeUrl, { bridgeUrl = it.trim() }, label = { Text("Bridge URL (HTTPS)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = { Text("API TOKEN") },
                            singleLine = true,
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { showToken = !showToken }) {
                                    Text(if (showToken) "HIDE" else "SHOW", color = Neon, fontSize = 10.sp)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (!bridgeUrl.startsWith("https://") || token.isBlank()) {
                                    message = "Masukkan HTTPS Bridge URL dan API Token."
                                } else {
                                    busy = true
                                    scope.launch {
                                        message = withContext(Dispatchers.IO) {
                                            try {
                                                val result = apiCall(bridgeUrl, token, "/api/status")
                                                "LOGIN BERHASIL • Bridge terautentikasi. ${result.optJSONArray("terminals")?.length() ?: 0} terminal terdaftar."
                                            } catch (e: Exception) {
                                                token = ""
                                                "LOGIN GAGAL: ${e.message}"
                                            }
                                        }
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = Color(0xFF07110D))
                        ) {
                            Text(if (busy) "CONNECTING..." else "LOGIN", fontWeight = FontWeight.Black)
                        }
                        OutlinedButton(
                            onClick = { token = ""; terminal = JSONObject(); risk = JSONObject(); message = "Logout berhasil. Token dihapus dari memori aplikasi." },
                            enabled = token.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("LOGOUT", color = Muted) }
                        Text("Token hanya digunakan saat aplikasi berjalan dan tidak ditanam ke APK.", color = Muted, fontSize = 10.sp)
                        OutlinedTextField(licenseKey, { licenseKey = it.uppercase() }, label = { Text("LICENSE KEY LIFETIME") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            if (licenseKey.isBlank() || !bridgeUrl.startsWith("https://")) {
                                message = "Masukkan License Key dan HTTPS Bridge URL."
                            } else {
                                busy = true
                                scope.launch {
                                    message = withContext(Dispatchers.IO) {
                                        try {
                                            val device = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                                                ?: throw IllegalStateException("Device ID tidak tersedia")
                                            val body = JSONObject().put("licenseKey", licenseKey).put("deviceId", device)
                                            val result = apiCall(bridgeUrl, "", "/api/license/activate", body)
                                            token = result.getString("accessToken")
                                            "Lisensi Lifetime aktif untuk perangkat ini."
                                        } catch (e: Exception) { "Aktivasi gagal: " + e.message }
                                    }
                                    busy = false
                                }
                            }
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("AKTIFKAN LISENSI") }
                        OutlinedTextField(buyerEmail, { buyerEmail = it }, label = { Text("EMAIL PEMBELIAN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = {
                            if (buyerEmail.isBlank() || !bridgeUrl.startsWith("https://")) {
                                message = "Masukkan email dan HTTPS Bridge URL."
                            } else {
                                busy = true
                                scope.launch {
                                    message = withContext(Dispatchers.IO) {
                                        try {
                                            val body = JSONObject().put("email", buyerEmail)
                                            val result = apiCall(bridgeUrl, "", "/api/store/checkout", body)
                                            withContext(Dispatchers.Main) {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.getString("redirectUrl"))))
                                            }
                                            "Pembayaran dibuka. Simpan Order ID: " + result.getString("orderId")
                                        } catch (e: Exception) { "Checkout gagal: " + e.message }
                                    }
                                    busy = false
                                }
                            }
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("BELI LIFETIME • MIDTRANS") }
                        Text(if (token.isNotBlank()) "Lisensi aktif • akses hanya untuk perangkat ini" else "Beli sekali, aktif permanen pada satu HP.", color = Muted, fontSize = 10.sp)
                        OutlinedTextField(orderId, { orderId = it }, label = { Text("ORDER ID PEMBAYARAN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = {
                            if (orderId.isBlank()) message = "Masukkan Order ID dari transaksi Midtrans."
                            else {
                                busy = true
                                scope.launch {
                                    message = withContext(Dispatchers.IO) {
                                        try {
                                            val result = apiCall(bridgeUrl, "", "/api/store/order/$orderId")
                                            val key = result.optString("licenseKey", "")
                                            if (key.isBlank()) "Pembayaran belum terverifikasi. Coba lagi setelah status settlement."
                                            else { licenseKey = key; "License Key berhasil diambil. Aktifkan lisensi pada perangkat ini." }
                                        } catch (e: Exception) { "Gagal mengambil lisensi: " + e.message }
                                    }
                                    busy = false
                                }
                            }
                        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("AMBIL LICENSE KEY") }
                    }
                }
            } else if (tab == "History") {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("TRADE HISTORY / SYSTEM LOG", color = Neon, fontWeight = FontWeight.Bold)
                        Text(message, color = Muted, fontSize = 11.sp)
                        logs.forEach { Text(it, color = Color.LightGray, fontSize = 10.sp) }
                    }
                }
            } else {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("SETTINGS", color = Neon, fontWeight = FontWeight.Bold)
                        OutlinedTextField(bridgeUrl, { bridgeUrl = it }, label = { Text("HTTPS Bridge URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Akses API diberikan otomatis setelah License Key berhasil diaktifkan.", color = Muted, fontSize = 11.sp)
                        Text("Terminal ID: $terminalId", color = Muted, fontSize = 11.sp)
                        Text("Keamanan: token akses tidak ditampilkan dan hanya disimpan sementara di memori aplikasi.", color = Muted, fontSize = 10.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().background(Color(0xFF101719), RoundedCornerShape(18.dp)).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Dashboard", "Bot", "History", "Settings").forEach { item ->
                    TextButton(onClick = { tab = item }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(when(item) { "Dashboard" -> "▦"; "Bot" -> "♟"; "History" -> "◷"; else -> "⚙" },
                                color = if (tab == item) Neon else Muted, fontSize = 21.sp)
                            Text(item, color = if (tab == item) Neon else Muted, fontSize = 10.sp, fontWeight = if (tab == item) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Demo testing required • Do not embed permanent shared tokens in APK", color = Muted, fontSize = 9.sp)
        }

        if (showSymbols) {
            AlertDialog(onDismissRequest = { showSymbols = false },
                title = { Text("SYMBOLS", color = Neon) },
                text = { Text("Pemilihan simbol dilakukan pada chart/terminal MT4 atau MT5. Bridge v0.3 saat ini belum menyediakan API untuk mengganti simbol dari aplikasi.", color = Color.White) },
                confirmButton = { TextButton(onClick = { showSymbols = false }) { Text("OK", color = Neon) } },
                containerColor = Panel)
        }
        if (showLogs) {
            AlertDialog(onDismissRequest = { showLogs = false },
                title = { Text("SYSTEM LOGS", color = Neon) },
                text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(message, color = Muted, fontSize = 11.sp)
                    logs.forEach { Text(it, color = Color.White, fontSize = 10.sp) }
                } },
                confirmButton = { TextButton(onClick = { showLogs = false }) { Text("CLOSE", color = Neon) } },
                containerColor = Panel)
        }
    }
}

@Composable
private fun StatusPanel(online: Boolean, status: JSONObject, risk: JSONObject, locked: Boolean) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("TERMINAL STATUS", color = Neon, fontWeight = FontWeight.Bold)
                Text(if (online) "ONLINE" else "OFFLINE", color = if (online) Neon else Color(0xFFFF6666), fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("BALANCE", status.optDouble("balance", 0.0))
                Metric("EQUITY", status.optDouble("equity", 0.0))
                Metric("POSITIONS", status.optDouble("positions", 0.0))
            }
            Text("EA: ${if (status.optBoolean("armed")) "ARMED" else "STOPPED"} • AUTO: ${if (status.optBoolean("auto")) "ON" else "OFF"}", color = Muted, fontSize = 11.sp)
            Text("Daily P/L: ${risk.optDouble("dailyPnlPct", 0.0)}% • Drawdown: ${risk.optDouble("drawdownPct", 0.0)}%", color = Muted, fontSize = 11.sp)
            Text("Limit harian: ${risk.optDouble("dailyLossLimitPct", 3.0)}% • Max DD: ${risk.optDouble("maxDrawdownPct", 10.0)}%", color = Muted, fontSize = 10.sp)
            if (locked) Text("RISK LOCKED", color = Color(0xFFFF6666), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Metric(label: String, value: Double) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Muted, fontSize = 9.sp)
        Text(if (label == "POSITIONS") value.toInt().toString() else String.format("%.2f", value),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
