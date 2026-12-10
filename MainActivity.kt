package com.pawfx.scalper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Bg = Color(0xFF070B0A)
private val Panel = Color(0xFF111B17)
private val Neon = Color(0xFF00E676)
private val Cyan = Color(0xFF36D9FF)
private val client = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PawFxScreen() }
    }
}

@Composable
fun PawFxScreen() {
    var platform by remember { mutableStateOf("MT5") }
    var terminalId by remember { mutableStateOf("PAWFX-MT5-01") }
    var status by remember { mutableStateOf("Bridge belum diperiksa") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun send(command: String) {
        busy = true
        scope.launch {
            status = withContext(Dispatchers.IO) {
                try {
                    val json = JSONObject().put("terminalId", terminalId).put("command", command)
                    val body = json.toString().toRequestBody("application/json".toMediaType())
                    val req = Request.Builder()
                        .url("${BuildConfig.BRIDGE_BASE_URL}/api/command")
                        .header("Authorization", "Bearer ${BuildConfig.API_TOKEN}")
                        .post(body).build()
                    client.newCall(req).execute().use { response ->
                        if (response.isSuccessful) "Perintah $command berhasil masuk antrean"
                        else "Server menolak perintah: HTTP ${response.code}"
                    }
                } catch (e: Exception) { "Koneksi gagal: ${e.message}" }
            }
            busy = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Neon, secondary = Cyan,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(Bg).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("PAW FX", color = Neon, fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("LIVE CONTROL", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text("MOBILE SCALPER", color = Color.LightGray, letterSpacing = 3.sp, fontSize = 12.sp)
            Spacer(Modifier.height(22.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("AI SCALPING ENGINE", color = Neon, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("PAW FX", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Text("EMA 5/20  •  RSI 14  •  ATR 14", color = Cyan, fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("RISK PER TRADE", color = Color.Gray, fontSize = 11.sp)
                    Text("0.5%", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Auto lot • SL/TP berbasis ATR", color = Color.LightGray, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("MT4", "MT5").forEach { p ->
                    Button(onClick = {
                        platform = p
                        terminalId = if (p == "MT4") "PAWFX-MT4-01" else "PAWFX-MT5-01"
                    }, colors = ButtonDefaults.buttonColors(
                        containerColor = if (platform == p) Neon else Panel,
                        contentColor = if (platform == p) Color.Black else Color.White
                    )) { Text(p, fontWeight = FontWeight.Bold) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Terminal: $terminalId", color = Color.LightGray, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { send("START") }, enabled = !busy,
                modifier = Modifier.size(172.dp),
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF143A29), contentColor = Neon)
            ) { Text("▶\nSTART", fontSize = 23.sp, fontWeight = FontWeight.Black) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { send("STOP") }, enabled = !busy) { Text("STOP") }
                OutlinedButton(onClick = { send("AUTO_ON") }, enabled = !busy) { Text("AUTO ON") }
                OutlinedButton(onClick = { send("AUTO_OFF") }, enabled = !busy) { Text("AUTO OFF") }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { send("CLOSE_ALL") }, enabled = !busy) {
                Text("CLOSE EA POSITIONS", color = Color(0xFFFF7777))
            }
            Spacer(Modifier.height(18.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("SYSTEM LOG", color = Neon, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(if (busy) "Mengirim perintah..." else status, color = Color.LightGray, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            Text("POWERED BY PAW FX TRADING TECHNOLOGY", color = Color.Gray, fontSize = 9.sp, letterSpacing = 1.sp)
        }
    }
}
