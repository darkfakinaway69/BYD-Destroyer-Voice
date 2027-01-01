@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.gil.byd.destroyer.voice

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(base); Lang.only(Lang.chosen(base))?.let(::applyOverrideConfiguration) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VoiceLog.init(this); Voices.init(this); Style.init(this); PreviewVolume.init(this); AppTheme.init(this); ThemeMode.init(this)
        KeepReady.start(this)      // after a new install nothing else has started it yet
        Updater.checkSometimes(this)
        if (savedInstanceState == null) installResult(intent)
        setContent {
            // The clock and Android's buttons are drawn over the app, dark or light as the app's own theme.
            val dark = ThemeMode.current.dark(isSystemInDarkTheme())
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            // The volume keys change what the previews use.
            val preview by PreviewVolume.state.collectAsState()
            LaunchedEffect(preview) { volumeControlStream = PreviewVolume.stream(this@MainActivity) }
            VoiceTheme { Screen() }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); installResult(intent) }
    private fun installResult(i: Intent?) { if (i?.action == Updater.ACTION_INSTALLED) Updater.result(this, i)?.let { updateNote.value = it } }

    override fun onStop() { Player.stop(); super.onStop() }
}

internal enum class Shown(val label: Int) {
    VOICES(R.string.tab_voices), SOUND(R.string.tab_sound), APP(R.string.tab_app);

    fun icon(picked: Boolean): ImageVector = when (this) {
        VOICES -> if (picked) Symbols.VoiceFilled else Symbols.Voice
        SOUND -> if (picked) Symbols.TuneFilled else Symbols.Tune
        APP -> if (picked) Symbols.SettingsFilled else Symbols.Settings
    }
}

/** The section the screen opens in (the preview pictures pick theirs). */
@Volatile internal var startSection = Shown.VOICES

@Composable
private fun Screen() {
    var section by rememberSaveable { mutableStateOf(startSection) }
    var bringIn by remember { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val motion = MaterialTheme.motionScheme
    val problem by Player.problem.collectAsState()
    LaunchedEffect(problem) { problem?.let { Player.seen(); messages.showSnackbar(Words.of(ctx, it)) } }
    fun say(what: String) { scope.launch { messages.currentSnackbarData?.dismiss(); messages.showSnackbar(what) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = maxWidth >= 600.dp      // a phone held upright has the bar at the bottom instead
        Scaffold(
            topBar = { TopAppBar(title = { Text("BYD Destroyer Voice") }) },
            snackbarHost = { SnackbarHost(messages) },
            bottomBar = {
                if (!rail) ShortNavigationBar {
                    for (s in Shown.entries) ShortNavigationBarItem(selected = section == s, onClick = { section = s }, icon = { Icon(s.icon(section == s), null) }, label = { Text(stringResource(s.label)) })
                }
            },
        ) { pad ->
            Row(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
                if (rail) WideNavigationRail {
                    for (s in Shown.entries) WideNavigationRailItem(selected = section == s, onClick = { section = s }, railExpanded = false,
                        icon = { Icon(s.icon(section == s), null) }, label = { Text(stringResource(s.label)) })
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val wide = maxWidth >= 800.dp; val low = maxHeight < 680.dp
                    AnimatedContent(section, label = "section", transitionSpec = {
                        val way = if (targetState > initialState) 1 else -1
                        (fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { way * it / 12 }) togetherWith fadeOut(motion.fastEffectsSpec())
                    }) { s ->
                        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                            when (s) {
                                Shown.VOICES -> VoicesScreen(wide, low) { bringIn = true }
                                Shown.SOUND -> SoundScreen(wide)
                                Shown.APP -> AppScreen(wide, ::say)
                            }
                        }
                    }
                }
            }
        }
    }
    if (bringIn) ImportSheet({ bringIn = false }) { bringIn = false; say(ctx.getString(R.string.ready_in_use, it.name)) }
}

/** A section's cards in two columns on the wide car screen, else one after the other. */
@Composable
internal fun Columns(wide: Boolean, left: List<@Composable () -> Unit>, right: List<@Composable () -> Unit>) {
    val gap = Arrangement.spacedBy(16.dp)
    if (wide) Row(Modifier.widthIn(max = 1500.dp).fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = gap) {
        for (side in listOf(left, right)) LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = gap) { side.forEach { item { it() } } }
    } else LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = gap) { (left + right).forEach { item { it() } } }
}
