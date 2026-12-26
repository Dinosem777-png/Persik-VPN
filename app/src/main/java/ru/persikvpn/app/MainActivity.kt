package ru.persikvpn.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

private val GrassTop = Color(0xFFB8E986)
private val GrassBottom = Color(0xFF3B9B50)
private val DeepGreen = Color(0xFF174D2B)
private val Orange = Color(0xFFFFA33A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                PersikHome()
            }
        }
    }
}

@Composable
private fun PersikHome() {
    var connected by remember { mutableStateOf(false) }
    var selectedCountry by remember { mutableStateOf("🇫🇷  Франция") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(GrassTop, Color(0xFF75C96A), GrassBottom)))
    ) {
        GrassDecor()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Персик VPN", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = DeepGreen)
            Text("Интернет под присмотром Персика 🐾", fontSize = 14.sp, color = DeepGreen)
            Spacer(Modifier.height(30.dp))

            Surface(
                color = Color(0xCCFFFFFF),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Ваш сервер", color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            selectedCountry = if (selectedCountry.contains("Франция")) "🇩🇪  Германия" else "🇫🇷  Франция"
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
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier.size(230.dp).clickable { connected = !connected },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape,
                    color = Color(0x55306B35),
                    shadowElevation = 12.dp
                ) {}
                CatFace(Modifier.size(205.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (connected) "ВКЛЮЧЕНО • ДЕМО-РЕЖИМ" else "ОТКЛЮЧЕНО",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.weight(1f))

            Surface(color = Color(0xDDFFFFFF), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Личный кабинет", color = DeepGreen, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Подписка и устройства появятся в следующей версии", color = DeepGreen, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Персик VPN • первая тестовая версия", color = Color.White, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CatFace(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // ears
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
        // eyes
        drawCircle(Color(0xFF263D25), radius = w * .035f, center = Offset(w * .36f, h * .48f))
        drawCircle(Color(0xFF263D25), radius = w * .035f, center = Offset(w * .64f, h * .48f))
        drawCircle(Color.White, radius = w * .010f, center = Offset(w * .37f, h * .47f))
        drawCircle(Color.White, radius = w * .010f, center = Offset(w * .65f, h * .47f))
        // nose and mouth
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
        // whiskers
        for (i in 0..2) {
            val y = h * (.60f + i * .045f)
            drawLine(Color(0xFFFFF1D9), Offset(w * .10f, y), Offset(w * .36f, y - h * .02f), strokeWidth = w * .008f)
            drawLine(Color(0xFFFFF1D9), Offset(w * .64f, y - h * .02f), Offset(w * .90f, y), strokeWidth = w * .008f)
        }
        // forehead stripes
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
            drawLine(
                Color(0x55306D2D),
                Offset(x, baseY),
                Offset(x + sway, baseY - height),
                strokeWidth = 2.5f
            )
        }
    }
}
