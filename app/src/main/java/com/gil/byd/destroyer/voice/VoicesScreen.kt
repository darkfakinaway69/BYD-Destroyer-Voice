@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Voices: the one in use with its big play button, and the list to pick from. */
@Composable
internal fun VoicesScreen(wide: Boolean, low: Boolean, bringIn: () -> Unit) {
    val voices by Voices.list.collectAsState()
    if (voices.isEmpty()) { NoVoice(bringIn); return }
    val picked by Voices.picked.collectAsState()
    val now = voices.firstOrNull { it.id == picked } ?: voices.first()
    if (wide) Row(Modifier.widthIn(max = 1500.dp).fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TryCard(now, Modifier.weight(1f).fillMaxHeight(), true, if (low) 128.dp else 176.dp)      // all of it fits on the car's screen
        VoiceList(voices, now, Modifier.weight(1f).fillMaxHeight(), bringIn)
    } else Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
        VoiceList(voices, now, Modifier.fillMaxSize().padding(horizontal = 16.dp), bringIn) { TryCard(now, Modifier.fillMaxWidth(), false, 176.dp) }
    }
}

@Composable
private fun TryCard(v: InstalledVoice, modifier: Modifier, fill: Boolean, button: Dp) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val state by Player.state.collectAsState()
    val level = Player.level.collectAsState()
    val preview by PreviewVolume.state.collectAsState()
    val motion = MaterialTheme.motionScheme
    var words by rememberSaveable(v.locale.language) { mutableStateOf(Samples.of(v.locale.language)) }
    fun say(what: String) { focus.clearFocus(); Player.play(ctx, what, v) }
    Card(modifier, shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().then(if (fill) Modifier.fillMaxHeight().verticalScroll(rememberScrollState()) else Modifier).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            ShapeButton(state, level, true, button) { if (state == Player.State.QUIET) say(words) else Player.stop() }
            AnimatedContent(v, transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) }, contentKey = { it.id to it.name }, label = "voice") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(it.name, style = MaterialTheme.typography.headlineMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Note(Lang.ofVoice(ctx, it.locale))
                }
            }
            OutlinedTextField(words, { words = it.take(500) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.words_to_try)) }, maxLines = 3, shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { say(words) }))
            val quick = Samples.quick(v.locale.language)
            if (quick.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                for ((label, what) in QUICK.zip(quick)) SuggestionChip(onClick = { words = what; say(what) }, label = { Text(stringResource(label)) })
            }
            // Where the try-outs are heard: next to them (owner, 2026-12-30: it was in another section).
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.preview_volume), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Choice(PreviewVolume.entries.map { stringResource(it.text) }, preview.ordinal) { PreviewVolume.set(ctx, PreviewVolume.entries[it]); say(words) }
                Note(stringResource(R.string.preview_volume_note))
            }
        }
    }
}

/** The words on the buttons for [Samples.quick]. */
private val QUICK = listOf(R.string.try_turn, R.string.try_roundabout, R.string.try_arrived)

@Composable
private fun VoiceList(voices: List<InstalledVoice>, now: InstalledVoice, modifier: Modifier, bringIn: () -> Unit, above: (@Composable () -> Unit)? = null) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf<InstalledVoice?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(top = if (above != null) 16.dp else 0.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (above != null) item(key = "try") { above(); Spacer(Modifier.height(8.dp)) }
        item(key = "title") {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.your_voices), Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized)
                Button(stringResource(R.string.import_short), Symbols.Add, onClick = bringIn)
            }
        }
        itemsIndexed(voices, key = { _, v -> v.id }) { i, v ->
            SegmentedListItem(
                selected = v.id == now.id, onClick = { if (v.id != now.id) { Player.stop(); Voices.pick(ctx, v.id) } },
                shapes = ListItemDefaults.segmentedShapes(i, voices.size), modifier = Modifier.animateItem(),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                leadingContent = { RadioButton(selected = v.id == now.id, onClick = null) },
                supportingContent = { Text(Lang.ofVoice(ctx, v.locale) + (if (v.speakers.size > 1) " · ${Words.of(ctx, v.speakers[v.speaker])}" else "") + " · ${v.bytes / 1_000_000} MB") },
                trailingContent = { IconButton(onClick = { open = v }, shapes = IconButtonDefaults.shapes()) { Icon(Symbols.Edit, stringResource(R.string.change_named, v.name)) } },
            ) { Text(v.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    open?.let { v -> ChangeVoice(v) { open = null } }
}

/** Name, speaker (for voices with more than one) and removal. */
@Composable
private fun ChangeVoice(v: InstalledVoice, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(v.name) }
    var speaker by remember { mutableIntStateOf(v.speaker) }
    var sure by remember { mutableStateOf(false) }
    if (sure) AlertDialog(
        onDismissRequest = close, icon = { Icon(Symbols.Delete, null) }, title = { Text(stringResource(R.string.remove_title, v.name)) },
        text = { Text(stringResource(R.string.remove_text)) },
        confirmButton = {
            androidx.compose.material3.Button(onClick = { Player.stop(); Voices.remove(ctx, v); close() }, shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.remove)) }
        },
        dismissButton = { TextButton(stringResource(R.string.keep_it), onClick = close) },
    ) else AlertDialog(
        onDismissRequest = close, title = { Text(stringResource(R.string.change_voice)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true, shape = MaterialTheme.shapes.large)
                if (v.speakers.size > 1) {
                    Text(stringResource(R.string.speaker), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        itemsIndexed(v.speakers) { i, s ->
                            SegmentedListItem(selected = i == speaker, onClick = { speaker = i }, shapes = ListItemDefaults.segmentedShapes(i, v.speakers.size),
                                leadingContent = { RadioButton(selected = i == speaker, onClick = null) }) { Text(Words.of(ctx, s)) }
                        }
                    }
                }
                TextButton(stringResource(R.string.remove_this), Symbols.Delete) { sure = true }
            }
        },
        confirmButton = { Button(stringResource(R.string.save)) { Voices.change(ctx, v, name.trim().ifEmpty { v.name }, speaker); close() } },
        dismissButton = { TextButton(stringResource(R.string.cancel), onClick = close) },
    )
}

@Composable
private fun NoVoice(bringIn: () -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Box(Modifier.size(160.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialShapes.Cookie12Sided.toShape()), contentAlignment = Alignment.Center) {
        Icon(Symbols.Wave, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Spacer(Modifier.height(24.dp))
    Text(stringResource(R.string.no_voice), style = MaterialTheme.typography.headlineMediumEmphasized)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.no_voice_text),
        Modifier.widthIn(max = 520.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(24.dp))
    androidx.compose.material3.Button(onClick = bringIn, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), modifier = Modifier.heightIn(ButtonDefaults.MediumContainerHeight),
        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight)) {
        Icon(Symbols.Add, null, Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MediumContainerHeight)))
        Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(ButtonDefaults.MediumContainerHeight)))
        Text(stringResource(R.string.import_voice), style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
    }
}
