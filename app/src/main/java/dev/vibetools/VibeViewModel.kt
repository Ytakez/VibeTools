package dev.vibetools

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.vibetools.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Что показывать после ответа ИИ. */
sealed class AiResult {
    class Fix(val code: String) : AiResult()
    class Advice(val text: String) : AiResult()
}

class VibeViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)

    // ---------- редактор ----------
    var text by mutableStateOf(TextFieldValue(prefs.draft))
        private set
    var fileName by mutableStateOf(prefs.draftName)
        private set
    var langOverride by mutableStateOf<Lang?>(null)
    /** Исходник для вкладки «Правки»: файл на момент открытия или текст до первого исправления. */
    var base by mutableStateOf(prefs.draft)
        private set
    var issues by mutableStateOf<List<Issue>>(emptyList())
        private set
    var tips by mutableStateOf<List<Tip>>(emptyList())
        private set
    /** Номер строки, к которой надо прокрутить и выделить (1..N); сбрасывается после обработки. */
    var goLine by mutableStateOf(0)

    val lang: Lang get() = langOverride ?: Lang.detect(fileName, text.text)

    private var analyzeJob: Job? = null
    private var saveJob: Job? = null

    init { analyzeNow() }

    fun onText(v: TextFieldValue) {
        val changed = v.text != text.text
        if (text.text.isBlank() && v.text.isNotBlank()) base = v.text   // вставили код в пустой редактор
        text = v
        if (!changed) return
        scheduleAnalyze()
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(800); prefs.draft = text.text; prefs.draftName = fileName }
    }

    private fun scheduleAnalyze() {
        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch { delay(600); analyzeNow() }
    }

    fun analyzeNow() {
        val t = text.text; val l = lang
        // на очень больших файлах анализ на главном потоке заметно тормозит, поэтому пропускаем его
        if (t.length > 300_000) { issues = emptyList(); tips = emptyList(); return }
        issues = Analyzer.analyze(l, t)
        tips = if (t.isBlank()) emptyList() else Tips.of(l, t)
    }

    /** Меняем код программно (исправления, ответ ИИ): запоминаем исходник для сравнения. */
    private fun replaceCode(newText: String) {
        if (base.isBlank() || base == text.text) base = text.text
        text = TextFieldValue(newText, TextRange(minOf(text.selection.start, newText.length)))
        prefs.draft = newText
        analyzeNow()
    }

    fun applyFix(issue: Issue) { issue.fix?.let { replaceCode(it(text.text)) } }
    fun fixAll(): Int { val (t, n) = Analyzer.fixAll(lang, text.text); if (n > 0) replaceCode(t); return n }
    fun applyAiCode(code: String) = replaceCode(code)

    fun showLine(n: Int) { goLine = n }

    // ---------- файлы ----------
    fun open(uri: Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = getApplication<Application>().contentResolver
                    var name = "без имени"
                    cr.query(uri, null, null, null, null)?.use { c ->
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0 && c.moveToFirst()) name = c.getString(i)
                    }
                    val body = cr.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("не удалось открыть файл")
                    name to body
                }
            }
            r.onSuccess { (name, body) ->
                fileName = name; langOverride = null
                text = TextFieldValue(body); base = body
                prefs.draft = body; prefs.draftName = name
                analyzeNow()
                onDone("Открыт $name")
            }.onFailure { onDone("Не удалось открыть: ${it.message}") }
        }
    }

    fun save(uri: Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.text.toByteArray(Charsets.UTF_8)) } ?: error("нет доступа")
                }
            }
            onDone(if (r.isSuccess) "Сохранено" else "Не удалось сохранить: ${r.exceptionOrNull()?.message}")
        }
    }

    // ---------- настройки и каталог ----------
    var themeMode by mutableStateOf(prefs.theme)
    var dynamicColor by mutableStateOf(prefs.dynamicColor)
    var mascotOn by mutableStateOf(prefs.mascot)
    var active by mutableStateOf(prefs.active)
    var ocUrl by mutableStateOf(prefs.ocUrl)
    var ocPassword by mutableStateOf(prefs.ocPassword)
    var ocModel by mutableStateOf(prefs.ocModel)

    var catalog by mutableStateOf<OcCatalog?>(null)
        private set
    var catalogError by mutableStateOf<String?>(null)
        private set
    var catalogLoading by mutableStateOf(false)
        private set

    fun setTheme(v: String) { themeMode = v; prefs.theme = v }
    fun setDynamic(v: Boolean) { dynamicColor = v; prefs.dynamicColor = v }
    fun setMascot(v: Boolean) { mascotOn = v; prefs.mascot = v }
    fun applyActive(v: String) { active = v; prefs.active = v }
    fun setModel(key: String) { ocModel = key; prefs.ocModel = key }
    fun saveServer(url: String, password: String) { ocUrl = url.trim(); ocPassword = password.trim(); prefs.ocUrl = ocUrl; prefs.ocPassword = ocPassword }

    fun client(): OpenCodeClient = OpenCodeClient(ocUrl, ocPassword)

    /** Загружает модели и провайдеры с OpenCode Server. */
    fun refreshCatalog(onDone: (String?) -> Unit = {}) {
        if (catalogLoading) return
        catalogLoading = true; catalogError = null
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { client().catalog() } }
            catalogLoading = false
            r.onSuccess { c ->
                catalog = c
                // выбранная модель могла пропасть из каталога: берём первую доступную
                if (c.models.none { it.key == ocModel }) setModel((c.models.firstOrNull { it.free } ?: c.models.firstOrNull())?.key.orEmpty())
                onDone(null)
            }.onFailure { catalogError = it.message ?: "Не удалось загрузить каталог"; onDone(catalogError) }
        }
    }

    fun connectKey(providerId: String, key: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { client().connectKey(providerId, key) } }
            if (r.isSuccess) refreshCatalog()
            onDone(r.exceptionOrNull()?.message)
        }
    }

    suspend fun oauthStart(providerId: String, methodId: String): Result<OcOAuthAttempt> =
        withContext(Dispatchers.IO) { runCatching { client().oauthStart(providerId, methodId) } }

    suspend fun oauthStatus(providerId: String, attemptId: String): String =
        withContext(Dispatchers.IO) { runCatching { client().oauthStatus(providerId, attemptId) }.getOrDefault("pending") }

    suspend fun oauthComplete(providerId: String, attemptId: String, code: String): String? =
        withContext(Dispatchers.IO) { runCatching { client().oauthComplete(providerId, attemptId, code) }.exceptionOrNull()?.message }

    fun finishOauth() = refreshCatalog()

    fun saveDirect(id: String, key: String, base: String, model: String) = prefs.setDirect(id, key, base, model)

    // ---------- ИИ ----------
    var aiBusy by mutableStateOf(false)
        private set
    var aiStage by mutableStateOf("")
        private set
    var aiResult by mutableStateOf<AiResult?>(null)
    var aiError by mutableStateOf<String?>(null)

    /** Человекочитаемое название того, кто сейчас отвечает. */
    fun activeLabel(): String =
        if (active == "opencode") "OpenCode · " + (ocModel.ifBlank { "модель не выбрана" }) else DirectAi.byId(active)?.name ?: active

    private fun ask(prompt: String): String {
        if (active == "opencode") {
            if (ocUrl.isBlank()) throw AiException("Сначала подключи OpenCode Server в настройках")
            val model = catalog?.models?.firstOrNull { it.key == ocModel }
                ?: ocModel.takeIf { it.contains('/') }?.let { OcModel(it.substringAfter('/'), it.substringAfter('/'), it.substringBefore('/'), it.substringBefore('/'), "", false) }
                ?: throw AiException("Выбери модель в настройках")
            return client().ask(model, prompt, onStage = { aiStage = it })
        }
        val p = DirectAi.byId(active) ?: throw AiException("Неизвестный провайдер")
        aiStage = "Модель думает"
        return DirectAi.ask(p, prefs.key(p.id), prefs.base(p.id), prefs.model(p.id), prompt)
    }

    private fun run(prompt: String, wrap: (String) -> AiResult) {
        if (aiBusy) return
        aiBusy = true; aiError = null; aiStage = "Запрос"
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ask(prompt) } }
            aiBusy = false
            r.onSuccess { aiResult = wrap(it) }.onFailure { aiError = it.message ?: "Не удалось связаться с ИИ" }
        }
    }

    fun aiFix() {
        if (text.text.isBlank()) { aiError = "Нет кода"; return }
        val l = lang
        val found = issues.joinToString("\n") { "строка ${it.line}: ${it.msg}" }.ifBlank { "нет" }
        run("Ты YouCode, ассистент по коду. Язык: ${l.label}. Найди и исправь ошибки, сохрани логику. Верни ТОЛЬКО исправленный код целиком, без пояснений и без markdown.\n\nНайденные проблемы:\n$found\n\n${text.text}") {
            AiResult.Fix(it.replace(Regex("^```\\w*\\n?"), "").replace(Regex("\\n?```\\s*$"), ""))
        }
    }

    fun aiAdvice() {
        if (text.text.isBlank()) { aiError = "Нет кода"; return }
        run("Ты YouCode, ассистент по коду. Дай практические советы по улучшению этого кода (${lang.label}): читаемость, надёжность, безопасность, производительность, структура. Не переписывай код целиком. Ответь коротким нумерованным списком из 5–8 пунктов на языке пользователя: у каждого пункта одно предложение «что сделать» и одно «почему».\n\n${text.text}") { AiResult.Advice(it) }
    }
}
