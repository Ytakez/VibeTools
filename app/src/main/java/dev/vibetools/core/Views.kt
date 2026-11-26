package dev.vibetools.core

// ---------- подсветка ----------
enum class Tok { COMMENT, STRING, NUMBER, KEYWORD, TAG }
class Span(val start: Int, val end: Int, val kind: Tok)

object Highlight {
    private val KW = mapOf(
        Lang.JS to ("const let var function return if else for while do class new import export from default async await try catch finally throw switch case break continue typeof instanceof this null true false undefined of in delete void yield extends super static get set"),
        Lang.PY to ("def class return if elif else for while import from as try except finally with lambda None True False and or not in is pass break continue yield async await raise global nonlocal del assert self"),
        Lang.JSON to "true false null",
    ).mapValues { it.value.split(' ').toSet() }

    private val markup = Regex("(<!--[\\s\\S]*?-->)|(\"[^\"]*\"|'[^']*')|(</?[a-zA-Z][\\w-]*|/?>)")

    private fun codeRegex(lang: Lang): Regex {
        val comment = when (lang) {
            Lang.PY -> "#[^\\n]*"
            Lang.CSS -> "/\\*[\\s\\S]*?\\*/"
            Lang.JSON -> "(?!)"
            else -> "//[^\\n]*|/\\*[\\s\\S]*?\\*/"
        }
        return Regex("($comment)|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|`[\\s\\S]*?`)|(\\b\\d+\\.?\\d*\\b)|(\\b[A-Za-z_]\\w*\\b)")
    }

    fun spans(lang: Lang, t: String): List<Span> {
        if (lang !in setOf(Lang.JS, Lang.PY, Lang.CSS, Lang.JSON, Lang.HTML, Lang.SVG)) return emptyList()
        val out = ArrayList<Span>()
        if (lang == Lang.HTML || lang == Lang.SVG) {
            for (m in markup.findAll(t)) {
                val k = when {
                    m.groups[1] != null -> Tok.COMMENT
                    m.groups[2] != null -> Tok.STRING
                    else -> Tok.KEYWORD
                }
                out.add(Span(m.range.first, m.range.last + 1, k))
            }
            return out
        }
        val kws = KW[lang] ?: emptySet()
        for (m in codeRegex(lang).findAll(t)) {
            val k = when {
                m.groups[1] != null -> Tok.COMMENT
                m.groups[2] != null -> Tok.STRING
                m.groups[3] != null -> Tok.NUMBER
                m.groups[4] != null && m.value in kws -> Tok.KEYWORD
                else -> null
            }
            if (k != null) out.add(Span(m.range.first, m.range.last + 1, k))
        }
        return out
    }
}

// ---------- структура ----------
class OutlineItem(val line: Int, val kind: String, val name: String, val indent: Int)

object Outline {
    fun of(lang: Lang, t: String): List<OutlineItem> {
        val out = ArrayList<OutlineItem>()
        t.split("\n").forEachIndexed { i, l ->
            val n = i + 1
            when (lang) {
                Lang.PY -> Regex("^(\\s*)(async\\s+)?(def|class)\\s+(\\w+)").find(l)?.let {
                    out.add(OutlineItem(n, if (it.groupValues[3] == "class") "класс" else "функция", it.groupValues[4], it.groupValues[1].length))
                }
                Lang.JS -> {
                    val a = Regex("^(\\s*)(?:export\\s+)?(?:default\\s+)?(?:async\\s+)?(function\\*?|class)\\s+(\\w+)").find(l)
                    if (a != null) out.add(OutlineItem(n, if (a.groupValues[2] == "class") "класс" else "функция", a.groupValues[3], a.groupValues[1].length))
                    else Regex("^(\\s*)(?:export\\s+)?(?:const|let|var)\\s+(\\w+)\\s*=\\s*(?:async\\s*)?(?:\\([^)]*\\)|\\w+)\\s*=>").find(l)?.let {
                        out.add(OutlineItem(n, "функция", it.groupValues[2], it.groupValues[1].length))
                    }
                }
                Lang.MD -> Regex("^(#{1,6})\\s+(.*)").find(l)?.let {
                    out.add(OutlineItem(n, "h" + it.groupValues[1].length, it.groupValues[2], (it.groupValues[1].length - 1) * 2))
                }
                Lang.HTML -> Regex("<(h[1-6]|header|nav|main|section|article|aside|footer|form|script|style|table)\\b([^>]*)>", RegexOption.IGNORE_CASE).find(l)?.let {
                    val tag = it.groupValues[1].lowercase()
                    val id = Regex("id=[\"']([^\"']+)").find(it.groupValues[2])?.groupValues?.get(1)
                    val name = if (Regex("^h\\d$").matches(tag)) l.replace(Regex("<[^>]+>"), "").trim().take(60) else if (id != null) "#$id" else ""
                    out.add(OutlineItem(n, tag, name, 0))
                }
                Lang.CSS -> Regex("^\\s*([^{}/@\\s][^{}]*|@[^{]+)\\{").find(l)?.let {
                    out.add(OutlineItem(n, "правило", it.groupValues[1].trim().take(60), 0))
                }
                else -> {}
            }
        }
        return out
    }
}

// ---------- статистика ----------
object Stats {
    fun of(lang: Lang, t: String): List<Pair<String, String>> {
        val ls = t.split("\n")
        val words = Regex("\\S+").findAll(t).count()
        val bytes = t.toByteArray(Charsets.UTF_8).size
        val o = Outline.of(lang, t)
        val rows = ArrayList<Pair<String, String>>()
        rows.add("Язык" to lang.label)
        rows.add("Строк" to ls.size.toString())
        rows.add("Непустых строк" to ls.count { it.isNotBlank() }.toString())
        rows.add("Слов" to words.toString())
        rows.add("Символов" to t.length.toString())
        rows.add("Размер" to if (bytes > 1024) "%.1f КБ".format(java.util.Locale.US, bytes / 1024.0) else "$bytes Б")
        rows.add("Самая длинная строка" to (ls.maxOfOrNull { it.length } ?: 0).toString())
        if (lang == Lang.PY || lang == Lang.JS) {
            rows.add("Функций" to o.count { it.kind == "функция" }.toString())
            rows.add("Классов" to o.count { it.kind == "класс" }.toString())
        }
        if (lang == Lang.HTML) {
            fun c(p: String) = Regex(p, RegexOption.IGNORE_CASE).findAll(t).count().toString()
            rows.add("Тегов" to c("<[a-z][\\w-]*")); rows.add("Ссылок" to c("<a\\b")); rows.add("Картинок" to c("<img\\b")); rows.add("Скриптов" to c("<script\\b"))
        }
        if (lang == Lang.MD) {
            rows.add("Время чтения" to "${maxOf(1, Math.round(words / 180.0).toInt())} мин"); rows.add("Заголовков" to o.size.toString())
        }
        if (lang == Lang.CSV) rows.add("Столбцов" to (Csv.parse(t).maxOfOrNull { it.size } ?: 0).toString())
        rows.add("TODO / FIXME" to Regex("\\b(TODO|FIXME|HACK)\\b").findAll(t).count().toString())
        return rows
    }
}

// ---------- цвета ----------
object Palette {
    fun of(t: String): List<String> =
        Regex("#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3,4})\\b|rgba?\\([^)]*\\)|hsla?\\([^)]*\\)")
            .findAll(t).map { it.value.lowercase() }.distinct().take(80).toList()

    /** #rgb, #rgba, #rrggbb, #rrggbbaa или rgb()/rgba() в ARGB-число, иначе null. */
    fun parseArgb(c: String): Long? {
        if (c.startsWith("#")) {
            val h = c.substring(1)
            return try {
                when (h.length) {
                    3 -> 0xFF000000L or h.map { "$it$it" }.joinToString("").toLong(16)
                    4 -> { val x = h.map { "$it$it" }.joinToString(""); (x.substring(6).toLong(16) shl 24) or x.substring(0, 6).toLong(16) }
                    6 -> 0xFF000000L or h.toLong(16)
                    8 -> (h.substring(6).toLong(16) shl 24) or h.substring(0, 6).toLong(16)
                    else -> null
                }
            } catch (_: NumberFormatException) { null }
        }
        val m = Regex("rgba?\\(\\s*(\\d+)[\\s,]+(\\d+)[\\s,]+(\\d+)(?:[\\s,/]+([\\d.]+))?").find(c) ?: return null
        val (r, g, b) = m.groupValues.subList(1, 4).map { it.toInt().coerceIn(0, 255) }
        val a = ((m.groupValues[4].toDoubleOrNull() ?: 1.0).coerceIn(0.0, 1.0) * 255).toInt()
        return (a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}

// ---------- CSV ----------
object Csv {
    fun parse(t: String): List<List<String>> {
        val first = t.substringBefore('\n')
        val d = listOf(',', ';', '\t').maxByOrNull { first.split(it).size } ?: ','
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val c = StringBuilder()
        var q = false
        var i = 0
        while (i < t.length) {
            val ch = t[i]
            if (q) {
                if (ch == '"') { if (i + 1 < t.length && t[i + 1] == '"') { c.append('"'); i++ } else q = false } else c.append(ch)
            } else when (ch) {
                '"' -> q = true
                d -> { row.add(c.toString()); c.setLength(0) }
                '\n' -> { row.add(c.toString().trimEnd('\r')); rows.add(row); row = ArrayList(); c.setLength(0) }
                else -> c.append(ch)
            }
            i++
        }
        if (c.isNotEmpty() || row.isNotEmpty()) { row.add(c.toString()); rows.add(row) }
        return rows
    }
}

// ---------- правки ----------
class DiffLine(val op: Char, val text: String)

object Diff {
    /** null, если файлы слишком большие для сравнения. */
    fun lines(a: String, b: String): List<DiffLine>? {
        val x = a.split("\n"); val y = b.split("\n")
        if (x.size.toLong() * y.size > 4_000_000L) return null
        val n = x.size; val m = y.size; val w = m + 1
        val d = IntArray((n + 1) * w)
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            d[i * w + j] = if (x[i] == y[j]) d[(i + 1) * w + j + 1] + 1 else maxOf(d[(i + 1) * w + j], d[i * w + j + 1])
        val out = ArrayList<DiffLine>()
        var i = 0; var j = 0
        while (i < n && j < m) {
            if (x[i] == y[j]) { out.add(DiffLine(' ', x[i])); i++; j++ }
            else if (d[(i + 1) * w + j] >= d[i * w + j + 1]) out.add(DiffLine('-', x[i++]))
            else out.add(DiffLine('+', y[j++]))
        }
        while (i < n) out.add(DiffLine('-', x[i++]))
        while (j < m) out.add(DiffLine('+', y[j++]))
        return out
    }

    /** Строки правок + «… N строк без изменений …» вместо длинных одинаковых кусков. */
    fun collapsed(d: List<DiffLine>): List<DiffLine> {
        val out = ArrayList<DiffLine>()
        var k = 0
        while (k < d.size) {
            if (d[k].op != ' ') { out.add(d[k]); k++; continue }
            var e = k
            while (e < d.size && d[e].op == ' ') e++
            val run = d.subList(k, e)
            val first = k == 0; val last = e == d.size
            if (run.size <= 6) out.addAll(run)
            else {
                if (!first) out.addAll(run.take(2))
                out.add(DiffLine('~', "… ${run.size - (if (first) 0 else 2) - (if (last) 0 else 2)} строк без изменений …"))
                if (!last) out.addAll(run.takeLast(2))
            }
            k = e
        }
        return out
    }
}

// ---------- JSON-дерево ----------
class TreeRow(val path: String, val depth: Int, val key: String?, val text: String, val container: Boolean, val open: Boolean, val kind: Char)

object JsonTree {
    /** Плоский список видимых строк. kind: 'c' контейнер, 's' строка, 'n' число, 'k' true/false/null. */
    fun rows(root: Any?, expanded: Set<String>): List<TreeRow> {
        val out = ArrayList<TreeRow>()
        fun walk(v: Any?, key: String?, path: String, depth: Int) {
            when (v) {
                is Map<*, *> -> {
                    val open = path in expanded
                    out.add(TreeRow(path, depth, key, "{ ${v.size} }", true, open, 'c'))
                    if (open) v.entries.take(300).forEach { walk(it.value, it.key.toString(), "$path/${it.key}", depth + 1) }
                }
                is List<*> -> {
                    val open = path in expanded
                    out.add(TreeRow(path, depth, key, "[ ${v.size} ]", true, open, 'c'))
                    if (open) v.take(300).forEachIndexed { i, x -> walk(x, i.toString(), "$path/$i", depth + 1) }
                }
                is String -> out.add(TreeRow(path, depth, key, Json.quote(v), false, false, 's'))
                is Long, is Double, is Int -> out.add(TreeRow(path, depth, key, Json.write(v), false, false, 'n'))
                else -> out.add(TreeRow(path, depth, key, v.toString(), false, false, 'k'))
            }
        }
        walk(root, null, "", 0)
        return out
    }
}

// ---------- Markdown ----------
class MdSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val link: Boolean = false)
sealed class MdBlock {
    class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock()
    class Para(val spans: List<MdSpan>) : MdBlock()
    class Item(val ordered: Boolean, val index: Int, val spans: List<MdSpan>) : MdBlock()
    class Quote(val spans: List<MdSpan>) : MdBlock()
    class Code(val text: String) : MdBlock()
    object Rule : MdBlock()
}

object Markdown {
    fun inline(s: String): List<MdSpan> {
        val out = ArrayList<MdSpan>()
        val buf = StringBuilder()
        fun flush() { if (buf.isNotEmpty()) { out.add(MdSpan(buf.toString())); buf.setLength(0) } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '`') {
                val e = s.indexOf('`', i + 1)
                if (e > i) { flush(); out.add(MdSpan(s.substring(i + 1, e), code = true)); i = e + 1; continue }
            }
            if (c == '*' && s.startsWith("**", i)) {
                val e = s.indexOf("**", i + 2)
                if (e > i + 2) { flush(); out.add(MdSpan(s.substring(i + 2, e), bold = true)); i = e + 2; continue }
            }
            if (c == '*' && i + 1 < s.length && !s[i + 1].isWhitespace() && s[i + 1] != '*') {
                val e = s.indexOf('*', i + 1)
                if (e > i + 1) { flush(); out.add(MdSpan(s.substring(i + 1, e), italic = true)); i = e + 1; continue }
            }
            if (c == '[') {
                val m = Regex("^\\[([^\\]]+)]\\(([^)]+)\\)").find(s.substring(i))
                if (m != null) { flush(); out.add(MdSpan(m.groupValues[1], link = true)); i += m.value.length; continue }
            }
            buf.append(c); i++
        }
        flush()
        return out
    }

    fun parse(t: String): List<MdBlock> {
        val ls = t.replace("\r", "").split("\n")
        val out = ArrayList<MdBlock>()
        var i = 0
        var num = 0
        while (i < ls.size) {
            val l = ls[i]
            if (l.startsWith("```")) {
                val b = StringBuilder(); i++
                while (i < ls.size && !ls[i].startsWith("```")) { b.append(ls[i]).append('\n'); i++ }
                out.add(MdBlock.Code(b.toString().trimEnd('\n'))); i++; continue
            }
            val h = Regex("^(#{1,6})\\s+(.*)").find(l)
            val ul = Regex("^\\s*[-*+]\\s+(.*)").find(l)
            val ol = Regex("^\\s*\\d+[.)]\\s+(.*)").find(l)
            val q = Regex("^>\\s?(.*)").find(l)
            when {
                h != null -> { out.add(MdBlock.Heading(h.groupValues[1].length, inline(h.groupValues[2]))); num = 0 }
                ul != null -> { out.add(MdBlock.Item(false, 0, inline(ul.groupValues[1]))); num = 0 }
                ol != null -> { num++; out.add(MdBlock.Item(true, num, inline(ol.groupValues[1]))) }
                q != null -> { out.add(MdBlock.Quote(inline(q.groupValues[1]))); num = 0 }
                Regex("^(-{3,}|\\*{3,})\\s*$").matches(l) -> { out.add(MdBlock.Rule); num = 0 }
                l.isBlank() -> num = 0
                else -> { out.add(MdBlock.Para(inline(l))); num = 0 }
            }
            i++
        }
        return out
    }
}
