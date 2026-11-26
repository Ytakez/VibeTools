@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vibetools.VibeViewModel
import dev.vibetools.core.*

enum class PMode(val label: String) {
    PAGE("Страница"), IMG("Картинка"), MD("Markdown"), TREE("Дерево"), TABLE("Таблица"),
    CODE("Код"), OUT("Структура"), PAL("Цвета"), STAT("Статистика"), DIFF("Правки")
}

fun modesFor(l: Lang): List<PMode> = when (l) {
    Lang.HTML -> listOf(PMode.PAGE, PMode.CODE, PMode.OUT, PMode.PAL, PMode.STAT, PMode.DIFF)
    Lang.SVG -> listOf(PMode.IMG, PMode.CODE, PMode.PAL, PMode.STAT, PMode.DIFF)
    Lang.MD -> listOf(PMode.MD, PMode.CODE, PMode.OUT, PMode.STAT, PMode.DIFF)
    Lang.JSON -> listOf(PMode.TREE, PMode.CODE, PMode.STAT, PMode.DIFF)
    Lang.CSV -> listOf(PMode.TABLE, PMode.CODE, PMode.STAT, PMode.DIFF)
    Lang.CSS -> listOf(PMode.PAL, PMode.CODE, PMode.OUT, PMode.STAT, PMode.DIFF)
    Lang.JS -> listOf(PMode.CODE, PMode.OUT, PMode.PAL, PMode.STAT, PMode.DIFF)
    Lang.PY -> listOf(PMode.CODE, PMode.OUT, PMode.STAT, PMode.DIFF)
    Lang.TXT -> listOf(PMode.CODE, PMode.STAT, PMode.DIFF)
}

@Composable
fun PreviewTab(vm: VibeViewModel, toast: (String) -> Unit) {
    val lang = vm.lang
    val text = vm.text.text
    val modes = remember(lang) { modesFor(lang) }
    var saved by rememberSaveable { mutableStateOf("") }
    val cur = modes.firstOrNull { it.name == saved } ?: modes.first()

    Column(Modifier.fillMaxSize()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(modes) { m -> FilterChip(selected = m == cur, onClick = { saved = m.name }, label = { Text(m.label) }) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp).clip(RoundedCornerShape(20.dp))) {
            if (text.isBlank()) EmptyHint("Откройте файл или вставьте код — здесь появится просмотр.")
            else when (cur) {
                PMode.PAGE -> WebPage(text, false)
                PMode.IMG -> WebPage(text, true)
                PMode.MD -> MdView(text)
                PMode.TREE -> TreeView(text)
                PMode.TABLE -> TableView(text)
                PMode.CODE -> CodeView(text, lang) { vm.showLine(it) }
                PMode.OUT -> OutlineView(text, lang) { vm.showLine(it) }
                PMode.PAL -> PaletteView(text, toast)
                PMode.STAT -> StatsView(text, lang)
                PMode.DIFF -> DiffView(vm.base, text)
            }
        }
    }
}

// ---------- страница / SVG ----------
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPage(source: String, svg: Boolean) {
    val html = if (svg) "<body style=\"margin:0;display:grid;place-items:center;min-height:100vh;background:#fff\">" +
        source.replace(Regex("^\\s*<\\?xml[^>]*>"), "") + "</body>" else source
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = !svg
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                setBackgroundColor(android.graphics.Color.WHITE)
            }
        },
        update = { wv ->
            if (wv.tag != html) { wv.tag = html; wv.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
        },
    )
}

// ---------- Markdown ----------
@Composable
private fun mdText(spans: List<MdSpan>): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    return buildAnnotatedString {
        spans.forEach { s ->
            val st = SpanStyle(
                fontWeight = if (s.bold) FontWeight.Bold else null,
                fontStyle = if (s.italic) FontStyle.Italic else null,
                fontFamily = if (s.code) Mono else null,
                background = if (s.code) codeBg else Color.Unspecified,
                color = if (s.link) link else Color.Unspecified,
                textDecoration = if (s.link) TextDecoration.Underline else null,
            )
            withStyle(st) { append(s.text) }
        }
    }
}

@Composable
private fun MdView(text: String) {
    val blocks = remember(text) { Markdown.parse(text) }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f)), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(blocks) { b ->
            when (b) {
                is MdBlock.Heading -> Text(mdText(b.spans), style = when (b.level) {
                    1 -> MaterialTheme.typography.headlineMedium; 2 -> MaterialTheme.typography.headlineSmall
                    3 -> MaterialTheme.typography.titleLarge; else -> MaterialTheme.typography.titleMedium
                })
                is MdBlock.Para -> Text(mdText(b.spans))
                is MdBlock.Item -> Row { Text(if (b.ordered) "${b.index}. " else "•  ", color = MaterialTheme.colorScheme.primary); Text(mdText(b.spans)) }
                is MdBlock.Quote -> Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(12.dp)) {
                    Text(mdText(b.spans), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is MdBlock.Code -> Text(b.text, fontFamily = Mono, fontSize = 12.5.sp, modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp))
                MdBlock.Rule -> HorizontalDivider()
            }
        }
    }
}

// ---------- JSON-дерево ----------
@Composable
private fun TreeView(text: String) {
    val root = remember(text) { try { Json.parse(text) to null } catch (e: JsonError) { null to (e.message ?: "ошибка") } }
    if (root.second != null) { EmptyHint("JSON с ошибкой: ${root.second}\nИсправьте на вкладке YouCode."); return }
    var expanded by remember(text) { mutableStateOf(setOf("")) }
    val rows = remember(text, expanded) { JsonTree.rows(root.first, expanded) }
    val c = hlColors()
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f)), contentPadding = PaddingValues(12.dp)) {
        items(rows) { r ->
            val color = when (r.kind) { 's' -> c.string; 'n' -> c.number; 'k' -> c.keyword; else -> MaterialTheme.colorScheme.onSurface }
            Text(
                buildAnnotatedString {
                    if (r.container) append(if (r.open) "▾ " else "▸ ")
                    if (r.key != null) withStyle(SpanStyle(color = c.keyword)) { append(r.key + ": ") }
                    withStyle(SpanStyle(color = color)) { append(r.text) }
                },
                fontFamily = Mono, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth()
                    .clickable(enabled = r.container) { expanded = if (r.path in expanded) expanded - r.path else expanded + r.path }
                    .padding(start = (r.depth * 16).dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

// ---------- CSV-таблица ----------
@Composable
private fun TableView(text: String) {
    val all = remember(text) { Csv.parse(text) }
    val rows = remember(all) { all.take(501) }
    val cols = remember(rows) { rows.maxOfOrNull { it.size } ?: 0 }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f))) {
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(rows.size) { i ->
                    Row(Modifier.background(if (i == 0) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)) {
                        for (j in 0 until cols) {
                            Text(rows[i].getOrElse(j) { "" }, maxLines = 2, fontSize = 13.sp,
                                fontWeight = if (i == 0) FontWeight.Bold else null,
                                modifier = Modifier.width(130.dp).padding(horizontal = 10.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        Text("Строк: ${all.size}, столбцов: $cols" + if (all.size > 501) " (показаны первые 500)" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
    }
}

// ---------- код с подсветкой ----------
@Composable
private fun CodeView(text: String, lang: Lang, onLine: (Int) -> Unit) {
    val colors = hlColors()
    val ann = remember(text, lang, colors.keyword, colors.comment) { highlighted(text, lang, colors) }
    val starts = remember(text) {
        val s = ArrayList<Int>(); s.add(0)
        text.forEachIndexed { i, ch -> if (ch == '\n') s.add(i + 1) }
        s
    }
    val width = starts.size.toString().length
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f)), contentPadding = PaddingValues(vertical = 10.dp)) {
        items(starts.size) { i ->
            val a = starts[i]
            val b = if (i + 1 < starts.size) starts[i + 1] - 1 else text.length
            Row(Modifier.fillMaxWidth().clickable { onLine(i + 1) }.padding(horizontal = 12.dp)) {
                Text((i + 1).toString().padStart(width), fontFamily = Mono, fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(end = 10.dp))
                Text(ann.subSequence(a, maxOf(a, b)), fontFamily = Mono, fontSize = 12.5.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

// ---------- структура ----------
@Composable
private fun OutlineView(text: String, lang: Lang, onLine: (Int) -> Unit) {
    val items = remember(text, lang) { Outline.of(lang, text).take(400) }
    if (items.isEmpty()) { EmptyHint("Структура не найдена."); return }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items) { o ->
            Card(Modifier.fillMaxWidth().padding(start = (minOf(o.indent, 16) * 4).dp).clickable { onLine(o.line) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(o.kind, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
                    Text(o.name.ifBlank { "—" }, Modifier.weight(1f))
                    Text("стр. ${o.line}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

// ---------- цвета ----------
@Composable
private fun PaletteView(text: String, toast: (String) -> Unit) {
    val colors = remember(text) { Palette.of(text) }
    if (colors.isEmpty()) { EmptyHint("Цвета в коде не найдены."); return }
    val clip = LocalClipboardManager.current
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(colors) { c ->
            val argb = Palette.parseArgb(c)
            Column(Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { clip.setText(AnnotatedString(c)); toast("Скопировано: $c") }.padding(8.dp)) {
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (argb != null) Color(argb) else MaterialTheme.colorScheme.outline))
                Text(c, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ---------- статистика ----------
@Composable
private fun StatsView(text: String, lang: Lang) {
    val rows = remember(text, lang) { Stats.of(lang, text) }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows) { (k, v) ->
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(v, style = MaterialTheme.typography.headlineSmall)
                Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------- правки ----------
@Composable
private fun DiffView(base: String, text: String) {
    if (base.isBlank() || base == text) { EmptyHint("Правок пока нет.\nОни появятся после исправлений YouCode\nили изменений в открытом файле."); return }
    val d = remember(base, text) { Diff.lines(base, text) }
    if (d == null) { EmptyHint("Файл слишком большой для сравнения."); return }
    val shown = remember(d) { Diff.collapsed(d) }
    val add = d.count { it.op == '+' }; val del = d.count { it.op == '-' }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f))) {
        Text("Добавлено: $add · Удалено: $del", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(shown) { l ->
                val bg = when (l.op) { '+' -> Color(0x333FA055); '-' -> Color(0x33DC4646); else -> Color.Transparent }
                Text(
                    if (l.op == '~') l.text else "${l.op} ${l.text}",
                    fontFamily = Mono, fontSize = 12.5.sp,
                    fontStyle = if (l.op == '~') FontStyle.Italic else null,
                    textAlign = if (l.op == '~') TextAlign.Center else null,
                    color = if (l.op == '~') MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 12.dp, vertical = 1.dp),
                )
            }
        }
    }
}
