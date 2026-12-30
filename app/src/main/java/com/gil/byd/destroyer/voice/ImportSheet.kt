@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface Step {
    data object Ask : Step
    data object Looking : Step
    /** Where voices come from, step by step. */
    data object Guide : Step
    data class Pick(val found: List<Importer.Found>) : Step
    data class Working(val name: String) : Step
    data class Failed(val why: String) : Step
}

/** Import: the voices found on the head unit, or Android's own file picker. It stays open until the voice works or the person closes it. */
@Composable
internal fun ImportSheet(close: () -> Unit, done: (InstalledVoice) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun allowed() = ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    var step by remember { mutableStateOf<Step>(if (allowed()) Step.Looking else Step.Ask) }
    var share by remember { mutableFloatStateOf(0f) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded), { step !is Step.Working })
    fun bringIn(f: Importer.Found) {
        step = Step.Working(f.name); share = 0f
        scope.launch {
            try {
                val v = withContext(Dispatchers.IO) { Importer.bringIn(ctx, f, f.name) { share = it } }
                sheet.hide(); done(v)
            } catch (e: BadVoice) { step = Step.Failed(e.message!!) }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { step = if (it) Step.Looking else Step.Pick(Importer.builtIn(ctx)) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            try { bringIn(withContext(Dispatchers.IO) { Importer.picked(ctx, uris) }) } catch (e: BadVoice) { step = Step.Failed(e.message!!) }
        }
    }
    val browse = { try { files.launch(arrayOf("*/*")) } catch (_: Exception) { step = Step.Failed("This head unit has no file picker. Copy the voice's two files into the Download folder: they show up here by themselves.") } }
    LaunchedEffect(step) { if (step == Step.Looking) step = Step.Pick(withContext(Dispatchers.IO) { Importer.find(ctx) }) }

    ModalBottomSheet(onDismissRequest = { if (step !is Step.Working) close() }, sheetState = sheet) {
        // Android 10 puts a light strip behind its own buttons in this window otherwise.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.run { isNavigationBarContrastEnforced = false; @Suppress("DEPRECATION") run { navigationBarColor = android.graphics.Color.TRANSPARENT } } }
        ImportContent(step, share, { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }, browse, { step = if (allowed()) Step.Looking else Step.Ask }, { step = Step.Guide }, { page ->
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Exception) { step = Step.Failed("There is no web browser here. On a phone or computer, open $page, then bring the two files over on a USB stick.") }
        }, ::bringIn)
    }
}

@Composable
internal fun ImportContent(step: Step, share: Float, ask: () -> Unit, browse: () -> Unit, again: () -> Unit, guide: () -> Unit, open: (String) -> Unit, take: (Importer.Found) -> Unit) {
    val motion = MaterialTheme.motionScheme
    val ctx = LocalContext.current
    AnimatedContent(step, contentKey = { it::class }, label = "import", transitionSpec = {
        (fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())).using(SizeTransform(clip = false) { _, _ -> motion.defaultSpatialSpec() })
    }) { s ->
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (s) {
                Step.Ask -> {
                    Head(stringResource(R.string.import_voice))
                    Note(stringResource(R.string.ask_text))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(stringResource(R.string.look), onClick = ask); TextButton(stringResource(R.string.choose_files), Symbols.Folder, onClick = browse) }
                    TextButton(stringResource(R.string.where), Symbols.Voice, onClick = guide)
                }
                Step.Guide -> {
                    Head(stringResource(R.string.where))
                    Note(stringResource(R.string.guide_text))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button("Hugging Face") { open(DOWNLOAD) }; TonalButton("Piper samples") { open(LISTEN) }; TextButton(stringResource(R.string.back), onClick = again) }
                }
                Step.Looking -> Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    ContainedLoadingIndicator(); Text(stringResource(R.string.looking), style = MaterialTheme.typography.titleMedium)
                }
                is Step.Pick -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Head(stringResource(if (s.found.isEmpty()) R.string.none_found else R.string.pick_voice), Modifier.weight(1f))
                        TonalButton(stringResource(R.string.choose_files), Symbols.Folder, onClick = browse)
                    }
                    if (s.found.isEmpty()) Note(stringResource(R.string.none_text))
                    else LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        itemsIndexed(s.found) { i, f ->
                            SegmentedListItem(
                                onClick = { take(f) }, shapes = ListItemDefaults.segmentedShapes(i, s.found.size),
                                leadingContent = { Icon(if (f.settings != null) Symbols.Voice else Symbols.Error, null, tint = if (f.settings != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) },
                                supportingContent = { Text(if (f.settings != null) "${Words.of(ctx, f.where)} · ${f.model.name} · ${f.model.bytes / 1_000_000} MB" else stringResource(R.string.json_missing, f.model.name)) },
                                trailingContent = { Icon(Symbols.Open, null) },
                            ) { Text(f.name) }
                        }
                    }
                    TextButton(stringResource(R.string.where), Symbols.Voice, onClick = guide)
                }
                is Step.Working -> {
                    val shown by animateFloatAsState(share, motion.slowEffectsSpec(), label = "share")
                    Head(stringResource(R.string.importing, s.name))
                    LinearWavyProgressIndicator({ shown }, Modifier.fillMaxWidth())
                    Note(stringResource(if (share < 0.8f) R.string.copying else R.string.trying))
                }
                is Step.Failed -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Symbols.Error, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.error); Head(stringResource(R.string.cant_use))
                    }
                    Note(Words.of(ctx, s.why))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(stringResource(R.string.pick_another), onClick = again); TextButton(stringResource(R.string.choose_files), Symbols.Folder, onClick = browse) }
                }
            }
        }
    }
}

/** Piper's own samples, and every Piper voice on Hugging Face. */
internal const val LISTEN = "https://rhasspy.github.io/piper-samples/"
internal const val DOWNLOAD = "https://huggingface.co/models?search=piper"

@Composable
private fun Head(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.headlineSmallEmphasized)
