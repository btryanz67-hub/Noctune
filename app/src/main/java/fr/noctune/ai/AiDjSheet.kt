package fr.noctune.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.spotifeur.R

/** The AI DJ: the key and model it needs, the request, and what it is doing now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiDjSheet(dj: AiDj, config: AiDjConfig, onDismiss: () -> Unit) {
    val state by dj.state.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf(config.apiKey) }
    var model by remember { mutableStateOf(config.model) }
    var url by remember { mutableStateOf(config.baseUrl) }
    var request by remember { mutableStateOf(config.lastRequest) }
    var settingsOpen by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ai_dj_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.ai_dj_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = request, onValueChange = { request = it }, modifier = Modifier.fillMaxWidth(), minLines = 2,
                label = { Text(stringResource(R.string.ai_dj_request)) },
                placeholder = { Text(stringResource(R.string.ai_dj_request_example)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { config.apiKey = key; config.model = model; config.baseUrl = url; dj.start(request) },
                    enabled = request.isNotBlank() && !state.working,
                ) { Text(stringResource(if (state.active) R.string.ai_dj_restart else R.string.ai_dj_start)) }
                if (state.active) OutlinedButton(onClick = { dj.stop() }) { Text(stringResource(R.string.ai_dj_stop)) }
                if (state.working) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            if (state.session > 0) Text(
                stringResource(R.string.ai_dj_session, state.session) + if (state.note.isNotBlank()) " · " + state.note else "",
                style = MaterialTheme.typography.titleSmall,
            )
            state.picked.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            LocalModelsSection(dj.llm.models)
            TextButton(onClick = { settingsOpen = !settingsOpen }) { Text(stringResource(R.string.ai_dj_connection)) }
            if (settingsOpen) {
                Text(stringResource(R.string.ai_dj_key_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_key)) }, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_model)) })
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.ai_dj_url)) })
            }
        }
    }
}

/** The models that can be downloaded: pick one, or none to keep the DJ on its rules; downloads go on when the app is left. */
@Composable
private fun LocalModelsSection(models: LocalModels) {
    val statuses by models.statuses().collectAsStateWithLifecycle(emptyMap())
    var selected by remember { mutableStateOf(models.selected) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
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
                            Text(
                                stringResource(if (status.waiting) R.string.ai_dj_local_waiting else R.string.ai_dj_local_downloading, status.percent),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = { models.remove(model); if (selected == model.id) selected = "" }) { Text(stringResource(R.string.ai_dj_local_cancel)) }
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
        HorizontalDivider()
    }
}
