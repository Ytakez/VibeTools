@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.vibetools.AiResult
import dev.vibetools.VibeViewModel
import kotlinx.coroutines.launch

enum class Screen { MAIN, SETTINGS, PROVIDERS, MODELS }

@Composable
fun VibeApp(vm: VibeViewModel) {
    VibeTheme(vm.themeMode, vm.dynamicColor) {
        val mascot = remember { MascotController() }
        var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        val snack = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        fun toast(msg: String) {
            val kind = when {
                msg.startsWith("Открыт") -> "opened"
                msg.startsWith("Исправлено") || msg.startsWith("Сохранено") || msg.startsWith("Код обновлён") -> "ok"
                msg.startsWith("Не удалось") || msg.startsWith("Нет кода") -> "fail"
                else -> ""
            }
            if (kind.isNotEmpty()) mascot.message(kind)
            scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(msg) }
        }

        // эмоции от состояния кода
        LaunchedEffect(vm.issues, vm.text.text.isBlank()) {
            val s = when {
                vm.text.text.isBlank() -> "empty"
                vm.issues.any { it.sev == 'e' } -> "bad"
                vm.issues.isNotEmpty() -> "warn"
                else -> "good"
            }
            mascot.codeState(s)
        }
        LaunchedEffect(vm.aiBusy) { if (vm.aiBusy) mascot.think(10 * 60_000L) else mascot.think(0) }
        LaunchedEffect(vm.aiError) { vm.aiError?.let { toast(it); vm.aiError = null } }
        LaunchedEffect(vm.goLine) { if (vm.goLine > 0) { tab = 0; screen = Screen.MAIN } }
        LaunchedEffect(tab) { if (tab == 1) mascot.pageOpened() }

        BackHandler(enabled = screen != Screen.MAIN) {
            screen = when (screen) { Screen.PROVIDERS, Screen.MODELS -> Screen.SETTINGS; else -> Screen.MAIN }
        }

        val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.open(uri) { toast(it) }
        }
        val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) vm.save(uri) { toast(it) }
        }

        Box(
            Modifier
                .fillMaxSize()
                // талисман смотрит туда, куда ты тапнул (событие не перехватываем)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press) e.changes.firstOrNull()?.let { mascot.touched(it.position) }
                        }
                    }
                }
        ) {
            when (screen) {
                Screen.MAIN -> MainScaffold(vm, mascot, tab, { tab = it }, snack, { screen = Screen.SETTINGS },
                    onOpen = { openLauncher.launch(arrayOf("*/*")) },
                    onSave = { saveLauncher.launch(vm.fileName.takeIf { it != "без имени" } ?: "code.txt") },
                    toast = ::toast)
                Screen.SETTINGS -> SettingsScreen(vm, onBack = { screen = Screen.MAIN }, onProviders = { screen = Screen.PROVIDERS }, onModels = { screen = Screen.MODELS })
                Screen.PROVIDERS -> ProvidersScreen(vm, onBack = { screen = Screen.SETTINGS }, toast = ::toast)
                Screen.MODELS -> ModelPickerScreen(vm, onBack = { screen = Screen.SETTINGS })
            }
        }

        // ответ ИИ
        when (val r = vm.aiResult) {
            is AiResult.Fix -> AlertDialog(
                onDismissRequest = { vm.aiResult = null },
                title = { Text("YouCode предлагает правки") },
                text = { Text("ИИ подготовил исправленную версию (${r.code.lines().size} строк вместо ${vm.text.text.lines().size}). Заменить код? Отличия потом можно посмотреть на вкладке «Просмотр» → «Правки».") },
                confirmButton = { TextButton({ vm.applyAiCode(r.code); vm.aiResult = null; toast("Код обновлён") }) { Text("Заменить") } },
                dismissButton = { TextButton({ vm.aiResult = null }) { Text("Отмена") } },
            )
            is AiResult.Advice -> AlertDialog(
                onDismissRequest = { vm.aiResult = null },
                title = { Text("Советы YouCode") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(r.text) } },
                confirmButton = { TextButton({ vm.aiResult = null }) { Text("Закрыть") } },
            )
            null -> {}
        }
    }
}

@Composable
private fun MainScaffold(
    vm: VibeViewModel, mascot: MascotController, tab: Int, onTab: (Int) -> Unit, snack: SnackbarHostState,
    onSettings: () -> Unit, onOpen: () -> Unit, onSave: () -> Unit, toast: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("VibeTools", fontWeight = FontWeight.Medium)
                        Text(vm.fileName + " · " + vm.lang.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                },
                actions = {
                    if (vm.mascotOn) MascotView(mascot)
                    IconButton(onSettings) { Icon(Icons.Default.Settings, contentDescription = "Настройки") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { onTab(0) }, { Icon(Icons.Default.Code, null) }, label = { Text("Код") })
                NavigationBarItem(tab == 1, { onTab(1) }, { Icon(Icons.Default.Visibility, null) }, label = { Text("Просмотр") })
                NavigationBarItem(tab == 2, { onTab(2) }, {
                    BadgedBox(badge = { if (vm.issues.isNotEmpty()) Badge { Text(vm.issues.size.toString()) } }) { Icon(Icons.Default.AutoAwesome, null) }
                }, label = { Text("YouCode") })
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        Surface(Modifier.padding(pad).fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (tab) {
                0 -> EditorTab(vm, mascot, onOpen, onSave)
                1 -> PreviewTab(vm, toast)
                else -> AdviceTab(vm, toast)
            }
        }
    }
}
