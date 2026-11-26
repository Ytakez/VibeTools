import com.sun.net.httpserver.HttpServer
import dev.vibetools.core.*
import java.net.InetSocketAddress

var fails = 0
var total = 0
fun check(name: String, ok: Boolean, extra: String = "") { total++; if (!ok) { fails++; println("FAIL: $name $extra") } }
fun <T> eq(name: String, a: T, b: T) = check(name, a == b, "got=<$a> want=<$b>")

fun testJson() {
    val j = Json.parse("""{"a":[1,2.5,{"b":null}],"c":"x\n\u0041","d":true}""").asMap()!!
    eq("json a size", j.l("a")!!.size, 3)
    eq("json num", j.l("a")!![0], 1L)
    eq("json esc", j.s("c"), "x\nA")
    eq("json roundtrip", Json.write(Json.parse("""{"k":[1,"a\"b",null]}""")), """{"k":[1,"a\"b",null]}""")
    val e = try { Json.parse("{\"a\":1,}"); null } catch (e: JsonError) { e }
    check("json error", e != null && e.position >= 6, "pos=${e?.position}")
    check("json trailing", try { Json.parse("1 2"); false } catch (_: JsonError) { true })
}

fun testLang() {
    eq("lang ext", Lang.detect("a.py", ""), Lang.PY)
    eq("lang svg", Lang.detect("", "<svg xmlns='x'></svg>"), Lang.SVG)
    eq("lang html", Lang.detect("", "<div>hi</div>"), Lang.HTML)
    eq("lang json", Lang.detect("", "{\"a\":1}"), Lang.JSON)
    eq("lang py", Lang.detect("", "def f():\n  pass"), Lang.PY)
    eq("lang js", Lang.detect("", "const a = 1"), Lang.JS)
    eq("lang md", Lang.detect("", "# Title\ntext"), Lang.MD)
    eq("lang csv", Lang.detect("", "a,b\n1,2\n3,4\n"), Lang.CSV)
    eq("lang txt", Lang.detect("", "просто текст"), Lang.TXT)
}

fun testAnalyzer() {
    val bad = "<html><head></head><body><div><p>hi<img src=a.png></div></body></html>"
    val issues = Analyzer.analyze(Lang.HTML, bad)
    check("html unclosed p", issues.any { it.msg.contains("<p> не закрыт") }, issues.map { it.msg }.toString())
    check("html img alt", issues.any { it.msg.contains("alt") })
    check("html doctype", issues.any { it.msg.contains("DOCTYPE") })
    val (fixed, n) = Analyzer.fixAll(Lang.HTML, bad)
    check("html fixAll count", n >= 3, "n=$n")
    check("html fixAll clears errors", Analyzer.analyze(Lang.HTML, fixed).none { it.sev == 'e' }, Analyzer.analyze(Lang.HTML, fixed).map { it.msg }.toString())
    check("html valid is clean", Analyzer.analyze(Lang.HTML, "<!DOCTYPE html>\n<html lang=\"ru\"><head><meta name=\"viewport\" content=\"x\"><title>t</title></head><body><p>a</p></body></html>").isEmpty())

    val py = "def f(a):\n    print 5\n    if a = 3\n        return 1\n"
    val pi = Analyzer.analyze(Lang.PY, py)
    check("py print", pi.any { it.msg.startsWith("print без скобок") })
    check("py colon", pi.any { it.msg.contains("«:»") })
    check("py assign", pi.any { it.msg.contains("Присваивание") })
    val (pf, pn) = Analyzer.fixAll(Lang.PY, py)
    check("py fixAll", pn >= 3 && pf.contains("print(5)") && pf.contains("if a == 3:"), pf)
    eq("py clean", Analyzer.analyze(Lang.PY, "def f(a):\n    return a\n").size, 0)

    val js = Analyzer.analyze(Lang.JS, "function f() {\n  if (a) {\n    return (1;\n}\n")
    check("js brackets", js.size >= 2, js.map { it.msg }.toString())
    eq("js strings ignored", Analyzer.analyze(Lang.JS, "const a = \"(\"; // )\n").size, 0)

    val ji = Analyzer.analyze(Lang.JSON, "{\n  'a': 1,\n}")
    check("json error found", ji.size == 1 && ji[0].fix != null, ji.map { it.msg }.toString())
    check("json fix works", Json.parseOrNull(Analyzer.fixAll(Lang.JSON, "{\n  'a': 1,\n}").first) != null)
    eq("json ok", Analyzer.analyze(Lang.JSON, "{\"a\":1}").size, 0)
    eq("css brackets", Analyzer.analyze(Lang.CSS, "a{color:red;").size, 1)
}

fun testTips() {
    val t = Tips.of(Lang.JS, "var a = 1;\nif (a == 2) { console.log(a) }\n// TODO x\n")
    check("tip var", t.any { it.title.contains("var") })
    check("tip eq", t.any { it.title.contains("Строгое") })
    check("tip todo", t.any { it.title.contains("TODO") })
    check("tip line", t.first { it.title.contains("var") }.line == 1)
    check("tip py", Tips.of(Lang.PY, "try:\n  x()\nexcept:\n  pass\n").any { it.title.contains("except") })
    check("tip html", Tips.of(Lang.HTML, "<a href='x' target='_blank'>l</a>").any { it.title.contains("Ссылки") })
    check("tip clean", Tips.of(Lang.PY, "x = 1\n").single().title == "Всё аккуратно")
    check("tip css", Tips.of(Lang.CSS, "a{color:#111;background:#222}b{color:#333}").any { it.title.contains("Тёмная") })
    check("tip svg", Tips.of(Lang.SVG, "<svg></svg>").size == 2)
}

fun testViews() {
    val py = "class A:\n    def f(self):\n        pass\n\ndef g():\n    pass\n"
    val o = Outline.of(Lang.PY, py)
    eq("outline py", o.map { it.kind + ":" + it.name }, listOf("класс:A", "функция:f", "функция:g"))
    eq("outline md", Outline.of(Lang.MD, "# A\n## B\ntext").map { it.name }, listOf("A", "B"))
    check("outline html", Outline.of(Lang.HTML, "<h1>Привет</h1>\n<main id=\"m\">").map { it.name } == listOf("Привет", "#m"))
    check("outline js", Outline.of(Lang.JS, "function a(){}\nconst b = (x) => x\nclass C {}").size == 3)

    val st = Stats.of(Lang.PY, py).toMap()
    eq("stats funcs", st["Функций"], "2"); eq("stats classes", st["Классов"], "1")

    eq("palette", Palette.of("a{color:#FFF;b:#fff;c:rgb(1,2,3)}"), listOf("#fff", "rgb(1,2,3)"))
    eq("argb 3", Palette.parseArgb("#fff"), 0xFFFFFFFFL)
    eq("argb 6", Palette.parseArgb("#ff0000"), 0xFFFF0000L)
    eq("argb rgb", Palette.parseArgb("rgb(0, 128, 255)"), 0xFF0080FFL)
    eq("argb bad", Palette.parseArgb("hsl(1,2%,3%)"), null)

    val csv = Csv.parse("name;age\n\"Al; B\";4\nBob;\"x\"\"y\"\n")
    eq("csv", csv, listOf(listOf("name", "age"), listOf("Al; B", "4"), listOf("Bob", "x\"y")))

    val d = Diff.lines("a\nb\nc\nd\ne\nf\ng\nh\ni\nj", "a\nb\nX\nd\ne\nf\ng\nh\ni\nj\nk")!!
    eq("diff add/del", d.count { it.op == '+' } to d.count { it.op == '-' }, 2 to 1)
    val cl = Diff.collapsed(d)
    check("diff collapsed", cl.any { it.op == '~' && it.text.contains("3") }, cl.map { "${it.op}${it.text}" }.toString())
    eq("diff same", Diff.lines("a", "a")!!.all { it.op == ' ' }, true)

    val rows = JsonTree.rows(Json.parse("""{"a":[1,"x"],"b":{"c":true}}"""), setOf("", "/a"))
    eq("tree rows", rows.map { it.key to it.text }, listOf(null to "{ 2 }", "a" to "[ 2 ]", "0" to "1", "1" to "\"x\"", "b" to "{ 1 }"))

    val md = Markdown.parse("# T\n\n- **a** b\n1. one\n2. two\n> q\n```\ncode\n```\n---\ntext `c` *i* [l](u)")
    check("md blocks", md.size == 8, md.map { it::class.simpleName }.toString())
    check("md heading", (md[0] as MdBlock.Heading).level == 1)
    check("md bold", (md[1] as MdBlock.Item).spans[0].bold)
    eq("md ordered idx", (md[3] as MdBlock.Item).index, 2)
    val sp = (md.last() as MdBlock.Para).spans
    check("md inline", sp.any { it.code } && sp.any { it.italic } && sp.any { it.link })

    val hs = Highlight.spans(Lang.JS, "const a = \"x\"; // c\nlet n = 12")
    check("hl kinds", hs.map { it.kind }.containsAll(listOf(Tok.KEYWORD, Tok.STRING, Tok.COMMENT, Tok.NUMBER)))
    check("hl html", Highlight.spans(Lang.HTML, "<a href=\"x\"><!-- c --></a>").map { it.kind }.containsAll(listOf(Tok.KEYWORD, Tok.STRING, Tok.COMMENT)))
    eq("hl txt", Highlight.spans(Lang.TXT, "const").size, 0)
}

fun testOpenCode() {
    val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val log = ArrayList<String>()
    var polls = 0
    var legacy = false
    fun reply(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
        val b = body.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
    }
    srv.createContext("/") { ex ->
        val path = ex.requestURI.rawPath + (ex.requestURI.rawQuery?.let { "?$it" } ?: "")
        val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
        log.add("${ex.requestMethod} $path auth=${ex.requestHeaders.getFirst("Authorization")} $body")
        when {
            path == "/api/model" -> reply(ex, 200, """{"data":[{"id":"big-pickle","providerID":"opencode","name":"Big Pickle","provider":{"id":"opencode","name":"OpenCode"},"limit":{"context":200000}},{"id":"gpt-5","provider":{"id":"openai","name":"OpenAI"},"limit":{"context":400000}},{"id":"junk"}]}""")
            path == "/api/integration" -> reply(ex, 200, """{"data":[{"id":"openai","name":"OpenAI","methods":[{"type":"key","label":"API key"},{"type":"oauth","id":"m1","label":"Войти"}],"connections":[{}]}]}""")
            path == "/api/integration/openai/connect/key" -> reply(ex, 200, "{}")
            path == "/api/integration/openai/connect/oauth" -> reply(ex, 200, """{"data":{"attemptID":"at1","mode":"code","url":"https://x/y","instructions":"go"}}""")
            path == "/api/integration/openai/connect/oauth/at1" -> reply(ex, 200, """{"data":{"status":"done"}}""")
            path == "/api/integration/openai/connect/oauth/at1/complete" -> reply(ex, 200, "")
            path == "/api/session" -> reply(ex, 200, """{"data":{"id":"s/1"}}""")
            path == "/api/session/s%2F1/prompt" -> if (legacy) reply(ex, 404, "no") else reply(ex, 200, "{}")
            path == "/api/session/s%2F1/message" && ex.requestMethod == "POST" -> reply(ex, 200, """{"parts":[{"type":"text","text":"legacy ok"}]}""")
            path.startsWith("/api/session/s%2F1/message?") -> {
                polls++
                val txt = if (polls < 2) "" else "Привет"
                reply(ex, 200, """{"data":[{"id":"u","type":"user","content":[{"type":"text","text":"q"}]},{"id":"a","type":"assistant","content":[{"type":"reasoning","text":"hmm"},{"type":"text","text":"$txt"}]}]}""")
            }
            else -> reply(ex, 404, "nope")
        }
    }
    srv.start()
    val base = "http://127.0.0.1:${srv.address.port}/"
    try {
        val c = OpenCodeClient(base, "pw")
        val cat = c.catalog()
        eq("models", cat.models.map { it.key }, listOf("opencode/big-pickle", "openai/gpt-5"))
        check("free flag", cat.models[0].free && !cat.models[1].free)
        eq("ctx", cat.models[0].context, "200k")
        eq("provider", cat.providers.single().let { it.id to it.connections }, "openai" to 1)
        eq("oauth methods", cat.providers.single().oauth, listOf("m1" to "Войти"))
        check("auth header", log[0].contains("auth=Basic " + java.util.Base64.getEncoder().encodeToString("opencode:pw".toByteArray())))
        c.connectKey("openai", " sk-123 ")
        check("key body", log.any { it.contains("connect/key") && it.endsWith("""{"key":"sk-123"}""") })
        val at = c.oauthStart("openai", "m1")
        eq("oauth attempt", listOf(at.attemptId, at.mode, at.url), listOf("at1", "code", "https://x/y"))
        eq("oauth status", c.oauthStatus("openai", "at1"), "done")
        c.oauthComplete("openai", "at1", " abc ")
        check("oauth complete body", log.any { it.contains("/complete") && it.endsWith("""{"code":"abc"}""") })

        val stages = ArrayList<String>()
        val ans = c.ask(cat.models[0], "Привет?", onStage = { stages.add(it) }, pollMs = 10)
        eq("ask answer", ans, "Привет")
        check("ask sent model", log.any { it.startsWith("POST /api/session auth") && it.contains("\"providerID\":\"opencode\"") && it.contains("\"id\":\"big-pickle\"") })
        check("ask prompt text", log.any { it.contains("/prompt") && it.endsWith("""{"text":"Привет?"}""") })
        check("ask stages", stages.size == 3, stages.toString())

        legacy = true
        eq("legacy ask", c.ask(cat.models[1], "x", pollMs = 10), "legacy ok")

        check("bad url", try { OpenCodeClient("ftp://x"); false } catch (_: AiException) { true })
        val err = try { OpenCodeClient(base + "nowhere").call("GET", "api/zzz"); "" } catch (e: AiException) { e.message.orEmpty() }
        check("http error", err.startsWith("HTTP 404"), err)
    } finally { srv.stop(0) }
}

fun testDirect() {
    eq("claude parse", DirectAi.parseReply(DirectKind.CLAUDE, """{"content":[{"type":"text","text":"a"},{"type":"text","text":"b"}]}"""), "ab")
    eq("openai parse", DirectAi.parseReply(DirectKind.OPENAI, """{"choices":[{"message":{"content":"hi"}}]}"""), "hi")
    eq("gemini parse", DirectAi.parseReply(DirectKind.GEMINI, """{"candidates":[{"content":{"parts":[{"text":"g1"},{"text":"g2"}]}}]}"""), "g1g2")
    check("empty reply", try { DirectAi.parseReply(DirectKind.OPENAI, """{"choices":[]}"""); false } catch (_: AiException) { true })

    val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    var seenAuth = ""; var seenBody = ""
    srv.createContext("/v1/chat/completions") { ex ->
        seenAuth = ex.requestHeaders.getFirst("Authorization").orEmpty(); seenBody = ex.requestBody.readBytes().toString(Charsets.UTF_8)
        val b = """{"choices":[{"message":{"content":"pong"}}]}""".toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
    }
    srv.start()
    try {
        val p = DirectAi.byId("custom")!!
        eq("custom ask", DirectAi.ask(p, "k1", "http://127.0.0.1:${srv.address.port}/v1", "m-x", "ping"), "pong")
        eq("custom auth", seenAuth, "Bearer k1")
        check("custom body", seenBody == """{"model":"m-x","messages":[{"role":"user","content":"ping"}]}""", seenBody)
        check("no key", try { DirectAi.ask(DirectAi.byId("claude")!!, "", "", "", "x"); false } catch (e: AiException) { e.message!!.contains("ключ") })
    } finally { srv.stop(0) }
}

fun main() {
    listOf(::testJson, ::testLang, ::testAnalyzer, ::testTips, ::testViews, ::testOpenCode, ::testDirect).forEach {
        try { it() } catch (e: Throwable) { fails++; println("EXCEPTION in ${it.name}: $e"); e.printStackTrace() }
    }
    println(if (fails == 0) "ALL OK ($total checks)" else "$fails FAILED of $total")
    System.exit(if (fails == 0) 0 else 1)
}
