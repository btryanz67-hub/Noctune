package fr.spotifeur.presentation.components.subcomps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.spotifeur.R
import fr.spotifeur.presentation.viewmodel.LyricsSourceStatus
import fr.spotifeur.presentation.viewmodel.LyricsSourcesState

/**
 * The lyrics providers for the current song. "Automatic" lets the app pick the best answer; a provider row
 * searches that provider only and, when it has lyrics, uses them (the tick marks the source in use).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSourceSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    state: LyricsSourcesState,
    songLabel: String,
    onSelect: (String?) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val navigationBarsPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        contentWindowInsets = { WindowInsets(top = 0, bottom = 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp + navigationBarsPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                stringResource(R.string.lyrics_source_title),
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                songLabel,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor.copy(alpha = 0.7f),
                maxLines = 1,
            )
            val activeLabel = state.rows.firstOrNull { it.key == state.activeKey }?.label
            SourceItem(
                headline = stringResource(R.string.lyrics_source_automatic),
                supporting = if (state.loading) stringResource(R.string.lyrics_source_searching)
                    else activeLabel?.let { stringResource(R.string.lyrics_source_now, it) },
                checked = state.automatic && state.activeKey != null,
                loading = state.loading,
                enabled = !state.loading,
                contentColor = contentColor,
                onClick = { onSelect(null) },
            )
            state.rows.forEach { row ->
                val notFound = row.status == LyricsSourceStatus.NOT_FOUND
                SourceItem(
                    headline = row.label,
                    supporting = when (row.status) {
                        LyricsSourceStatus.IDLE -> stringResource(R.string.lyrics_source_tap)
                        LyricsSourceStatus.LOADING -> stringResource(R.string.lyrics_source_searching)
                        LyricsSourceStatus.WORD_SYNCED -> stringResource(R.string.lyrics_source_word)
                        LyricsSourceStatus.SYNCED -> stringResource(R.string.lyrics_source_line)
                        LyricsSourceStatus.UNSYNCED -> stringResource(R.string.lyrics_source_plain)
                        LyricsSourceStatus.NOT_FOUND -> stringResource(R.string.lyrics_source_none)
                    },
                    checked = !state.automatic && state.activeKey == row.key,
                    loading = row.status == LyricsSourceStatus.LOADING,
                    enabled = !notFound && row.status != LyricsSourceStatus.LOADING,
                    contentColor = contentColor,
                    onClick = { onSelect(row.key) },
                )
            }
        }
    }
}

@Composable
private fun SourceItem(
    headline: String,
    supporting: String?,
    checked: Boolean,
    loading: Boolean,
    enabled: Boolean,
    contentColor: Color,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(headline, fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = {
            when {
                loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                checked -> Icon(Icons.Rounded.Check, contentDescription = null)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled || loading) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = contentColor,
            supportingColor = contentColor.copy(alpha = 0.7f),
            trailingIconColor = contentColor,
        ),
    )
}
