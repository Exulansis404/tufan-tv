package live.tufan.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.tufan.app.BuildConfig
import live.tufan.app.data.Updater
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.theme.Tc

/** Shown over the app when a newer version is published. */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2500); Updater.check() }
    val info = Updater.available.value ?: return
    if (dismissed) return
    androidx.activity.compose.BackHandler(true) { dismissed = true }
    val focus = remember { FocusRequester() }
    LaunchedEffect(info.versionCode) { delay(150); runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 520.dp).fillMaxWidth()
                .background(Tc.surface, RoundedCornerShape(18.dp)).padding(26.dp)
        ) {
            androidx.compose.material3.Icon(Icons.Filled.SystemUpdate, null, tint = Tc.accent)
            Spacer(Modifier.height(10.dp))
            Text("Update available", style = MaterialTheme.typography.headlineSmall)
            Text("Version ${info.versionName} · you have ${BuildConfig.VERSION_NAME}", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text("What's new", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(info.notes.replace("*", ""), color = Tc.text.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 9)
            }
            Updater.progress.value?.let { p ->
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(progress = { p }, color = Tc.accent, trackColor = Tc.surface3, modifier = Modifier.fillMaxWidth())
            }
            Updater.status.value?.let { s ->
                Spacer(Modifier.height(8.dp))
                Text(s, color = Tc.muted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    if (Updater.progress.value != null) "Downloading…" else "Update now",
                    onClick = { scope.launch { Updater.downloadAndInstall(ctx, info) } },
                    primary = true, modifier = Modifier.focusRequester(focus),
                )
                PillButton("Later", onClick = { dismissed = true })
            }
        }
    }
}
