package dev.vibetools.core

/**
 * Маленький JSON-парсер без зависимостей: работает и на Android, и на обычной JVM (для тестов).
 * Значения: Map<String, Any?>, List<Any?>, String, Long, Double, Boolean, null.
 */
class JsonError(message: String, val position: Int) : Exception(message)

object Json {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skip()
        val v = p.value()
        p.skip()
        if (p.i < text.length) throw JsonError("Лишний символ «${text[p.i]}»", p.i)
        return v
    }

    fun parseOrNull(text: String): Any? = try { parse(text) } catch (_: JsonError) { null }

    @Suppress("UNCHECKED_CAST")
    fun obj(text: String): Map<String, Any?> = (parseOrNull(text) as? Map<String, Any?>) ?: emptyMap()

    fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> b.append("\\\"")
            '\\' -> b.append("\\\\")
            '\n' -> b.append("\\n")
            '\r' -> b.append("\\r")
            '\t' -> b.append("\\t")
            else -> if (c < ' ') b.append("\\u%04x".format(c.code)) else b.append(c)
        }
        return b.append('"').toString()
    }

    fun write(v: Any?): String = when (v) {
        null -> "null"
        is String -> quote(v)
        is Boolean, is Int, is Long -> v.toString()
        is Double -> if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { quote(it.key.toString()) + ":" + write(it.value) }
        is List<*> -> v.joinToString(",", "[", "]") { write(it) }
        else -> quote(v.toString())
    }

    private class Parser(val s: String) {
        var i = 0
        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun fail(m: String): Nothing = throw JsonError(m, i.coerceAtMost(s.length))

        fun value(): Any? {
            if (i >= s.length) fail("Неожиданный конец текста")
            return when (val c = s[i]) {
                '{' -> objectValue()
                '[' -> arrayValue()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else fail("Неожиданный символ «$c»")
            }
        }

        fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("Неожиданный символ «${s[i]}»")
            i += word.length
            return v
        }

        fun number(): Any {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(st, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: run { i = st; fail("Неверное число") }
        }

        fun string(): String {
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail("Строка не закрыта")
                val c = s[i++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        if (i >= s.length) fail("Строка не закрыта")
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                            'u' -> {
                                if (i + 4 > s.length) fail("Неверный \\u-код")
                                b.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("Неверный \\u-код")); i += 4
                            }
                            else -> b.append(e)
                        }
                    }
                    c == '\n' -> { i--; fail("Перенос строки внутри строки") }
                    else -> b.append(c)
                }
            }
        }

        fun arrayValue(): List<Any?> {
            i++; skip()
            val out = ArrayList<Any?>()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                skip(); out.add(value()); skip()
                if (i >= s.length) fail("Массив не закрыт")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return out }
                fail("Ожидалась «,» или «]»")
            }
        }

        fun objectValue(): Map<String, Any?> {
            i++; skip()
            val out = LinkedHashMap<String, Any?>()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                skip()
                if (i >= s.length || s[i] != '"') fail("Ожидался ключ в кавычках")
                val k = string(); skip()
                if (i >= s.length || s[i] != ':') fail("Ожидалось «:»")
                i++; skip()
                out[k] = value(); skip()
                if (i >= s.length) fail("Объект не закрыт")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return out }
                fail("Ожидалась «,» или «}»")
            }
        }
    }
}

// Удобные доступы для разбора ответов сервера
@Suppress("UNCHECKED_CAST")
fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>
@Suppress("UNCHECKED_CAST")
fun Any?.asList(): List<Any?>? = this as? List<Any?>
fun Any?.str(): String = when (this) { null -> ""; is String -> this; is Double -> if (this % 1.0 == 0.0) toLong().toString() else toString(); else -> toString() }
fun Any?.num(): Long = when (this) { is Long -> this; is Double -> toLong(); is Int -> toLong(); else -> 0L }
fun Map<String, Any?>.s(k: String): String = this[k].str()
fun Map<String, Any?>.m(k: String): Map<String, Any?>? = this[k].asMap()
fun Map<String, Any?>.l(k: String): List<Any?>? = this[k].asList()
