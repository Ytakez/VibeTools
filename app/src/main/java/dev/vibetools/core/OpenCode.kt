package dev.vibetools.core

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

class AiException(message: String) : Exception(message)

class OcModel(val id: String, val name: String, val providerId: String, val providerName: String, val context: String, val free: Boolean) {
    val key get() = "$providerId/$id"
}

class OcProvider(val id: String, val name: String, val methods: String, val connections: Int, val oauth: List<Pair<String, String>>)
class OcCatalog(val models: List<OcModel>, val providers: List<OcProvider>)

/** Ответ на запуск OAuth: mode == "code" значит, что код надо ввести вручную. */
class OcOAuthAttempt(val attemptId: String, val mode: String, val url: String, val instructions: String)

/**
 * Клиент OpenCode Server. Те же запросы, что делает YouCode:
 * /api/model, /api/integration, /api/session, /api/session/{id}/prompt, /api/session/{id}/message.
 */
class OpenCodeClient(baseUrl: String, private val password: String = "") {
    val root: String = baseUrl.trim().trimEnd('/')

    init {
        if (!(root.startsWith("http://") || root.startsWith("https://"))) throw AiException("Адрес OpenCode Server должен начинаться с http:// или https://")
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    fun call(method: String, path: String, body: Any? = null, readTimeoutMs: Int = 30000): Any? {
        val c = URL(root + "/" + path.trimStart('/')).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 12000
        c.readTimeout = readTimeoutMs
        c.setRequestProperty("Accept", "application/json")
        if (password.isNotBlank()) c.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString("opencode:$password".toByteArray(Charsets.UTF_8)))
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            if (body != null) c.outputStream.use { it.write(Json.write(body).toByteArray(Charsets.UTF_8)) }
            val status = c.responseCode
            val raw = (if (status in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw AiException("HTTP $status: ${raw.take(250)}")
            return if (raw.isBlank()) emptyMap<String, Any?>() else Json.parse(raw)
        } catch (e: JsonError) {
            throw AiException("Сервер вернул не JSON: ${e.message}")
        } finally {
            c.disconnect()
        }
    }

    // ---------- каталог и провайдеры ----------
    fun catalog(): OcCatalog {
        val models = call("GET", "api/model").asMap()
        val rows = models?.l("data") ?: models?.l("models") ?: emptyList()
        val loaded = rows.mapNotNull { r ->
            val m = r.asMap() ?: return@mapNotNull null
            val id = m.s("id").ifBlank { return@mapNotNull null }
            val pid = m.s("providerID").ifBlank { m.m("provider")?.s("id").orEmpty() }.ifBlank { return@mapNotNull null }
            val pname = m.m("provider")?.s("name")?.ifBlank { null } ?: pid
            val ctx = m.m("limit")?.get("context").num().takeIf { it > 0 }?.let { if (it >= 1000) "${it / 1000}k" else it.toString() } ?: "OpenCode"
            OcModel(id, m.s("name").ifBlank { id }, pid, pname, ctx, pid == "opencode" && (id.endsWith("-free") || id == "big-pickle"))
        }.distinctBy { it.key }

        // Провайдеры — отдельный запрос; если он упал, каталог моделей всё равно полезен.
        val providers = runCatching {
            (call("GET", "api/integration").asMap()?.l("data") ?: emptyList()).mapNotNull { r ->
                val it = r.asMap() ?: return@mapNotNull null
                val id = it.s("id").ifBlank { return@mapNotNull null }
                val methods = (it.l("methods") ?: emptyList()).mapNotNull { x -> x.asMap() }
                OcProvider(
                    id, it.s("name").ifBlank { id },
                    methods.map { x -> x.s("label").ifBlank { x.s("type") } }.distinct().joinToString(" · ").ifBlank { "OpenCode provider" },
                    it.l("connections")?.size ?: 0,
                    methods.filter { x -> x.s("type") == "oauth" && x.s("id").isNotBlank() }.map { x -> x.s("id") to x.s("label").ifBlank { "Войти" } },
                )
            }
        }.getOrDefault(emptyList())
        return OcCatalog(loaded, providers)
    }

    fun connectKey(integrationId: String, apiKey: String) {
        call("POST", "api/integration/${enc(integrationId)}/connect/key", mapOf("key" to apiKey.trim()))
    }

    fun oauthStart(integrationId: String, methodId: String): OcOAuthAttempt {
        val r = call("POST", "api/integration/${enc(integrationId)}/connect/oauth", mapOf("methodID" to methodId)).asMap() ?: emptyMap()
        val d = r.m("data") ?: r
        return OcOAuthAttempt(d.s("attemptID"), d.s("mode"), d.s("url"), d.s("instructions"))
    }

    fun oauthStatus(integrationId: String, attemptId: String): String =
        runCatching { call("GET", "api/integration/${enc(integrationId)}/connect/oauth/${enc(attemptId)}").asMap()?.m("data")?.s("status")?.ifBlank { null } ?: "pending" }
            .getOrDefault("pending")

    fun oauthComplete(integrationId: String, attemptId: String, code: String) {
        call("POST", "api/integration/${enc(integrationId)}/connect/oauth/${enc(attemptId)}/complete", mapOf("code" to code.trim()))
    }

    // ---------- вопрос модели ----------
    /** Создаёт сессию, отправляет prompt и ждёт ответ. onStage — короткие статусы для интерфейса. */
    fun ask(model: OcModel, prompt: String, agent: String = "chat", onStage: (String) -> Unit = {}, maxWaitMs: Long = 5 * 60_000L, pollMs: Long = 1000): String {
        onStage("Создаю сессию")
        val session = call("POST", "api/session", mapOf(
            "title" to "VibeTools",
            "model" to mapOf("providerID" to model.providerId, "id" to model.id),
            "agent" to agent,
        )).asMap() ?: emptyMap()
        val sid = (session.m("data")?.s("id") ?: "").ifBlank { session.s("id") }
        if (sid.isBlank()) throw AiException("OpenCode создал сессию без ID")

        onStage("Отправляю запрос")
        var direct: String? = null
        try {
            call("POST", "api/session/${enc(sid)}/prompt", mapOf("text" to prompt), readTimeoutMs = 120000)
        } catch (e: AiException) {
            val m = e.message.orEmpty()
            // Старые движки: POST /message с {model, parts} и готовым ответом.
            if (m.startsWith("HTTP 404") || m.startsWith("HTTP 405")) {
                val legacy = call("POST", "api/session/${enc(sid)}/message", mapOf(
                    "model" to mapOf("providerID" to model.providerId, "id" to model.id),
                    "parts" to listOf(mapOf("type" to "text", "text" to prompt)),
                ), readTimeoutMs = 10 * 60_000)
                direct = extractText(legacy)
            } else throw e
        }
        if (direct != null) return direct.ifBlank { throw AiException("Пустой ответ модели") }

        onStage("Модель думает")
        val deadline = System.currentTimeMillis() + maxWaitMs
        var last = ""
        var stable = 0
        while (System.currentTimeMillis() < deadline) {
            val listing = call("GET", "api/session/${enc(sid)}/message?limit=100", readTimeoutMs = 30000)
            errorOf(listing)?.let { throw AiException("Модель вернула ошибку: $it") }
            val text = extractText(listing)
            if (text.isNotBlank() && text == last) stable++ else { stable = 0; last = text }
            // Ответ не меняется несколько опросов подряд, значит модель закончила.
            if (text.isNotBlank() && stable >= 3) return text
            Thread.sleep(pollMs)
        }
        if (last.isNotBlank()) return last
        throw AiException("Модель не ответила за ${maxWaitMs / 60000} мин")
    }

    companion object {
        private fun isAssistant(m: Map<String, Any?>) = m.s("type").ifBlank { m.s("role") } == "assistant"

        private fun joinParts(parts: List<Any?>): String =
            parts.mapNotNull { it.asMap() }
                .filter { it.s("type").let { t -> t == "text" || t == "" } }   // reasoning в ответ не берём
                .map { it.s("text") }.filter { it.isNotBlank() }.joinToString("\n").trim()

        /** Текст ответа из списка сообщений сессии или из готового сообщения (legacy). */
        fun extractText(payload: Any?): String {
            val p = payload.asMap() ?: return ""
            (p.l("parts") ?: p.m("data")?.l("parts"))?.let { return joinParts(it) }
            val messages = p.l("data") ?: return ""
            val b = StringBuilder()
            for (x in messages) {
                val m = x.asMap() ?: continue
                if (!isAssistant(m)) continue
                val parts = m.l("content") ?: m.l("parts") ?: continue
                val text = joinParts(parts).ifBlank { m.s("text") }
                if (text.isNotBlank()) { if (b.isNotEmpty()) b.append('\n'); b.append(text) }
            }
            return b.toString().trim()
        }

        fun errorOf(payload: Any?): String? {
            val messages = payload.asMap()?.l("data") ?: return null
            for (i in messages.indices.reversed()) {
                val m = messages[i].asMap() ?: continue
                if (!isAssistant(m)) continue
                if (m.m("retry") != null) return null
                val e = m.m("error") ?: return null
                return e.s("message").ifBlank { e.s("name") }.ifBlank { e.s("_tag") }.ifBlank { "неизвестная ошибка" }
            }
            return null
        }
    }
}

// ================= прямые провайдеры =================
enum class DirectKind { CLAUDE, OPENAI, GEMINI }

class DirectProvider(val id: String, val name: String, val kind: DirectKind, val defaultBase: String, val defaultModel: String, val hint: String)

object DirectAi {
    val providers = listOf(
        DirectProvider("claude", "Claude (Anthropic)", DirectKind.CLAUDE, "https://api.anthropic.com", "claude-sonnet-5-5", "Ключ вида sk-ant-…"),
        DirectProvider("openai", "OpenAI", DirectKind.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini", "Ключ вида sk-…"),
        DirectProvider("deepseek", "DeepSeek", DirectKind.OPENAI, "https://api.deepseek.com", "deepseek-chat", "Ключ с platform.deepseek.com"),
        DirectProvider("gemini", "Google Gemini", DirectKind.GEMINI, "https://generativelanguage.googleapis.com", "gemini-2.5-flash", "Ключ из Google AI Studio"),
        DirectProvider("custom", "Свой (OpenAI-совместимый)", DirectKind.OPENAI, "", "", "Любой сервер с /chat/completions: Ollama, LM Studio, OpenRouter…"),
    )

    fun byId(id: String) = providers.firstOrNull { it.id == id }

    /** Один вопрос — один ответ. base и model можно переопределить (для «Своего» провайдера они обязательны). */
    fun ask(p: DirectProvider, key: String, base: String, model: String, prompt: String, timeoutMs: Int = 120000): String {
        val b = base.trim().ifBlank { p.defaultBase }.trimEnd('/')
        val m = model.trim().ifBlank { p.defaultModel }
        if (b.isBlank()) throw AiException("Укажи адрес API")
        if (m.isBlank()) throw AiException("Укажи модель")
        if (key.isBlank() && p.id != "custom") throw AiException("Нет API-ключа для ${p.name}")
        val (url, headers, body) = when (p.kind) {
            DirectKind.CLAUDE -> Triple("$b/v1/messages",
                mapOf("x-api-key" to key.trim(), "anthropic-version" to "2023-06-01"),
                mapOf("model" to m, "max_tokens" to 8000, "messages" to listOf(mapOf("role" to "user", "content" to prompt))))
            DirectKind.OPENAI -> Triple(if (b.endsWith("/chat/completions")) b else "$b/chat/completions",
                if (key.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer ${key.trim()}"),
                mapOf("model" to m, "messages" to listOf(mapOf("role" to "user", "content" to prompt))))
            DirectKind.GEMINI -> Triple("$b/v1beta/models/${URLEncoder.encode(m, "UTF-8")}:generateContent",
                mapOf("x-goog-api-key" to key.trim()),
                mapOf("contents" to listOf(mapOf("parts" to listOf(mapOf("text" to prompt))))))
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = timeoutMs; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            c.outputStream.use { it.write(Json.write(body).toByteArray(Charsets.UTF_8)) }
            val status = c.responseCode
            val raw = (if (status in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw AiException("HTTP $status: ${raw.take(250)}")
            return parseReply(p.kind, raw)
        } finally { c.disconnect() }
    }

    fun parseReply(kind: DirectKind, raw: String): String {
        val j = Json.parseOrNull(raw).asMap() ?: throw AiException("Ответ не похож на JSON")
        val text = when (kind) {
            DirectKind.CLAUDE -> (j.l("content") ?: emptyList()).mapNotNull { it.asMap() }.filter { it.s("type") == "text" }.joinToString("") { it.s("text") }
            DirectKind.OPENAI -> j.l("choices")?.firstOrNull().asMap()?.m("message")?.s("content").orEmpty()
            DirectKind.GEMINI -> j.l("candidates")?.firstOrNull().asMap()?.m("content")?.l("parts")?.joinToString("") { it.asMap()?.s("text").orEmpty() }.orEmpty()
        }
        return text.ifBlank { throw AiException("Пустой ответ модели") }
    }
}
