package fr.spotifeur.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import fr.spotifeur.R
import fr.spotifeur.SpotifeurModel
import fr.spotifeur.presentation.navigation.Screen
import fr.spotifeur.presentation.navigation.navigateSafely

/**
 * The "You" tab: history, equalizer, the two accounts and the settings, grouped in rounded cards.
 * Only what the app already does is listed here.
 */
@Composable
fun YouScreen(model: SpotifeurModel, navController: NavHostController, paddingValues: PaddingValues) {
    val google by model.youTubeAccount.collectAsStateWithLifecycle()
    val discovery by model.discovery.collectAsStateWithLifecycle()
    var aiDjOpen by remember { mutableStateOf(false) }
    if (aiDjOpen) fr.noctune.ai.AiDjChat(model.aiDj, model.aiDjConfig) { aiDjOpen = false }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(top = 16.dp, bottom = paddingValues.calculateBottomPadding() + 150.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            stringResource(R.string.you_title),
            modifier = Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.ExtraBold,
        )
        YouGroup {
            YouRow(Icons.Rounded.AutoAwesome, stringResource(R.string.ai_dj_title)) { aiDjOpen = true }
            HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            YouRow(Icons.Rounded.History, stringResource(R.string.history_title)) { navController.navigateSafely(Screen.History.route) }
            HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            YouRow(Icons.Rounded.QueryStats, stringResource(R.string.stats_title)) { navController.navigateSafely(Screen.Stats.route) }
            HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            YouRow(Icons.Rounded.GraphicEq, stringResource(R.string.settings_category_equalizer_title)) { navController.navigateSafely(Screen.Equalizer.route) }
        }
        Text(
            stringResource(R.string.you_accounts),
            modifier = Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val manage = { navController.navigateSafely(Screen.SettingsCategory.createRoute("account")) }
            AccountCard(
                modifier = Modifier.weight(1f),
                icon = R.drawable.ic_source_youtube_music,
                title = stringResource(R.string.search_source_youtube),
                subtitle = google?.name ?: stringResource(R.string.settings_account_guest_subtitle),
                signedIn = google != null,
                onClick = { if (google != null) manage() else navController.navigateSafely(Screen.GoogleSignIn.route) },
            )
            AccountCard(
                modifier = Modifier.weight(1f),
                icon = null,
                title = stringResource(R.string.search_source_spotify),
                subtitle = if (discovery.spotifyEnabled) stringResource(R.string.you_connected) else stringResource(R.string.settings_account_guest_subtitle),
                signedIn = discovery.spotifyEnabled,
                onClick = { if (discovery.spotifyEnabled) manage() else model.showSignIn() },
            )
        }
        YouGroup {
            YouRow(Icons.Rounded.Settings, stringResource(R.string.common_settings)) { navController.navigateSafely(Screen.Settings.route) }
        }
    }
}

@Composable
private fun YouGroup(content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 6.dp)
    ) { content() }
}

@Composable
private fun YouRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AccountCard(
    modifier: Modifier,
    icon: Int?,
    title: String,
    subtitle: String,
    signedIn: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        else Text("♪", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            colors = if (signedIn) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
        ) {
            Text(stringResource(if (signedIn) R.string.you_manage else R.string.you_sign_in))
        }
    }
}
