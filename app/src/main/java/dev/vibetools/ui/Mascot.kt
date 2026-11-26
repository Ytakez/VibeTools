package dev.vibetools.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

enum class Mood { NEUTRAL, HAPPY, WORRIED, SURPRISED, SLEEPY, CURIOUS, THINKING }

private class Eyes(var h: Float, var r: Float, var tL: Float, var tR: Float, var o: Float, var a: Float, var sR: Float) {
    fun copyFrom(t: Eyes, k: Float) {
        h += (t.h - h) * k; r += (t.r - r) * k; tL += (t.tL - tL) * k; tR += (t.tR - tR) * k
        o += (t.o - o) * k; a += (t.a - a) * k; sR += (t.sR - sR) * k
    }
}

private fun eyesFor(m: Mood): Eyes = when (m) {
    Mood.NEUTRAL -> Eyes(.11f, .09f, .22f, .22f, 1f, 0f, 1f)
    Mood.HAPPY -> Eyes(.11f, .09f, .22f, .22f, 1f, 1f, 1f)
    Mood.WORRIED -> Eyes(.08f, .085f, -.45f, .45f, 1f, 0f, 1f)
    Mood.SURPRISED -> Eyes(.05f, .11f, 0f, 0f, 1f, 0f, 1f)
    Mood.SLEEPY -> Eyes(.11f, .09f, .1f, -.1f, .28f, 0f, 1f)
    Mood.CURIOUS -> Eyes(.11f, .09f, .22f, .08f, 1f, 0f, 1.35f)
    Mood.THINKING -> Eyes(.09f, .08f, .3f, .3f, .85f, 0f, 1f)
}

private class Heart(var x: Float, var y: Float, val v: Float, val dx: Float, val d: Float, var l: Float = 0f)

/**
 * Талисман: чёрный глянцевый шар с белыми глазами. Глаза честно проецируются на сферу,
 * поэтому при повороте они искажаются. Всё состояние живёт здесь, рисует MascotView.
 */
@Stable
class MascotController {
    var enabled = true
    /** Меняется каждый кадр, заставляет Canvas перерисоваться. */
    var frame by mutableLongStateOf(0L)

    // положение талисмана и курсора в координатах окна (задаёт интерфейс)
    var center = Offset.Zero
    private var caret: Offset? = null
    var screenW = 1080f
    var screenH = 1920f

    private var yaw = .2f; private var pit = -.15f
    private var ty = .2f; private var tp = -.15f
    private var lastAct = 0L; private var lastType = -1_000_000L
    private var idleAt = 0L; private var blinkAt = 1800L; private var blinkT = -1L; private var blinkK = 1f
    private var ovr: Mood? = null; private var ovrUntil = 0L
    private var base = Mood.NEUTRAL
    private var thinkUntil = 0L; private var thinkSw = 0L
    private var userUntil = 0L; private var lookUntil = 0L
    private var dragging = false
    private var hearts = ArrayList<Heart>()
    private var bounce = 0f
    private var state = ""
    private var p = eyesFor(Mood.NEUTRAL)
    private var clock = 0L
    private var last = 0L
    var reduceMotion = false
    var currentMood = Mood.NEUTRAL
        private set

    // ----- события снаружи -----
    fun typed(caretWindow: Offset?, now: Long = clock) { lastType = now; lastAct = now; lookUntil = 0; caret = caretWindow }
    fun touched(point: Offset) { lastAct = clock; lookAt(point); lookUntil = clock + 1400 }
    fun react(m: Mood, ms: Long, withHearts: Boolean = false) { ovr = m; ovrUntil = clock + ms; lastAct = clock; if (withHearts) spawn(5) }
    fun think(ms: Long = 8000) { thinkUntil = clock + ms; lastAct = clock }
    fun poke() { react(Mood.SURPRISED, 650); pendingHappyAt = clock + 650 }
    private var pendingHappyAt = 0L

    /** Состояние кода: "empty" | "good" | "warn" | "bad". Радуется, когда код стал чистым. */
    fun codeState(s: String) {
        if (s == state) return
        val prev = state; state = s
        base = when (s) { "bad" -> Mood.WORRIED; "warn" -> Mood.CURIOUS; else -> Mood.NEUTRAL }
        if (s == "good" && prev.isNotEmpty()) react(Mood.HAPPY, 2800, true)
    }
    fun pageOpened() { lastAct = clock; if (state == "good") react(Mood.HAPPY, 2200, true) else if (state == "bad") react(Mood.WORRIED, 1800) }
    fun message(kind: String) {
        lastAct = clock
        when (kind) {
            "think" -> think()
            "opened" -> react(Mood.SURPRISED, 1100)
            "ok" -> react(Mood.HAPPY, 2200, true)
            "fail" -> react(Mood.WORRIED, 1500)
        }
    }

    // ----- перетаскивание -----
    fun dragStart() { dragging = true; lastAct = clock }
    fun dragBy(dx: Float, dy: Float) {
        yaw = (yaw + dx * .03f).coerceIn(-1.6f, 1.6f); pit = (pit + dy * .03f).coerceIn(-1f, 1f)
        ty = yaw; tp = pit; userUntil = clock + 3500; lastAct = clock
    }
    fun dragEnd() { dragging = false }

    private fun lookAt(pt: Offset) {
        ty = atan2(pt.x - center.x, 220f).coerceIn(-.8f, .8f)
        tp = atan2(pt.y - center.y, 220f).coerceIn(-.5f, .6f)
    }

    private fun spawn(n: Int) {
        repeat(n) { hearts.add(Heart(Random.nextFloat() * 30f - 15f, -SZ / 2f + 10f, 7f + Random.nextFloat() * 6f, Random.nextFloat() * 10f - 5f, 1f + Random.nextFloat() * .4f)) }
    }

    private fun cur(t: Long): Mood = when {
        ovr != null && t < ovrUntil -> ovr!!
        t < thinkUntil -> Mood.THINKING
        t - lastAct > 25_000 -> Mood.SLEEPY
        else -> base
    }

    /** Шаг анимации; nowMs — время в мс, вызывается каждый кадр. */
    fun step(nowMs: Long) {
        clock = nowMs
        if (last == 0L) { last = nowMs; lastAct = nowMs }
        val dt = ((nowMs - last) / 1000f).coerceIn(0f, .05f); last = nowMs
        if (pendingHappyAt != 0L && nowMs >= pendingHappyAt) { pendingHappyAt = 0L; react(Mood.HAPPY, 1800, true) }
        val m = cur(nowMs); currentMood = m

        when {
            dragging || nowMs < userUntil -> {}
            nowMs < lookUntil -> {}
            nowMs - lastType < 2600 && caret != null -> lookAt(caret!!)
            m == Mood.SLEEPY -> { ty = .1f; tp = .5f }
            m == Mood.THINKING -> if (nowMs > thinkSw) { thinkSw = nowMs + 650 + Random.nextLong(500); ty = if (Random.nextBoolean()) .6f else -.4f; tp = -.4f }
            !reduceMotion && nowMs > idleAt -> {
                idleAt = nowMs + 1600 + Random.nextLong(2800)
                if (Random.nextFloat() < .25f) lookAt(Offset(screenW / 2f, screenH * .65f))
                else { ty = .1f + (Random.nextFloat() - .5f) * 1.1f; tp = -.1f + (Random.nextFloat() - .5f) * .6f }
            }
            reduceMotion -> { ty = .2f; tp = -.15f }
        }
        val k = 1f - exp(-dt * (if (m == Mood.SURPRISED) 16f else 8f))
        yaw += (ty - yaw) * k; pit += (tp - pit) * k
        p.copyFrom(eyesFor(m), 1f - exp(-dt * 14f))

        if (m != Mood.SLEEPY && blinkT < 0 && nowMs > blinkAt) blinkT = nowMs
        if (blinkT >= 0) {
            val x = (nowMs - blinkT) / 160f
            if (x >= 1f) { blinkT = -1; blinkK = 1f; blinkAt = nowMs + 2200 + Random.nextLong(3800) } else blinkK = 1f - sin(x * PI.toFloat()) * .92f
        } else blinkK = 1f
        bounce = if (!reduceMotion && m == Mood.HAPPY) -abs(sin(nowMs / 170f)) * 5f else bounce * .8f
        hearts.forEach { it.l += dt; it.y -= it.v * dt; it.x += it.dx * dt }
        hearts = ArrayList(hearts.filter { it.l < it.d })
        frame = nowMs
    }

    // ----- 3D -----
    private fun rot(x: Float, y: Float, z: Float): FloatArray {
        val cY = cos(yaw); val sY = sin(yaw)
        val x1 = x * cY + z * sY; val z1 = -x * sY + z * cY
        val cP = cos(pit); val sP = sin(pit)
        return floatArrayOf(x1, y * cP - z1 * sP, y * sP + z1 * cP)
    }

    private fun norm(v: FloatArray): FloatArray { val l = hypot(hypot(v[0], v[1]), v[2]).let { if (it == 0f) 1f else it }; return floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }

    private fun DrawScope.eye(lon: Float, lat: Float, tilt: Float, sc: Float, cx: Float, cy: Float, r0: Float) {
        val c = floatArrayOf(sin(lon) * cos(lat), sin(lat), cos(lon) * cos(lat))
        val zc = rot(c[0], c[1], c[2])[2]
        if (zc < -.05f) return
        // u = up × c, v = c × u (касательные оси)
        val u = norm(floatArrayOf(c[2], 0f, -c[0]))
        val v = floatArrayOf(c[1] * u[2] - c[2] * u[1], c[2] * u[0] - c[0] * u[2], c[0] * u[1] - c[1] * u[0])
        val h = p.h * sc; val r = p.r * sc; val o = max(.05f, p.o * blinkK)
        var alpha = ((zc + .05f) * 4f).coerceIn(0f, 1f)
        val out = ArrayList<FloatArray>()
        if (p.a < .5f) {
            alpha *= 1f - p.a * 2f
            for (i in 0..14) { val t = PI.toFloat() * i / 14f; out.add(floatArrayOf(r * cos(t), (h + r * sin(t)) * o)) }
            for (i in 0..14) { val t = PI.toFloat() + PI.toFloat() * i / 14f; out.add(floatArrayOf(r * cos(t), (-h + r * sin(t)) * o)) }
        } else {
            alpha *= p.a * 2f - 1f
            val w = .14f * sc
            for (i in 0..14) { val q = -1f + 2f * i / 14f; out.add(floatArrayOf(w * q, .07f * (1f - q * q) + .03f)) }
            for (i in 14 downTo 0) { val q = -1f + 2f * i / 14f; out.add(floatArrayOf(w * q, .07f * (1f - q * q) - .055f)) }
        }
        if (alpha <= .01f) return
        val ct = cos(tilt); val st = sin(tilt)
        val path = Path()
        out.forEachIndexed { i, pt ->
            val a = pt[0] * ct - pt[1] * st; val b = pt[0] * st + pt[1] * ct
            val q = norm(floatArrayOf(c[0] + a * u[0] + b * v[0], c[1] + a * u[1] + b * v[1], c[2] + a * u[2] + b * v[2]))
            val rr = rot(q[0], q[1], q[2])
            val x = cx + r0 * rr[0]; val y = cy - r0 * rr[1]
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, Color(0xFFF6F6F6).copy(alpha = alpha))
    }

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        val k = s / SZ
        val cx = s / 2f; val cy = s / 2f + bounce * k; val R = RAD * k
        // шар
        drawCircle(Brush.radialGradient(
            0f to Color(0xFF34343A), .55f to Color(0xFF0C0C0E), 1f to Color(0xFF000000),
            center = Offset(cx - R * .38f, cy - R * .42f), radius = R * 1.5f), R, Offset(cx, cy))
        // блик и подсветка снизу справа
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .22f), Color.Transparent), Offset(cx - R * .45f, cy - R * .55f), R * .55f), R, Offset(cx, cy))
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .10f), Color.Transparent), Offset(cx + R * .55f, cy + R * .7f), R * .8f), R, Offset(cx, cy))
        // глаза: настоящая проекция на сферу
        eye(-.3f, 0f, p.tL, 1f, cx, cy, R)
        eye(.3f, 0f, p.tR, p.sR, cx, cy, R)
        // кромка
        drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = .06f), Color.White.copy(alpha = .38f)), Offset(cx - R, cy - R), Offset(cx + R, cy + R)),
            R - .5f * k, Offset(cx, cy), style = Stroke(1.2f * k))
        // сердечки
        hearts.forEach { h ->
            val a = (1f - h.l / h.d).coerceIn(0f, 1f)
            val hx = cx + h.x * k; val hy = cy + h.y * k; val q = 4.2f * k
            val path = Path().apply {
                moveTo(hx, hy + q * .9f)
                cubicTo(hx - q * 1.9f, hy - q * .2f, hx - q * .9f, hy - q * 1.5f, hx, hy - q * .5f)
                cubicTo(hx + q * .9f, hy - q * 1.5f, hx + q * 1.9f, hy - q * .2f, hx, hy + q * .9f)
                close()
            }
            drawPath(path, Color(0xFFFF8FA3).copy(alpha = a))
        }
        // «z» у спящего
        if (currentMood == Mood.SLEEPY) {
            val ph = (clock / 900f) % 2f
            val zx = cx + R * .7f + ph * 5f * k; val zy = cy - R * .5f - ph * 9f * k; val q = 3.2f * k
            val z = Path().apply { moveTo(zx - q, zy - q); lineTo(zx + q, zy - q); lineTo(zx - q, zy + q); lineTo(zx + q, zy + q) }
            drawPath(z, Color(0xFF969AA6).copy(alpha = 1f - ph / 2f), style = Stroke(1.6f * k))
        }
    }

    companion object { const val SZ = 76f; const val RAD = 26f }
}

@Composable
fun MascotView(c: MascotController, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val cfg = LocalConfiguration.current
    val density = LocalDensity.current.density
    LaunchedEffect(cfg, density) {
        c.screenW = cfg.screenWidthDp * density; c.screenH = cfg.screenHeightDp * density
    }
    LaunchedEffect(c) {
        while (true) {
            androidx.compose.runtime.withFrameMillis { c.step(it) }
        }
    }
    Canvas(
        modifier
            .size(size)
            .onGloballyPositioned { c.center = it.boundsInWindow().center }
            .pointerInput(c) {
                detectDragGestures(
                    onDragStart = { c.dragStart() },
                    onDragEnd = { c.dragEnd() },
                    onDragCancel = { c.dragEnd() },
                    onDrag = { change, amount -> change.consume(); c.dragBy(amount.x, amount.y) },
                )
            }
            .pointerInput(c) { detectTapGestures(onTap = { c.poke() }) }
    ) {
        c.frame // подписка: перерисовываем каждый кадр
        c.draw(this)
    }
}
