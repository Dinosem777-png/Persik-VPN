package ru.persikvpn.app

import android.app.Activity
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.util.concurrent.Executors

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
    private var hasConfig by mutableStateOf(false)

    private val tunnel = object : Tunnel {
        override fun getName() = "persik"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread { status = if (newState == Tunnel.State.UP) "ПОДКЛЮЧЕНО" else "ОТКЛЮЧЕНО" }
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) connectTunnel() else status = "НУЖНО РАЗРЕШЕНИЕ VPN"
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) worker.execute {
            try {
                val parsed = contentResolver.openInputStream(uri)?.use { Config.parse(it) }
                    ?: throw IllegalStateException("Не удалось открыть файл")
                config = parsed
                runOnUiThread { hasConfig = true; status = "КОНФИГУРАЦИЯ ГОТОВА" }
            } catch (e: Exception) {
                runOnUiThread { status = "ОШИБКА ФАЙЛА: ${e.message ?: "проверьте .conf"}" }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(this)
        setContent {
            MaterialTheme {
                PersikApp(status, hasConfig,
                    onConnect = { if (status == "ПОДКЛЮЧЕНО") disconnectTunnel() else requestConnect() },
                    onImport = { picker.launch(arrayOf("*/*")) })
            }
        }
    }

    private fun requestConnect() {
        if (config == null) { status = "СНАЧАЛА ДОБАВЬТЕ .CONF"; picker.launch(arrayOf("*/*")); return }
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
private fun PersikApp(status: String, hasConfig: Boolean, onConnect: () -> Unit, onImport: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var country by remember { mutableStateOf("Германия") }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF39A91B), Color(0xFF147B18), Color(0xFF064018), Color(0xFF031B0A))))) {
        GrassBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🐾", fontSize = 31.sp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text("Персик", color = white, fontSize = 27.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.width(5.dp))
                        Text("VPN", color = gold, fontSize = 27.sp, fontWeight = FontWeight.Black)
                    }
                    Text("Твой интернет. Твои правила.", color = white, fontSize = 11.sp)
                }
                Text("⚙", color = white, fontSize = 26.sp, modifier = Modifier.clickable { tab = Tab.PROFILE })
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    Tab.HOME -> HomePage(status, hasConfig, country, onConnect) { tab = Tab.SERVERS }
                    Tab.SERVERS -> ServersPage(country, onSelect = { country = it; tab = Tab.HOME }, onImport = onImport)
                    Tab.PREMIUM -> PremiumPage()
                    Tab.PROFILE -> ProfilePage(hasConfig, onImport)
                }
            }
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


@Composable
private fun GrassBackground(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Warm green bokeh glow in the upper part of the screen.
        for (i in 0..28) {
            val x = i * 137f % w
            val y = i * 83f % (h * 0.72f)
            val radius = 28f + (i % 5) * 12f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x55D7FF42), Color(0x00D7FF42)),
                    center = androidx.compose.ui.geometry.Offset(x, y),
                    radius = radius
                ),
                radius = radius,
                center = androidx.compose.ui.geometry.Offset(x, y)
            )
        }
        // Thick, layered blades of grass frame the whole lower screen.
        for (i in 0..650) {
            val x = i * 41f % w
            val base = h - (i * 17f % (h * 0.72f))
            val len = 25f + (i * 23f % 112f)
            val sway = ((i % 9) - 4) * 5f
            val c = when (i % 5) {
                0 -> Color(0xFF9BEA35)
                1 -> Color(0xFF55C51E)
                2 -> Color(0xFF2D9B18)
                3 -> Color(0xFFB7F45A)
                else -> Color(0xFF16751A)
            }
            val blade = Path().apply {
                moveTo(x, base)
                quadraticTo(x + sway * 0.35f, base - len * 0.58f, x + sway, base - len)
                quadraticTo(x + sway * 0.45f, base - len * 0.56f, x + 1.5f, base)
                close()
            }
            drawPath(blade, c.copy(alpha = 0.92f))
        }
    }
}

@Composable
private fun PersikMascot(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sx = size.width / 260f
        val sy = size.height / 260f
        fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * sx, y * sy)
        fun oval(l: Float, t: Float, r: Float, b: Float, c: Color) {
            drawOval(c, topLeft = p(l, t), size = androidx.compose.ui.geometry.Size((r-l)*sx, (b-t)*sy))
        }
        val fur = Color(0xFFE98A32)
        val cream = Color(0xFFFFD49A)
        val stripe = Color(0xFFB95C20)
        val leftEar = Path().apply { moveTo(42f*sx,92f*sy); lineTo(48f*sx,15f*sy); lineTo(103f*sx,60f*sy); close() }
        val rightEar = Path().apply { moveTo(157f*sx,60f*sy); lineTo(212f*sx,15f*sy); lineTo(218f*sx,92f*sy); close() }
        drawPath(leftEar, fur); drawPath(rightEar, fur)
        val innerL = Path().apply { moveTo(55f*sx,73f*sy); lineTo(59f*sx,31f*sy); lineTo(91f*sx,62f*sy); close() }
        val innerR = Path().apply { moveTo(169f*sx,62f*sy); lineTo(201f*sx,31f*sy); lineTo(205f*sx,73f*sy); close() }
        drawPath(innerL, Color(0xFFF3A1A0)); drawPath(innerR, Color(0xFFF3A1A0))
        oval(35f,48f,225f,224f,fur)
        oval(48f,105f,212f,213f,cream)
        for (i in 0..2) drawLine(color=stripe,start=p(116f+i*14,58f),end=p(121f+i*14,91f),strokeWidth=4f*sx)
        oval(53f,139f,112f,188f,Color(0xFFFFE2BC)); oval(148f,139f,207f,188f,Color(0xFFFFE2BC))
        oval(70f,105f,112f,151f,Color(0xFF20231B)); oval(148f,105f,190f,151f,Color(0xFF20231B))
        oval(75f,109f,108f,145f,Color(0xFF72B93D)); oval(153f,109f,186f,145f,Color(0xFF72B93D))
        oval(84f,111f,101f,143f,Color(0xFF101810)); oval(162f,111f,179f,143f,Color(0xFF101810))
        oval(86f,113f,94f,121f,Color.White); oval(164f,113f,172f,121f,Color.White)
        val nose = Path().apply { moveTo(119f*sx,158f*sy); lineTo(141f*sx,158f*sy); lineTo(130f*sx,171f*sy); close() }
        drawPath(nose,Color(0xFFE87978))
        drawLine(color=Color(0xFF75412B),start=p(130f,170f),end=p(130f,181f),strokeWidth=2f*sx)
        drawLine(color=Color(0xFF75412B),start=p(130f,181f),end=p(115f,187f),strokeWidth=2f*sx)
        drawLine(color=Color(0xFF75412B),start=p(130f,181f),end=p(145f,187f),strokeWidth=2f*sx)
        for (i in 0..2) {
            val y = 158f + i*12f
            drawLine(color=Color(0xFFFFF2DF),start=p(55f,y),end=p(13f,y-7f),strokeWidth=1.5f*sx)
            drawLine(color=Color(0xFFFFF2DF),start=p(205f,y),end=p(247f,y-7f),strokeWidth=1.5f*sx)
        }
        // Two front paws rest over the lower edge of the round frame.
        oval(38f,202f,112f,254f,Color(0xFFFFC77E))
        oval(148f,202f,222f,254f,Color(0xFFFFC77E))
        for (i in 0..2) {
            drawLine(color=Color(0xFFD98B42),start=p(60f+i*14,226f),end=p(62f+i*14,238f),strokeWidth=1.5f*sx)
            drawLine(color=Color(0xFFD98B42),start=p(160f+i*17,226f),end=p(162f+i*17,238f),strokeWidth=1.5f*sx)
        }
    }
}

@Composable
private fun HomePage(status: String, hasConfig: Boolean, country: String, onConnect: () -> Unit, onServers: () -> Unit) {
    val connected = status == "ПОДКЛЮЧЕНО"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (connected) "Персик защищает соединение!" else "Нажмите для подключения", color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.size(264.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(236.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFF1E8B20), Color(0xFF064018), Color(0xFF03230E))))
                .border(7.dp, orange, CircleShape).border(3.dp, Color(0xFFFFE778), CircleShape))
            PersikMascot(Modifier.size(264.dp))
        }
        Spacer(Modifier.height(13.dp))
        Surface(color = if (connected) Color(0xFF159A12) else green, shape = RoundedCornerShape(30.dp), shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth().clickable { onConnect() }) {
            Text(if (connected) "ОТКЛЮЧИТЬ" else "НАЖМИТЕ ДЛЯ ПОДКЛЮЧЕНИЯ", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 16.dp))
        }
        Spacer(Modifier.height(13.dp))
        DarkCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📍", fontSize = 29.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(country, color = white, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(if (hasConfig) "Конфигурация добавлена" else "Сервер ещё не настроен", color = Color(0xFFB8E6AF), fontSize = 12.sp)
                    Text("Ваш IP: ${if (connected) "проверка недоступна" else "не подключён"}", color = white, fontSize = 12.sp)
                }
                Text("▮▮▮▮", color = lime, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            OrangeButton("◎  Выбрать сервер  ›", onServers)
        }
        Spacer(Modifier.height(11.dp))
        DarkCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Info("🛡", "Безопасность", if (connected) "Активна" else "Ожидание")
                Info("⚡", "Скорость", "—")
                Info("∞", "Трафик", "Без лимита*")
            }
            Text(status, color = white, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ServersPage(country: String, onSelect: (String) -> Unit, onImport: () -> Unit) {
    val countries = listOf("🇷🇺" to "Россия", "🇩🇪" to "Германия", "🇫🇷" to "Франция", "🇳🇱" to "Нидерланды", "🇵🇱" to "Польша", "🇺🇸" to "США", "🇬🇧" to "Великобритания", "🇨🇦" to "Канада", "🇹🇷" to "Турция")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp)) {
        Text("Выбор сервера", color = white, fontSize = 23.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 12.dp))
        DarkCard { Text("⌕  Поиск страны…", color = Color.LightGray, fontSize = 14.sp) }
        Spacer(Modifier.height(8.dp))
        countries.forEach { (flag, name) ->
            val active = country == name
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(13.dp))
                .background(if (active) Color(0xFF24451B) else card)
                .border(if (active) 2.dp else 1.dp, if (active) gold else Color(0x4466AA55), RoundedCornerShape(13.dp))
                .clickable { if (name == "Германия") onSelect(name) }
                .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(flag, fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))
                Text(name, color = white, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (name == "Германия") "WireGuard .conf" else "Скоро", color = if (name == "Германия") lime else Color.LightGray, fontSize = 10.sp)
                Text(if (active) "●" else "○", color = gold, fontSize = 18.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        OrangeButton("⚡  Импортировать .conf", onImport)
        Text("Другие страны появятся после настройки серверов. Выбор страны сам по себе не переключает VPN.", color = Color(0xFFD4E8D0), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun PremiumPage() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Подписка Персика", color = gold, fontSize = 24.sp, fontWeight = FontWeight.Black)
        Text("👑", fontSize = 66.sp, modifier = Modifier.padding(15.dp))
        DarkCard {
            Text("Премиум-возможности", color = white, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("• Защищённое подключение\n• Серверы в разных странах\n• Подключение нескольких устройств\n• Приоритетная поддержка", color = white, fontSize = 14.sp, lineHeight = 25.sp)
        }
        Text("Оплата и управление подпиской подключим через Telegram-бота.", color = Color(0xFFD4E8D0), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(14.dp))
    }
}

@Composable
private fun ProfilePage(hasConfig: Boolean, onImport: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp).border(3.dp, gold, CircleShape), contentAlignment = Alignment.Center) { PersikMascot(Modifier.fillMaxSize()) }
        Text("Персик VPN", color = white, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(8.dp))
        DarkCard {
            ProfileRow("👑", "Подписка", "Не активна")
            ProfileRow("🪙", "Баланс", "0 ₽")
            ProfileRow("▣", "Устройства", "Управление появится позже")
            ProfileRow("♧", "Уведомления", "Скоро")
            ProfileRow("🎧", "Поддержка", "Скоро")
            ProfileRow("ⓘ", "О приложении", "Версия 0.2")
        }
        Spacer(Modifier.height(12.dp))
        OrangeButton(if (hasConfig) "Заменить конфигурацию .conf" else "Добавить конфигурацию .conf", onImport)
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(card)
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
