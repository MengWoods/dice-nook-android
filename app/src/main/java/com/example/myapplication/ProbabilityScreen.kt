package com.example.myapplication

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.*

private fun percent(chance: Double): String = NumberFormat.getPercentInstance().apply {
    maximumFractionDigits = 1
}.format(chance)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProbabilityScreen(
    settings: DiceSettings,
    odds: List<Double>,
    observations: List<List<Int>>,
    update: (DiceSettings) -> Unit,
    simulate: (Int) -> Unit,
    clear: () -> Unit
) {
    var view by remember { mutableStateOf("Dice odds") }
    var selectedFace by remember(settings.sides) { mutableIntStateOf(0) }
    var totals by remember { mutableStateOf(false) }
    val setWeight: (Int, Float) -> Unit = { index, value ->
        val weights = settings.weights.toMutableList()
        weights[index] = value.coerceIn(0f, 1f)
        if (weights.any { it > 0 }) update(settings.copy(weights = weights))
        selectedFace = index
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Choices("Probability", listOf("Dice odds", "Continuous PDF"), view, { it }) { view = it }
        if (view == "Continuous PDF") {
            DensityDemo()
        } else {
            Text("Shape the odds", style = MaterialTheme.typography.titleLarge)
            Text("Drag the curve to change each face’s weight.", color = muted)
            WeightCurve(settings.weights, selectedFace, setWeight)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Face ${selectedFace + 1} · ${percent(odds[selectedFace])}")
                Row {
                    TextButton(onClick = { selectedFace-- }, enabled = selectedFace > 0) { Text("Previous") }
                    TextButton(onClick = { selectedFace++ }, enabled = selectedFace < settings.sides - 1) { Text("Next") }
                }
            }
            Slider(value = settings.weights[selectedFace], onValueChange = { setWeight(selectedFace, it) },
                modifier = Modifier.semantics { contentDescription = "Weight for face ${selectedFace + 1}" })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { update(settings.copy(weights = List(settings.sides) { 0.5f })) }) { Text("Fair") }
                OutlinedButton(onClick = {
                    update(settings.copy(weights = List(settings.sides) { (it + 1f) / settings.sides }))
                }) { Text("Favor high") }
                OutlinedButton(onClick = {
                    val middle = (settings.sides - 1) / 2f
                    update(settings.copy(weights = List(settings.sides) { exp(-0.5f * ((it - middle) / (settings.sides / 5f)).pow(2)) }))
                }) { Text("Bell") }
            }
            HorizontalDivider()
            Text("Expected vs. observed", style = MaterialTheme.typography.titleLarge)
            Text("A probability mass function (PMF) gives the chance of each exact outcome.", color = muted)
            Choices("Outcome", listOf(false, true), totals, { if (it) "Roll total" else "Individual face" }) { totals = it }
            val first = if (totals) settings.count else 1
            val expected = remember(settings.count, odds, totals) {
                if (totals) totalOdds(settings.count, odds).drop(first) else odds
            }
            val observed = remember(observations, totals, first, expected.size) {
                val counts = IntArray(expected.size)
                observations.forEach { roll ->
                    if (totals) counts[roll.sum() - first]++ else roll.forEach { counts[it - first]++ }
                }
                val samples = counts.sum().coerceAtLeast(1)
                counts.map { it.toDouble() / samples }
            }
            DistributionChart(expected, observed, first)
            Text("Mint · Expected     Amber · Observed", color = muted)
            Text("${observations.size} rolls recorded", color = muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(10, 100, 1000).forEach { runs ->
                    FilledTonalButton(onClick = { simulate(runs) }) { Text("+$runs") }
                }
                TextButton(onClick = clear, enabled = observations.isNotEmpty()) { Text("Clear") }
            }
            Text("Each bar", style = MaterialTheme.typography.titleMedium)
            if (expected.size > 20) {
                var outcome by remember(first, expected.size) { mutableIntStateOf(first) }
                Slider(value = outcome.toFloat(), onValueChange = { outcome = it.roundToInt() },
                    valueRange = first.toFloat()..(first + expected.lastIndex).toFloat(),
                    steps = expected.size - 2, modifier = Modifier.semantics { contentDescription = "Inspect outcome" })
                Text("$outcome   ${percent(expected[outcome - first])} expected · ${percent(observed[outcome - first])} observed", color = muted)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    expected.forEachIndexed { index, chance ->
                        Text("${first + index} · ${percent(chance)}", color = muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightCurve(weights: List<Float>, selected: Int, onWeight: (Int, Float) -> Unit) {
    val latest by rememberUpdatedState(onWeight)
    Canvas(Modifier.fillMaxWidth().height(166.dp).background(panel, RoundedCornerShape(16.dp))
        .semantics { contentDescription = "Editable face-weight curve. Use the face controls below to adjust a point." }
        .pointerInput(weights.size) {
            val inset = 18.dp.toPx()
            fun update(position: Offset) {
                val fraction = (position.x - inset) / (size.width - 2 * inset)
                val index = (fraction * (weights.size - 1)).roundToInt().coerceIn(weights.indices)
                latest(index, 1 - (position.y - inset) / (size.height - 2 * inset - 14.dp.toPx()))
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                update(down.position)
                down.consume()
                do {
                    val event = awaitPointerEvent()
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (pointer.pressed) {
                        update(pointer.position)
                        pointer.consume()
                    }
                } while (pointer.pressed)
            }
        }) {
        val inset = 18.dp.toPx()
        val bottom = size.height - inset - 14.dp.toPx()
        val width = size.width - 2 * inset
        val points = weights.mapIndexed { index, weight ->
            Offset(inset + width * index / weights.lastIndex, bottom - (bottom - inset) * weight)
        }
        repeat(5) { line ->
            val y = inset + (bottom - inset) * line / 4
            drawLine(Color.White.copy(alpha = 0.12f), Offset(inset, y), Offset(size.width - inset, y))
        }
        val curve = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.zipWithNext().forEach { (a, b) ->
                val mid = (a.x + b.x) / 2
                cubicTo(mid, a.y, mid, b.y, b.x, b.y)
            }
        }
        drawPath(curve, mint, style = Stroke(2.dp.toPx()))
        val paint = chartPaint(10.dp.toPx())
        points.forEachIndexed { index, point ->
            drawCircle(if (index == selected) Color.White else mint, if (index == selected) 5.dp.toPx() else 3.dp.toPx(), point)
            if (weights.size <= 12 || index % 2 == 1 || index == 0) {
                drawContext.canvas.nativeCanvas.drawText((index + 1).toString(), point.x, size.height - 9.dp.toPx(), paint)
            }
        }
    }
}

@Composable
private fun DistributionChart(expected: List<Double>, observed: List<Double>, first: Int) {
    Canvas(Modifier.fillMaxWidth().height(178.dp).background(panel, RoundedCornerShape(16.dp))
        .semantics { contentDescription = "Expected and observed probability bar chart" }) {
        val left = 44.dp.toPx()
        val right = size.width - 12.dp.toPx()
        val top = 14.dp.toPx()
        val baseline = size.height - 26.dp.toPx()
        val max = maxOf(0.01, expected.max(), observed.max())
        val step = (right - left) / expected.size
        val paint = chartPaint(10.dp.toPx())
        repeat(3) { line ->
            val y = baseline - (baseline - top) * line / 2
            drawLine(Color.White.copy(alpha = 0.14f), Offset(left, y), Offset(right, y))
            drawContext.canvas.nativeCanvas.drawText(percent(max * line / 2), left / 2, y + 3.dp.toPx(), paint)
        }
        expected.forEachIndexed { index, chance ->
            val x = left + index * step
            val h = (chance / max).toFloat() * (baseline - top)
            val actual = (observed[index] / max).toFloat() * (baseline - top)
            drawRect(mint, Offset(x + step * 0.10f, baseline - h), Size(step * 0.37f, h))
            drawRect(Color(0xFFFFDF9B), Offset(x + step * 0.50f, baseline - actual), Size(step * 0.37f, actual))
            val labelStep = (expected.size / 8.0).roundToInt().coerceAtLeast(1)
            if (index == expected.lastIndex || (index % labelStep == 0 && expected.lastIndex - index >= labelStep)) {
                drawContext.canvas.nativeCanvas.drawText((first + index).toString(), x + step / 2,
                    size.height - 8.dp.toPx(), paint)
            }
        }
    }
}

private fun density(x: Float): Float = exp(-x * x / 2f) / sqrt(2f * PI.toFloat())

@Composable
private fun DensityDemo() {
    var range by remember { mutableStateOf(-1f..1f) }
    val delta = (range.endInclusive - range.start) / 256
    val area = (0 until 256).sumOf { (density(range.start + (it + 0.5f) * delta) * delta).toDouble() }
    Text("Normal distribution", style = MaterialTheme.typography.titleLarge)
    Text("A probability density function (PDF) gives probability through area. Move the handles to change the shaded interval.", color = muted)
    Canvas(Modifier.fillMaxWidth().height(200.dp).background(panel, RoundedCornerShape(16.dp))
        .semantics { contentDescription = "Normal density with the selected interval shaded" }) {
        val margin = 20.dp.toPx()
        val baseline = size.height - 30.dp.toPx()
        fun x(value: Float) = margin + (size.width - 2 * margin) * (value + 4f) / 8f
        fun y(value: Float) = baseline - (baseline - margin) * density(value) / density(0f)
        val fill = Path().apply {
            moveTo(x(range.start), baseline)
            repeat(101) { i ->
                val v = range.start + (range.endInclusive - range.start) * i / 100
                lineTo(x(v), y(v))
            }
            lineTo(x(range.endInclusive), baseline)
            close()
        }
        val curve = Path().apply {
            moveTo(x(-4f), y(-4f))
            repeat(101) { i ->
                val v = -4f + 8f * i / 100
                lineTo(x(v), y(v))
            }
        }
        drawPath(fill, mint.copy(alpha = 0.35f))
        drawPath(curve, mint, style = Stroke(2.dp.toPx()))
        drawLine(muted, Offset(x(-4f), baseline), Offset(x(4f), baseline))
        val paint = chartPaint(11.dp.toPx())
        for (i in -4..4) {
            drawContext.canvas.nativeCanvas.drawText(i.toString(), x(i.toFloat()), baseline + 17.dp.toPx(), paint)
        }
    }
    RangeSlider(value = range, onValueChange = { range = it }, valueRange = -4f..4f,
        modifier = Modifier.semantics { contentDescription = "Probability interval" })
    val number = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
    Text("${number.format(range.start)} to ${number.format(range.endInclusive)} · ${percent(area)} probability",
        style = MaterialTheme.typography.titleMedium)
}

private fun chartPaint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.rgb(180, 200, 190)
    textAlign = Paint.Align.CENTER
    textSize = size
}
