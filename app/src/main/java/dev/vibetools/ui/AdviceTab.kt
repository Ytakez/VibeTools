@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.vibetools.VibeViewModel
import dev.vibetools.core.Issue
import dev.vibetools.core.Tip

@Composable
fun AdviceTab(vm: VibeViewModel, toast: (String) -> Unit) {
    var confirmAll by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<Issue?>(null) }
    val issues = vm.issues
    val errors = issues.count { it.sev == 'e' }
    val fixable = issues.count { it.fix != null }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when {
                            vm.text.text.isBlank() -> "Откройте файл или вставьте код, и я его проверю."
                            issues.isNotEmpty() -> "Нашёл проблем: ${issues.size} (ошибок: $errors). Могу исправить — спрошу перед каждым изменением."
                            else -> "Ошибок не нашёл. Код выглядит хорошо."
                        } + if (vm.tips.isNotEmpty() && vm.text.text.isNotBlank()) " Советов: ${vm.tips.size}." else "",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ vm.analyzeNow(); toast(if (vm.issues.isEmpty()) "Ошибок нет" else "Найдено: ${vm.issues.size}") }) { Text("Проверить") }
                        OutlinedButton({ if (fixable > 0) confirmAll = true else toast("Нечего исправлять автоматически") }) {
                            Icon(Icons.Default.Build, null, Modifier.size(18.dp)); Text("  Исправить всё")
                        }
                    }
                    Text("ИИ: ${vm.activeLabel()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button({ vm.aiFix() }, enabled = !vm.aiBusy) { Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)); Text("  Спросить YouCode") }
                        OutlinedButton({ vm.aiAdvice() }, enabled = !vm.aiBusy) { Text("Советы от ИИ") }
                    }
                    if (vm.aiBusy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(vm.aiStage, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
        items(issues) { it -> IssueCard(it, onShow = { vm.showLine(it.line) }, onFix = { confirmOne = it }) }
        if (vm.tips.isNotEmpty() && vm.text.text.isNotBlank()) {
            item { Text("Советы", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
            items(vm.tips) { t -> TipCard(t, onShow = { vm.showLine(t.line) }) }
        }
    }

    confirmOne?.let { i ->
        AlertDialog(
            onDismissRequest = { confirmOne = null },
            title = { Text("Исправить?") },
            text = { Text("${i.msg}\n\nYouCode изменит код в строке ${i.line}. Применить исправление?") },
            confirmButton = { TextButton({ vm.applyFix(i); confirmOne = null; toast("Исправлено") }) { Text("Исправить") } },
            dismissButton = { TextButton({ confirmOne = null }) { Text("Отмена") } },
        )
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Исправить всё?") },
            text = { Text("YouCode может автоматически исправить проблем: $fixable. Применить все исправления?") },
            confirmButton = { TextButton({ confirmAll = false; val n = vm.fixAll(); toast("Исправлено: $n") }) { Text("Применить") } },
            dismissButton = { TextButton({ confirmAll = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun IssueCard(i: Issue, onShow: () -> Unit, onFix: () -> Unit) {
    val err = i.sev == 'e'
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = if (err) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Строка ${i.line} · ${if (err) "ошибка" else "замечание"}", style = MaterialTheme.typography.labelLarge)
            Text(i.msg)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onShow) { Text("Показать") }
                if (i.fix != null) Button(onFix) { Text("Исправить") }
            }
        }
    }
}

@Composable
private fun TipCard(t: Tip, onShow: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lightbulb, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(t.title + if (t.line > 0) " · строка ${t.line}" else "", style = MaterialTheme.typography.labelLarge)
            }
            Text(t.text, style = MaterialTheme.typography.bodyMedium)
            if (t.line > 0) OutlinedButton(onShow) { Text("Показать") }
        }
    }
}
