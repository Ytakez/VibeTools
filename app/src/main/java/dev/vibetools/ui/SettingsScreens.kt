@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.vibetools.VibeViewModel
import dev.vibetools.core.DirectAi
import dev.vibetools.core.DirectProvider
import dev.vibetools.core.OcOAuthAttempt
import dev.vibetools.core.OcProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp))
}

@Composable
private fun SettingsFrame(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") } },
            actions = { actions() })
    }, content = content)
}

// ================= Настройки =================
@Composable
fun SettingsScreen(vm: VibeViewModel, onBack: () -> Unit, onProviders: () -> Unit, onModels: () -> Unit) {
    var url by remember { mutableStateOf(vm.ocUrl) }
    var pw by remember { mutableStateOf(vm.ocPassword) }
    var status by remember { mutableStateOf<String?>(null) }

    SettingsFrame("Настройки", onBack) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Section("Внешний вид") }
            item {
                val labels = listOf("system" to "Системная", "light" to "Светлая", "dark" to "Тёмная")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    labels.forEachIndexed { i, (id, label) ->
                        SegmentedButton(selected = vm.themeMode == id, onClick = { vm.setTheme(id) }, shape = SegmentedButtonDefaults.itemShape(i, labels.size)) { Text(label) }
                    }
                }
            }
            item { SwitchRow("Цвета из обоев (Material You)", "Android 12 и новее", vm.dynamicColor) { vm.setDynamic(it) } }
            item { SwitchRow("Талисман", "Шар в шапке: смотрит на текст и радуется", vm.mascotOn) { vm.setMascot(it) } }

            item { Section("ИИ") }
            item { NavRow("Провайдеры и ключи", "Сейчас отвечает: ${vm.activeLabel()}", onProviders) }
            item { NavRow("Модель OpenCode", vm.ocModel.ifBlank { "не выбрана" }, onModels) }

            item { Section("OpenCode Server") }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Запусти opencode serve на компьютере или в Termux и укажи его адрес. Пароль нужен, если задан OPENCODE_SERVER_PASSWORD.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Адрес, например http://192.168.1.5:4096") }, singleLine = true)
                        OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("Пароль (необязательно)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button({
                                vm.saveServer(url, pw); status = null
                                vm.refreshCatalog { err -> status = err ?: "Подключено" }
                            }, enabled = !vm.catalogLoading && url.isNotBlank()) { Text("Подключить") }
                            if (vm.catalogLoading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                        val cat = vm.catalog
                        val err = vm.catalogError
                        when {
                            err != null -> Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            cat != null -> Text("Моделей: ${cat.models.size}, провайдеров: ${cat.providers.size}", style = MaterialTheme.typography.bodySmall)
                            status != null -> Text(status!!, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item { Section("О приложении") }
            item { Text("VibeTools 1.0 · Kotlin + Jetpack Compose. Редактор, просмотр, советы и ИИ через OpenCode или напрямую.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(checked, onChange)
    }
}

@Composable
private fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp)) { Text(title, style = MaterialTheme.typography.titleSmall); Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
    }
}

// ================= Провайдеры =================
@Composable
fun ProvidersScreen(vm: VibeViewModel, onBack: () -> Unit, toast: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var keyFor by remember { mutableStateOf<OcProvider?>(null) }
    var oauth by remember { mutableStateOf<Pair<OcProvider, OcOAuthAttempt>?>(null) }
    var directFor by remember { mutableStateOf<DirectProvider?>(null) }
    val cat = vm.catalog

    SettingsFrame("Провайдеры и ключи", onBack, actions = {
        IconButton({ vm.refreshCatalog { if (it != null) toast("Не удалось: $it") } }) { Icon(Icons.Default.Refresh, contentDescription = "Обновить") }
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Section("OpenCode Server") }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.clickable { vm.applyActive("opencode") }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(vm.active == "opencode", { vm.applyActive("opencode") })
                        Column(Modifier.weight(1f)) {
                            Text("Отвечает OpenCode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                when {
                                    vm.ocUrl.isBlank() -> "Сервер не подключён: адрес указывается в настройках"
                                    vm.catalogLoading -> "Загружаю каталог…"
                                    vm.catalogError != null -> vm.catalogError!!
                                    cat != null -> "${vm.ocUrl} · моделей: ${cat.models.size}"
                                    else -> "${vm.ocUrl} · нажми «Обновить»"
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (cat != null && cat.providers.isNotEmpty()) {
                item { Section("Провайдеры на сервере") }
                items(cat.providers) { p ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Text("${p.methods} · подключений: ${p.connections}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton({ keyFor = p }) { Text("API-ключ") }
                                p.oauth.forEach { (mid, label) ->
                                    OutlinedButton({
                                        scope.launch {
                                            vm.oauthStart(p.id, mid)
                                                .onSuccess { a ->
                                                    oauth = p to a
                                                    if (a.url.startsWith("http")) runCatching { uri.openUri(a.url) }
                                                }
                                                .onFailure { toast("Не удалось: ${it.message}") }
                                        }
                                    }) { Text(label) }
                                }
                            }
                        }
                    }
                }
            }
            item { Section("Прямые провайдеры (без OpenCode)") }
            items(DirectAi.providers) { p ->
                val hasKey = vm.prefs.key(p.id).isNotBlank()
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(vm.active == p.id, { if (hasKey || p.id == "custom") vm.applyActive(p.id) else directFor = p })
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Text(if (hasKey) "Ключ задан · ${vm.prefs.model(p.id).ifBlank { p.defaultModel }}" else "Ключ не задан", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ directFor = p }) { Text("Настроить") }
                    }
                }
            }
        }
    }

    keyFor?.let { p ->
        var key by remember(p.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { keyFor = null },
            title = { Text("API-ключ: ${p.name}") },
            text = { OutlinedTextField(key, { key = it }, label = { Text("Ключ") }, singleLine = true, visualTransformation = PasswordVisualTransformation()) },
            confirmButton = { TextButton({
                vm.connectKey(p.id, key) { err -> toast(if (err == null) "Ключ сохранён на сервере" else "Не удалось: $err") }
                keyFor = null
            }, enabled = key.isNotBlank()) { Text("Подключить") } },
            dismissButton = { TextButton({ keyFor = null }) { Text("Отмена") } },
        )
    }

    oauth?.let { (p, a) ->
        var code by remember(a.attemptId) { mutableStateOf("") }
        // если вход идёт без ввода кода, просто ждём подтверждения от сервера
        LaunchedEffect(a.attemptId) {
            if (a.mode == "code") return@LaunchedEffect
            repeat(90) {
                delay(2000)
                if (vm.oauthStatus(p.id, a.attemptId).lowercase() in setOf("done", "complete", "completed", "success", "connected")) {
                    vm.finishOauth(); oauth = null; toast("Вход выполнен"); return@LaunchedEffect
                }
            }
        }
        AlertDialog(
            onDismissRequest = { oauth = null },
            title = { Text("Вход: ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (a.instructions.isNotBlank()) Text(a.instructions)
                    if (a.url.startsWith("http")) OutlinedButton({ runCatching { uri.openUri(a.url) } }) { Text("Открыть страницу входа") }
                    if (a.mode == "code") OutlinedTextField(code, { code = it }, label = { Text("Код") }, singleLine = true)
                    else Text("Жду подтверждения от сервера…", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                if (a.mode == "code") TextButton({
                    scope.launch {
                        val err = vm.oauthComplete(p.id, a.attemptId, code)
                        if (err == null) { vm.finishOauth(); oauth = null; toast("Вход выполнен") } else toast("Не удалось: $err")
                    }
                }, enabled = code.isNotBlank()) { Text("Готово") }
            },
            dismissButton = { TextButton({ oauth = null }) { Text("Закрыть") } },
        )
    }

    directFor?.let { p ->
        var key by remember(p.id) { mutableStateOf(vm.prefs.key(p.id)) }
        var base by remember(p.id) { mutableStateOf(vm.prefs.base(p.id)) }
        var model by remember(p.id) { mutableStateOf(vm.prefs.model(p.id)) }
        AlertDialog(
            onDismissRequest = { directFor = null },
            title = { Text(p.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(key, { key = it }, label = { Text("API-ключ") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(base, { base = it }, label = { Text("Адрес API" + if (p.defaultBase.isNotBlank()) " (по умолчанию ${p.defaultBase})" else "") }, singleLine = true)
                    OutlinedTextField(model, { model = it }, label = { Text("Модель" + if (p.defaultModel.isNotBlank()) " (по умолчанию ${p.defaultModel})" else "") }, singleLine = true)
                }
            },
            confirmButton = { TextButton({
                vm.saveDirect(p.id, key, base, model)
                if (key.isNotBlank() || p.id == "custom") vm.applyActive(p.id)
                directFor = null; toast("Сохранено")
            }) { Text("Сохранить и выбрать") } },
            dismissButton = { TextButton({ directFor = null }) { Text("Отмена") } },
        )
    }
}

// ================= Выбор модели =================
@Composable
fun ModelPickerScreen(vm: VibeViewModel, onBack: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val cat = vm.catalog
    LaunchedEffect(Unit) { if (vm.catalog == null && vm.ocUrl.isNotBlank()) vm.refreshCatalog() }

    SettingsFrame("Модель OpenCode", onBack) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(12.dp), leadingIcon = { Icon(Icons.Default.Search, null) }, label = { Text("Поиск модели") }, singleLine = true)
            when {
                vm.ocUrl.isBlank() -> EmptyHint("Сначала подключи OpenCode Server в настройках.")
                vm.catalogLoading && cat == null -> EmptyHint("Загружаю каталог…")
                cat == null -> EmptyHint(vm.catalogError ?: "Каталог не загружен.")
                else -> {
                    val shown = cat.models.filter { q.isBlank() || it.name.contains(q, true) || it.id.contains(q, true) || it.providerName.contains(q, true) }
                    val groups = shown.groupBy { it.providerName }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                        groups.forEach { (provider, list) ->
                            item(key = "h-$provider") { Section(provider) }
                            items(list, key = { it.key }) { m ->
                                Row(Modifier.fillMaxWidth().clickable { vm.setModel(m.key); vm.applyActive("opencode"); onBack() }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(vm.ocModel == m.key, { vm.setModel(m.key); vm.applyActive("opencode"); onBack() })
                                    Column(Modifier.weight(1f)) {
                                        Text(m.name)
                                        Text(m.context + if (m.free) " · бесплатная" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            item(key = "d-$provider") { HorizontalDivider(Modifier.padding(top = 4.dp)) }
                        }
                    }
                }
            }
        }
    }
}
