@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vibetools.VibeViewModel
import dev.vibetools.core.Lang

@Composable
fun EditorTab(vm: VibeViewModel, mascot: MascotController, onOpen: () -> Unit, onSave: () -> Unit) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var fieldPos by remember { mutableStateOf(Offset.Zero) }
    val colors = hlColors()
    val lang = vm.lang
    val transformation = remember(lang, colors.keyword, colors.comment) { HighlightTransformation(lang, colors) }

    // талисман смотрит на то место, где стоит курсор
    LaunchedEffect(vm.text.text, vm.text.selection) {
        withFrameNanos { }
        val l = layout ?: return@LaunchedEffect
        val off = vm.text.selection.start.coerceIn(0, l.layoutInput.text.length)
        mascot.typed(fieldPos + l.getCursorRect(off).center)
    }

    // «Показать» на вкладках YouCode / Просмотр: выделяем строку и прокручиваем к ней
    LaunchedEffect(vm.goLine, layout) {
        val n = vm.goLine
        val l = layout
        if (n <= 0 || l == null) return@LaunchedEffect
        val lines = vm.text.text.split("\n")
        val idx = (n - 1).coerceIn(0, lines.lastIndex)
        var start = 0
        for (i in 0 until idx) start += lines[i].length + 1
        val end = start + lines[idx].length
        vm.onText(vm.text.copy(selection = TextRange(start, end)))
        val top = l.getLineTop(l.getLineForOffset(start.coerceAtMost(l.layoutInput.text.length)))
        scroll.animateScrollTo((top - 160f).toInt().coerceAtLeast(0))
        runCatching { focus.requestFocus() }
        vm.goLine = 0
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            var menu by remember { mutableStateOf(false) }
            Box {
                AssistChip(onClick = { menu = true }, label = { Text(if (vm.langOverride == null) "Авто · ${lang.label}" else lang.label) })
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Авто") }, { vm.langOverride = null; vm.analyzeNow(); menu = false })
                    Lang.entries.forEach { l -> DropdownMenuItem({ Text(l.label) }, { vm.langOverride = l; vm.analyzeNow(); menu = false }) }
                }
            }
            Box(Modifier.weight(1f))
            IconButton(onOpen) { Icon(Icons.Default.FolderOpen, contentDescription = "Открыть файл") }
            IconButton(onSave) { Icon(Icons.Default.Save, contentDescription = "Сохранить") }
        }
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f), RoundedCornerShape(20.dp))
                .verticalScroll(scroll)
        ) {
            if (vm.text.text.isEmpty()) {
                Text("Откройте файл или вставьте код сюда…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            BasicTextField(
                value = vm.text,
                onValueChange = { vm.onText(it) },
                onTextLayout = { layout = it },
                visualTransformation = transformation,
                textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 400.dp)
                    .padding(16.dp)
                    .focusRequester(focus)
                    .onGloballyPositioned { fieldPos = it.positionInWindow() },
            )
        }
    }
}
