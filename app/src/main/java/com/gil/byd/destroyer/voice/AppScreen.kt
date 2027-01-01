@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.res.stringResource
import android.content.ContextWrapper
import android.app.Activity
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
import androidx.compose.material3.LinearWavyProgressIndicator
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

/** App: on the left the voice in other apps and what it did, on the right the app itself. */
@Composable
internal fun AppScreen(wide: Boolean, say: (String) -> Unit) = Columns(wide,
    listOf<@Composable () -> Unit>({ OtherApps(say) }, { LastSpoken() }, { LogFile() }), listOf<@Composable () -> Unit>({ Updates() }, { Language() }, { Looks() }, { About() }))

internal fun isDefault(ctx: Context) = Settings.Secure.getString(ctx.contentResolver, "tts_default_synth") == ctx.packageName

@Composable
private fun OtherApps(say: (String) -> Unit) {
    val ctx = LocalContext.current
    var ours by remember { mutableStateOf(isDefault(ctx)) }
    LifecycleResumeEffect(Unit) { ours = isDefault(ctx); onPauseOrDispose {} }
    Section(stringResource(R.string.other_apps), Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ours) Symbols.CheckCircle else Symbols.Voice, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(if (ours) R.string.ours else R.string.not_ours), style = MaterialTheme.typography.bodyLarge)
        }
        Note(stringResource(if (ours) R.string.ours_note else R.string.not_ours_note), Modifier.padding(vertical = 12.dp))
        TonalButton(stringResource(R.string.open_voice_settings), Symbols.Settings) {
            try { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Exception) { say(ctx.getString(R.string.no_voice_settings)) }
        }
    }
}

@Composable
private fun LastSpoken() {
    val ctx = LocalContext.current
    val recent by Speech.recent.collectAsState()
    Section(stringResource(R.string.last_spoken), Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        if (recent.isEmpty()) Note(stringResource(R.string.last_spoken_empty))
        else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (s in recent.take(5)) Column {
                Text(s.text, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val app = Words.of(ctx, s.app)
                Text(s.problem?.let { Words.of(ctx, it) } ?: if (s.cut) stringResource(R.string.said_cut, app, s.seconds) else stringResource(R.string.said_ready, app, s.firstSoundMs / 1000f, s.seconds),
                    style = MaterialTheme.typography.bodySmall, color = if (s.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What the last check or install said. */
internal val updateNote = mutableStateOf("")

/** The version, what's new and installing it, as in BYD Destroyer Services. */
@Composable
private fun Updates() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf(Updater.testVersions(ctx)) }
    var ready by remember { mutableStateOf(Updater.ready(ctx)) }
    var checking by remember { mutableStateOf(false) }
    var note by updateNote
    LifecycleResumeEffect(Unit) { ready = Updater.ready(ctx); onPauseOrDispose {} }
    Section(stringResource(R.string.u_title), Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
        Text(stringResource(R.string.u_version, remember { Updater.current(ctx) }), style = MaterialTheme.typography.bodyLarge)
        Note(stringResource(R.string.u_version_desc))
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(stringResource(R.string.u_test), style = MaterialTheme.typography.bodyLarge); Note(stringResource(R.string.u_test_desc)) }
            ModernSwitch(test) { test = it; Updater.setTestVersions(ctx, it); ready = Updater.ready(ctx) }
        }
        if (checking) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        if (note.isNotEmpty()) Text(note, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        val whatsNew = if (ready != null) Updater.notes(ctx) else ""
        if (whatsNew.isNotEmpty()) { Text(stringResource(R.string.u_whats_new), style = MaterialTheme.typography.titleSmall); Note(whatsNew, Modifier.padding(top = 4.dp, bottom = 12.dp)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ready?.let { v -> Button(stringResource(R.string.u_install_ver, v)) { scope.launch { withContext(Dispatchers.IO) { Updater.install(ctx) }?.let { note = it } } } }
            if (Updater.signatureMismatch) TonalButton(stringResource(R.string.u_open_github)) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.RELEASES_PAGE))) } catch (_: Exception) {} }
            TonalButton(stringResource(if (checking) R.string.u_checking else R.string.u_check), enabled = !checking) {
                checking = true; note = ctx.getString(R.string.u_checking_for)
                scope.launch {
                    note = withContext(Dispatchers.IO) { Updater.check(ctx) { now -> scope.launch { if (checking) note = now } } }
                    ready = Updater.ready(ctx); checking = false
                }
            }
        }
    }
}

/** Which language the app's own text is in; the same picker as in the Assistant. */
@Composable
private fun Language() {
    val ctx = LocalContext.current
    val now = remember { Lang.chosen(ctx) }
    var open by remember { mutableStateOf(false) }
    @Composable fun label(tag: String) = if (tag.isEmpty()) stringResource(R.string.language_device) else Lang.name(tag)
    SegmentedListItem(
        onClick = { open = true }, shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        supportingContent = { Text(label(now)) }, trailingContent = { Icon(Symbols.Open, null) },
    ) { Text(stringResource(R.string.language)) }
    if (open) LanguageWindow(now, { label(it) }, { open = false }) { tag ->
        open = false
        if (tag != now) { Lang.choose(ctx, tag); ctx.activity()?.recreate() }      // the screen comes back in it
    }
}

@Composable
internal fun LanguageWindow(now: String, label: @Composable (String) -> String, close: () -> Unit, pick: (String) -> Unit) {
    val tags = listOf("") + Lang.available(LocalContext.current)
    AlertDialog(
        onDismissRequest = close, title = { Text(stringResource(R.string.language)) },
        text = {
            LazyColumn(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                itemsIndexed(tags) { i, tag ->
                    SegmentedListItem(selected = tag == now, onClick = { pick(tag) }, shapes = ListItemDefaults.segmentedShapes(i, tags.size),
                        leadingContent = { RadioButton(selected = tag == now, onClick = null) }) { Text(label(tag)) }
                }
            }
        },
        confirmButton = { TextButton(stringResource(R.string.cancel), onClick = close) },
    )
}

private fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

@Composable
private fun Looks() {
    val ctx = LocalContext.current
    Section(stringResource(R.string.appearance)) {
        Choice(ThemeMode.entries.map { stringResource(it.text) }, ThemeMode.current.ordinal) { ThemeMode.set(ctx, ThemeMode.entries[it]) }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
            Text(stringResource(R.string.color), style = MaterialTheme.typography.bodyLarge)
            Text(Words.color(ctx, AppTheme.current), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        }
        val dark = ThemeMode.current.dark(isSystemInDarkTheme())
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in AppTheme.ALL) {
                val on = t.id == AppTheme.current.id
                val c = if (dark) t.dark else t.light
                val size by animateFloatAsState(if (on) 1f else 0.76f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "color")
                val shape = (if (on) MaterialShapes.Cookie12Sided else MaterialShapes.Circle).toShape()
                Box(Modifier.size(48.dp).graphicsLayer { scaleX = size; scaleY = size }.clip(shape).background(c.primary)
                    .selectable(on, role = Role.RadioButton) { AppTheme.set(ctx, t) }.semantics { contentDescription = Words.color(ctx, t) }, Alignment.Center) {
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
    Section(stringResource(R.string.log)) {
        Note(stringResource(R.string.log_note), Modifier.padding(bottom = 12.dp))
        TonalButton(stringResource(R.string.open_log)) { scope.launch { report = withContext(Dispatchers.IO) { VoiceLog.report(ctx) } } }
    }
    report?.let { LogWindow(it) { report = null } }
}

@Composable
internal fun LogWindow(report: VoiceLog.Report, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember(report) { mutableStateOf(true to ctx.getString(R.string.log_ask)) }
    var busy by remember(report) { mutableStateOf(false) }
    var saved by remember(report) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close, properties = DialogProperties(dismissOnClickOutside = false), title = { Text(stringResource(R.string.log)) },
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
                TextButton(stringResource(R.string.close), onClick = close)
                TextButton(stringResource(if (saved) R.string.saved else R.string.save_downloads), enabled = !busy && !saved) {
                    busy = true
                    scope.launch {
                        val where = withContext(Dispatchers.IO) { VoiceLog.save(ctx, report) }
                        busy = false; saved = where != null
                        note = saved to if (saved) ctx.getString(R.string.saved_at, where) else ctx.getString(R.string.save_failed)
                    }
                }
                TextButton(stringResource(R.string.share), enabled = !busy) {
                    busy = true
                    scope.launch {
                        try { ctx.startActivity(Intent.createChooser(withContext(Dispatchers.IO) { VoiceLog.shareIntent(ctx, report) }, ctx.getString(R.string.share_log))) }
                        catch (_: Exception) { note = false to ctx.getString(R.string.share_failed) }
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
    Section(stringResource(R.string.about)) {
        Text("BYD Destroyer Voice ${remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }}", style = MaterialTheme.typography.bodyLarge)
        Note(stringResource(R.string.about_note), Modifier.padding(top = 4.dp, bottom = 12.dp))
        TextButton(stringResource(R.string.licenses)) { licenses = true }
    }
    if (licenses) AlertDialog(
        onDismissRequest = { licenses = false }, title = { Text(stringResource(R.string.licenses)) }, confirmButton = { TextButton(stringResource(R.string.close)) { licenses = false } },
        text = {
            val all = remember { ctx.assets.list("licenses").orEmpty().sorted().map { ctx.assets.open("licenses/$it").use { f -> f.readBytes().toString(Charsets.UTF_8) } } }
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) { items(all) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        },
    )
}
