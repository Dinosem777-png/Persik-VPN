package ru.persikvpn.app

import android.app.Activity
import android.net.VpnService
import android.net.Uri
import android.net.TrafficStats
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.view.View
import android.graphics.Color as AndroidColor
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val forest = Color(0xFF062C12)
private val green = Color(0xFF19A51C)
private val lime = Color(0xFF42D51E)
private val orange = Color(0xFFFF8200)
private val gold = Color(0xFFFFC21A)
private val white = Color(0xFFFFF8E8)
private val card = Color(0xE9083517)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var backend: GoBackend
    private var config: Config? = null
    private var status by mutableStateOf("ОТКЛЮЧЕНО")
    private var pendingOpenVpnProfile: String? = null
    private var usingOpenVpn = false

    private val openVpnStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val value = intent?.getStringExtra(OpenVpn3Service.EXTRA_STATUS) ?: return
            status = value
            usingOpenVpn = !value.startsWith("ОТКЛЮЧЕНО") && !value.startsWith("ОШИБКА") && !value.startsWith("ТАЙМ-АУТ")
        }
    }
    private var hasConfig by mutableStateOf(false)
    private var subscriptionActive by mutableStateOf(false)
    private var subscriptionExpiry by mutableLongStateOf(0L)
    private var accountMessage by mutableStateOf("Привяжи Telegram для загрузки подписки")

    private val tunnel = object : Tunnel {
        override fun getName() = "persik"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread { status = if (newState == Tunnel.State.UP) "ПОДКЛЮЧЕНО" else "ОТКЛЮЧЕНО" }
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val profile = pendingOpenVpnProfile
            pendingOpenVpnProfile = null
            if (profile != null) startOpenVpnService(profile) else connectTunnel()
        } else {
            pendingOpenVpnProfile = null
            status = "НУЖНО РАЗРЕШЕНИЕ VPN"
        }
    }

    private val pairingLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) worker.execute {
            try {
                val saved = File(filesDir, "persik-wireguard.conf")
                if (saved.exists()) {
                    val parsed = saved.inputStream().use { Config.parse(it) }
                    config = parsed
                    runOnUiThread { hasConfig = true; status = "КОНФИГУРАЦИЯ ГОТОВА" }
                } else runOnUiThread { status = "ПРИВЯЗАНО. ОЖИДАЕТСЯ ПОДПИСКА" }
            } catch (e: Exception) {
                runOnUiThread { status = "ОШИБКА КОНФИГУРАЦИИ: ${e.message ?: "попробуйте снова"}" }
            }
        }
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Не удалось открыть файл")
                val parsed = Config.parse(ByteArrayInputStream(bytes))
                File(filesDir, "persik-wireguard.conf").writeBytes(bytes)
                config = parsed
                runOnUiThread { hasConfig = true; status = "КОНФИГУРАЦИЯ ГОТОВА" }
            } catch (e: Exception) {
                runOnUiThread { status = "ОШИБКА ФАЙЛА: ${e.message ?: "проверьте .conf"}" }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        backend = GoBackend(this)
        // Store imported VPN profile in app-private storage; never bundle secrets in GitHub/APK.
        try {
            val saved = File(filesDir, "persik-wireguard.conf")
            if (saved.exists()) {
                config = saved.inputStream().use { Config.parse(it) }
                hasConfig = true
                status = "КОНФИГУРАЦИЯ ГОТОВА"
            }
        } catch (_: Exception) {
            config = null
            hasConfig = false
            status = "НУЖНО ПОВТОРНО ДОБАВИТЬ .CONF"
        }
        setContent {
            MaterialTheme {
                PersikApp(status, hasConfig, subscriptionActive, subscriptionExpiry, accountMessage,
                    onConnect = {
                        val activeAttempt = status.contains("ПОДКЛЮЧ") || status.contains("СОЕДИН") || status.contains("ОЖИДАЕМ") || status.contains("ПОИСК") || status.contains("СВЯЗЬ") || status.contains("ПРОВЕРКА")
                        if (status == "ПОДКЛЮЧЕНО" || activeAttempt) {
                            if (usingOpenVpn) disconnectOpenVpn() else disconnectTunnel()
                        } else requestConnect()
                    },
                    onPair = { pairingLauncher.launch(Intent(this, PairingActivity::class.java)) },
                    onImport = { picker.launch(arrayOf("*/*")) },
                    onOpenVpnProfile = { connectVpnGateProfile(it) })
            }
        }
        loadAccount()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(this, openVpnStatusReceiver, IntentFilter(OpenVpn3Service.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        try { unregisterReceiver(openVpnStatusReceiver) } catch (_: Exception) {}
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        loadAccount()
    }

    private fun loadAccount() {
        worker.execute {
            try {
                val prefs = getSharedPreferences("persik_secure", MODE_PRIVATE)
                val iv = prefs.getString("token_iv", null) ?: throw IllegalStateException("NO_TOKEN")
                val data = prefs.getString("token_data", null) ?: throw IllegalStateException("NO_TOKEN")
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val key = store.getKey("persik_vpn_session_key", null) as? SecretKey ?: throw IllegalStateException("NO_KEY")
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
                val token = String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
                val conn = (URL("https://109-120-140-211.sslip.io/v1/me").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer " + token)
                }
                val obj = try {
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                    if (code !in 200..299) throw IllegalStateException("HTTP " + code)
                    JSONObject(body)
                } finally { conn.disconnect() }
                val active = obj.optBoolean("active", false)
                val expiry = obj.optLong("expires_at", 0L)
                runOnUiThread {
                    subscriptionActive = active
                    subscriptionExpiry = expiry
                    accountMessage = if (active) "Подписка активна" else "Подписка не активна"
                }
            } catch (_: Exception) {
                runOnUiThread { accountMessage = "Привяжи Telegram или проверь подключение" }
            }
        }
    }


    private fun connectVpnGateProfile(server: VpnGateServer) {
        pendingOpenVpnProfile = server.openVpnConfig
        status = "ОЖИДАЕМ РАЗРЕШЕНИЕ VPN…"
        val consent = VpnService.prepare(this)
        if (consent != null) permission.launch(consent)
        else {
            val profile = pendingOpenVpnProfile
            pendingOpenVpnProfile = null
            if (profile != null) startOpenVpnService(profile)
        }
    }

    private fun startOpenVpnService(profile: String) {
        usingOpenVpn = true
        status = "ПОДКЛЮЧАЕМСЯ…"
        OpenVpn3Service.start(this, profile)
    }

    private fun disconnectOpenVpn() {
        status = "ОТКЛЮЧАЕМСЯ…"
        OpenVpn3Service.stop(this)
    }

    private fun requestConnect() {
        if (config == null) { pairingLauncher.launch(Intent(this, PairingActivity::class.java)); return }
        val intent = VpnService.prepare(this)
        if (intent != null) permission.launch(intent) else connectTunnel()
    }

    private fun connectTunnel() {
        val cfg = config ?: return
        status = "ПОДКЛЮЧАЕМСЯ…"
        worker.execute {
            try { backend.setState(tunnel, Tunnel.State.UP, cfg); runOnUiThread { status = "ПОДКЛЮЧЕНО" } }
            catch (e: Exception) { runOnUiThread { status = "ОШИБКА VPN: ${e.message ?: "подключение не удалось"}" } }
        }
    }

    private fun disconnectTunnel() {
        status = "ОТКЛЮЧАЕМСЯ…"
        worker.execute {
            try { backend.setState(tunnel, Tunnel.State.DOWN, null); runOnUiThread { status = "ОТКЛЮЧЕНО" } }
            catch (_: Exception) { runOnUiThread { status = "ОШИБКА ОТКЛЮЧЕНИЯ" } }
        }
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}

private enum class Tab(val title: String, val icon: String) {
    HOME("Главная", "⌂"), SERVERS("Серверы", "◎"), PREMIUM("Подписка", "♛"), PROFILE("Профиль", "●")
}

@Composable
private fun PersikApp(status: String, hasConfig: Boolean, subscriptionActive: Boolean, subscriptionExpiry: Long, accountMessage: String, onConnect: () -> Unit, onPair: () -> Unit, onImport: () -> Unit, onOpenVpnProfile: (VpnGateServer) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.HOME) }
    var country by remember { mutableStateOf("Германия") }
    Box(Modifier.fillMaxSize()) {
        Image(painter = painterResource(R.drawable.grass_background), contentDescription = "Зелёная трава", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color(0x33031B0A)))
        PawDecorations()
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            if (tab == Tab.HOME || tab == Tab.PROFILE) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 10.dp)) {
                    Text(if (tab == Tab.HOME) "ПЕРСИК VPN" else "ПРОФИЛЬ",
                        color = if (tab == Tab.HOME) white else gold,
                        fontSize = if (tab == Tab.HOME) 29.sp else 31.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth())
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    Tab.HOME -> HomePage(status, hasConfig, onConnect)
                    Tab.SERVERS -> ServersPage(country, onSelect = { country = it; tab = Tab.HOME }, onImport = onImport, onOpenVpnProfile = { server -> tab = Tab.HOME; onOpenVpnProfile(server) })
                    Tab.PREMIUM -> PremiumPage(subscriptionActive, subscriptionExpiry, accountMessage, onBack = { tab = Tab.HOME }, onOpenBot = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Persikkvpn_bot"))) })
                    Tab.PROFILE -> ProfilePage(hasConfig, subscriptionActive, subscriptionExpiry, accountMessage, onPair)
                }
            }
            if (tab != Tab.PREMIUM) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(17.dp)).background(Color(0xF0062410))
                    .border(1.dp, Color(0x6675C95A), RoundedCornerShape(17.dp)).padding(vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    Tab.values().forEach { item ->
                        Column(Modifier.weight(1f).clickable { tab = item }.padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(item.icon, color = if (tab == item) gold else white, fontSize = 23.sp)
                            Text(item.title, color = if (tab == item) gold else white, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun PawDecorations() {
    Box(Modifier.fillMaxSize()) {
        val paw = Color(0x33FFF3D2)
        Text("🐾", color = paw, fontSize = 54.sp, modifier = Modifier.align(Alignment.TopStart).offset(x = 14.dp, y = 110.dp))
        Text("🐾", color = paw, fontSize = 42.sp, modifier = Modifier.align(Alignment.TopEnd).offset(x = (-20).dp, y = 230.dp))
        Text("🐾", color = paw, fontSize = 62.sp, modifier = Modifier.align(Alignment.CenterStart).offset(x = 8.dp, y = 60.dp))
        Text("🐾", color = paw, fontSize = 48.sp, modifier = Modifier.align(Alignment.CenterEnd).offset(x = (-8).dp, y = (-45).dp))
        Text("🐾", color = paw, fontSize = 58.sp, modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-28).dp, y = (-95).dp))
    }
}

@Composable
private fun HomePage(status: String, hasConfig: Boolean, onConnect: () -> Unit) {
    val connected = status == "ПОДКЛЮЧЕНО"
    val connecting = !connected && (status.contains("ПОДКЛЮЧ") || status.contains("СОЕДИН") || status.contains("ОЖИДАЕМ") || status.contains("ПОИСК") || status.contains("СВЯЗЬ") || status.contains("ПРОВЕРКА") || status.contains("ОТКЛЮЧАЕМ"))
    var speedText by remember { mutableStateOf("—") }
    var trafficText by remember { mutableStateOf("—") }
    var uptimeText by remember { mutableStateOf("—") }
    var ipText by remember { mutableStateOf("—") }

    LaunchedEffect(connected) {
        if (!connected) {
            speedText = "—"
            trafficText = "—"
            uptimeText = "—"
        } else {
            val baseRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            val baseTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            var previousRx = baseRx
            var previousTx = baseTx
            val started = System.currentTimeMillis()
            while (true) {
                delay(1000)
                val rx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
                val tx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
                val down = ((rx - previousRx).coerceAtLeast(0L) * 8L) / 1000L
                val up = ((tx - previousTx).coerceAtLeast(0L) * 8L) / 1000L
                speedText = "↓ ${down} / ↑ ${up} Кбит/с"
                trafficText = "↓ ${formatTraffic(rx - baseRx)}  ↑ ${formatTraffic(tx - baseTx)}"
                val seconds = ((System.currentTimeMillis() - started) / 1000L).coerceAtLeast(0L)
                uptimeText = String.format(Locale.getDefault(), "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
                previousRx = rx
                previousTx = tx
            }
        }
    }

    LaunchedEffect(connected) {
        ipText = if (!connected) "—" else "Определяем…"
        if (connected) {
            ipText = withContext(Dispatchers.IO) {
                try {
                    URL("https://api.ipify.org").openConnection().apply {
                        connectTimeout = 7000
                        readTimeout = 7000
                    }.getInputStream().bufferedReader().use { it.readText().trim() }
                } catch (_: Exception) { "Недоступен" }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mascotSize = (maxHeight * 0.44f).coerceIn(175.dp, 270.dp)
        Column(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Image(
                painter = painterResource(R.drawable.persik_mascot),
                contentDescription = "Персик — маскот приложения",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(mascotSize)
            )
            val buttonInteraction = remember { MutableInteractionSource() }
            val buttonPressed by buttonInteraction.collectIsPressedAsState()
            Surface(
                color = when {
                    connected -> Color(0xFF168D27)
                    connecting -> Color(0xFFB96812)
                    else -> orange
                },
                shape = RoundedCornerShape(24.dp),
                shadowElevation = if (buttonPressed) 2.dp else 12.dp,
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { val scale = if (buttonPressed) 0.97f else 1f; scaleX = scale; scaleY = scale }
                    .clickable(interactionSource = buttonInteraction, indication = null) { onConnect() }
            ) {
                Row(Modifier.fillMaxWidth().padding(vertical = 15.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (connecting) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        when { connected -> "ОТКЛЮЧИТЬ VPN"; connecting -> "ОТМЕНИТЬ ПОДКЛЮЧЕНИЕ"; else -> "ПОДКЛЮЧИТЬ VPN" },
                        color = Color.White, fontWeight = FontWeight.Black, fontSize = 17.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            DarkCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(if (connected) "●" else "◉", color = if (connected) lime else gold, fontSize = 22.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (connected) "Защищённое соединение активно" else if (connecting) status else if (status.startsWith("ОШИБКА") || status.startsWith("ТАЙМ-АУТ")) status else "VPN не подключён",
                            color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (connected) "Сервер: Германия" else if (hasConfig) "Готов к подключению" else "Привяжи Telegram, чтобы получить доступ",
                            color = Color(0xFFB8E6AF), fontSize = 10.sp
                        )
                    }
                    Text(if (connected) "АКТИВЕН" else "ОЖИДАНИЕ", color = if (connected) lime else gold, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("⚡", "Скорость", if (connected) speedText else "—", Modifier.weight(1f))
                StatCard("⇅", "Трафик сессии", if (connected) trafficText else "—", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("◉", "Внешний IP", if (connected) ipText else "—", Modifier.weight(1f))
                StatCard("◷", "Время сессии", if (connected) uptimeText else "—", Modifier.weight(1f))
            }
            if (status.startsWith("ОШИБКА") || status.startsWith("НУЖНО") || status.startsWith("СНАЧАЛА")) {
                Text(status, color = Color(0xFFFFC078), fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

private fun formatTraffic(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format(Locale.getDefault(), "%.2f ГБ", mb / 1024.0)
    else String.format(Locale.getDefault(), "%.1f МБ", mb)
}

@Composable
private fun StatCard(icon: String, title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(19.dp)).background(card)
            .border(1.dp, Color(0x5577C75D), RoundedCornerShape(19.dp)).padding(vertical = 13.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(icon, color = gold, fontSize = 20.sp)
        Spacer(Modifier.height(3.dp))
        Text(title, color = Color(0xFFD4E8D0), fontSize = 10.sp)
        Text(value, color = white, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}
@Composable
private fun ServersPage(country: String, onSelect: (String) -> Unit, onImport: () -> Unit, onOpenVpnProfile: (VpnGateServer) -> Unit) {
    val context = LocalContext.current
    var servers by remember { mutableStateOf<List<VpnGateServer>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var refreshToken by remember { mutableIntStateOf(0) }
    var selectedCountry by remember { mutableStateOf("Все страны") }
    var selectedServer by remember { mutableStateOf<VpnGateServer?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(10 * 60 * 1000L)
            refreshToken++
        }
    }

    LaunchedEffect(refreshToken) {
        val cache = File(context.cacheDir, "vpngate-servers.csv")
        error = ""
        if (refreshToken == 0) {
            val cached = withContext(Dispatchers.IO) { VpnGateRepository.loadCachedServers(cache) }
            if (cached.isNotEmpty()) {
                servers = cached
                loading = false
            } else loading = true
        } else if (servers.isEmpty()) loading = true
        try {
            val fresh = withContext(Dispatchers.IO) { VpnGateRepository.refreshServers(cache) }
            if (fresh.isNotEmpty()) servers = fresh
        } catch (e: Exception) {
            if (servers.isEmpty()) error = e.message ?: "Не удалось загрузить список"
        } finally {
            loading = false
        }
    }

    val countryNames = servers.map { it.country }.filter { it.isNotBlank() }.distinct().sorted()
    val visibleServers = servers.filter { selectedCountry == "Все страны" || it.country == selectedCountry }.take(100)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(15.dp)) {
        DarkCard {
            Text("🍑  СЕРВЕРЫ ПЕРСИК VPN", color = gold, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text("ТВОИ СОБСТВЕННЫЕ СЕРВЕРЫ", color = white, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(5.dp))
            Text("WireGuard • Германия • Aéza", color = Color(0xFFD4E8D0), fontSize = 12.sp)
            Text("Персональное защищённое подключение", color = white, fontSize = 11.sp)
            Spacer(Modifier.height(9.dp))
            OrangeButton("Импортировать ключ WireGuard (.conf)", onImport)
        }
        Spacer(Modifier.height(13.dp))
        DarkCard {
            Text("✦  БЕСПЛАТНЫЕ СЕРВЕРЫ", color = gold, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Text("VPN GATE • СЕТЬ ДОБРОВОЛЬЦЕВ", color = white, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("Ниже — список с ориентировочным рейтингом. Фактическая скорость может отличаться.", color = Color(0xFFD4E8D0), fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))

        if (loading) {
            DarkCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = lime, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Загружаем актуальные серверы…", color = white, fontSize = 13.sp)
                }
            }
        } else if (error.isNotBlank()) {
            DarkCard {
                Text("Не удалось получить список VPN Gate", color = gold, fontWeight = FontWeight.Bold)
                Text(error, color = white, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                OrangeButton("Повторить загрузку", onClick = { refreshToken++ })
            }
        } else {
            DarkCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("НАЙДЕНО СЕРВЕРОВ", color = Color(0xFFD4E8D0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("${servers.size}", color = lime, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    }
                    Surface(color = orange, shape = RoundedCornerShape(18.dp), modifier = Modifier.clickable { refreshToken++ }) {
                        Text("↻  ОБНОВИТЬ", color = Color.White, fontWeight = FontWeight.Black, fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp))
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text("Автообновление каждые 10 минут • Рейтинг расчётный, не замер скорости.",
                    color = Color(0xFFD4E8D0), fontSize = 11.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                (listOf("Все страны") + countryNames).forEach { name ->
                    Surface(
                        color = if (selectedCountry == name) Color(0xFF315D25) else card,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.padding(end = 6.dp).clickable { selectedCountry = name }
                    ) {
                        Text(name, color = if (selectedCountry == name) gold else white,
                            fontSize = 11.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            visibleServers.forEachIndexed { index, server ->
                val isSelected = selectedServer?.ip == server.ip
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Color(0xFF24451B) else card)
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) gold else Color(0x4466AA55), RoundedCornerShape(14.dp))
                        .clickable { selectedServer = if (isSelected) null else server }
                        .padding(11.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(countryFlag(server.countryCode), fontSize = 22.sp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(server.country, color = white, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(server.ip + " • " + server.hostName, color = Color(0xFFBBD2B7), fontSize = 10.sp)
                        }
                        Text(if (index == 0) "★ №1" else "№${index + 1}", color = gold, fontSize = 11.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.width(7.dp))
                        Text(if (isSelected) "ВЫБРАН" else "ВЫБРАТЬ", color = if (isSelected) gold else lime, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "Рейтинг: ${server.qualityScore}/115   •   Пинг: ${if (server.pingMs >= 0) "${server.pingMs} мс" else "—"}   •   Скорость: ${String.format(Locale.US, "%.1f", server.speedMbps)} Мбит/с   •   Сессии: ${server.sessions}",
                        color = white, fontSize = 10.sp
                    )
                    if (isSelected) {
                        Spacer(Modifier.height(7.dp))
                        Text("Оператор: ${server.operator.ifBlank { "не указан" }}", color = Color(0xFFD4E8D0), fontSize = 10.sp)
                        Text("Политика логирования: ${server.logPolicy.ifBlank { "не указана" }}", color = Color(0xFFFFC078), fontSize = 10.sp)
                        Text("Подключение выполняется прямо в приложении Персик VPN.", color = gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        OrangeButton("ПОДКЛЮЧИТЬ В ПЕРСИК VPN", onClick = { onOpenVpnProfile(server) })
                    }
                }
            }
            if (visibleServers.isEmpty()) {
                DarkCard { Text("В этой стране сейчас нет серверов в списке. Выбери другую страну.", color = white, fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))
        DarkCard {
            Text("Важно о бесплатных узлах", color = gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("VPN Gate — сеть добровольцев. Оператор выбранного узла может видеть метаданные соединения, а незашифрованный трафик — его содержимое. Не используй такие серверы для банковских операций и чувствительных данных.", color = white, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

private fun countryFlag(code: String): String {
    val normalized = code.trim().uppercase(Locale.ROOT)
    if (normalized.length != 2 || normalized.any { it !in 'A'..'Z' }) return "🌐"
    val first = 0x1F1E6 + (normalized[0].toInt() - 65)
    val second = 0x1F1E6 + (normalized[1].toInt() - 65)
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

@Composable
private fun PremiumPage(active: Boolean, expiry: Long, message: String, onBack: () -> Unit, onOpenBot: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = gold, fontSize = 38.sp, modifier = Modifier.clickable { onBack() }.padding(horizontal = 8.dp))
            Spacer(Modifier.weight(1f))
            Text("ПЕРСИК VPN", color = white, fontSize = 29.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(24.dp))
        }
        Text("ПОДПИСКА", color = gold, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Text("👑", fontSize = 66.sp, modifier = Modifier.padding(15.dp))
        SubscriptionCard(active, expiry, message)
        Spacer(Modifier.height(12.dp))
        DarkCard {
            Text("Премиум-возможности", color = white, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("• Защищённое подключение\n• Серверы в разных странах\n• Подключение нескольких устройств\n• Приоритетная поддержка", color = white, fontSize = 14.sp, lineHeight = 25.sp)
        }
        Spacer(Modifier.height(12.dp))
        DarkCard {
            Text("Управление подпиской", color = white, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (active && expiry > System.currentTimeMillis() / 1000L)
                    "Подписка уже активна. Продли её заранее, чтобы не потерять доступ к Персик VPN."
                else
                    "Купи подписку в официальном Telegram-боте и подключайся к Персик VPN.",
                color = Color(0xFFD4E8D0), fontSize = 14.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(12.dp))
            OrangeButton(
                if (active && expiry > System.currentTimeMillis() / 1000L) "✈  ПРОДЛИТЬ ПОДПИСКУ" else "✈  КУПИТЬ ПОДПИСКУ",
                onOpenBot
            )
        }
    }
}

@Composable
private fun ProfilePage(hasConfig: Boolean, active: Boolean, expiry: Long, message: String, onPair: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 15.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("УПРАВЛЕНИЕ АККАУНТОМ", color = Color(0xFFD4E8D0), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OrangeButton(if (hasConfig) "🍑  Перепривязать Telegram" else "🍑  Привязать Telegram", onPair)
        Spacer(Modifier.height(12.dp))
        SubscriptionCard(active, expiry, message)
        Spacer(Modifier.height(10.dp))
        DarkCard {
            ProfileRow("👑", "Подписка", "Загружаем данные аккаунта…")
            ProfileRow("🪙", "Баланс", "Управление через Telegram")
            ProfileRow("▣", "Устройства", "Это устройство")
            ProfileRow("♧", "Уведомления", "Скоро")
            ProfileRow("🎧", "Поддержка", "@persikkvpn")
            ProfileRow("ⓘ", "О приложении", "Версия 0.2")
        }
    }
}

@Composable
private fun SubscriptionCard(active: Boolean, expiry: Long, message: String) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(expiry, active) {
        while (true) {
            now = System.currentTimeMillis() / 1000L
            delay(1000)
        }
    }
    val remaining = (expiry - now).coerceAtLeast(0L)
    val days = remaining / 86400
    val hours = (remaining % 86400) / 3600
    val minutes = (remaining % 3600) / 60
    val date = if (expiry > 0) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(expiry * 1000L)) else "—"
    DarkCard {
        Text(if (active && remaining > 0) "🟢 ПОДПИСКА АКТИВНА" else "🔒 ПОДПИСКА НЕ АКТИВНА",
            color = if (active && remaining > 0) lime else gold, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        Text(if (active && remaining > 0) "$days дн. $hours ч. $minutes мин. ${remaining % 60} сек. осталось" else message,
            color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text("Действует до: $date", color = Color(0xFFD4E8D0), fontSize = 12.sp)
    }
}

@Composable
private fun ProfileRow(icon: String, title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 21.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = white, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(value, color = Color(0xFFBBD2B7), fontSize = 11.sp)
        }
        Text("›", color = white, fontSize = 24.sp)
    }
}

@Composable
private fun Info(icon: String, title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(icon, fontSize = 21.sp)
        Text(title, color = Color(0xFFD4E8D0), fontSize = 10.sp)
        Text(value, color = lime, fontWeight = FontWeight.Bold, fontSize = 11.sp)
    }
}

@Composable
private fun DarkCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(card)
        .border(1.dp, Color(0x5577C75D), RoundedCornerShape(18.dp)).padding(13.dp), content = content)
}

@Composable
private fun OrangeButton(label: String, onClick: () -> Unit) {
    Surface(color = orange, shape = RoundedCornerShape(28.dp), shadowElevation = 5.dp,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
    }
}

// Approved grass_background.webp and persik_mascot.webp assets are used by the home screen.
