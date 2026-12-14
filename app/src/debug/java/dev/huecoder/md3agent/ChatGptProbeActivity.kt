package dev.huecoder.md3agent

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject

/** Separate debug-only smoke test. No chat history, tools or stored credentials. */
class ChatGptProbeActivity : Activity() {
    private val client = OkHttpClient()
    private var socket: WebSocket? = null
    private lateinit var status: TextView
    private lateinit var verify: Button
    private lateinit var test: Button
    private var login = ""
    private var thread = ""
    private var answer = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        fun label(s: String) = TextView(this).apply {
            text = s
            textSize = 18f
            layout.addView(this)
        }
        fun button(s: String, action: () -> Unit) = Button(this).apply {
            text = s
            setOnClickListener { action() }
            layout.addView(this)
        }
        label("MD3 · Проверка ChatGPT через USB")
        val key = EditText(this).apply {
            hint = "Пароль из окна на ПК"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            layout.addView(this)
        }
        button("Подключиться и проверить вход") {
            val token = key.text.toString().trim()
            if (!token.matches(Regex("[a-f0-9]{32}"))) {
                status.text = "Введите 32 символа из окна на ПК"
            } else {
                key.text.clear()
                disconnect("Подключение…")
                val req = Request.Builder().url("ws://127.0.0.1:47891")
                    .header("Authorization", "Bearer $token").build()
                socket = client.newWebSocket(req, listener)
            }
        }
        status = label("Запустите start.ps1 на своём компьютере.")
        verify = button("Открыть вход OpenAI") {}.apply { visibility = View.GONE }
        test = button("Отправить один тестовый запрос") {
            test.isEnabled = false
            status.text = "Ожидаю ответ…"
            rpc(4, "thread/start", JSONObject("""{"ephemeral":true,"approvalPolicy":"never","sandbox":"read-only"}"""))
        }.apply { isEnabled = false }
        button("Отключиться") { disconnect("Отключено. Вход на ПК сохраняется.") }
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun disconnect(message: String) {
        socket?.cancel()
        socket = null
        verify.visibility = View.GONE
        test.isEnabled = false
        status.text = message
        login = ""
        thread = ""
        answer = ""
    }

    private fun rpc(id: Int, method: String, params: JSONObject) {
        socket?.send(JSONObject().put("id", id).put("method", method).put("params", params).toString())
    }

    private fun account() = rpc(2, "account/read", JSONObject().put("refreshToken", false))

    private val listener = object : WebSocketListener() {
        override fun onOpen(ws: WebSocket, response: Response) {
            ws.send("""{"id":1,"method":"initialize","params":{"clientInfo":{"name":"md3_poc","version":"0.1"}}}""")
        }
        override fun onMessage(ws: WebSocket, text: String) {
            runOnUiThread {
                if (socket === ws) runCatching { receive(JSONObject(text)) }
                    .onFailure { disconnect("Неожиданный ответ Codex. Проверьте версию.") }
            }
        }
        override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
            runOnUiThread { if (socket === ws) disconnect("Проверьте USB, пароль и сервер Codex.") }
        }
        override fun onClosing(ws: WebSocket, code: Int, reason: String) {
            runOnUiThread { if (socket === ws) disconnect("Сервер закрыл соединение.") }
        }
    }

    private fun receive(msg: JSONObject) {
        if (msg.has("error")) return disconnect("Ошибка Codex на шаге ${msg.optInt("id")}. Проверьте вход и сеть.")
        if (msg.has("method") && msg.has("id")) return disconnect("Запрос инструмента отклонён.")
        val result = msg.optJSONObject("result") ?: JSONObject()
        when (msg.optInt("id", -1)) {
            1 -> {
                socket?.send("""{"method":"initialized"}""")
                account()
            }
            2 -> when (result.optJSONObject("account")?.optString("type")) {
                "chatgpt" -> {
                    verify.visibility = View.GONE
                    status.text = "Вход через ChatGPT подтверждён. Тест расходует лимит Codex."
                    test.isEnabled = true
                }
                null -> if (login.isEmpty()) {
                    status.text = "Запрашиваю код входа…"
                    rpc(3, "account/login/start", JSONObject().put("type", "chatgptDeviceCode"))
                } else disconnect("Вход не подтверждён.")
                else -> disconnect("Нужен профиль ChatGPT. Другой способ оплаты не используется.")
            }
            3 -> {
                val uri = Uri.parse(result.getString("verificationUrl"))
                require(uri.scheme == "https" && uri.authority in setOf("auth.openai.com", "chatgpt.com"))
                login = result.getString("loginId")
                status.text = "Код для ввода на сайте OpenAI: ${result.getString("userCode")}\nПосле входа вернитесь сюда."
                verify.visibility = View.VISIBLE
                verify.setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
            4 -> {
                thread = result.getJSONObject("thread").getString("id")
                val input = JSONObject().put("type", "text").put("text", "Без инструментов ответь ровно: MD3 OK")
                rpc(5, "turn/start", JSONObject().put("threadId", thread).put("input", JSONArray().put(input)))
            }
        }
        val p = msg.optJSONObject("params") ?: return
        when (msg.optString("method")) {
            "account/login/completed" -> if (login.isNotEmpty() && p.optString("loginId") == login) {
                if (p.optBoolean("success")) account() else disconnect("Вход отменён или код истёк.")
            }
            "item/completed" -> if (thread.isNotEmpty() && p.optString("threadId") == thread) {
                val item = p.getJSONObject("item")
                if (item.optString("type") == "agentMessage") answer = item.getString("text")
            }
            "turn/completed" -> if (thread.isNotEmpty() && p.optString("threadId") == thread) {
                val ok = p.getJSONObject("turn").optString("status") == "completed"
                disconnect(if (ok && answer.isNotBlank()) "Ответ модели: $answer" else "Запрос не завершён успешно.")
            }
        }
    }

    override fun onDestroy() {
        socket?.cancel()
        socket = null
        super.onDestroy()
    }
}
