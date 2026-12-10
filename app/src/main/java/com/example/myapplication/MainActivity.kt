package com.example.myapplication

import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

internal val mint = Color(0xFFA8F0CB)
internal val ink = Color(0xFF111C1A)
internal val panel = Color(0xFF20352F)
internal val muted = Color(0xFFB4C8BE)
internal val diceColors = listOf(Color(0xFFFFDF9B), Color(0xFFA8F0CB), Color(0xFFADC9FF), Color(0xFFFFB6AD), Color(0xFFE0BEFF))
internal val colorNames = listOf("Amber", "Mint", "Blue", "Coral", "Lilac")

class MainActivity : ComponentActivity() {
    private lateinit var soundPool: SoundPool
    private lateinit var impacts: Map<DiceMaterial, Int>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        soundPool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        impacts = mapOf(
            DiceMaterial.Plastic to soundPool.load(this, R.raw.dice_impact, 1),
            DiceMaterial.Wood to soundPool.load(this, R.raw.dice_wood, 1),
            DiceMaterial.Metal to soundPool.load(this, R.raw.dice_metal, 1)
        )
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val prefs = getSharedPreferences("dice", MODE_PRIVATE)
        val initial = DiceSettings(
            count = prefs.getInt("count", 1).coerceIn(1, 6),
            sides = prefs.getInt("sides", 6).takeIf { it in diceSides } ?: 6,
            color = prefs.getInt("color", 0).coerceIn(diceColors.indices),
            material = DiceMaterial.entries.firstOrNull { it.name == prefs.getString("material", null) }
                ?: DiceMaterial.Plastic,
            size = DiceSize.entries.firstOrNull { it.name == prefs.getString("size", null) } ?: DiceSize.Large,
            pips = prefs.getBoolean("pips", true),
            sound = prefs.getBoolean("sound", true),
            weights = prefs.getString("weights", null)?.split(",").orEmpty().mapNotNull { it.toFloatOrNull() }
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = mint, onPrimary = ink,
                background = ink, surface = ink, surfaceContainer = panel, onSurfaceVariant = muted)) {
                DiceApp(initial, onFullscreen = { fullscreen ->
                    if (fullscreen) insets.hide(WindowInsetsCompat.Type.systemBars())
                    else insets.show(WindowInsetsCompat.Type.systemBars())
                }, onSound = { material, impact ->
                    val volume = (impact / 12f).coerceIn(0.12f, 0.9f)
                    soundPool.play(impacts.getValue(material), volume, volume, 1, 0, 0.88f + Random.nextFloat() * 0.24f)
                }) { settings ->
                    prefs.edit().putInt("count", settings.count).putInt("sides", settings.sides)
                        .putInt("color", settings.color).putString("material", settings.material.name)
                        .putString("size", settings.size.name).putBoolean("pips", settings.pips)
                        .putBoolean("sound", settings.sound)
                        .putString("weights", settings.weights.joinToString(",")).apply()
                }
            }
        }
    }

    override fun onDestroy() {
        soundPool.release()
        super.onDestroy()
    }
}

internal enum class DiceMaterial(val label: String) {
    Plastic("Plastic"), Wood("Wood"), Metal("Metal")
}

internal enum class DiceSize(val label: String, val zoom: Float) {
    Small("Small", 0.88f), Medium("Medium", 1f), Large("Large", 1.14f)
}

internal data class DiceSettings(
    val count: Int,
    val sides: Int,
    val color: Int,
    val material: DiceMaterial,
    val pips: Boolean,
    val sound: Boolean,
    val weights: List<Float>,
    val size: DiceSize = DiceSize.Large
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiceApp(
    initial: DiceSettings,
    onFullscreen: (Boolean) -> Unit,
    onSound: (DiceMaterial, Float) -> Unit,
    save: (DiceSettings) -> Unit
) {
    var settings by remember {
        mutableStateOf(initial.copy(weights = initial.weights.takeIf {
            it.size == initial.sides && it.all { weight -> weight in 0f..1f } && it.any { weight -> weight > 0 }
        } ?: List(initial.sides) { 0.5f }))
    }
    val odds = remember(settings.weights) { faceOdds(settings.weights) }
    val custom = settings.weights.any { it != settings.weights.first() }
    var menu by remember { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(fullscreen) { onFullscreen(fullscreen) }
    BackHandler(enabled = fullscreen) { fullscreen = false }
    var explore by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf(emptyList<Int>()) }
    val mesh = dieMeshes.getValue(settings.sides)
    var poses by remember(settings.count, settings.sides) { mutableStateOf(restingDice(settings.count, mesh)) }
    var traySize by remember { mutableStateOf(IntSize.Zero) }
    var rolling by remember { mutableStateOf(false) }
    var observations by remember { mutableStateOf(emptyList<List<Int>>()) }
    val scope = rememberCoroutineScope()
    var rollJob by remember { mutableStateOf<Job?>(null) }
    var lastSound by remember { mutableLongStateOf(0L) }
    val update: (DiceSettings) -> Unit = { updated ->
        if (updated.count != settings.count || updated.sides != settings.sides || updated.weights != settings.weights) {
            observations = emptyList()
        }
        if (updated.count != settings.count || updated.sides != settings.sides) {
            result = emptyList()
        }
        settings = updated
        save(updated)
    }
    val roll: () -> Unit = {
        if (traySize.width > 0 && traySize.height > 0) {
            val boosted = rolling
            rollJob?.cancel()
            rolling = true
            val landed = rollDice(settings.count, odds)
            val projection = TrayProjection(traySize.width.toFloat(), traySize.height.toFloat(), settings.count, settings.size)
            val start = poses
            rollJob = scope.launch {
                val replay = withContext(Dispatchers.Default) {
                    DicePhysics(mesh, projection.tray, start, boosted = boosted)
                        .record(landed) { ensureActive() }
                }
                val started = withFrameNanos { it }
                var previous = 0f
                do {
                    val now = withFrameNanos { it }
                    val elapsed = (now - started) / 1_000_000_000f
                    val frame = replay.sample(elapsed, previous)
                    previous = elapsed
                    poses = frame.poses
                    if (settings.sound && frame.impact > 1.8f && now - lastSound > 48_000_000L) {
                        onSound(settings.material, frame.impact)
                        lastSound = now
                    }
                } while (!frame.finished)
                result = landed
                observations = (observations + listOf(landed)).takeLast(10_000)
                rolling = false
            }
        }
    }

    Scaffold(contentWindowInsets = if (fullscreen) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = if (fullscreen) 0.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!fullscreen) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Dice Nook", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    FilledTonalButton(onClick = { menu = true }, enabled = !rolling) { Text("Settings") }
                }
                PrimaryTabRow(selectedTabIndex = if (explore) 1 else 0) {
                    Tab(selected = !explore, onClick = { explore = false }, text = { Text("Roll") })
                    Tab(selected = explore, onClick = { explore = true }, enabled = !rolling, text = { Text("Explore") })
                }
            }
            if (explore && !fullscreen) {
                ProbabilityScreen(settings, odds, observations, update, simulate = { runs ->
                    observations = (observations + List(runs) { rollDice(settings.count, odds) }).takeLast(10_000)
                }, clear = { observations = emptyList() })
            } else {
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (fullscreen) Modifier.windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        ).padding(horizontal = 12.dp) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (fullscreen) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Column(Modifier.weight(1f)) {
                            Text("${settings.count} × D${settings.sides}", color = muted)
                            Text(if (custom) "Custom odds" else "Fair odds", color = mint)
                        }
                    }
                    FilledTonalButton(onClick = { fullscreen = !fullscreen }, enabled = !rolling) {
                        Text(if (fullscreen) "Exit full screen" else "Full screen")
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f)
                        .then(if (fullscreen) Modifier else Modifier.clipTray())
                        .combinedClickable(
                            onClickLabel = if (rolling) "Boost roll" else "Roll dice",
                            role = Role.Button,
                            onLongClickLabel = if (fullscreen) "Exit full screen" else null,
                            onLongClick = if (fullscreen) ({ fullscreen = false }) else null,
                            onClick = roll
                        )
                ) {
                    DiceCanvas(settings, { poses }) { traySize = it }
                }
                Column(Modifier.fillMaxWidth().heightIn(min = if (fullscreen) 60.dp else 84.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(when {
                        rolling -> "Rolling… Tap to boost"
                        result.isEmpty() -> "Tap the tray to roll"
                        else -> result.sum().toString()
                    }, style = if (rolling || result.isEmpty()) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    if (result.isNotEmpty() && !rolling) {
                        Text(if (result.size == 1) "Tap to roll again" else result.joinToString(" + "), color = muted)
                    }
                }
                if (!fullscreen) Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (menu) {
        ModalBottomSheet(onDismissRequest = { menu = false }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Dice settings", style = MaterialTheme.typography.headlineSmall)
                Choices("Count", (1..6).toList(), settings.count, Int::toString) { update(settings.copy(count = it)) }
                Choices("Shape", diceSides, settings.sides, { "D$it" }) {
                    if (it != settings.sides) update(settings.copy(sides = it, weights = List(it) { 0.5f }))
                }
                Choices("Size", DiceSize.entries, settings.size, DiceSize::label) {
                    update(settings.copy(size = it))
                }
                Choices("Material", DiceMaterial.entries, settings.material, DiceMaterial::label) {
                    update(settings.copy(material = it))
                }
                Choices("Color", diceColors.indices.toList(), settings.color, { colorNames[it] }) {
                    update(settings.copy(color = it))
                }
                if (settings.sides == 6) {
                    Choices("Faces", listOf(true, false), settings.pips, { if (it) "Pips" else "Numbers" }) {
                        update(settings.copy(pips = it))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Roll sound")
                    Switch(checked = settings.sound, onCheckedChange = { update(settings.copy(sound = it)) })
                }
                OutlinedButton(onClick = { menu = false; explore = true }) { Text("Edit odds") }
            }
        }
    }
}

private fun Modifier.clipTray() = clip(RoundedCornerShape(28.dp)).background(panel).padding(8.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(label: String, values: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { value ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(title(value)) })
            }
        }
    }
}
