package com.example.myapplication

import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Bundle
import android.os.SystemClock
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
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
import kotlin.math.roundToInt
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
        impacts = DiceMaterial.entries.associateWith { soundPool.load(this, it.impactSound, 1) }
        val spinSound = soundPool.load(this, R.raw.dice_spin, 1)
        val streakSounds = intArrayOf(R.raw.dice_boost, R.raw.dice_fire, R.raw.dice_rocket)
            .map { soundPool.load(this, it, 1) }
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val prefs = getSharedPreferences("dice", MODE_PRIVATE)
        val initial = DiceSettings(
            count = prefs.getInt("count", 1).coerceIn(1, 6),
            sides = prefs.getInt("sides", 6).takeIf { it in diceSides } ?: 6,
            color = prefs.getInt("color", 0).coerceIn(diceColors.indices),
            material = DiceMaterial.entries.firstOrNull { it.name == prefs.getString("material", null) }
                ?: DiceMaterial.Plastic,
            zoom = prefs.getFloat("zoom", when (prefs.getString("size", null)) {
                "Small" -> 0.88f
                "Medium" -> 1f
                else -> 1.14f
            }).coerceIn(diceZoomRange),
            viewAngle = prefs.getFloat("viewAngle", 78f).coerceIn(diceViewRange),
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
                }, onStreakSound = { tier ->
                    soundPool.play(streakSounds[(tier - 1).coerceAtMost(streakSounds.lastIndex)],
                        0.65f, 0.65f, 2, 0, 1f + ((tier - 3).coerceIn(0, 4) * 0.08f))
                }, startSpinSound = {
                    val stream = soundPool.play(spinSound, 0.30f, 0.30f, 2, -1, 1f)
                    ({ soundPool.stop(stream) })
                }) { settings ->
                    prefs.edit().putInt("count", settings.count).putInt("sides", settings.sides)
                        .putInt("color", settings.color).putString("material", settings.material.name)
                        .putFloat("zoom", settings.zoom).putFloat("viewAngle", settings.viewAngle)
                        .putBoolean("pips", settings.pips)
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

internal enum class DiceMaterial(val label: String, val impactSound: Int) {
    Plastic("Plastic", R.raw.dice_impact),
    Wood("Wood", R.raw.dice_wood),
    Metal("Metal", R.raw.dice_metal),
    Ice("Ice", R.raw.dice_ice),
    Glass("Glass", R.raw.dice_glass)
}

private val diceZoomRange = 0.75f..2f
private val diceViewRange = 60f..90f
private const val STREAK_GAP_MS = 1_500L
internal const val TAPS_PER_EFFECT = 10

internal data class DiceSettings(
    val count: Int,
    val sides: Int,
    val color: Int,
    val material: DiceMaterial,
    val pips: Boolean,
    val sound: Boolean,
    val weights: List<Float>,
    val zoom: Float = 1.14f,
    val viewAngle: Float = 78f
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiceApp(
    initial: DiceSettings,
    onFullscreen: (Boolean) -> Unit,
    onSound: (DiceMaterial, Float) -> Unit,
    onStreakSound: (Int) -> Unit,
    startSpinSound: () -> (() -> Unit),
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
    var settledPoses by remember(settings.count, settings.sides) { mutableStateOf(poses) }
    var previousPoses by remember { mutableStateOf(emptyList<DiePose>()) }
    var effectTime by remember { mutableFloatStateOf(0f) }
    var taps by remember { mutableIntStateOf(0) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var traySize by remember { mutableStateOf(IntSize.Zero) }
    var rolling by remember { mutableStateOf(false) }
    var fastSpin by remember { mutableStateOf(false) }
    val audibleSpin = rolling && fastSpin && settings.sound
    DisposableEffect(audibleSpin) {
        val stop = if (audibleSpin) startSpinSound() else null
        onDispose { stop?.invoke() }
    }
    var observations by remember { mutableStateOf(emptyList<List<Int>>()) }
    val scope = rememberCoroutineScope()
    var rollJob by remember { mutableStateOf<Job?>(null) }
    var lastSound by remember { mutableLongStateOf(0L) }
    val update: (DiceSettings) -> Unit = { updated ->
        if (updated.count != settings.count || updated.sides != settings.sides || updated.weights != settings.weights) {
            observations = emptyList()
            if (rolling) {
                rollJob?.cancel()
                rolling = false
                poses = settledPoses
                taps = 0
            }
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
            val tappedAt = SystemClock.elapsedRealtime()
            taps = if (boosted && tappedAt - lastTap <= STREAK_GAP_MS) taps + 1 else 1
            lastTap = tappedAt
            if (taps == 1) effectTime = 0f
            val tier = taps / TAPS_PER_EFFECT
            if (settings.sound && tier > 0 && taps % TAPS_PER_EFFECT == 0) onStreakSound(tier)
            rollJob?.cancel()
            rolling = true
            previousPoses = poses
            val landed = rollDice(settings.count, odds)
            val tray = TrayProjection(traySize.width.toFloat(), traySize.height.toFloat(), settings).tray
            fastSpin = tier > 0
            val start = poses
            rollJob = scope.launch {
                val replay = withContext(Dispatchers.Default) {
                    DicePhysics(mesh, tray, start, boosted = boosted, power = tier)
                        .record(landed) { ensureActive() }
                }
                val started = withFrameNanos { it }
                var previous = 0f
                do {
                    val now = withFrameNanos { it }
                    val elapsed = (now - started) / 1_000_000_000f
                    val frame = replay.sample(elapsed, previous)
                    if (tier > 0) effectTime += elapsed - previous
                    fastSpin = tier > 0 && frame.spin > 28f
                    previous = elapsed
                    previousPoses = poses
                    poses = frame.poses
                    if (settings.sound && frame.impact > 1.8f && now - lastSound > 48_000_000L) {
                        onSound(settings.material, frame.impact)
                        lastSound = now
                    }
                } while (!frame.finished)
                settledPoses = poses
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
                    DiceIconButton(R.drawable.ic_dice_settings, "Settings") { menu = true }
                }
                PrimaryTabRow(selectedTabIndex = if (explore) 1 else 0) {
                    Tab(selected = !explore, onClick = { explore = false }, text = { Text("Roll") })
                    Tab(selected = explore, onClick = { explore = true }, text = { Text("Explore") })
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
                    if (fullscreen) DiceIconButton(R.drawable.ic_dice_settings, "Settings") { menu = true }
                    DiceIconButton(
                        if (fullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen,
                        if (fullscreen) "Exit full screen" else "Full screen"
                    ) { fullscreen = !fullscreen }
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
                    DiceCanvas(settings, { poses }, {
                        if (rolling && taps >= TAPS_PER_EFFECT) DiceEffect(taps / TAPS_PER_EFFECT, effectTime, previousPoses)
                        else null
                    }) { traySize = it }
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
                Text("Size · ${(settings.zoom * 100).roundToInt()}%")
                Slider(settings.zoom, { update(settings.copy(zoom = it)) }, valueRange = diceZoomRange,
                    modifier = Modifier.semantics { contentDescription = "Dice size" })
                Text("View angle · ${settings.viewAngle.roundToInt()}°")
                Slider(settings.viewAngle, { update(settings.copy(viewAngle = it)) }, valueRange = diceViewRange,
                    modifier = Modifier.semantics { contentDescription = "Dice view angle" })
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
                OutlinedButton(onClick = {
                    menu = false
                    fullscreen = false
                    explore = true
                }) { Text("Edit odds") }
            }
        }
    }
}

@Composable
private fun DiceIconButton(icon: Int, label: String, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = label)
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
