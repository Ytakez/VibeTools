import dev.vibetools.core.*
fun main() {
    println(Lang.detect("a.py", "") )
    println(Analyzer.analyze(Lang.PY, "def f(a=[]):\n    print 5\nif x = 3\n").map { "${it.line}:${it.msg}" })
}
