package com.example.myapplication

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.cos
import kotlin.math.sin

private val light = Vec3(-0.45f, -0.5f, 0.9f).unit()

private fun minimumTray(count: Int) = TraySize(
    width = when (count) {
        1 -> 3.4f
        2 -> 4.8f
        3, 4 -> 5.4f
        else -> 7.5f
    },
    depth = if (count <= 2) 3.6f else 5.5f
)

internal class TrayProjection(width: Float, height: Float, settings: DiceSettings) {
    private val elevation = Math.toRadians(settings.viewAngle.toDouble())
    private val floorTilt = sin(elevation).toFloat()
    private val verticalTilt = cos(elevation).toFloat()
    val camera = Vec3(0f, -verticalTilt, floorTilt)
    private val minimum = minimumTray(settings.count)
    private val widthUnits = when (settings.count) {
        1 -> 7.4f
        2 -> 8.5f
        3, 4 -> 9.5f
        else -> 12f
    }
    val scale = minOf(
        minOf(width / widthUnits, height / 10f) * settings.zoom,
        width / (minimum.width + 0.74f),
        height / (minimum.depth * floorTilt + 4f * verticalTilt + 0.6f)
    )
    private val origin = Offset(width / 2, height / 2 + scale * verticalTilt * 2f)

    fun vector(v: Vec3) = Offset(v.x * scale, (-v.y * floorTilt - v.z * verticalTilt) * scale)
    fun project(v: Vec3) = origin + vector(v)

    val tray = TraySize(
        width / scale - 0.74f,
        (height / scale - 4f * verticalTilt - 0.6f) / floorTilt
    )

    fun fitView(pose: DiePose, vertices: List<Vec3>, margin: Float, width: Float, height: Float): DiePose {
        val corners = vertices.map { project(pose.rotation.apply(it) + pose.position) }
        val left = corners.minOf { it.x }
        val right = corners.maxOf { it.x }
        val top = corners.minOf { it.y }
        val bottom = corners.maxOf { it.y }
        val dx = (margin - left).coerceAtLeast(0f) - (right - width + margin).coerceAtLeast(0f)
        val dy = (margin - top).coerceAtLeast(0f) - (bottom - height + margin).coerceAtLeast(0f)
        return pose.copy(position = pose.position.copy(
            x = pose.position.x + dx / scale,
            y = pose.position.y - dy / (scale * floorTilt)
        ))
    }
}

@Composable
internal fun DiceCanvas(
    settings: DiceSettings,
    poses: () -> List<DiePose>,
    effect: () -> DiceEffect?,
    onSize: (IntSize) -> Unit
) {
    val mesh = dieMeshes.getValue(settings.sides)
    val (vertices, surfaces) = mesh.bevel
    val accent = diceColors[settings.color]
    val color = when (settings.material) {
        DiceMaterial.Plastic -> accent
        DiceMaterial.Wood -> lerp(Color(0xFF885931), accent, 0.38f)
        DiceMaterial.Metal -> lerp(Color(0xFF9AA7B1), accent, 0.25f)
        DiceMaterial.Ice -> lerp(Color(0xFF9ADFFF), accent, 0.17f)
        DiceMaterial.Glass -> lerp(Color(0xFFB2F6E8), accent, 0.30f)
    }
    val apexLabels = remember(mesh) {
        if (settings.sides == 4) mesh.vertices.mapIndexed { index, vertex ->
            vertex to mesh.faces.first { index !in it.indices }.number
        }.toMap() else emptyMap()
    }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.rgb(35, 29, 28)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            textSize = 100f
        }
    }
    val labelRadii = remember(mesh) {
        surfaces.filter { it.number > 0 }.associate { face ->
            face.number to face.indices.indices.minOf { i ->
                val a = vertices[face.indices[i]]
                val b = vertices[face.indices[(i + 1) % face.indices.size]]
                ((face.center - a) cross (b - a).unit()).length()
            }
        }
    }
    val transform = remember { Matrix() }
    val matrixValues = remember { FloatArray(9).apply { this[8] = 1f } }
    val tray = Modifier.fillMaxSize().onSizeChanged(onSize).drawWithCache {
        val corner = CornerRadius(22.dp.toPx())
        val background = Brush.radialGradient(
            listOf(Color(0xFF31574A), Color(0xFF172B26)),
            center = Offset(size.width / 2, size.height / 2),
            radius = maxOf(size.width, size.height).coerceAtLeast(1f) * 0.72f
        )
        val grid = 18.dp.toPx()
        val dotRadius = 1.dp.toPx()
        val dots = Path().apply {
            for (x in 1 until (size.width / grid).toInt()) {
                for (y in 1 until (size.height / grid).toInt()) {
                    val point = Offset(x * grid, y * grid)
                    addOval(Rect(point, dotRadius))
                }
            }
        }
        val outline = Stroke(1.dp.toPx())
        onDrawBehind {
            drawRoundRect(background, cornerRadius = corner)
            drawPath(dots, Color.White.copy(alpha = 0.07f))
            drawRoundRect(Color.White.copy(alpha = 0.18f), cornerRadius = corner, style = outline)
        }
    }
    Canvas(tray) {
        if (size.width < 1f || size.height < 1f) return@Canvas
        val projection = TrayProjection(size.width, size.height, settings)
        val topMargin = minOf(8.dp.toPx(), size.height * 0.08f)
        val currentPoses = poses().map { projection.fitView(it, vertices, topMargin, size.width, size.height) }

        for (pose in currentPoses) {
            val lift = (pose.position.z - mesh.floorHeight(pose.rotation)).coerceAtLeast(0f)
            val shadow = projection.project(Vec3(pose.position.x + lift * 0.16f, pose.position.y + lift * 0.19f, 0f))
            val radius = projection.scale * (0.77f + lift * 0.12f)
            drawCircle(Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.49f / (1 + lift)), Color.Transparent),
                center = shadow, radius = radius
            ), radius = radius, center = shadow)
        }

        effect()?.let { streak ->
            clipRect {
                currentPoses.forEachIndexed { index, pose ->
                    val center = projection.project(pose.position)
                    val previous = streak.previous.getOrNull(index)?.let {
                        projection.project(projection.fitView(it, vertices, topMargin, size.width, size.height).position)
                    } ?: center
                    drawDiceEffect(center, center - previous, projection.scale, streak, index)
                }
            }
        }

        val camera = projection.camera
        val visible = currentPoses.flatMap { pose ->
            val corners = vertices.map { pose.rotation.apply(it) + pose.position }
            surfaces.mapNotNull { face ->
                val normal = pose.rotation.apply(face.normal)
                if ((normal dot camera) <= 0.005f) null
                else RenderFace(face, pose, face.indices.map { corners[it] }, normal)
            }
        }.sortedBy { it.center dot camera }

        for (rendered in visible) {
            val face = rendered.face
            val points = rendered.corners.map(projection::project)
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            val illumination = (rendered.normal dot light).coerceIn(0f, 1f)
            val top = points.minBy { it.y }
            val bottom = points.maxBy { it.y } + Offset(0.01f, 0.01f)
            val brush = when (settings.material) {
                DiceMaterial.Plastic -> Brush.linearGradient(listOf(
                    color.shaded(0.65f + illumination * 0.54f),
                    color.shaded(0.55f + illumination * 0.47f)), top, bottom)
                DiceMaterial.Wood -> Brush.linearGradient(listOf(
                    color.shaded(0.63f + illumination * 0.49f),
                    color.shaded(0.49f + illumination * 0.43f)), top, bottom)
                DiceMaterial.Ice -> Brush.linearGradient(listOf(
                    lerp(color, Color.White, illumination * 0.62f),
                    color.shaded(0.7f + illumination * 0.36f),
                    lerp(color, Color.White, illumination * 0.3f)), top, bottom)
                DiceMaterial.Glass -> Brush.linearGradient(
                    0f to color.shaded(0.6f + illumination * 0.3f),
                    0.14f to lerp(color, Color.White, illumination * 0.72f),
                    0.32f to color.shaded(0.58f + illumination * 0.47f),
                    0.78f to color.shaded(0.72f + illumination * 0.3f),
                    1f to lerp(color, Color.White, illumination * 0.52f),
                    start = top, end = bottom)
                DiceMaterial.Metal -> {
                    val steel = color.shaded(0.39f + illumination * 0.68f)
                    Brush.linearGradient(0f to steel.shaded(0.78f),
                        0.27f to steel.shaded(1.43f), 0.40f to steel.shaded(1.14f),
                        0.68f to steel.shaded(0.72f), 1f to steel.shaded(1.14f),
                        start = top, end = bottom)
                }
            }
            drawPath(path, brush)
            if (settings.material == DiceMaterial.Wood && face.number > 0) {
                val grain = rendered.pose.rotation.apply(Vec3(1f, 0.28f, 0.36f))
                val center = projection.project(rendered.center)
                val along = projection.vector(grain - rendered.normal * (grain dot rendered.normal))
                val across = projection.vector(rendered.normal cross grain)
                clipPath(path) {
                    for (i in -9..9) {
                        val offset = across * (i * 0.115f)
                        val wave = if (i % 3 == 0) 0.12f else -0.07f
                        val grainLine = Path().apply {
                            val start = center + offset - along * 2f
                            val end = center + offset + along * 2f
                            val a = center + offset - along * 0.84f + across * wave
                            val b = center + offset + along * 0.87f - across * wave
                            moveTo(start.x, start.y)
                            cubicTo(a.x, a.y, b.x, b.y, end.x, end.y)
                        }
                        drawPath(grainLine, Color(0xFF3B2210).copy(alpha = if (i % 3 == 0) 0.22f else 0.13f),
                            style = Stroke(if (i % 3 == 0) 1.2.dp.toPx() else 0.65.dp.toPx()))
                    }
                }
            }
            if (face.number == 0) continue

            val right = projection.vector(rendered.pose.rotation.apply(face.right))
            val down = projection.vector(rendered.pose.rotation.apply(face.right cross face.normal))
            val center = projection.project(rendered.center)
            val radius = labelRadii.getValue(face.number)
            matrixValues[0] = right.x / 100
            matrixValues[1] = down.x / 100
            matrixValues[2] = center.x
            matrixValues[3] = right.y / 100
            matrixValues[4] = down.y / 100
            matrixValues[5] = center.y
            transform.setValues(matrixValues)
            val canvas = drawContext.canvas.nativeCanvas
            canvas.save()
            canvas.concat(transform)
            paint.color = when (settings.material) {
                DiceMaterial.Wood -> android.graphics.Color.rgb(255, 239, 209)
                else -> android.graphics.Color.rgb(30, 30, 32)
            }
            if (settings.sides == 4) {
                val original = mesh.faces.first { it.number == face.number }
                val localDown = face.right cross face.normal
                paint.textSize = 26f
                for (vertex in original.indices.map(mesh.vertices::get)) {
                    val relative = vertex - face.center
                    val x = relative dot face.right
                    val y = relative dot localDown
                    canvas.save()
                    canvas.translate(x * 56, y * 56)
                    canvas.rotate(Math.toDegrees(kotlin.math.atan2(x, -y).toDouble()).toFloat())
                    canvas.drawText(apexLabels.getValue(vertex).toString(), 0f,
                        -(paint.ascent() + paint.descent()) / 2, paint)
                    canvas.restore()
                }
            } else if (settings.sides == 6 && settings.pips) {
                val step = radius * 51
                val pip = radius * 12
                if (face.number % 2 == 1) canvas.drawCircle(0f, 0f, pip, paint)
                if (face.number >= 2) {
                    canvas.drawCircle(-step, -step, pip, paint)
                    canvas.drawCircle(step, step, pip, paint)
                }
                if (face.number >= 4) {
                    canvas.drawCircle(-step, step, pip, paint)
                    canvas.drawCircle(step, -step, pip, paint)
                }
                if (face.number == 6) {
                    canvas.drawCircle(-step, 0f, pip, paint)
                    canvas.drawCircle(step, 0f, pip, paint)
                }
            } else {
                paint.textSize = radius * if (face.number >= 10) 118f else 155f
                val baseline = -(paint.ascent() + paint.descent()) / 2
                canvas.drawText(face.number.toString(), 0f, baseline, paint)
                if (face.number == 6 || face.number == 9) {
                    val y = baseline + paint.textSize * 0.12f
                    canvas.drawRect(-radius * 24, y, radius * 24, y + radius * 5, paint)
                }
            }
            canvas.restore()
        }
    }
}

internal data class DiceEffect(val tier: Int, val time: Float, val previous: List<DiePose>)

private fun DrawScope.drawDiceEffect(
    center: Offset,
    motion: Offset,
    scale: Float,
    effect: DiceEffect,
    dieIndex: Int
) {
    val tier = effect.tier
    val accent = when (tier) {
        1 -> Color(0xFF82EFFF)
        2 -> Color(0xFFFF6829)
        3 -> Color(0xFF8BAAFF)
        else -> Color.hsv(((tier % 12) * 47f) % 360f, 0.55f, 1f)
    }
    if (tier >= 3) {
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.45f), Color.Transparent),
            center, scale * 1.75f), scale * 1.75f, center)
    }
    val direction = if (motion.getDistance() > scale * 0.025f) motion / motion.getDistance()
        else Offset(0.65f, -0.76f)
    val cross = Offset(-direction.y, direction.x)
    val particleCount = 7 + tier.coerceAtMost(7) * 3
    for (i in 0 until particleCount) {
        val life = (effect.time * (2f + tier.coerceAtMost(5) * 0.35f) + i * 0.618f + dieIndex * 0.27f) % 1f
        val tail = (0.32f + life * (1f + tier.coerceAtMost(6) * 0.41f)) * scale
        val drift = sin(i * 2.4f + life * 3f) * scale * (0.18f + life * 0.67f)
        val point = center - direction * tail + cross * drift
        val opacity = (1f - life) * 0.85f
        val color = if (i % 3 == 0) lerp(accent, Color.White, 0.7f) else accent
        if (tier == 2) {
            drawCircle(color.copy(alpha = opacity), scale * (0.05f + life * 0.15f), point)
        } else {
            drawLine(color.copy(alpha = opacity), point, point - direction * (scale * (0.16f + life * 0.25f)),
                strokeWidth = scale * (1.05f - life) * 0.095f)
        }
    }
}

private data class RenderFace(val face: DieFace, val pose: DiePose, val corners: List<Vec3>, val normal: Vec3) {
    val center = pose.rotation.apply(face.center) + pose.position
}

private fun Color.shaded(factor: Float) = Color(
    (red * factor).coerceIn(0f, 1f), (green * factor).coerceIn(0f, 1f), (blue * factor).coerceIn(0f, 1f)
)
