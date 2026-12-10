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

private const val FLOOR_TILT = 0.86f
private const val VERTICAL_TILT = 0.51f
private val camera = Vec3(0f, -VERTICAL_TILT, FLOOR_TILT)
private val light = Vec3(-0.45f, -0.5f, 0.9f).unit()

internal class TrayProjection(width: Float, height: Float, count: Int, diceSize: DiceSize) {
    private val widthUnits = when (count) {
        1 -> 7.4f
        2 -> 8.5f
        3, 4 -> 9.5f
        else -> 12f
    }
    val scale = minOf(width / widthUnits, height / 10f) * diceSize.zoom
    val tray = TraySize(
        width / scale - 0.74f,
        height / (scale * FLOOR_TILT) - 2.45f,
        backInset = 0.65f
    )
    private val origin = Offset(width / 2, height / 2 + scale * 0.55f)

    fun vector(v: Vec3) = Offset(v.x * scale, (-v.y * FLOOR_TILT - v.z * VERTICAL_TILT) * scale)
    fun project(v: Vec3) = origin + vector(v)

    fun keepBelowTop(pose: DiePose, vertices: List<Vec3>, topMargin: Float): DiePose {
        val top = vertices.minOf { project(pose.rotation.apply(it) + pose.position).y }
        if (top >= topMargin) return pose
        // High bounces can cross the projected edge even inside the physical tray.
        return pose.copy(position = pose.position.copy(
            y = pose.position.y - (topMargin - top) / (scale * FLOOR_TILT)
        ))
    }
}

@Composable
internal fun DiceCanvas(settings: DiceSettings, poses: () -> List<DiePose>, onSize: (IntSize) -> Unit) {
    val mesh = dieMeshes.getValue(settings.sides)
    val (vertices, surfaces) = mesh.bevel
    val accent = diceColors[settings.color]
    val color = when (settings.material) {
        DiceMaterial.Plastic -> accent
        DiceMaterial.Wood -> lerp(Color(0xFF885931), accent, 0.38f)
        DiceMaterial.Metal -> lerp(Color(0xFF9AA7B1), accent, 0.25f)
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
        val projection = TrayProjection(size.width, size.height, settings.count, settings.size)
        val topMargin = minOf(8.dp.toPx(), size.height * 0.08f)
        val currentPoses = poses().map { projection.keepBelowTop(it, vertices, topMargin) }

        for (pose in currentPoses) {
            val lift = (pose.position.z - mesh.floorHeight(pose.rotation)).coerceAtLeast(0f)
            val shadow = projection.project(Vec3(pose.position.x + lift * 0.16f, pose.position.y + lift * 0.19f, 0f))
            val radius = projection.scale * (0.77f + lift * 0.12f)
            drawCircle(Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.49f / (1 + lift)), Color.Transparent),
                center = shadow, radius = radius
            ), radius = radius, center = shadow)
        }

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
                DiceMaterial.Plastic, DiceMaterial.Metal -> android.graphics.Color.rgb(30, 30, 32)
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

private data class RenderFace(val face: DieFace, val pose: DiePose, val corners: List<Vec3>, val normal: Vec3) {
    val center = pose.rotation.apply(face.center) + pose.position
}

private fun Color.shaded(factor: Float) = Color(
    (red * factor).coerceIn(0f, 1f), (green * factor).coerceIn(0f, 1f), (blue * factor).coerceIn(0f, 1f)
)
