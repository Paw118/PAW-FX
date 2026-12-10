package com.example.robotscalping

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

private const val BASE_URL = "http://10.0.2.2:8000" // Emulator. Replace with HTTPS VPS URL for deployment.
private val http = OkHttpClient()

private suspend fun api(path: String, method: String = "GET", body: String? = null): String =
    withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(BASE_URL + path)
        if (method == "POST") {
            builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
        } else builder.get()
        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) error("API error ${response.code}: ${response.body?.string()}")
            response.body?.string() ?: "{}"
        }
    }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Dashboard() } }
    }
}

@Composable
fun Dashboard() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(JSONObject()) }
    var message by remember { mutableStateOf("Connecting to demo server…") }
    var busy by remember { mutableStateOf(false) }
    var symbol by remember { mutableStateOf("EURUSD") }

    suspend fun refresh() {
        try {
            status = JSONObject(api("/status"))
            message = status.optString("last_message", "Connected")
        } catch (e: Exception) { message = e.message ?: "Connection failed" }
    }
    LaunchedEffect(Unit) {
        refresh()
        while (true) { delay(3000); refresh() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("ROBOT SCALPING M1", style = MaterialTheme.typography.headlineSmall)
        Text("Android controller • DEMO ONLY", color = MaterialTheme.colorScheme.error)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (status.optBoolean("running")) "BOT: RUNNING" else "BOT: STOPPED",
                    style = MaterialTheme.typography.titleLarge)
                Text("Mode: ${status.optString("mode", "DEMO ONLY")}")
                Text("Equity: $${status.optDouble("equity", 100.0)}")
                Text("Daily P/L: $${status.optDouble("daily_pnl", 0.0)}")
                Text("Risk: ${status.optDouble("risk_percent", 1.0)}% / trade")
                Text("Symbol: ${status.optString("symbol", symbol)}")
                Text("Open simulated positions: ${status.optInt("open_positions", 0)}")
                Text("Last signal: ${status.optString("last_signal", "WAIT")}")
                Text(message)
            }
        }
        OutlinedTextField(value = symbol, onValueChange = { symbol = it.uppercase() },
            label = { Text("Symbol (contoh EURUSD)") }, modifier = Modifier.fillMaxWidth())
        Text("Risk fixed at max 1% • daily loss stop 2% • max 1 position")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try {
                        val safeSymbol = symbol.filter { it.isLetterOrDigit() }
                        val body = """{"symbol":"$safeSymbol","risk_percent":1.0,"max_daily_loss_percent":2.0,"max_positions":1,"demo_mode":true}"""
                        api("/settings", "POST", body)
                        api("/bot/start", "POST")
                        refresh()
                    } catch (e: Exception) { message = e.message ?: "Error" }
                    busy = false
                }
            }) { Text("START DEMO") }
            OutlinedButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try { api("/bot/stop", "POST"); refresh() }
                    catch (e: Exception) { message = e.message ?: "Error" }
                    busy = false
                }
            }) { Text("STOP") }
        }
        OutlinedButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                try { message = JSONObject(api("/demo/tick", "POST")).optJSONObject("tick")?.optString("message") ?: "Demo tick complete"; refresh() }
                catch (e: Exception) { message = e.message ?: "Error" }
                busy = false
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("SIMULATE M1 TICK") }
        Text("Catatan: tombol simulasi memakai candle sintetis untuk uji koneksi UI, bukan bukti strategi menguntungkan.")
    }
}
