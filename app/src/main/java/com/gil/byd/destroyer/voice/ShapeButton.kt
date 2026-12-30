@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph

/**
 * The big play button: a Material cookie shape that turns and grows into a burst with the voice's loudness while it speaks, and
 * springs back when it's quiet. Nothing is redrawn while it rests.
 */
@Composable
internal fun ShapeButton(state: Player.State, level: State<Float>, enabled: Boolean, size: Dp = 176.dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val what = stringResource(if (state == Player.State.QUIET) R.string.hear else R.string.stop)
    val motion = MaterialTheme.motionScheme
    val morph = remember { Morph(MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst) }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val speaking = state == Player.State.SPEAKING
    val grow = animateFloatAsState(if (speaking) level.value else 0f, motion.fastSpatialSpec(), label = "loudness")
    val scale = animateFloatAsState(if (pressed) 0.88f else 1f, motion.fastSpatialSpec(), label = "press")
    val turn = remember { Animatable(0f) }
    LaunchedEffect(speaking) {
        if (speaking) while (true) turn.animateTo(turn.value + 360f, tween(14_000, easing = LinearEasing))
        else turn.animateTo(turn.value + 24f, motion.slowSpatialSpec())
    }
    val fill by animateColorAsState(if (!enabled) colors.surfaceContainerHighest else if (state == Player.State.QUIET) colors.primaryContainer else colors.primary, motion.defaultEffectsSpec(), label = "fill")
    val ink by animateColorAsState(if (!enabled) colors.onSurfaceVariant else if (state == Player.State.QUIET) colors.onPrimaryContainer else colors.onPrimary, motion.defaultEffectsSpec(), label = "ink")
    val path = remember { Path() }
    Box(
        Modifier.size(size).drawBehind {
            val loud = grow.value.coerceIn(0f, 1f)
            val s = this.size.minDimension * scale.value * (0.86f + 0.14f * loud)
            morph.into(path, loud)
            path.transform(Matrix().apply {
                translate(center.x, center.y); rotateZ(turn.value); scale(s, s); translate(-0.5f, -0.5f)
            })
            drawPath(path, fill)
        }.clip(CircleShape).clickable(touch, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = what },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(state, transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), 0.6f)) togetherWith (fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec(), 0.6f))
        }, contentAlignment = Alignment.Center, label = "icon") {
            when (it) {
                Player.State.MAKING -> LoadingIndicator(Modifier.size(size * 0.4f), color = ink)
                Player.State.SPEAKING -> Icon(Symbols.Stop, null, Modifier.size(size * 0.34f), tint = ink)
                Player.State.QUIET -> Icon(Symbols.Play, null, Modifier.size(size * 0.34f), tint = ink)
            }
        }
    }
}

/** The shape between the two, 0..1 on both sides, written into [path]. */
private fun Morph.into(path: Path, progress: Float) {
    path.rewind()
    var first = true
    forEachCubic(progress) { c ->
        if (first) { path.moveTo(c.anchor0X, c.anchor0Y); first = false }
        path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    }
    path.close()
}
