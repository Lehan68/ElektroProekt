package ru.elektroproekt.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.URLDecoder
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ChatGptAccount(
    val email: String,
    val subject: String,
    val clientId: String,
    val hostId: String,
    val idToken: String,
    val accessToken: String,
    val refreshToken: String,
    val scopes: Set<String>,
    val expiresAtMillis: Long
) {
    val canUsePlan: Boolean get() = scopes.contains("chatgpt.tokens.use.direct")
}

data class ChatGptModel(val slug: String, val displayName: String)
data class ChatGptTurn(val role: String, val text: String)

object ChatGptPlanClient {
    private const val AUTH = "https://auth.openai.com"
    private const val AUTHORIZE_URL = "$AUTH/api/accounts/authorize"
    private const val TOKEN_URL = "$AUTH/api/accounts/oauth/token"
    private const val REVOKE_URL = "$AUTH/api/accounts/oauth/revoke"
    private const val JWKS_URL = "$AUTH/.well-known/jwks.json"
    private const val API = "https://api.openai.com/v1"
    private const val RESOURCE = "https://api.openai.com/v1"
    private const val STORE = "chatgpt_secure_store"
    private const val ACCOUNT_KEY = "encrypted_account"
    private const val HISTORY_KEY = "encrypted_chat_history"
    private const val MAX_HISTORY_TURNS = 80
    private const val MAX_HISTORY_CHARS = 120_000
    private const val MAX_HISTORY_TURN_CHARS = 20_000
    private const val HOST_KEY = "host_id"
    private const val KEY_ALIAS = "electroproject.chatgpt.oauth.v1"
    private const val CALLBACK_PATH = "/auth/callback"
    private val worker = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private val secureRandom = SecureRandom()

    fun currentAccount(context: Context): ChatGptAccount? {
        val encrypted = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            .getString(ACCOUNT_KEY, null) ?: return null
        return runCatching {
            val plain = decrypt(context, Base64.decode(encrypted, Base64.NO_WRAP))
            fromJson(JSONObject(String(plain, Charsets.UTF_8)))
        }.getOrNull()
    }

    private fun historyStorageKey(projectId: String): String {
        val safeId = projectId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(80)
        return HISTORY_KEY + "_" + safeId.ifBlank { "default" }
    }

    fun migrateLegacyHistoryToProject(context: Context, projectId: String) {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val key = historyStorageKey(projectId)
        if (prefs.contains(key)) return
        val legacy = prefs.getString(HISTORY_KEY, null) ?: return
        prefs.edit().putString(key, legacy).remove(HISTORY_KEY).apply()
    }

    fun loadHistory(context: Context, projectId: String): List<ChatGptTurn> {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val key = historyStorageKey(projectId)
        var encoded = prefs.getString(key, null)
        if (encoded == null) {
            // Migrate the previous single encrypted conversation into the first opened project.
            encoded = prefs.getString(HISTORY_KEY, null)
            if (encoded != null) {
                prefs.edit().putString(key, encoded).remove(HISTORY_KEY).apply()
            }
        }
        if (encoded == null) return emptyList()
        return runCatching {
            val plain = decrypt(context, Base64.decode(encoded, Base64.NO_WRAP))
            val array = JSONArray(String(plain, Charsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val role = item.optString("role")
                    val text = item.optString("text")
                    if ((role == "user" || role == "assistant") && text.isNotBlank()) {
                        add(ChatGptTurn(role, text))
                    }
                }
            }.takeLast(MAX_HISTORY_TURNS)
        }.getOrDefault(emptyList())
    }

    fun saveHistory(context: Context, projectId: String, turns: List<ChatGptTurn>): Boolean = runCatching {
        val bounded = mutableListOf<ChatGptTurn>()
        var remaining = MAX_HISTORY_CHARS
        turns.asReversed().take(MAX_HISTORY_TURNS).forEach { turn ->
            if (remaining <= 0 || (turn.role != "user" && turn.role != "assistant")) return@forEach
            val clipped = turn.text.takeLast(minOf(turn.text.length, MAX_HISTORY_TURN_CHARS, remaining))
            if (clipped.isNotBlank()) {
                bounded.add(ChatGptTurn(turn.role, clipped))
                remaining -= clipped.length
            }
        }
        val array = JSONArray()
        bounded.asReversed().forEach { turn ->
            array.put(JSONObject().put("role", turn.role).put("text", turn.text))
        }
        val encrypted = encrypt(context, array.toString().toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            .edit().putString(historyStorageKey(projectId), encoded).apply()
    }.isSuccess

    fun clearHistory(context: Context, projectId: String) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            .edit().remove(historyStorageKey(projectId)).apply()
    }

    fun signIn(
        context: Context,
        requestConsentAgain: Boolean = false,
        onFinished: (Result<ChatGptAccount>) -> Unit
    ) {
        var server: ServerSocket? = null
        try {
            val previous = currentAccount(context)
            val hostId = getHostId(context)
            val callbackServer = ServerSocket()
            callbackServer.reuseAddress = false
            callbackServer.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 1)
            callbackServer.soTimeout = 300_000
            server = callbackServer

            val redirectUri = "http://127.0.0.1:${callbackServer.localPort}$CALLBACK_PATH"
            val state = randomText(32)
            val nonce = randomText(32)
            val verifier = randomText(64)
            val challenge = Base64.encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )

            val params = linkedMapOf(
                "client_id" to (previous?.clientId ?: "dynamic_agent_client"),
                "ext_agent_host_id" to hostId,
                "response_type" to "code",
                "redirect_uri" to redirectUri,
                "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
                "resource" to RESOURCE,
                "state" to state,
                "nonce" to nonce,
                "code_challenge_method" to "S256",
                "code_challenge" to challenge
            )
            if (previous == null) params["agent_name_hint"] = "ЭлектроПроект"
            else {
                params["id_token_hint"] = previous.idToken
                if (previous.email.isNotBlank()) params["login_hint"] = previous.email
            }
            if (requestConsentAgain) params["prompt"] = "consent"
            val authUrl = AUTHORIZE_URL + "?" + params.entries.joinToString("&") {
                "${enc(it.key)}=${enc(it.value)}"
            }

            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
            } catch (error: Exception) {
                callbackServer.close()
                throw IOException("Не удалось открыть системный браузер: ${error.message ?: "ошибка запуска"}")
            }

            worker.execute {
                val result = runCatching {
                    val callback = waitForCallback(callbackServer, state)
                    val code = callback["code"] ?: throw IOException(
                        callback["error_description"] ?: callback["error"] ?: "Авторизация отменена."
                    )
                    val clientId = callback["client_id"] ?: previous?.clientId
                        ?: throw IOException("OpenAI не вернул идентификатор регистрации приложения.")
                    if (previous != null && clientId != previous.clientId) {
                        throw IOException("OpenAI вернул другую регистрацию. Старое подключение сохранено.")
                    }

                    val tokens = exchangeCode(clientId, code, verifier, redirectUri)
                    val idToken = tokens.optString("id_token")
                    if (idToken.isBlank()) throw IOException("В ответе авторизации отсутствует ID token.")
                    val claims = verifyIdToken(idToken, clientId, nonce)
                    val subject = claims.getString("sub")
                    if (previous != null && previous.subject != subject) {
                        throw IOException("Подтверждён другой аккаунт ChatGPT. Старые данные не заменены.")
                    }

                    val access = tokens.optString("access_token")
                    val refresh = tokens.optString("refresh_token", previous?.refreshToken.orEmpty())
                    if (access.isBlank() || refresh.isBlank()) {
                        throw IOException("OpenAI не выдал токены доступа и обновления.")
                    }
                    val granted = tokens.optString(
                        "scope", callback["scope"] ?: previous?.scopes?.joinToString(" ").orEmpty()
                    ).split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

                    val account = ChatGptAccount(
                        email = claims.optString("email", previous?.email.orEmpty()),
                        subject = subject,
                        clientId = clientId,
                        hostId = hostId,
                        idToken = idToken,
                        accessToken = access,
                        refreshToken = refresh,
                        scopes = granted,
                        expiresAtMillis = System.currentTimeMillis() +
                            tokens.optLong("expires_in", 3600L) * 1000L
                    )
                    saveAccount(context, account)
                    account
                }
                runCatching { callbackServer.close() }
                main.post { onFinished(result) }
            }
        } catch (error: Exception) {
            runCatching { server?.close() }
            onFinished(Result.failure(error))
        }
    }

    fun loadModels(context: Context, onFinished: (Result<List<ChatGptModel>>) -> Unit) {
        worker.execute {
            val result = runCatching {
                val account = freshAccount(context)
                val root = apiGet("$API/models", account.accessToken)
                val array = root.optJSONArray("models") ?: root.optJSONArray("data") ?: JSONArray()
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val slug = item.optString("slug", item.optString("id"))
                        val display = item.optString("display_name", item.optString("name", slug))
                        if (slug.isNotBlank() && item.optString("visibility", "list") == "list") {
                            add(ChatGptModel(slug, display))
                        }
                    }
                }
            }
            main.post { onFinished(result) }
        }
    }

    fun ask(
        context: Context,
        model: String,
        projectContext: String,
        history: List<ChatGptTurn>,
        onDelta: (String) -> Unit,
        onFinished: (Result<Unit>) -> Unit
    ) {
        worker.execute {
            val result = runCatching {
                var account = freshAccount(context)
                try {
                    streamResponse(account, model, projectContext, history, onDelta)
                } catch (error: ApiException) {
                    if (error.status != 401) throw error
                    account = refreshAccount(context, account)
                    streamResponse(account, model, projectContext, history, onDelta)
                }
            }
            main.post { onFinished(result) }
        }
    }

    fun disconnect(context: Context, onFinished: (String) -> Unit) {
        worker.execute {
            val account = currentAccount(context)
            if (account == null) {
                main.post { onFinished("Аккаунт уже отключён.") }
                return@execute
            }
            val revoked = runCatching {
                val connection = URL(REVOKE_URL).openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val body = form(
                    mapOf(
                        "token" to account.refreshToken,
                        "token_type_hint" to "refresh_token",
                        "client_id" to account.clientId
                    )
                )
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                connection.disconnect()
                status == 200
            }.getOrDefault(false)
            clearAccount(context)
            val message = if (revoked) {
                "Аккаунт отключён, сессия отозвана."
            } else {
                "Локальные токены удалены. Удалённое отключение не подтверждено; при необходимости отключи приложение в настройках ChatGPT."
            }
            main.post { onFinished(message) }
        }
    }

    fun openUsageSettings(context: Context) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/settings/usage")))
    }

    private fun waitForCallback(server: ServerSocket, expectedState: String): Map<String, String> {
        while (true) {
            val client = server.accept()
            var callback: Map<String, String>? = null
            client.use { socket ->
                if (!socket.inetAddress.isLoopbackAddress) return@use
                socket.soTimeout = 15_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
                val requestLine = reader.readLine() ?: return@use
                var count = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    count++
                    if (count > 40) throw IOException("Слишком много HTTP-заголовков в callback.")
                }
                val parts = requestLine.split(" ")
                if (parts.size < 2 || parts[0] != "GET") return@use
                val uri = URI("http://127.0.0.1:${server.localPort}${parts[1]}")
                if (uri.rawPath != CALLBACK_PATH) return@use
                val query = parseQuery(uri.rawQuery.orEmpty())
                val pageText = if (query["error"] != null) {
                    "Авторизация ChatGPT не завершена. Вернись в приложение."
                } else {
                    "Авторизация принята. Вернись в приложение «ЭлектроПроект»."
                }
                writeCallbackResponse(socket, pageText)
                if (query["state"] != expectedState) {
                    throw IOException("OAuth state не совпал. Повтори вход в ChatGPT.")
                }
                if (query["error"] != null) {
                    throw IOException(query["error_description"] ?: query["error"]!!)
                }
                callback = query
            }
            if (callback != null) return callback!!
        }
    }

    private fun writeCallbackResponse(socket: Socket, text: String) {
        val html = "<!doctype html><html lang=\"ru\"><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>ЭлектроПроект</title><body style=\"font:16px sans-serif;padding:24px\">" +
            "<h2>ЭлектроПроект</h2><p>$text</p><p>Это окно можно закрыть.</p></body></html>"
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n"
        socket.getOutputStream().use {
            it.write(header.toByteArray(Charsets.US_ASCII))
            it.write(bytes)
            it.flush()
        }
    }

    private fun exchangeCode(clientId: String, code: String, verifier: String, redirectUri: String): JSONObject =
        postTokenForm(
            mapOf(
                "grant_type" to "authorization_code",
                "client_id" to clientId,
                "code" to code,
                "code_verifier" to verifier,
                "redirect_uri" to redirectUri,
                "resource" to RESOURCE
            )
        )

    private fun postTokenForm(values: Map<String, String>): JSONObject {
        val connection = URL(TOKEN_URL).openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        connection.setRequestProperty("Accept", "application/json")
        connection.outputStream.use { it.write(form(values).toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val body = readBody(connection, status)
        connection.disconnect()
        if (status !in 200..299) {
            val detail = runCatching {
                val json = JSONObject(body)
                json.optString("error_description").ifBlank { json.optString("error") }
            }.getOrDefault("")
            throw IOException("Не удалось завершить вход ChatGPT ($status): ${detail.ifBlank { body.take(250) }}")
        }
        return JSONObject(body)
    }

    private fun freshAccount(context: Context): ChatGptAccount {
        val account = currentAccount(context) ?: throw IOException("Сначала подключи ChatGPT.")
        return if (account.expiresAtMillis > System.currentTimeMillis() + 90_000L) {
            account
        } else {
            refreshAccount(context, account)
        }
    }

    private fun refreshAccount(context: Context, account: ChatGptAccount): ChatGptAccount {
        if (account.refreshToken.isBlank()) throw IOException("Сессия истекла. Подключи ChatGPT повторно.")
        val tokens = postTokenForm(
            mapOf(
                "grant_type" to "refresh_token",
                "client_id" to account.clientId,
                "refresh_token" to account.refreshToken,
                "resource" to RESOURCE
            )
        )
        val scopeText = tokens.optString("scope", account.scopes.joinToString(" "))
        val updated = account.copy(
            accessToken = tokens.optString("access_token").ifBlank { account.accessToken },
            refreshToken = tokens.optString("refresh_token").ifBlank { account.refreshToken },
            idToken = tokens.optString("id_token").ifBlank { account.idToken },
            scopes = scopeText.split(Regex("\\s+")).filter { it.isNotBlank() }.toSet(),
            expiresAtMillis = System.currentTimeMillis() + tokens.optLong("expires_in", 3600L) * 1000L
        )
        if (updated.accessToken.isBlank()) throw IOException("OpenAI не вернул токен доступа.")
        saveAccount(context, updated)
        return updated
    }

    private fun apiGet(url: String, token: String): JSONObject {
        val connection = URL(url).openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        val status = connection.responseCode
        val body = readBody(connection, status)
        connection.disconnect()
        if (status !in 200..299) throw ApiException(status, friendlyError(status, body))
        return JSONObject(body)
    }

    private fun streamResponse(
        account: ChatGptAccount,
        model: String,
        projectContext: String,
        history: List<ChatGptTurn>,
        onDelta: (String) -> Unit
    ) {
        if (!account.canUsePlan) {
            throw IOException("В разрешениях ChatGPT нет chatgpt.tokens.use.direct. Нажми «Повторить подключение» и разреши использование плана.")
        }
        val input = JSONArray()
        input.put(
            JSONObject().put("role", "developer").put(
                "content", JSONArray().put(
                    JSONObject().put("type", "input_text").put(
                        "text",
                        "Ты — технический помощник приложения «ЭлектроПроект». Отвечай по-русски. " +
                            "Не придумывай отсутствующие параметры. Отделяй данные от предположений. " +
                            "По электробезопасности перечисляй проверки для квалифицированного специалиста. " +
                            "Пользовательская модель проекта сама по себе не подтверждает соответствие нормам.\n\n" +
                            "Текущий контекст проекта:\n$projectContext"
                    )
                )
            )
        )
        history.takeLast(16).forEach { turn ->
            if (turn.role == "user" || turn.role == "assistant") {
                input.put(
                    JSONObject().put("role", turn.role).put(
                        "content", JSONArray().put(
                            JSONObject().put("type", "input_text").put("text", turn.text)
                        )
                    )
                )
            }
        }
        val body = JSONObject()
            .put("model", model)
            .put("input", input)
            .put("store", false)
            .put("stream", true)

        val connection = URL("$API/responses").openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 25_000
        connection.readTimeout = 120_000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${account.accessToken}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "text/event-stream")
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val status = connection.responseCode
        if (status !in 200..299) {
            val errorBody = readBody(connection, status)
            connection.disconnect()
            throw ApiException(status, friendlyError(status, errorBody))
        }

        var completed = false
        var eventName = ""
        val data = StringBuilder()
        fun consume() {
            if (data.length == 0) {
                eventName = ""
                return
            }
            val raw = data.toString().trim()
            data.setLength(0)
            if (raw == "[DONE]") {
                completed = true
                eventName = ""
                return
            }
            val event = JSONObject(raw)
            when (event.optString("type", eventName)) {
                "response.output_text.delta" -> {
                    val delta = event.optString("delta")
                    if (delta.isNotEmpty()) main.post { onDelta(delta) }
                }
                "response.completed" -> completed = true
                "response.failed", "error" -> {
                    val response = event.optJSONObject("response")
                    val error = response?.optJSONObject("error") ?: event.optJSONObject("error")
                    val message = error?.optString("message").orEmpty()
                        .ifBlank { error?.optString("code").orEmpty() }
                        .ifBlank { "OpenAI завершил запрос с ошибкой." }
                    throw IOException(message)
                }
                "response.incomplete" -> throw IOException("Ответ ChatGPT завершился не полностью.")
            }
            eventName = ""
        }

        try {
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    when {
                        line.isEmpty() -> consume()
                        line.startsWith("event:") -> eventName = line.substringAfter(":").trim()
                        line.startsWith("data:") -> {
                            if (data.length > 0) data.append('\n')
                            data.append(line.substringAfter(":").trimStart())
                        }
                    }
                }
                consume()
            }
        } finally {
            connection.disconnect()
        }
        if (!completed) throw IOException("Поток оборвался до завершения ответа ChatGPT.")
    }

    private class ApiException(val status: Int, message: String) : IOException(message)

    private fun friendlyError(status: Int, body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull()
        val error = root?.optJSONObject("error")
        val code = error?.optString("code").orEmpty()
        val detail = error?.optString("message").orEmpty().ifBlank {
            root?.optString("detail").orEmpty()
        }
        return when (code) {
            "subscription_sharing_user_not_eligible" ->
                "Этот аккаунт, тариф или рабочая область пока не допущены к использованию плана ChatGPT в приложении."
            "subscription_sharing_usage_limit_exceeded" ->
                "Достигнут лимит использования плана ChatGPT для приложений. Проверь лимиты в настройках ChatGPT."
            "subscription_sharing_usage_unavailable" ->
                "Сервис проверки лимитов ChatGPT временно недоступен. Повтори позже."
            else -> when (status) {
                401 -> "Авторизация ChatGPT истекла или не принята. Повтори подключение."
                403 -> "OpenAI запретил запрос (403). ${detail.take(180)}"
                429 -> "Достигнут лимит запросов ChatGPT. ${detail.take(180)}"
                503 -> "Маршрут ChatGPT временно недоступен (503). Повтори позже."
                else -> "Ошибка OpenAI ($status): ${detail.ifBlank { body.take(180) }}"
            }
        }
    }

    private fun verifyIdToken(token: String, clientId: String, nonce: String): JSONObject {
        val parts = token.split(".")
        if (parts.size != 3) throw IOException("OpenAI вернул некорректный ID token.")
        val header = JSONObject(String(Base64.decode(parts[0], Base64.URL_SAFE), Charsets.UTF_8))
        val claims = JSONObject(String(Base64.decode(parts[1], Base64.URL_SAFE), Charsets.UTF_8))
        if (header.optString("alg") != "RS256") throw IOException("Неподдерживаемый алгоритм подписи ID token.")
        val kid = header.optString("kid")
        if (kid.isBlank()) throw IOException("В ID token отсутствует идентификатор ключа.")

        val keys = getJson(JWKS_URL).optJSONArray("keys") ?: throw IOException("Не удалось получить ключи OpenAI.")
        var modulus: String? = null
        var exponent: String? = null
        for (i in 0 until keys.length()) {
            val key = keys.optJSONObject(i) ?: continue
            if (key.optString("kid") == kid && key.optString("kty") == "RSA" &&
                key.optString("alg", "RS256") == "RS256") {
                modulus = key.optString("n")
                exponent = key.optString("e")
                break
            }
        }
        if (modulus.isNullOrBlank() || exponent.isNullOrBlank()) {
            throw IOException("Ключ подписи OpenAI не найден.")
        }
        val n = BigInteger(1, Base64.decode(modulus, Base64.URL_SAFE or Base64.NO_PADDING))
        val e = BigInteger(1, Base64.decode(exponent, Base64.URL_SAFE or Base64.NO_PADDING))
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(publicKey)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        val signature = Base64.decode(parts[2], Base64.URL_SAFE or Base64.NO_PADDING)
        if (!verifier.verify(signature)) throw IOException("Подпись ID token OpenAI недействительна.")

        val now = System.currentTimeMillis() / 1000L
        if (claims.optString("iss") != AUTH) throw IOException("Недоверенный издатель ID token.")
        val audience = claims.opt("aud")
        val audienceMatches = when (audience) {
            is String -> audience == clientId
            is JSONArray -> (0 until audience.length()).any { audience.optString(it) == clientId }
            else -> false
        }
        if (!audienceMatches) throw IOException("ID token выдан для другого приложения.")
        if (claims.optLong("exp", 0L) < now - 60L) throw IOException("ID token уже истёк.")
        if (claims.optString("nonce") != nonce) throw IOException("Nonce ID token не совпал.")
        if (claims.optString("sub").isBlank()) throw IOException("ID token не содержит subject.")
        return claims
    }

    private fun getJson(url: String): JSONObject {
        val connection = URL(url).openConnection() as java.net.HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 20_000
        connection.readTimeout = 20_000
        val status = connection.responseCode
        val body = readBody(connection, status)
        connection.disconnect()
        if (status !in 200..299) throw IOException("Не удалось получить данные OpenAI ($status).")
        return JSONObject(body)
    }

    private fun readBody(connection: java.net.HttpURLConnection, status: Int): String {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        if (stream == null) return ""
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > 2_000_000) throw IOException("Ответ сервера слишком большой.")
                output.write(buffer, 0, count)
            }
            String(output.toByteArray(), Charsets.UTF_8)
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { item ->
            val index = item.indexOf('=')
            if (index < 0) null
            else dec(item.substring(0, index)) to dec(item.substring(index + 1))
        }.toMap()
    }

    private fun randomText(size: Int): String {
        val bytes = ByteArray(size)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String) = URLDecoder.decode(value, "UTF-8")
    private fun form(values: Map<String, String>) =
        values.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    private fun getHostId(context: Context): String {
        val prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val existing = prefs.getString(HOST_KEY, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "urn:uuid:${UUID.randomUUID()}"
        prefs.edit().putString(HOST_KEY, created).apply()
        return created
    }

    private fun saveAccount(context: Context, account: ChatGptAccount) {
        val encrypted = encrypt(context, toJson(account).toString().toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
            .edit().putString(ACCOUNT_KEY, encoded).apply()
    }

    private fun clearAccount(context: Context) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().remove(ACCOUNT_KEY).apply()
    }

    private fun toJson(account: ChatGptAccount) = JSONObject().apply {
        put("email", account.email)
        put("subject", account.subject)
        put("client_id", account.clientId)
        put("host_id", account.hostId)
        put("id_token", account.idToken)
        put("access_token", account.accessToken)
        put("refresh_token", account.refreshToken)
        put("scopes", JSONArray(account.scopes.toList()))
        put("expires_at", account.expiresAtMillis)
    }

    private fun fromJson(json: JSONObject) = ChatGptAccount(
        email = json.optString("email"),
        subject = json.getString("subject"),
        clientId = json.getString("client_id"),
        hostId = json.getString("host_id"),
        idToken = json.getString("id_token"),
        accessToken = json.getString("access_token"),
        refreshToken = json.getString("refresh_token"),
        scopes = json.optJSONArray("scopes").let { array ->
            if (array == null) emptySet()
            else (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }.toSet()
        },
        expiresAtMillis = json.optLong("expires_at")
    )

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) return store.getKey(KEY_ALIAS, null) as SecretKey
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(context: Context, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(context: Context, data: ByteArray): ByteArray {
        if (data.size <= 12) throw IOException("Зашифрованные данные ChatGPT повреждены.")
        val iv = data.copyOfRange(0, 12)
        val encrypted = data.copyOfRange(12, data.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted)
    }
}
