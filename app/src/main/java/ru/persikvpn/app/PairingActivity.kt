package ru.persikvpn.app

import android.app.Activity
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.Gravity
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
    private lateinit var action: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 28)
            setBackgroundResource(R.drawable.grass_background)
        }
        val mascot = ImageView(this).apply {
            setImageResource(R.drawable.persik_mascot)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(mascot, LinearLayout.LayoutParams(190, 170).apply { gravity = Gravity.CENTER })
        val pulse = AnimatorSet().apply {
            playTogether(ObjectAnimator.ofFloat(mascot, "scaleX", 0.96f, 1.04f), ObjectAnimator.ofFloat(mascot, "scaleY", 0.96f, 1.04f))
            duration = 1500
            interpolator = AccelerateDecelerateInterpolator()
        }
        pulse.start()
        root.addView(TextView(this).apply {
            text = "🍑 Персик VPN"
            textSize = 29f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(0xFFFFF8E8.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(this).apply {
            text = "Привязка через Telegram"
            textSize = 19f
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(0xFFFFC21A.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 18)
        })
        input = EditText(this).apply {
            hint = "Вставь код из Telegram"
            setSingleLine(true)
            textSize = 18f
            setTextColor(0xFF111111.toInt())
            setHintTextColor(0xFF666666.toInt())
            setPadding(18, 12, 18, 12)
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        root.addView(input, LinearLayout.LayoutParams(-1, -2))
        info = TextView(this).apply {
            text = "В Telegram отправь боту команду /link. Код действует 10 минут."
            textSize = 14f
            setTextColor(0xFFFFF8E8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 18)
        }
        root.addView(info, LinearLayout.LayoutParams(-1, -2))
        action = Button(this).apply {
            text = "ПРИВЯЗАТЬ"
            setOnClickListener { pair() }
        }
        root.addView(action, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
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