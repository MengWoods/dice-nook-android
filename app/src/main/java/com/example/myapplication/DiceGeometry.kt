package com.example.myapplication

import kotlin.math.*

internal data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(v: Vec3) = Vec3(x + v.x, y + v.y, z + v.z)
    operator fun minus(v: Vec3) = Vec3(x - v.x, y - v.y, z - v.z)
    operator fun times(k: Float) = Vec3(x * k, y * k, z * k)
    operator fun unaryMinus() = this * -1f
    infix fun dot(v: Vec3) = x * v.x + y * v.y + z * v.z
    infix fun cross(v: Vec3) = Vec3(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x)
    fun length() = sqrt(this dot this)
    fun unit() = this * (1f / length().coerceAtLeast(0.000001f))

    companion object {
        val Zero = Vec3(0f, 0f, 0f)
        val X = Vec3(1f, 0f, 0f)
        val Y = Vec3(0f, 1f, 0f)
        val Z = Vec3(0f, 0f, 1f)
    }
}

internal data class Rotation(val w: Float, val axis: Vec3) {
    operator fun times(q: Rotation) = Rotation(w * q.w - (axis dot q.axis),
        q.axis * w + axis * q.w + (axis cross q.axis))

    fun apply(v: Vec3): Vec3 {
        val twiceCross = (axis cross v) * 2f
        return v + twiceCross * w + (axis cross twiceCross)
    }

    private fun unit(): Rotation {
        val n = 1f / sqrt(w * w + (axis dot axis))
        return Rotation(w * n, axis * n)
    }

    fun blend(target: Rotation, t: Float): Rotation {
        val sign = if (w * target.w + (axis dot target.axis) < 0f) -1f else 1f
        return Rotation(w * (1 - t) + target.w * (t * sign),
            axis * (1 - t) + target.axis * (t * sign)).unit()
    }

    companion object {
        val Identity = Rotation(1f, Vec3.Zero)

        fun around(axis: Vec3, radians: Float): Rotation =
            Rotation(cos(radians / 2), axis.unit() * sin(radians / 2))

        fun align(from: Vec3, to: Vec3): Rotation {
            val dot = from dot to
            if (dot < -0.99999f) {
                val reference = if (abs(from.x) < 0.8f) Vec3.X else Vec3.Y
                return around(from cross reference, PI.toFloat())
            }
            return Rotation(1f + dot, from cross to).unit()
        }
    }
}

internal data class DieFace(val indices: List<Int>, val center: Vec3, val normal: Vec3, val right: Vec3, val number: Int)

internal class DieMesh(points: List<Vec3>, sides: Int) {
    private val radius = points.maxOf(Vec3::length)
    val vertices = points.map { it * (1f / radius) }
    val faces = hull(vertices).sortedWith(compareByDescending<DieFace> { it.normal.z }
        .thenBy { atan2(it.normal.y, it.normal.x) }).mapIndexed { index, face ->
        val number = if (sides == 6) {
            when {
                face.normal.z > 0.9f -> 1
                face.normal.z < -0.9f -> 6
                face.normal.y > 0.9f -> 2
                face.normal.y < -0.9f -> 5
                face.normal.x > 0 -> 3
                else -> 4
            }
        } else index + 1
        face.copy(number = number)
    }
    val edgeDirections = faces.flatMap { face ->
        face.indices.indices.map { i ->
            (vertices[face.indices[(i + 1) % face.indices.size]] - vertices[face.indices[i]]).unit()
        }
    }.fold(emptyList<Vec3>()) { axes, edge ->
        if (axes.any { abs(it dot edge) > 0.9999f }) axes else axes + edge
    }

    fun showing(number: Int, yaw: Float): Rotation {
        val face = faces.first { it.number == number }
        val upright = Rotation.align(face.normal, if (faces.size == 4) -Vec3.Z else Vec3.Z)
        val right = upright.apply(face.right)
        return Rotation.around(Vec3.Z, yaw - atan2(right.y, right.x)) * upright
    }

    fun floorHeight(rotation: Rotation) = -vertices.minOf { rotation.apply(it).z }

    fun resultFace(rotation: Rotation): DieFace =
        faces.maxBy { rotation.apply(it.normal).z * if (faces.size == 4) -1 else 1 }

    fun resultSymmetry(result: Int, landed: DieFace): Rotation {
        val requested = faces.first { it.number == result }
        val aligned = Rotation.align(requested.normal, landed.normal)
        val from = aligned.apply(vertices[requested.indices.first()] - requested.center).unit()
        return landed.indices.mapNotNull { index ->
            val to = (vertices[index] - landed.center).unit()
            val angle = atan2(landed.normal dot (from cross to), from dot to)
            val candidate = Rotation.around(landed.normal, angle) * aligned
            candidate.takeIf { turn ->
                vertices.all { point -> vertices.any { (turn.apply(point) - it).length() < 0.001f } }
            }
        }.maxBy { abs(it.w) }
    }

    val bevel: Pair<List<Vec3>, List<DieFace>> by lazy {
        val inset = if (faces.size == 6) 0.12f else 0.09f
        val rounded = faces.flatMap { face ->
            face.indices.map { index -> vertices[index] * (1 - inset) + face.center * inset }
        }
        rounded to hull(rounded).map { surface ->
            val original = faces.firstOrNull { (surface.normal dot it.normal) > 0.99999f }
            if (original == null) surface else surface.copy(number = original.number, right = original.right)
        }
    }
}

private fun hull(points: List<Vec3>): List<DieFace> {
    val faces = mutableListOf<DieFace>()
    val seen = mutableSetOf<List<Int>>()
    for (a in points.indices) for (b in a + 1 until points.size) for (c in b + 1 until points.size) {
        var normal = ((points[b] - points[a]) cross (points[c] - points[a])).unit()
        if (normal.length() < 0.5f) continue
        if ((normal dot points[a]) < 0) normal = -normal
        val plane = normal dot points[a]
        if (points.any { (normal dot it) > plane + 0.0001f }) continue
        val indices = points.indices.filter { abs((normal dot points[it]) - plane) < 0.0001f }
        if (!seen.add(indices)) continue
        val center = indices.fold(Vec3.Zero) { sum, index -> sum + points[index] } * (1f / indices.size)
        val right = (if (abs(normal.z) > 0.98f) Vec3.X else (Vec3.Z cross normal)).unit()
        val up = normal cross right
        faces += DieFace(indices.sortedBy { index ->
            val relative = points[index] - center
            atan2(relative dot up, relative dot right)
        }, center, normal, right, 0)
    }
    return faces
}

private fun dual(points: List<Vec3>) = hull(points).map { face ->
    face.normal * (1f / (face.center dot face.normal))
}

internal val dieMeshes: Map<Int, DieMesh> by lazy {
    val signs = listOf(-1f, 1f)
    val cube = signs.flatMap { x -> signs.flatMap { y -> signs.map { z -> Vec3(x, y, z) } } }
    val phi = (1 + sqrt(5f)) / 2
    val icosahedron = signs.flatMap { a -> signs.flatMap { b ->
        listOf(Vec3(0f, a, b * phi), Vec3(a, b * phi, 0f), Vec3(b * phi, 0f, a))
    } }
    val antiprism = List(10) { i ->
        val angle = i * PI.toFloat() / 5
        val halfHeight = sqrt((2 * sin(PI.toFloat() / 5)).pow(2) - (2 * sin(PI.toFloat() / 10)).pow(2)) / 2
        Vec3(cos(angle), sin(angle), if (i % 2 == 0) halfHeight else -halfHeight)
    }
    mapOf(
        4 to DieMesh(cube.filter { it.x * it.y * it.z > 0 }, 4),
        6 to DieMesh(cube, 6),
        8 to DieMesh(listOf(Vec3.X, -Vec3.X, Vec3.Y, -Vec3.Y, Vec3.Z, -Vec3.Z), 8),
        10 to DieMesh(dual(antiprism), 10),
        12 to DieMesh(dual(icosahedron), 12),
        20 to DieMesh(icosahedron, 20)
    )
}
