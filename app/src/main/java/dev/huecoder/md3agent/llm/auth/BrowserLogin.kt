package dev.huecoder.md3agent.llm.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** A single, short-lived authorization with a loopback redirect and PKCE. */
internal class BrowserLogin {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private fun nonce() = encoder.encodeToString(ByteArray(32).also(random::nextBytes))
    private val state = nonce()
    val verifier = nonce()
    val redirect = "http://127.0.0.1:1455/auth/callback"
    fun url() = "https://auth.openai.com/oauth/authorize".toHttpUrl().newBuilder()
        .addQueryParameter("response_type", "code")
        .addQueryParameter("client_id", ChatGptAuthClient.CLIENT_ID)
        .addQueryParameter("redirect_uri", redirect)
        .addQueryParameter("scope", "openid profile email offline_access")
        .addQueryParameter("code_challenge_method", "S256")
        .addQueryParameter("code_challenge", encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        .addQueryParameter("state", state)
        .addQueryParameter("id_token_add_organizations", "true")
        .addQueryParameter("codex_cli_simplified_flow", "true")
        .build()

    fun parse(target: String): String? {
        if (!target.startsWith("/auth/callback?") || '#' in target) return null
        val u = ("http://127.0.0.1:1455" + target).toHttpUrl()
        if (u.queryParameterValues("state").singleOrNull() != state) return null
        if ("error" in u.queryParameterNames) throw IllegalStateException("denied")
        return u.queryParameterValues("code").singleOrNull()?.takeIf { it.isNotBlank() }
    }

    suspend fun await(open: (String) -> Unit): String = withContext(Dispatchers.IO) {
        ServerSocket().use { server ->
            server.reuseAddress = true
            server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 1455))
            server.soTimeout = 500
            withContext(Dispatchers.Main.immediate) { open(url().toString()) }
            val start = System.nanoTime()
            while (System.nanoTime() - start < 180_000_000_000L) {
                currentCoroutineContext().ensureActive()
                val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                socket.use client@{ s ->
                    s.soTimeout = 2000
                    val line = try {
                        val input = s.getInputStream().buffered()
                        buildString {
                            while (length < 16384) {
                                val c = input.read()
                                if (c < 0 || c == 10 || c == 13) break
                                append(c.toChar())
                            }
                        }
                    } catch (_: java.io.IOException) { return@client }
                    val parts = line.split(' ')
                    val code = if (parts.size == 3 && parts[0] == "GET") parse(parts[1]) else null
                    val status = if (code != null) "200 OK" else "400 Bad Request"
                    val body = if (code != null) "Вернитесь в MD3 Agent. Приложение проверяет вход." else "Запрос отклонён."
                    runCatching {
                        s.getOutputStream().write(("HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n$body").toByteArray())
                    }
                    if (code != null) return@withContext code
                }
            }
            throw SocketTimeoutException()
        }
    }
}
