package com.example.myapplication

import kotlin.math.*
import kotlin.random.Random

internal data class TraySize(val width: Float, val depth: Float, val backInset: Float = 0f) {
    val back: Float get() = depth / 2 - backInset
}
internal data class DiePose(val position: Vec3, val rotation: Rotation)
internal data class DiceFrame(val poses: List<DiePose>, val impact: Float, val finished: Boolean, val spin: Float = 0f)

internal class DiceThrow(private val frames: List<DiceFrame>, private val turns: List<Rotation>) {
    fun sample(seconds: Float, previousSeconds: Float): DiceFrame {
        val index = (seconds * HZ).toInt().coerceIn(0, frames.lastIndex)
        val next = (index + 1).coerceAtMost(frames.lastIndex)
        val fraction = (seconds * HZ - index).coerceIn(0f, 1f)
        val current = frames[index].poses
        val following = frames[next].poses
        val poses = List(current.size) { i ->
            val a = current[i]
            val b = following[i]
            DiePose(a.position + (b.position - a.position) * fraction,
                a.rotation.blend(b.rotation, fraction) * turns[i])
        }
        val from = ((previousSeconds * HZ).toInt() + 1).coerceAtLeast(0)
        val impact = (from..index).maxOfOrNull { frames[it].impact } ?: 0f
        return DiceFrame(poses, impact, index == frames.lastIndex, frames[index].spin)
    }

    companion object {
        const val HZ = 120
    }
}

internal fun restingDice(count: Int, mesh: DieMesh): List<DiePose> {
    val columns = min(count, if (count > 4) 3 else 2)
    val rows = (count + columns - 1) / columns
    return List(count) { index ->
        val row = index / columns
        val inRow = min(columns, count - row * columns)
        val rotation = mesh.showing(mesh.faces[index % mesh.faces.size].number, -0.29f + (index % 3) * 0.27f)
        DiePose(Vec3(2.15f * (index % columns - (inRow - 1) / 2f),
            2.15f * ((rows - 1) / 2f - row), mesh.floorHeight(rotation)), rotation)
    }
}

internal class DicePhysics(
    private val mesh: DieMesh,
    private val tray: TraySize,
    initial: List<DiePose>,
    random: Random = Random,
    boosted: Boolean = false,
    power: Int = 0
) {
    private class Body(pose: DiePose) {
        var position = pose.position
        var rotation = pose.rotation
        var velocity = Vec3.Zero
        var spin = Vec3.Zero
        var settleFrom: Rotation? = null
        var settleTime = 0f
        var landing = Rotation.Identity

        fun pose() = DiePose(position, rotation)
        fun velocityAt(arm: Vec3): Vec3 =
            if (settleFrom == null) velocity + (spin cross arm) else velocity * (1 - settleTime / SETTLE_DURATION)

        fun wake() {
            if (settleFrom == null) return
            velocity *= 1 - settleTime / SETTLE_DURATION
            settleFrom = null
            settleTime = 0f
        }
        fun applyImpulse(impulse: Vec3, arm: Vec3) {
            velocity += impulse
            spin += (arm cross impulse) * INVERSE_INERTIA
        }
    }

    private val bodies = initial.map(::Body)
    private var time = 0f
    private var accumulated = 0f
    private var impact = 0f

    init {
        val heading = random.nextFloat() * 2 * PI.toFloat()
        val toss = Vec3(cos(heading), sin(heading), 0f)
        val boost = if (boosted) 1.45f else 1f
        bodies.forEach { body ->
            val spread = Vec3(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, 0f)
            val steer = body.position.copy(z = 0f) * -0.5f
            val direction = (toss + spread * 1.65f + steer).unit()
            body.velocity = direction * ((13f + random.nextFloat() * 6) * boost) +
                Vec3.Z * (8.5f + random.nextFloat() * 3.2f - (body.position.z - 1f).coerceIn(0f, 4f))
            body.spin = (Vec3(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f,
                (random.nextFloat() - 0.5f) * 0.8f) + (Vec3.Z cross direction) * 0.35f).unit() *
                ((19f + random.nextFloat() * 14) * boost)
            if (power > 0) {
                val rate = 72f + power.coerceAtMost(6) * 9f + random.nextFloat() * 12f
                val axis = (Vec3.Z + spread * 0.4f).unit()
                body.spin = axis * (rate * if (random.nextBoolean()) 1f else -1f)
            }
        }
    }

    fun record(results: List<Int>, checkCancelled: () -> Unit = {}): DiceThrow {
        val frames = mutableListOf(advance(0f))
        do {
            checkCancelled()
            frames += advance(STEP)
        } while (!frames.last().finished)
        // Reorient each mesh by one constant symmetry for the entire replay.
        // Its outline, contacts, and motion are identical for any selected result.
        val turns = frames.last().poses.zip(results).map { (pose, number) ->
            mesh.resultSymmetry(number, mesh.resultFace(pose.rotation))
        }
        return DiceThrow(frames, turns)
    }

    fun advance(seconds: Float): DiceFrame {
        accumulated += seconds.coerceIn(0f, 0.05f)
        impact = 0f
        while (accumulated >= STEP) {
            step()
            accumulated -= STEP
        }
        return DiceFrame(bodies.map(Body::pose), impact, bodies.all { it.settleTime >= SETTLE_DURATION },
            bodies.maxOfOrNull { it.spin.length() } ?: 0f)
    }

    private fun step() {
        time += STEP
        for (body in bodies) {
            val settleFrom = body.settleFrom
            if (settleFrom != null) {
                body.settleTime = (body.settleTime + STEP).coerceAtMost(SETTLE_DURATION)
                val u = body.settleTime / SETTLE_DURATION
                val next = settleFrom.blend(body.landing, 1 - (1 - u).pow(2))
                val pivot = mesh.vertices.minBy { body.rotation.apply(it).z }
                val shift = body.rotation.apply(pivot) - next.apply(pivot)
                body.rotation = next
                body.position += shift.copy(z = 0f) + body.velocity.copy(z = 0f) * ((1 - u) * STEP)
                continue
            }
            body.velocity = (body.velocity - Vec3.Z * (38f * STEP)) * 0.998f
            body.position += body.velocity * STEP
            val speed = body.spin.length()
            if (speed > 0.001f) body.rotation = Rotation.around(body.spin, speed * STEP) * body.rotation
            body.spin *= 0.997f
            val grounded = boundaries(body)
            if (grounded) {
                body.velocity = Vec3(body.velocity.x * 0.982f, body.velocity.y * 0.982f, body.velocity.z)
                body.spin *= 0.977f
            }
            if (time > 2.7f) {
                body.velocity = Vec3(body.velocity.x * 0.976f, body.velocity.y * 0.976f, body.velocity.z)
                body.spin *= 0.984f
            }
        }
        for (a in bodies.indices) for (b in a + 1 until bodies.size) resolvePair(bodies[a], bodies[b])
        for (body in bodies) {
            if (body.settleFrom != null) {
                val vertices = mesh.vertices.map(body.rotation::apply)
                body.position = body.position.copy(
                    x = body.position.x.coerceIn(-tray.width / 2 - vertices.minOf { it.x },
                        tray.width / 2 - vertices.maxOf { it.x }),
                    y = body.position.y.coerceIn(-tray.depth / 2 - vertices.minOf { it.y },
                        tray.back - vertices.maxOf { it.y }),
                    z = -vertices.minOf { it.z }
                )
                continue
            }
            val ground = mesh.floorHeight(body.rotation)
            val onFloor = body.position.z <= ground + 0.045f
            val down = mesh.faces.minBy { body.rotation.apply(it.normal).z }.let { body.rotation.apply(it.normal) }
            val speed = body.velocity.length()
            val spin = body.spin.length()
            // Low-energy rocking tends toward the face already nearest the floor.
            if (onFloor && speed < 3.1f && spin < 6.0f) {
                val traction = (1 - speed / 3.1f) * (1 - spin / 6f)
                body.spin = body.spin * (1 - 9f * STEP * traction) + (down cross -Vec3.Z) * (62f * STEP * traction)
            }
            if (time > 4.1f || (time > 0.8f && onFloor &&
                speed < 0.85f && spin < 1.1f && down.z < -0.997f)) {
                body.landing = Rotation.align(down, -Vec3.Z) * body.rotation
                body.settleFrom = body.rotation
                body.spin = Vec3.Zero
                body.position = body.position.copy(z = ground)
            }
        }
    }

    private fun boundaries(body: Body): Boolean {
        val rotated = mesh.vertices.map(body.rotation::apply)
        val floor = boundary(body, rotated, Vec3.Z, 0f, 0.41f)
        boundary(body, rotated, Vec3.X, -tray.width / 2, 0.62f)
        boundary(body, rotated, -Vec3.X, -tray.width / 2, 0.62f)
        boundary(body, rotated, Vec3.Y, -tray.depth / 2, 0.62f)
        boundary(body, rotated, -Vec3.Y, -tray.back, 0.62f)
        return floor
    }

    private fun boundary(body: Body, rotated: List<Vec3>, inward: Vec3, limit: Float, bounce: Float): Boolean {
        val edge = rotated.minOf { it dot inward }
        val penetration = limit - (body.position dot inward) - edge
        if (penetration < 0f) return false
        body.position += inward * penetration
        val arm = support(rotated, -inward)
        val contactVelocity = body.velocityAt(arm)
        val speed = -(contactVelocity dot inward)
        if (speed <= 0f) return true
        val impulse = speed * (1 + if (speed > 1.45f) bounce else 0f) / (1 + angularMass(arm, inward))
        body.applyImpulse(inward * impulse, arm)
        val tangent = contactVelocity + inward * speed
        val tangentialSpeed = tangent.length()
        if (tangentialSpeed > 0.001f) {
            val direction = tangent * (1f / tangentialSpeed)
            val friction = min(impulse * 0.46f, tangentialSpeed / (1 + angularMass(arm, direction)))
            body.applyImpulse(direction * -friction, arm)
        }
        impact = max(impact, speed)
        return true
    }

    private fun resolvePair(a: Body, b: Body) {
        val separation = b.position - a.position
        if ((separation dot separation) >= 4f) return
        val av = mesh.vertices.map(a.rotation::apply)
        val bv = mesh.vertices.map(b.rotation::apply)
        var depth = Float.POSITIVE_INFINITY
        var normal = Vec3.X
        fun overlaps(candidate: Vec3): Boolean {
            if ((candidate dot candidate) < 0.00001f) return true
            val unit = candidate.unit()
            val axis = if ((unit dot separation) >= 0f) unit else -unit
            val distance = separation dot axis
            val overlap = av.maxOf { it dot axis } - bv.minOf { it dot axis } - distance
            val reverse = bv.maxOf { it dot axis } + distance - av.minOf { it dot axis }
            if (overlap <= 0f || reverse <= 0f) return false
            if (overlap < depth) {
                depth = overlap
                normal = axis
            }
            return true
        }
        for (face in mesh.faces) {
            if (!overlaps(a.rotation.apply(face.normal)) || !overlaps(b.rotation.apply(face.normal))) return
        }
        val axesA = mesh.edgeDirections.map(a.rotation::apply)
        val axesB = mesh.edgeDirections.map(b.rotation::apply)
        for (edgeA in axesA) for (edgeB in axesB) {
            if (!overlaps(edgeA cross edgeB)) return
        }
        val armA = support(av, normal)
        val armB = support(bv, -normal)
        val closing = (a.velocityAt(armA) - b.velocityAt(armB)) dot normal
        if (time < 4.1f && closing > 1.8f && (a.settleFrom == null || b.settleFrom == null)) {
            a.wake()
            b.wake()
        }
        val aSettling = a.settleFrom != null
        val bSettling = b.settleFrom != null
        val correction = normal.copy(z = if (aSettling || bSettling) 0f else normal.z)
        a.position = fit(a.position - correction * (depth * 0.48f))
        b.position = fit(b.position + correction * (depth * 0.48f))
        if (aSettling && bSettling) return
        if (closing <= 0) return
        val massA = if (aSettling) 0f else 1 + angularMass(armA, normal)
        val massB = if (bSettling) 0f else 1 + angularMass(armB, normal)
        val impulse = normal * ((if (closing > 1f) 1.52f else 1f) * closing / (massA + massB))
        if (!aSettling) a.applyImpulse(-impulse, armA)
        if (!bSettling) b.applyImpulse(impulse, armB)
        impact = max(impact, closing)
    }

    private fun fit(p: Vec3): Vec3 {
        val x = tray.width / 2 - 0.60f
        val y = tray.depth / 2 - 0.60f
        return p.copy(x = p.x.coerceIn(-x, x), y = p.y.coerceIn(-y, tray.back - 0.60f))
    }

    private fun support(vertices: List<Vec3>, direction: Vec3): Vec3 {
        val outer = vertices.maxOf { it dot direction }
        var point = Vec3.Zero
        var count = 0
        for (v in vertices) {
            if (outer - (v dot direction) < 0.035f) {
                point += v
                count++
            }
        }
        return point * (1f / count)
    }

    private fun angularMass(arm: Vec3, normal: Vec3): Float {
        val axis = arm cross normal
        return (axis dot axis) * INVERSE_INERTIA
    }

    companion object {
        private const val STEP = 1f / DiceThrow.HZ
        private const val INVERSE_INERTIA = 2.5f
        private const val SETTLE_DURATION = 0.24f
    }
}
