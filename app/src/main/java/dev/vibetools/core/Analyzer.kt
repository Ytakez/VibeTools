package dev.vibetools.core

enum class Lang(val label: String, val ext: List<String>) {
    HTML("HTML", listOf("html", "htm")),
    PY("Python", listOf("py")),
    JS("JavaScript", listOf("js", "mjs")),
    CSS("CSS", listOf("css")),
    JSON("JSON", listOf("json")),
    MD("Markdown", listOf("md", "markdown")),
    CSV("CSV", listOf("csv", "tsv")),
    SVG("SVG", listOf("svg")),
    TXT("Текст", listOf("txt"));

    companion object {
        /** Язык по имени файла, а если расширения нет, то по содержимому. */
        fun detect(fileName: String, text: String): Lang {
            val e = fileName.substringAfterLast('.', "").lowercase()
            entries.firstOrNull { e in it.ext }?.let { return it }
            val t = text.trimStart()
            if (Regex("^(<\\?xml[^>]*>\\s*)?<svg\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) return SVG
            if (Regex("<(!doctype|html|head|body|div|script)", RegexOption.IGNORE_CASE).containsMatchIn(t)) return HTML
            if (t.startsWith("{") || t.startsWith("[")) {
                if (Json.parseOrNull(t) != null) return JSON
            }
            if (Regex("^\\s*(def |import |from \\w+ import|class \\w+.*:|print\\()", RegexOption.MULTILINE).containsMatchIn(t)) return PY
            if (Regex("\\b(const|let|function)\\b|=>").containsMatchIn(t)) return JS
            if (Regex("^#{1,6}\\s+\\S", RegexOption.MULTILINE).containsMatchIn(t)) return MD
            val q = t.lines().filter { it.isNotBlank() }.take(5)
            if (q.size >= 3 && q[0].contains(',') && q.all { it.split(',').size == q[0].split(',').size }) return CSV
            if (Regex("^[.#]?[\\w-]+\\s*\\{[^}]*:[^}]*;", RegexOption.MULTILINE).containsMatchIn(t)) return CSS
            return TXT
        }
    }
}

/** sev: 'e' — ошибка, 'w' — замечание. fix — автоисправление (если возможно). */
class Issue(val line: Int, val sev: Char, val msg: String, val fix: ((String) -> String)? = null)

object Analyzer {
    private val VOID = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")

    fun lineOf(t: String, i: Int): Int {
        var n = 1
        for (k in 0 until minOf(i, t.length)) if (t[k] == '\n') n++
        return n
    }

    private fun blank(s: String) = s.replace(Regex("[^\\n]"), " ")

    private fun spliceFirst(text: String, re: Regex, f: (MatchResult) -> String): String {
        val m = re.find(text) ?: return text
        return text.substring(0, m.range.first) + f(m) + text.substring(m.range.last + 1)
    }

    fun analyze(lang: Lang, t: String): List<Issue> {
        val out: List<Issue> = when (lang) {
            Lang.HTML -> html(t)
            Lang.PY -> py(t)
            Lang.JSON -> json(t)
            Lang.JS -> brackets(t, Lang.JS)
            Lang.CSS -> brackets(t, Lang.CSS)
            else -> emptyList()
        }
        return out.sortedBy { it.line }
    }

    /** Непарные скобки; строки и комментарии заменяются пробелами. */
    fun brackets(t: String, lang: Lang): List<Issue> {
        var s = t
        if (lang == Lang.PY) s = s.replace(Regex("#.*$", RegexOption.MULTILINE), "")
        if (lang == Lang.JS) s = s.replace(Regex("//.*$", RegexOption.MULTILINE), "")
        s = s.replace(Regex("/\\*[\\s\\S]*?\\*/")) { blank(it.value) }
        s = s.replace(Regex("(\"\"\"|''')[\\s\\S]*?\\1|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'|`[\\s\\S]*?`")) { blank(it.value) }
        val pairs = mapOf(')' to '(', ']' to '[', '}' to '{')
        val stack = ArrayList<Pair<Char, Int>>()
        val out = ArrayList<Issue>()
        var ln = 1
        for (c in s) {
            when {
                c == '\n' -> ln++
                c == '(' || c == '[' || c == '{' -> stack.add(c to ln)
                pairs.containsKey(c) -> {
                    val x = stack.removeLastOrNull()
                    if (x == null || x.first != pairs[c]) out.add(Issue(ln, 'e', "Лишняя закрывающая скобка «$c»"))
                }
            }
        }
        stack.forEach { out.add(Issue(it.second, 'e', "Не закрыта скобка «${it.first}»")) }
        return out
    }

    private fun replaceLine(text: String, idx: Int, f: (String) -> String): String {
        val ls = text.split("\n").toMutableList()
        if (idx in ls.indices) ls[idx] = f(ls[idx])
        return ls.joinToString("\n")
    }

    fun html(t: String): List<Issue> {
        val out = ArrayList<Issue>()
        if (!Regex("<!doctype", RegexOption.IGNORE_CASE).containsMatchIn(t))
            out.add(Issue(1, 'w', "Нет <!DOCTYPE html>") { "<!DOCTYPE html>\n$it" })
        if (Regex("<html\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) && !Regex("<html[^>]*\\blang=", RegexOption.IGNORE_CASE).containsMatchIn(t))
            out.add(Issue(1, 'w', "У <html> нет атрибута lang") { it.replaceFirst(Regex("<html\\b", RegexOption.IGNORE_CASE), "<html lang=\"ru\"") })
        val hasHead = Regex("<head\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
        if (hasHead && !Regex("name=[\"']viewport", RegexOption.IGNORE_CASE).containsMatchIn(t))
            out.add(Issue(1, 'w', "Нет meta viewport — страница будет плохо выглядеть на телефоне") {
                spliceFirst(it, Regex("<head[^>]*>", RegexOption.IGNORE_CASE)) { m -> m.value + "\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" }
            })
        if (hasHead && !Regex("<title", RegexOption.IGNORE_CASE).containsMatchIn(t))
            out.add(Issue(1, 'w', "Нет <title>") { spliceFirst(it, Regex("<head[^>]*>", RegexOption.IGNORE_CASE)) { m -> m.value + "\n<title>Страница</title>" } })

        var m = t.replace(Regex("<!--[\\s\\S]*?-->")) { blank(it.value) }
        m = m.replace(Regex("(<(script|style)\\b[^>]*>)([\\s\\S]*?)(</\\2>)", RegexOption.IGNORE_CASE)) { r ->
            r.groupValues[1] + blank(r.groupValues[3]) + r.groupValues[4]
        }
        class Open(val n: String, val ln: Int)
        val st = ArrayList<Open>()
        for (x in Regex("<(/?)([a-zA-Z][\\w-]*)([^>]*)>").findAll(m)) {
            val closing = x.groupValues[1].isNotEmpty()
            val n = x.groupValues[2].lowercase()
            val attrs = x.groupValues[3]
            val at = x.range.first
            val len = x.value.length
            val ln = lineOf(t, at)
            if (!closing) {
                if (n == "img" && !Regex("\\balt=", RegexOption.IGNORE_CASE).containsMatchIn(attrs))
                    out.add(Issue(ln, 'w', "<img> без alt") { it.substring(0, at + 4) + " alt=\"\"" + it.substring(at + 4) })
                if (n in VOID || attrs.trim().endsWith("/")) continue
                st.add(Open(n, ln))
            } else {
                val k = st.indexOfLast { it.n == n }
                if (k < 0) {
                    out.add(Issue(ln, 'e', "Лишний закрывающий тег </$n>") { it.substring(0, at) + it.substring(at + len) })
                } else {
                    val skipped = st.subList(k, st.size).toList().drop(1).reversed()
                    while (st.size > k) st.removeAt(st.size - 1)
                    if (skipped.isNotEmpty()) {
                        val msg = "Тег <${skipped.last().n}> не закрыт" + if (skipped.size > 1) " (и ещё ${skipped.size - 1})" else ""
                        val closers = skipped.joinToString("") { "</${it.n}>" }
                        out.add(Issue(skipped[0].ln, 'e', msg) { it.substring(0, at) + closers + it.substring(at) })
                    }
                }
            }
        }
        st.filter { it.n !in setOf("html", "body", "head") }.forEach { s ->
            out.add(Issue(s.ln, 'e', "Тег <${s.n}> не закрыт") { q ->
                val c = "</${s.n}>"
                val b = Regex("</body>", RegexOption.IGNORE_CASE).find(q)?.range?.first ?: -1
                if (b >= 0) q.substring(0, b) + c + "\n" + q.substring(b) else q + "\n" + c
            })
        }
        return out
    }

    fun py(t: String): List<Issue> {
        val out = ArrayList<Issue>()
        val lines = t.split("\n")
        if (t.contains('\t') && Regex("^ +\\S", RegexOption.MULTILINE).containsMatchIn(t)) {
            val at = lines.indexOfFirst { it.startsWith("\t") }
            out.add(Issue(if (at >= 0) at + 1 else 1, 'e', "Смешаны табы и пробелы в отступах") {
                it.replace(Regex("^\\t+", RegexOption.MULTILINE)) { m -> "    ".repeat(m.value.length) }
            })
        }
        val block = Regex("^\\s*(def|class|if|elif|else|for|while|try|except|finally|with)\\b[^#]*?[^:\\s,\\\\(\\[{]\\s*(#.*)?$")
        val ternary = Regex("^\\s*(if|for|while|with)\\b.*\\bif\\b.*\\belse\\b")
        val dangling = Regex("^\\s*(for|if)\\b.*\\b(in|else)\\s*$")
        lines.forEachIndexed { i, l ->
            val n = i + 1
            if (Regex("^\\s*print\\s+[^(=\\s]").containsMatchIn(l))
                out.add(Issue(n, 'e', "print без скобок (синтаксис Python 2)") { x ->
                    replaceLine(x, i) { q -> q.replace(Regex("^(\\s*)print\\s+(.*?)\\s*$"), "$1print($2)") }
                })
            if (block.containsMatchIn(l) && !ternary.containsMatchIn(l) && brackets(l, Lang.PY).isEmpty() && !dangling.containsMatchIn(l) && !Regex("^\\s*else\\s+").containsMatchIn(l))
                out.add(Issue(n, 'e', "Не хватает «:» в конце строки") { x ->
                    replaceLine(x, i) { q -> q.replace(Regex("\\s*(#.*)?$")) { m -> ":" + (if (m.groupValues[1].isNotEmpty()) "  " + m.groupValues[1] else "") } }
                })
            if (Regex("^\\s*(if|elif|while)\\s[^=!<>\"']*[^=!<>\\s]\\s=\\s[^=]").containsMatchIn(l))
                out.add(Issue(n, 'e', "Присваивание «=» в условии — возможно, нужно «==»") { x ->
                    replaceLine(x, i) { q -> q.replaceFirst(Regex("([^=!<>])\\s=\\s([^=])"), "$1 == $2") }
                })
            if (Regex("[ \\t]+$").containsMatchIn(l) && l.isNotBlank())
                out.add(Issue(n, 'w', "Пробелы в конце строки") { it.replace(Regex("[ \\t]+$", RegexOption.MULTILINE), "") })
        }
        return out + brackets(t, Lang.PY)
    }

    fun json(t: String): List<Issue> {
        if (t.isBlank()) return emptyList()
        try { Json.parse(t); return emptyList() } catch (e: JsonError) {
            val fixer = { x: String -> x.replace(Regex("'([^'\\\\]*)'"), "\"$1\"").replace(Regex(",\\s*([}\\]])"), "$1") }
            val ok = Json.parseOrNull(fixer(t)) != null
            return listOf(Issue(lineOf(t, e.position), 'e', "Ошибка JSON: " + (e.message ?: "").take(90), if (ok) fixer else null))
        }
    }

    /** Применяет все автоисправления по очереди (как «Исправить всё»). Возвращает новый текст и число правок. */
    fun fixAll(lang: Lang, text: String): Pair<String, Int> {
        var cur = text
        var n = 0
        repeat(60) {
            val f = analyze(lang, cur).firstOrNull { it.fix != null } ?: return cur to n
            val next = f.fix!!(cur)
            if (next == cur) return cur to n
            cur = next; n++
        }
        return cur to n
    }
}
