package ru.persikvpn.app

import android.app.Activity
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.util.concurrent.Executors
import kotlin.math.sin

private val GrassTop = Color(0xFFB8E986)
private val GrassBottom = Color(0xFF3B9B50)
private val DeepGreen = Color(0xFF174D2B)
private val Orange = Color(0xFFFFA33A)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var backend: GoBackend
    private var wireGuardConfig: Config? = null
    private var vpnStatus by mutableStateOf("ОТКЛЮЧЕНО")
    private var configReady by mutableStateOf(false)

    private val tunnel = object : Tunnel {
        override fun getName(): String = "persik"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                vpnStatus = if (newState == Tunnel.State.UP) "ПОДКЛЮЧЕНО" else "ОТКЛЮЧЕНО"
            }
        }
    }

    private val vpnPermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) startTunnel()
        else vpnStatus = "НУЖНО РАЗРЕШЕНИЕ VPN"
    }

    private val configPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vpnStatus = "ЗАГРУЖАЕМ КОНФИГУРАЦИЮ…"
            worker.execute {
                try {
                    val parsed = contentResolver.openInputStream(uri)?.use { Config.parse(it) }
                        ?: throw IllegalStateException("Не удалось открыть файл")
                    wireGuardConfig = parsed
                    runOnUiThread {
                        configReady = true
                        vpnStatus = "КОНФИГУРАЦИЯ ГОТОВА"
                    }
                } catch (e: Exception) {
                    runOnUiThread { vpnStatus = "ОШИБКА ФАЙЛА: ${e.message ?: "проверьте .conf"}" }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(this)
        setContent {
            MaterialTheme {
                PersikHome(
                    vpnStatus = vpnStatus,
                    configReady = configReady,
                    onConnect = { connectOrAskConfig() },
                    onDisconnect = { disconnectTunnel() },
                    onImport = { configPicker.launch(arrayOf("*/*")) }
                )
            }
        }
    }

    private fun connectOrAskConfig() {
        if (vpnStatus == "ПОДКЛЮЧЕНО") {
            disconnectTunnel()
            return
        }
        if (wireGuardConfig == null) {
            vpnStatus = "СНАЧАЛА ДОБАВЬТЕ ФАЙЛ .CONF"
            configPicker.launch(arrayOf("*/*"))
            return
        }
        val permissionIntent = VpnService.prepare(this)
        if (permissionIntent != null) vpnPermission.launch(permissionIntent)
        else startTunnel()
    }

    private fun startTunnel() {
        val config = wireGuardConfig ?: run {
            vpnStatus = "НЕТ КОНФИГУРАЦИИ"
            return
        }
        vpnStatus = "ПОДКЛЮЧАЕМСЯ…"
        worker.execute {
            try {
                backend.setState(tunnel, Tunnel.State.UP, config)
                runOnUiThread { vpnStatus = "ПОДКЛЮЧЕНО" }
            } catch (e: Exception) {
                runOnUiThread {
                    vpnStatus = "ОШИБКА VPN: ${e.message ?: "не удалось подключиться"}"
                }
            }
        }
    }

    private fun disconnectTunnel() {
        vpnStatus = "ОТКЛЮЧАЕМСЯ…"
        worker.execute {
            try {
                backend.setState(tunnel, Tunnel.State.DOWN, null)
                runOnUiThread { vpnStatus = "ОТКЛЮЧЕНО" }
            } catch (e: Exception) {
                runOnUiThread { vpnStatus = "ОШИБКА ОТКЛЮЧЕНИЯ" }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun PersikHome(
    vpnStatus: String,
    configReady: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onImport: () -> Unit
) {
    var selectedCountry by remember { mutableStateOf("🇩🇪  Германия") }
    val connected = vpnStatus == "ПОДКЛЮЧЕНО"
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(GrassTop, Color(0xFF75C96A), GrassBottom)))
    ) {
        GrassDecor()
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Персик VPN", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = DeepGreen)
            Text("Интернет под присмотром Персика 🐾", fontSize = 14.sp, color = DeepGreen)
            Spacer(Modifier.height(24.dp))
            Surface(color = Color(0xCCFFFFFF), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Ваш сервер", color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            selectedCountry = if (selectedCountry.contains("Германия")) "🇫🇷  Франция" else "🇩🇪  Германия"
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(selectedCountry, color = DeepGreen, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Text("Изменить  ›", color = DeepGreen, fontSize = 14.sp)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(if (connected) "Персик охраняет соединение!" else "Нажми на Персика", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.size(230.dp).clickable { if (connected) onDisconnect() else onConnect() }, contentAlignment = Alignment.Center) {
                Surface(modifier = Modifier.fillMaxSize(), shape = CircleShape, color = Color(0x55306B35), shadowElevation = 12.dp) {}
                CatFace(Modifier.size(205.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(vpnStatus, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Surface(
                color = Color(0xDDFFFFFF), shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().clickable { onImport() }
            ) {
                Column(Modifier.padding(15.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (configReady) "✓ Конфигурация WireGuard добавлена" else "Добавить конфигурацию WireGuard",
                        color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Нажмите, чтобы выбрать файл .conf от вашего VPN-сервера",
                        color = DeepGreen, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Персик VPN • тестовая версия", color = Color.White, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CatFace(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val leftEar = Path().apply {
            moveTo(w * .18f, h * .37f); lineTo(w * .13f, h * .02f)
            lineTo(w * .40f, h * .19f); close()
        }
        val rightEar = Path().apply {
            moveTo(w * .60f, h * .19f); lineTo(w * .87f, h * .02f)
            lineTo(w * .82f, h * .37f); close()
        }
        drawPath(leftEar, Orange)
        drawPath(rightEar, Orange)
        drawCircle(Orange, radius = w * .39f, center = Offset(w * .5f, h * .52f))
        drawCircle(Color(0xFFFFD1A0), radius = w * .075f, center = Offset(w * .5f, h * .66f))
        drawCircle(Color(0xFF263D25), radius = w * .035f, center = Offset(w * .36f, h * .48f))
        drawCircle(Color(0xFF263D25), radius = w * .035f, center = Offset(w * .64f, h * .48f))
        val nose = Path().apply {
            moveTo(w * .47f, h * .58f); lineTo(w * .53f, h * .58f)
            lineTo(w * .50f, h * .62f); close()
        }
        drawPath(nose, Color(0xFF9B554B))
        val mouth = Path().apply {
            moveTo(w * .50f, h * .62f); lineTo(w * .50f, h * .66f)
            moveTo(w * .50f, h * .66f); quadraticTo(w * .45f, h * .70f, w * .42f, h * .66f)
            moveTo(w * .50f, h * .66f); quadraticTo(w * .55f, h * .70f, w * .58f, h * .66f)
        }
        drawPath(mouth, Color(0xFF713E32), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * .012f))
        for (i in 0..2) {
            val y = h * (.60f + i * .045f)
            drawLine(Color(0xFFFFF1D9), Offset(w * .10f, y), Offset(w * .36f, y - h * .02f), strokeWidth = w * .008f)
            drawLine(Color(0xFFFFF1D9), Offset(w * .64f, y - h * .02f), Offset(w * .90f, y), strokeWidth = w * .008f)
        }
        for (i in 0..2) {
            val x = w * (.43f + i * .07f)
            drawLine(Color(0xFFC87528), Offset(x, h * .20f), Offset(x, h * .31f), strokeWidth = w * .014f)
        }
    }
}

@Composable
private fun GrassDecor() {
    Canvas(Modifier.fillMaxSize()) {
        val baseY = size.height * .90f
        for (i in 0..42) {
            val x = size.width * i / 42f
            val height = 12f + ((i * 17) % 29)
            val sway = sin(i.toDouble()).toFloat() * 9f
            drawLine(Color(0x55306D2D), Offset(x, baseY), Offset(x + sway, baseY - height), strokeWidth = 2.5f)
        }
    }
}
