@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

/** Sound: how the voice speaks, in every app. Each change is played right away. */
@Composable
internal fun SoundScreen(wide: Boolean) {
    val ctx = LocalContext.current
    val style by Style.state.collectAsState()
    val preview by PreviewVolume.state.collectAsState()
    val voices by Voices.list.collectAsState()
    val picked by Voices.picked.collectAsState()
    val v = voices.firstOrNull { it.id == picked }
    fun set(s: Style, hear: Boolean = true) { Style.set(ctx, s); if (hear && v != null) Player.play(ctx, Samples.of(v.locale.language), v, s) }
    Columns(wide,
        listOf<@Composable () -> Unit>({
            Section("Speed and pitch", side = {
                AnimatedVisibility(style.speed != 1f || style.pitch != 1f) { TextButton("Reset") { set(style.copy(speed = 1f, pitch = 1f)) } }
            }) {
                Dial("Speed", style.speed, 0.6f..1.6f) { set(style.copy(speed = it)) }
                Dial("Pitch", style.pitch, 0.7f..1.3f) { set(style.copy(pitch = it)) }
            }
        }, {
            Section("Preview volume") {
                Choice(PreviewVolume.entries.map { it.label }, preview.ordinal) { PreviewVolume.set(ctx, PreviewVolume.entries[it]); set(style) }
                Note("For trying voices in this app. Maps and the Assistant have their own setting.", Modifier.padding(top = 12.dp))
            }
        }),
        listOf<@Composable () -> Unit>({
            Section("Tone") {
                Choice(Style.Mood.entries.map { it.label }, style.mood.ordinal) { set(style.copy(mood = Style.Mood.entries[it])) }
                Note(when (style.mood) {
                    Style.Mood.STEADY -> "Flatter, and nearly the same every time."
                    Style.Mood.NATURAL -> "Speaks as the voice was made."
                    Style.Mood.LIVELY -> "More ups and downs. Some voices get less clear."
                }, Modifier.padding(top = 12.dp))
            }
        }, {
            SegmentedListItem(
                checked = style.even, onCheckedChange = { set(style.copy(even = it)) }, shapes = ListItemDefaults.segmentedShapes(0, 1),
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                supportingContent = { Text("Every sentence is equally loud") }, trailingContent = { ModernSwitch(style.even, null) },
            ) { Text("Even volume") }
        }))
}

@Composable
private fun Dial(name: String, value: Float, range: ClosedFloatingPointRange<Float>, done: (Float) -> Unit) {
    val state = rememberSliderState(value, trackRange = range)
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    fun steps(f: Float) = (f * 20).roundToInt() / 20f
    // Reset glides back.
    LaunchedEffect(value) { if (state.value != value) animate(state.value, value, animationSpec = spring) { v, _ -> state.value = v.coerceIn(range) } }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(String.format(Locale.US, "%.2f×", steps(state.value)), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        }
        Slider(state, { state.value = steps(it) }, Modifier.semantics { contentDescription = name }, onValueChangeFinished = { if (state.value != value) done(state.value) })
    }
}
