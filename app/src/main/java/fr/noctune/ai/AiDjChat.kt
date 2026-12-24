package fr.noctune.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.spotifeur.R

/** The AI DJ as a conversation: a welcome, what the listener asks, what the DJ answers with its songs. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiDjChat(dj: AiDj, config: AiDjConfig, onDismiss: () -> Unit) {
    val state by dj.state.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf("") }
    var settingsOpen by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val send: (String) -> Unit = { text -> if (text.isNotBlank() && !state.working) { dj.start(text); draft = "" } }
    // Welcome, then the suggestions while nothing was said yet, then the lines, then the DJ at work.
    val rows = 1 + (if (state.messages.isEmpty()) 1 else 0) + state.messages.size + (if (state.working) 1 else 0)
    LaunchedEffect(rows) { list.animateScrollToItem(rows - 1) }
    // The on-device model, if one is chosen, loads while the listener types.
    LaunchedEffect(Unit) { dj.llm.warmUp() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ai_dj_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            if (state.active) stringResource(R.string.ai_dj_status_on, state.session) else stringResource(R.string.ai_dj_status_off),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.active) TextButton(onClick = { dj.stop() }) {
                        Icon(Icons.Rounded.Stop, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.ai_dj_stop), Modifier.padding(start = 4.dp))
                    }
                    IconButton(onClick = { dj.clearChat() }) { Icon(Icons.Rounded.AddComment, stringResource(R.string.ai_dj_new_chat)) }
                    IconButton(onClick = { settingsOpen = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.ai_dj_settings)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                LazyColumn(
                    state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "welcome") {
                        DjBubble {
                            Text(stringResource(R.string.ai_dj_welcome_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.ai_dj_welcome), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    if (state.messages.isEmpty()) item(key = "suggestions") {
                        FlowRow(Modifier.padding(start = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(R.string.ai_dj_suggest_1, R.string.ai_dj_suggest_2, R.string.ai_dj_suggest_3).forEach { id ->
                                val text = stringResource(id)
                                AssistChip(onClick = { send(text) }, label = { Text(text) })
                            }
                        }
                    }
                    items(state.messages, key = { it.id }) { message ->
                        if (message.fromUser) UserBubble(message.text) else DjBubble(isError = message.isError) {
                            Text(message.text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (message.songs.isEmpty()) FontWeight.Normal else FontWeight.SemiBold)
                            message.songs.forEachIndexed { index, song ->
                                Text(
                                    "${index + 1}  $song", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                    if (state.working) item(key = "working") {
                        DjBubble {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    state.note.ifBlank { stringResource(R.string.ai_dj_picking) }, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(start = 10.dp),
                                )
                            }
                        }
                    }
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                        TextField(
                            value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f), maxLines = 4,
                            placeholder = { Text(stringResource(R.string.ai_dj_input_hint)) },
                            shape = RoundedCornerShape(22.dp),
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                        )
                        FilledIconButton(onClick = { send(draft) }, enabled = draft.isNotBlank() && !state.working, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp).size(48.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.ai_dj_send))
                        }
                    }
                }
            }
        }
    }
    if (settingsOpen) AiDjSettingsSheet(dj, config) { settingsOpen = false }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 5.dp),
            modifier = Modifier.widthIn(max = 300.dp),
        ) { Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun DjBubble(isError: Boolean = false, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.size(8.dp))
        Surface(
            color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 5.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) { Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { content() } }
    }
}

/** The on-device model to download and the optional cloud service, away from the conversation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiDjSettingsSheet(dj: AiDj, config: AiDjConfig, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf(config.apiKey) }
    var model by remember { mutableStateOf(config.model) }
    var url by remember { mutableStateOf(config.baseUrl) }
    // The theme's surfaces can be translucent; the sheet sits over the conversation and must not show it through.
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ai_dj_settings), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            LocalModelsSection(dj.llm.models)
            Text(stringResource(R.string.ai_dj_connection), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.ai_dj_key_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(key, { key = it; config.apiKey = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_key)) }, visualTransformation = PasswordVisualTransformation())
            OutlinedTextField(model, { model = it; config.model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_model)) })
            OutlinedTextField(url, { url = it; config.baseUrl = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_url)) })
        }
    }
}

private fun pauseText(why: PauseReason): Int = when (why) {
    PauseReason.Queued -> R.string.ai_dj_local_why_queued
    PauseReason.Retry -> R.string.ai_dj_local_why_retry
    PauseReason.Network -> R.string.ai_dj_local_why_network
    PauseReason.Wifi -> R.string.ai_dj_local_why_wifi
    else -> R.string.ai_dj_local_why_unknown
}

/** The models that can be downloaded: pick one, or none to keep the DJ on its rules; downloads go on when the app is left. */
@Composable
private fun LocalModelsSection(models: LocalModels) {
    val statuses by models.statuses().collectAsStateWithLifecycle(emptyMap())
    var selected by remember { mutableStateOf(models.selected) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ai_dj_local_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.ai_dj_local_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected.isEmpty(), onClick = { selected = ""; models.selected = "" })
            Text(stringResource(R.string.ai_dj_local_none), style = MaterialTheme.typography.bodyMedium)
        }
        models.catalog.forEach { model ->
            val status = statuses[model.id] ?: ModelStatus.Missing
            val ready = status == ModelStatus.Ready
            Row(verticalAlignment = Alignment.Top) {
                RadioButton(selected = selected == model.id, enabled = ready, onClick = { selected = model.id; models.selected = model.id })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${model.name} · ${model.sizeMb} MB", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(stringResource(model.description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    when (status) {
                        is ModelStatus.Downloading -> {
                            LinearProgressIndicator(progress = { status.percent / 100f }, modifier = Modifier.fillMaxWidth())
                            val speed = android.text.format.Formatter.formatShortFileSize(LocalContext.current, status.bytesPerSecond)
                            Text(
                                if (status.waiting) stringResource(R.string.ai_dj_local_paused, status.percent, stringResource(pauseText(status.why)))
                                else stringResource(R.string.ai_dj_local_downloading, status.percent, speed),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row {
                                TextButton(onClick = { models.remove(model); if (selected == model.id) selected = "" }) { Text(stringResource(R.string.ai_dj_local_cancel)) }
                                if (status.stalled) TextButton(onClick = { models.download(model) }) { Text(stringResource(R.string.ai_dj_local_restart)) }
                            }
                        }
                        ModelStatus.Ready -> TextButton(onClick = { models.remove(model); if (selected == model.id) selected = "" }) { Text(stringResource(R.string.ai_dj_local_delete)) }
                        else -> {
                            (status as? ModelStatus.Failed)?.let { Text(stringResource(R.string.ai_dj_local_failed, it.reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            OutlinedButton(onClick = { models.download(model) }) { Text(stringResource(R.string.ai_dj_local_download)) }
                        }
                    }
                }
            }
        }
    }
}
