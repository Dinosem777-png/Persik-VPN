package ru.persikvpn.app

import android.app.Activity
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.Intent
import android.widget.ScrollView
import android.widget.FrameLayout
import android.graphics.Typeface
import android.widget.ImageView
import android.animation.ObjectAnimator
import android.animation.AnimatorSet
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class PairingActivity : Activity() {
    private val api = "https://109-120-140-211.sslip.io"
    private val alias = "persik_vpn_session_key"
    private lateinit var input: EditText
    private lateinit var info: TextView
    private lateinit var action: TextView

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radius: Int, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )

        val scroll = ScrollView(this).apply {
            setFillViewport(true)
            setBackgroundResource(R.drawable.grass_background)
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(48), dp(18), dp(30))
        }
        scroll.addView(page, FrameLayout.LayoutParams(-1, -1))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rounded(0xD9083517.toInt(), 30, 0x8879C65C.toInt())
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }
        page.addView(panel, LinearLayout.LayoutParams(-1, -2))

        val mascot = ImageView(this).apply {
            setImageResource(R.drawable.persik_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        panel.addView(mascot, LinearLayout.LayoutParams(dp(250), dp(220)).apply {
            gravity = Gravity.CENTER
        })
        val pulse = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(mascot, "scaleX", 0.97f, 1.04f),
                ObjectAnimator.ofFloat(mascot, "scaleY", 0.97f, 1.04f)
            )
            duration = 1700
            interpolator = AccelerateDecelerateInterpolator()
        }
        pulse.start()

        panel.addView(TextView(this).apply {
            text = "Персик VPN"
            textSize = 30f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(0xFFFFF8E8.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))

        panel.addView(TextView(this).apply {
            text = "Подключи свой Telegram-аккаунт"
            textSize = 16f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(0xFFFFC21A.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        })

        input = EditText(this).apply {
            hint = "Код привязки из Telegram"
            setSingleLine(true)
            textSize = 17f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(0xFF17351D.toInt())
            setHintTextColor(0xFF718174.toInt())
            setPadding(dp(17), dp(13), dp(17), dp(13))
            background = rounded(0xFFF5FFF2.toInt(), 17, 0xFFFFC21A.toInt())
            setSelectAllOnFocus(false)
        }
        panel.addView(input, LinearLayout.LayoutParams(-1, dp(54)))

        info = TextView(this).apply {
            text = "1. Открой бота Персик VPN.\n2. Нажми «Привязать приложение».\n3. Скопируй код и вставь сюда. Код действует 10 минут."
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(0xFFE7F4E2.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(15), dp(4), dp(17))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        panel.addView(info, LinearLayout.LayoutParams(-1, -2))

        action = TextView(this).apply {
            text = "ПРИВЯЗАТЬ ПРИЛОЖЕНИЕ"
            textSize = 15f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(0xFFFF8500.toInt(), 19)
            elevation = dp(5).toFloat()
            setPadding(dp(12), dp(16), dp(12), dp(16))
            setOnClickListener { pair() }
        }
        panel.addView(action, LinearLayout.LayoutParams(-1, -2))

        val telegramButton = TextView(this).apply {
            text = "✈  ПЕРЕЙТИ В TELEGRAM"
            textSize = 14f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(0xFFFFF8E8.toInt())
            gravity = Gravity.CENTER
            background = rounded(0xFF174B2A.toInt(), 19, 0xFF8ACB68.toInt())
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Persikkvpn_bot")))
            }
        }
        panel.addView(telegramButton, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(10)
        })

        setContentView(scroll)
    }

    private fun pair() {
        val code = input.text.toString().trim()
        if (code.length !in 8..64) {
            info.text = "Проверь код из Telegram."
            return
        }
        action.isEnabled = false
        info.text = "Подключаем приложение…"
        Thread {
            try {
                val pairResponse = request(
                    "POST", "/v1/pair",
                    JSONObject().put("code", code).toString(), null
                )
                val token = JSONObject(pairResponse).getString("access_token")
                saveToken(token)

                var message = "Приложение успешно привязано!"
                try {
                    val configResponse = request("GET", "/v1/config", null, token)
                    val config = JSONObject(configResponse).getString("config")
                    openFileOutput("persik-wireguard.conf", MODE_PRIVATE).use {
                        it.write(config.toByteArray(Charsets.UTF_8))
                    }
                    message += "\nVPN-конфигурация получена."
                } catch (e: Exception) {
                    message += "\nПодписка пока не активна или конфигурация недоступна. После активации подключение станет доступно."
                }
                runOnUiThread {
                    info.text = message
                    action.text = "ГОТОВО"
                    action.isEnabled = true
                    action.setOnClickListener {
                        setResult(Activity.RESULT_OK)
                        finish()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    info.text = "Не удалось привязать: ${e.message ?: "проверь код и интернет"}"
                    action.isEnabled = true
                }
            }
        }.start()
    }

    private fun request(method: String, path: String, body: String?, token: String?): String {
        val connection = (URL(api + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (status !in 200..299) {
                val detail = try { JSONObject(response).optString("detail", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException(detail)
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun saveToken(token: String) {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        getSharedPreferences("persik_secure", MODE_PRIVATE).edit()
            .putString("token_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token_data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}