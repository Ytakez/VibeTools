package dev.vibetools.core

class Tip(val line: Int, val title: String, val text: String)

/** Локальные советы по коду: работают без интернета. */
object Tips {
    fun of(lang: Lang, t: String): List<Tip> {
        val out = ArrayList<Tip>()
        val ls = t.split("\n")
        fun add(line: Int, a: String, b: String) { out.add(Tip(line, a, b)) }
        fun first(re: Regex): Int { val i = ls.indexOfFirst { re.containsMatchIn(it) }; return if (i < 0) 0 else i + 1 }
        fun cnt(re: Regex) = re.findAll(t).count()
        fun r(p: String, vararg o: RegexOption) = Regex(p, o.toSet())

        val code = lang in setOf(Lang.JS, Lang.PY, Lang.HTML, Lang.CSS)
        val longLines = ls.count { it.length > 140 }
        if (code) {
            if (longLines > 2) add(ls.indexOfFirst { it.length > 140 } + 1, "Длинные строки", "Строк длиннее 140 символов: $longLines. Разбейте их на части — так код проще читать и сравнивать.")
            if (ls.size > 600) add(0, "Большой файл", "Больше 600 строк в одном файле. Вынесите независимые части в отдельные модули или файлы.")
        }
        val todo = r("\\b(TODO|FIXME|HACK)\\b")
        if (cnt(todo) > 0) add(first(todo), "Незакрытые TODO", "В коде остались пометки TODO/FIXME (${cnt(todo)}). Закройте их или заведите задачи, чтобы они не потерялись.")

        if (lang == Lang.JS) {
            val v = r("\\bvar\\s+\\w"); if (cnt(v) > 0) add(first(v), "Замените var на const / let", "var имеет функциональную область видимости и ведёт к неожиданным багам. const и let безопаснее.")
            val eq = r("[^=!<>]==[^=]"); if (cnt(eq) > 0) add(first(eq), "Строгое сравнение", "Используйте === вместо ==: оно не приводит типы и не даёт странных результатов вроде 0 == \"\".")
            val cl = r("console\\.log\\("); if (cnt(cl) > 3) add(first(cl), "Отладочные console.log", "Найдено вызовов console.log: ${cnt(cl)}. Уберите лишние перед релизом.")
            val ev = r("\\beval\\("); if (ev.containsMatchIn(t)) add(first(ev), "Избегайте eval", "eval выполняет произвольный код и открывает дорогу к уязвимостям. Почти всегда есть безопасная замена.")
            val ih = r("\\.innerHTML\\s*="); if (ih.containsMatchIn(t)) add(first(ih), "innerHTML и XSS", "Если в innerHTML попадает пользовательский текст, это уязвимость. Для текста используйте textContent.")
            val ec = r("catch\\s*(\\([^)]*\\))?\\s*\\{\\s*\\}"); if (ec.containsMatchIn(t)) add(first(ec), "Пустой catch", "Пустой блок catch скрывает ошибки. Хотя бы залогируйте их или покажите пользователю.")
        }
        if (lang == Lang.PY) {
            val be = r("^\\s*except\\s*:", RegexOption.MULTILINE); if (be.containsMatchIn(t)) add(first(r("^\\s*except\\s*:")), "Голый except", "except: ловит всё, включая Ctrl+C. Указывайте конкретные исключения, например except ValueError.")
            val st = r("^\\s*from\\s+\\S+\\s+import\\s+\\*", RegexOption.MULTILINE); if (st.containsMatchIn(t)) add(first(r("^\\s*from\\s+\\S+\\s+import\\s+\\*")), "import *", "Импорт всего засоряет пространство имён. Импортируйте только нужные имена.")
            val md = r("def\\s+\\w+\\([^)]*=\\s*(\\[\\]|\\{\\})"); if (md.containsMatchIn(t)) add(first(md), "Изменяемое значение по умолчанию", "Список или словарь как значение по умолчанию общий для всех вызовов. Используйте None и создавайте объект внутри функции.")
            val nn = r("[=!]=\\s*None"); if (nn.containsMatchIn(t)) add(first(nn), "Сравнение с None", "Сравнивайте с None через is / is not — это быстрее и корректнее.")
            val op = r("^\\s*\\w+\\s*=\\s*open\\(", RegexOption.MULTILINE); if (op.containsMatchIn(t)) add(first(r("^\\s*\\w+\\s*=\\s*open\\(")), "Файлы через with", "Открывайте файлы через with open(...) — файл закроется даже при ошибке.")
            val pr = r("^\\s*print\\(", RegexOption.MULTILINE); if (cnt(pr) > 5) add(first(r("^\\s*print\\(")), "print вместо logging", "Много print в коде. Для сообщений программы удобнее модуль logging с уровнями.")
        }
        if (lang == Lang.HTML) {
            val sty = r("\\sstyle=\""); if (cnt(sty) > 5) add(first(sty), "Инлайн-стили", "Больше 5 атрибутов style. Вынесите их в CSS-классы — проще менять дизайн.")
            val on = r("\\son\\w+=\""); if (cnt(on) > 2) add(first(on), "Инлайн-обработчики", "Обработчики onclick и подобные лучше вешать через addEventListener — код чище и безопаснее.")
            val blank = r("<a\\b[^>]*target=[\"']_blank[\"']", RegexOption.IGNORE_CASE)
            val bl = ls.indexOfFirst { blank.containsMatchIn(it) && !Regex("rel=", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            if (bl >= 0) add(bl + 1, "Ссылки в новой вкладке", "Добавьте rel=\"noopener\" к ссылкам с target=\"_blank\", чтобы новая страница не получила доступ к вашей.")
            if (cnt(r("<div\\b", RegexOption.IGNORE_CASE)) > 30 && !r("<(main|nav|section|article|header|footer)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t))
                add(0, "Семантические теги", "Много div и ни одного main, nav, section или header. Семантика помогает доступности и поиску.")
            if (!r("<meta[^>]+charset", RegexOption.IGNORE_CASE).containsMatchIn(t) && r("<head\\b", RegexOption.IGNORE_CASE).containsMatchIn(t))
                add(1, "Кодировка", "Добавьте <meta charset=\"utf-8\"> в начало head, чтобы русские буквы не превратились в кракозябры.")
            if (cnt(r("<img\\b", RegexOption.IGNORE_CASE)) > 3 && !r("loading=[\"']lazy", RegexOption.IGNORE_CASE).containsMatchIn(t))
                add(first(r("<img\\b", RegexOption.IGNORE_CASE)), "Ленивая загрузка картинок", "Добавьте loading=\"lazy\" к картинкам ниже первого экрана — страница откроется быстрее.")
        }
        if (lang == Lang.CSS || lang == Lang.HTML) {
            val imp = r("!important"); if (cnt(imp) > 3) add(first(imp), "Много !important", "Найдено !important: ${cnt(imp)}. Это усложняет переопределение стилей; лучше поправить специфичность селекторов.")
            val cols = Regex("#[0-9a-fA-F]{6}\\b|#[0-9a-fA-F]{3}\\b|rgba?\\([^)]*\\)|hsla?\\([^)]*\\)").findAll(t).map { it.value.lowercase() }.toSet()
            if (cols.size > 8 && !Regex("--[\\w-]+\\s*:").containsMatchIn(t)) add(0, "Переменные для цветов", "Уникальных цветов: ${cols.size}. Соберите их в CSS-переменные (--primary и т.д.) — тему можно будет менять в одном месте.")
            val fs = r("font-size:\\s*\\d+px"); if (cnt(fs) > 3) add(first(fs), "Размеры шрифта в rem", "Шрифты в px не масштабируются по настройкам системы. Используйте rem.")
            if (cols.size > 2 && !t.contains("prefers-color-scheme")) add(0, "Тёмная тема", "Нет @media (prefers-color-scheme: dark). Тёмная тема сейчас ожидаема в любом мобильном приложении.")
        }
        if (lang == Lang.JSON) {
            val j = Json.parseOrNull(t)
            if (j != null) {
                fun depth(v: Any?): Int = when (v) {
                    is Map<*, *> -> 1 + (v.values.maxOfOrNull { depth(it) } ?: 0)
                    is List<*> -> 1 + (v.maxOfOrNull { depth(it) } ?: 0)
                    else -> 0
                }
                val d = depth(j)
                if (d > 6) add(0, "Глубокая вложенность", "Глубина JSON — $d уровней. Такую структуру тяжело читать и менять; подумайте о более плоской схеме.")
            }
        }
        if (lang == Lang.MD) {
            val h = ls.indexOfFirst { Regex("^#{1,6}\\s").containsMatchIn(it) }
            if (h < 0 && ls.size > 20) add(0, "Нет заголовков", "В длинном документе нет ни одного заголовка. Добавьте разделы для навигации.")
            else if (h >= 0 && !Regex("^#\\s").containsMatchIn(ls[h])) add(h + 1, "Начните с H1", "Первым заголовком лучше сделать «# Название» — это заголовок всего документа.")
            val el = r("\\[\\s*\\]\\("); if (el.containsMatchIn(t)) add(first(el), "Ссылка без текста", "Пустой текст ссылки не виден и не читается скринридерами.")
        }
        if (lang == Lang.SVG) {
            if (!r("viewBox=", RegexOption.IGNORE_CASE).containsMatchIn(t)) add(1, "Нет viewBox", "Без viewBox SVG не масштабируется. Добавьте viewBox=\"0 0 ширина высота\".")
            if (!r("<title\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) add(1, "Нет <title>", "Добавьте <title> — это подпись для доступности и подсказка при наведении.")
        }
        if (out.isEmpty() && t.isNotBlank() && lang in setOf(Lang.JS, Lang.PY, Lang.HTML, Lang.CSS, Lang.JSON, Lang.MD, Lang.SVG))
            add(0, "Всё аккуратно", "Явных поводов для советов не нашёл. Для более глубокого разбора нажмите «Советы от ИИ».")
        return out
    }
}
