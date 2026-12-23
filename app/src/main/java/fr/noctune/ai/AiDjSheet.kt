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
    var settingsOpen by remember { mutableStateOf(!config.ready) }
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
                    enabled = request.isNotBlank() && key.isNotBlank() && !state.working,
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
