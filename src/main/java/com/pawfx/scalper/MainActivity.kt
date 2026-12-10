package com.pawfx.scalper

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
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

private val Bg = Color(0xFF070B0A)
private val Panel = Color(0xFF111B17)
private val Neon = Color(0xFF00E676)
private val Cyan = Color(0xFF36D9FF)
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

private fun apiCall(base: String, token: String, path: String, payload: JSONObject? = null, deviceId: String = ""): JSONObject {
    val builder = Request.Builder()
        .url(base.trimEnd('/') + path)
        .header("Accept", "application/json")
    if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
    if (deviceId.isNotBlank()) builder.header("X-Device-ID", deviceId)
    if (payload != null) {
        builder.post(payload.toString().toRequestBody("application/json".toMediaType()))
    } else builder.get()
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
    val context = LocalContext.current
    val deviceId = remember { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown-device" }
    var licenseKey by remember { mutableStateOf("") }
    var accessToken by remember { mutableStateOf(context.getSharedPreferences("pawfx", MODE_PRIVATE).getString("license_access_token", "") ?: "") }
    var message by remember { mutableStateOf("Masukkan token dan alamat bridge untuk menghubungkan terminal.") }
    var busy by remember { mutableStateOf(false) }
    var terminal by remember { mutableStateOf(JSONObject()) }
    var risk by remember { mutableStateOf(JSONObject()) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    val scope = rememberCoroutineScope()

    fun command(name: String) {
        if (token.isBlank() || bridgeUrl.startsWith("https://YOUR-")) {
            message = "Isi Bridge URL dan API token terlebih dahulu."
            return
        }
        busy = true
        scope.launch {
            message = withContext(Dispatchers.IO) {
                try {
                    val body = JSONObject().put("terminalId", terminalId).put("command", name)
                    val result = apiCall(bridgeUrl, accessToken, "/api/command", body, deviceId)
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
                        "${item.optString("created_at")}  ${item.optJSONObject("event")?.toString()?.take(120) ?: "Event"}"
                    }
                    message = if (selected.length() == 0) "Terminal belum mengirim heartbeat." else
                        if (selected.optBoolean("online")) "Terminal online • data diperbarui" else "Terminal offline • heartbeat terlambat"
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
            Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("PAW FX", color = Neon, fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("MOBILE SCALPER v0.3", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text("MT4 / MT5 LIVE CONTROL", color = Color.LightGray, letterSpacing = 2.sp, fontSize = 10.sp)
            Spacer(Modifier.height(16.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("EMA 5/20  •  RSI 14  •  ATR 14", color = Cyan, fontSize = 12.sp)
                    Text("0.5% RISK / TRADE", color = Neon, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text("SL 1.5 × ATR  •  TP 1.5R", color = Color.LightGray, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("CONNECTION", color = Neon, fontWeight = FontWeight.Bold)
                    OutlinedTextField(bridgeUrl, { bridgeUrl = it }, label = { Text("HTTPS Bridge URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(licenseKey, { licenseKey = it.trim() }, label = { Text("PAW FX License Key") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        if (licenseKey.isBlank() || !bridgeUrl.startsWith("https://")) {
                            message = "Masukkan License Key dan HTTPS Bridge URL."
                        } else {
                            busy = true
                            scope.launch {
                                message = withContext(Dispatchers.IO) {
                                    try {
                                        val payload = JSONObject().put("licenseKey", licenseKey).put("deviceId", deviceId)
                                        val result = apiCall(bridgeUrl, "", "/api/license/activate", payload, deviceId)
                                        val issued = result.getString("accessToken")
                                        context.getSharedPreferences("pawfx", MODE_PRIVATE).edit()
                                            .putString("license_access_token", issued).apply()
                                        accessToken = issued
                                        "Lisensi aktif • Paket ${result.optString("plan")} • Terikat ke 1 HP."
                                    } catch (e: Exception) { "Aktivasi gagal: ${e.message}" }
                                }
                                busy = false
                            }
                        }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (accessToken.isBlank()) "AKTIFKAN LISENSI" else "LISENSI TERSAMBUNG")
                    }
                    if (accessToken.isNotBlank()) Text("Perangkat ini terdaftar untuk lisensi PAW FX.", color = Neon, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("MT4", "MT5").forEach { p ->
                            Button(onClick = {
                                platform = p
                                terminalId = if (p == "MT4") "PAWFX-MT4-01" else "PAWFX-MT5-01"
                            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(
                                containerColor = if (platform == p) Neon else Color(0xFF26352E),
                                contentColor = if (platform == p) Color.Black else Color.White
                            )) { Text(p, fontWeight = FontWeight.Bold) }
                        }
                    }
                    Text("Terminal ID: $terminalId", color = Color.LightGray, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("TERMINAL STATUS", color = Neon, fontWeight = FontWeight.Bold)
                        Text(if (online) "ONLINE" else "OFFLINE", color = if (online) Neon else Color(0xFFFF7777), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("BALANCE", status.optDouble("balance", 0.0))
                        Metric("EQUITY", status.optDouble("equity", 0.0))
                        Metric("POSITIONS", status.optDouble("positions", 0.0))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("EA: ${if (status.optBoolean("armed")) "ARMED" else "STOPPED"}  •  AUTO: ${if (status.optBoolean("auto")) "ON" else "OFF"}",
                        color = Color.LightGray, fontSize = 12.sp)
                    Text("Daily P/L: ${risk.optDouble("dailyPnlPct", 0.0)}%  •  Drawdown: ${risk.optDouble("drawdownPct", 0.0)}%",
                        color = Color.LightGray, fontSize = 12.sp)
                    Text("Limit harian: ${risk.optDouble("dailyLossLimitPct", 3.0)}%  •  Max DD: ${risk.optDouble("maxDrawdownPct", 10.0)}%",
                        color = Color.Gray, fontSize = 10.sp)
                    if (locked) Text("RISK LOCKED: ${risk.optString("reason", "EA risk guard")}", color = Color(0xFFFF7777), fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { command("START") }, enabled = !busy && !locked, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF174A31), contentColor = Neon)) {
                Text("START EA", fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { command("STOP") }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("STOP") }
                OutlinedButton(onClick = { command("AUTO_ON") }, enabled = !busy && !locked, modifier = Modifier.weight(1f)) { Text("AUTO ON") }
                OutlinedButton(onClick = { command("AUTO_OFF") }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("AUTO OFF") }
            }
            OutlinedButton(onClick = { command("CLOSE_ALL") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("CLOSE EA POSITIONS", color = Color(0xFFFFC46B))
            }
            Button(onClick = { command("EMERGENCY_STOP") }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B1717), contentColor = Color.White)) {
                Text("EMERGENCY STOP • CLOSE EA POSITIONS", fontWeight = FontWeight.Bold)
            }
            if (locked) {
                OutlinedButton(onClick = { command("RESET_RISK") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("RESET RISK LOCK • REVIEW ACCOUNT FIRST", color = Color(0xFFFFC46B))
                }
            }
            Spacer(Modifier.height(10.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("SYSTEM LOG", color = Neon, fontWeight = FontWeight.Bold)
                    Text(message, color = Color.LightGray, fontSize = 11.sp)
                    logs.forEach { Text(it, color = Color.Gray, fontSize = 9.sp, maxLines = 2) }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Demo testing required • Do not embed permanent shared tokens in APK", color = Color.Gray, fontSize = 9.sp)
        }
    }
}

@Composable
private fun Metric(label: String, value: Double) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color.Gray, fontSize = 9.sp)
        Text(if (label == "POSITIONS") value.toInt().toString() else String.format("%.2f", value),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
