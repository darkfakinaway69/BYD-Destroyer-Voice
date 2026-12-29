@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The app's controls, all Material 3 1.5.0, the same as BYD Destroyer Services' (owner, 2026-12-28 and 2026-12-29: every element and
// animation follows Compose Material 3 1.5.0). Never SegmentedButton, NavigationRail, OutlinedIconButton or letters as icons.

/** A button with an icon before its words; its corners change while pressed. */
@Composable
internal fun Button(words: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    androidx.compose.material3.Button(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled) { Inside(words, icon) }

@Composable
internal fun TonalButton(words: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    androidx.compose.material3.FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled) { Inside(words, icon) }

@Composable
internal fun TextButton(words: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    androidx.compose.material3.TextButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled) { Inside(words, icon) }

@Composable
private fun RowScope.Inside(words: String, icon: ImageVector?) {
    if (icon != null) { Icon(icon, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(ButtonDefaults.IconSpacing)) }
    Text(words, maxLines = 1)
}

/** A choice between a few ways ([options]), [selected] filled: a connected button group. */
@Composable
internal fun Choice(options: List<String>, selected: Int?, modifier: Modifier = Modifier, pick: (Int) -> Unit) =
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = selected == i, onCheckedChange = { if (selected != i) pick(i) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text(label, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp)) }
        }
    }

@Composable
internal fun ModernSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?) = Switch(
    checked = checked, onCheckedChange = onCheckedChange,
    thumbContent = { Icon(if (checked) Symbols.Check else Symbols.Close, null, Modifier.size(SwitchDefaults.IconSize)) },
)

/** A titled card; [side]: something small at the end of the title's line. */
@Composable
internal fun Section(title: String, modifier: Modifier = Modifier, side: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) = Card(
    modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
) {
    Column(Modifier.padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            side?.invoke()
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
