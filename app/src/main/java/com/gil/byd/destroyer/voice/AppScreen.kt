@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** App: use in other apps, what was said last, looks, and about. */
@Composable
internal fun AppScreen(wide: Boolean, say: (String) -> Unit) = Columns(wide,
    listOf<@Composable () -> Unit>({ OtherApps(say) }, { LastSpoken() }), listOf<@Composable () -> Unit>({ Looks() }, { LogFile() }, { About() }))

internal fun isDefault(ctx: Context) = Settings.Secure.getString(ctx.contentResolver, "tts_default_synth") == ctx.packageName

@Composable
private fun OtherApps(say: (String) -> Unit) {
    val ctx = LocalContext.current
    var ours by remember { mutableStateOf(isDefault(ctx)) }
    LifecycleResumeEffect(Unit) { ours = isDefault(ctx); onPauseOrDispose {} }
    Section("In other apps", Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ours) Symbols.CheckCircle else Symbols.Voice, null, tint = MaterialTheme.colorScheme.primary)
            Text(if (ours) "This is the head unit's voice" else "Another app is the head unit's voice", style = MaterialTheme.typography.bodyLarge)
        }
        Note(if (ours) "Every app that doesn't choose its own voice speaks with yours." else "Pick BYD Destroyer Voice in Android's settings. Google Maps and the Assistant also let you pick it in their own settings.", Modifier.padding(vertical = 12.dp))
        TonalButton("Open voice settings", Symbols.Settings) {
            try { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Exception) { say("This head unit has no voice settings. Pick the voice in Maps' and the Assistant's own settings.") }
        }
    }
}

@Composable
private fun LastSpoken() {
    val recent by Speech.recent.collectAsState()
    Section("Last spoken", Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        if (recent.isEmpty()) Note("What other apps say shows up here, with how long the voice needed. It's forgotten when the app closes.")
        else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (s in recent.take(5)) Column {
                Text(s.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(s.problem ?: if (s.cut) String.format(Locale.US, "%s · cut off after %.1f s", s.app, s.seconds) else String.format(Locale.US, "%s · ready in %.1f s · %.1f s long", s.app, s.firstSoundMs / 1000f, s.seconds),
                    style = MaterialTheme.typography.bodySmall, color = if (s.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Looks() {
    val ctx = LocalContext.current
    Section("Appearance") {
        Choice(ThemeMode.entries.map { it.label }, ThemeMode.current.ordinal) { ThemeMode.set(ctx, ThemeMode.entries[it]) }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
            Text("Color", style = MaterialTheme.typography.bodyLarge)
            Text(AppTheme.current.label, style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        }
        val dark = ThemeMode.current.dark(isSystemInDarkTheme())
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in AppTheme.ALL) {
                val on = t.id == AppTheme.current.id
                val c = if (dark) t.dark else t.light
                val size by animateFloatAsState(if (on) 1f else 0.76f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "color")
                val shape = (if (on) MaterialShapes.Cookie12Sided else MaterialShapes.Circle).toShape()
                Box(Modifier.size(48.dp).graphicsLayer { scaleX = size; scaleY = size }.clip(shape).background(c.primary)
                    .selectable(on, role = Role.RadioButton) { AppTheme.set(ctx, t) }.semantics { contentDescription = t.label }, Alignment.Center) {
                    if (on) Icon(Symbols.Check, null, tint = c.onPrimary)
                }
            }
        }
    }
}

/** The log itself, with Close, Save to Downloads and Share below it, as in BYD Destroyer Services (owner, 2026-12-30). */
@Composable
private fun LogFile() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<VoiceLog.Report?>(null) }
    Section("Log") {
        Note("What the voice did, without the words it said. Send it when something goes wrong.", Modifier.padding(bottom = 12.dp))
        TonalButton("Open log") { scope.launch { report = withContext(Dispatchers.IO) { VoiceLog.report(ctx) } } }
    }
    report?.let { LogWindow(it) { report = null } }
}

@Composable
internal fun LogWindow(report: VoiceLog.Report, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember(report) { mutableStateOf(true to "Save the file to the Downloads folder, or share it with another app.") }
    var busy by remember(report) { mutableStateOf(false) }
    var saved by remember(report) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close, properties = DialogProperties(dismissOnClickOutside = false), title = { Text("Log") },
        text = {
            Column {
                Text(note.second, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    color = if (note.first) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                val lines = remember(report) { report.text.lines() }
                LazyColumn(Modifier.heightIn(max = 420.dp)) { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
            }
        },
        // One row, so the three stay in this order.
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton("Close", onClick = close)
                TextButton(if (saved) "Saved" else "Save to Downloads", enabled = !busy && !saved) {
                    busy = true
                    scope.launch {
                        val where = withContext(Dispatchers.IO) { VoiceLog.save(ctx, report) }
                        busy = false; saved = where != null
                        note = saved to if (saved) "Saved: $where" else "Couldn't save the log. Try Share."
                    }
                }
                TextButton("Share", enabled = !busy) {
                    busy = true
                    scope.launch {
                        try { ctx.startActivity(Intent.createChooser(withContext(Dispatchers.IO) { VoiceLog.shareIntent(ctx, report) }, "Share: log")) }
                        catch (_: Exception) { note = false to "Couldn't share the log. Try Save to Downloads." }
                        busy = false
                    }
                }
            }
        },
    )
}

@Composable
private fun About() {
    val ctx = LocalContext.current
    var licenses by remember { mutableStateOf(false) }
    Section("About") {
        Text("BYD Destroyer Voice ${remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }}", style = MaterialTheme.typography.bodyLarge)
        Note("Works without internet, and has no permission to use it: what is said never leaves the car.", Modifier.padding(top = 4.dp, bottom = 12.dp))
        TextButton("Licenses") { licenses = true }
    }
    if (licenses) AlertDialog(
        onDismissRequest = { licenses = false }, title = { Text("Licenses") }, confirmButton = { TextButton("Close") { licenses = false } },
        text = {
            val all = remember { ctx.assets.list("licenses").orEmpty().sorted().map { ctx.assets.open("licenses/$it").use { f -> f.readBytes().toString(Charsets.UTF_8) } } }
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) { items(all) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        },
    )
}
