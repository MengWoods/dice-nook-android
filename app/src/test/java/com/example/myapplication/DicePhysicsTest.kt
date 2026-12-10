package com.example.myapplication

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DicePhysicsTest {
    @Test
    fun eachMeshHasTheRightFacesAndCanShowEachResult() {
        for ((sides, mesh) in dieMeshes) {
            assertEquals((1..sides).toList(), mesh.faces.map { it.number }.sorted())
            for (face in mesh.faces) {
                val rotation = mesh.showing(face.number, 0.21f)
                assertEquals(face.number, mesh.resultFace(rotation).number)
                for (other in mesh.faces) {
                    val symmetry = mesh.resultSymmetry(face.number, other)
                    assertTrue((symmetry.apply(face.normal) dot other.normal) > 0.999f)
                }
                assertTrue(mesh.floorHeight(rotation) > 0f)
            }
        }
        assertTrue(dieMeshes.getValue(6).faces.all { it.indices.size == 4 })
        assertTrue(dieMeshes.getValue(10).faces.all { it.indices.size == 4 })
        for ((sides, mesh) in dieMeshes) {
            assertEquals(sides, mesh.bevel.second.count { it.number > 0 })
            assertTrue(mesh.bevel.second.size > sides)
        }
    }

    @Test
    fun rollsTravelHitSurfacesAndFinishOnTheSelectedFaces() {
        for ((sides, mesh) in dieMeshes) {
            val tray = TraySize(10f, 11f)
            val chosen = listOf(1, sides, sides - 1)
            val start = restingDice(chosen.size, mesh)
            val replay = DicePhysics(mesh, tray, start, Random(sides)).record(chosen)
            var frame = replay.sample(0f, 0f)
            var traveled = false
            var impacted = false
            repeat(600) { i ->
                if (!frame.finished) {
                    frame = replay.sample((i + 1) / 120f, i / 120f)
                    traveled = traveled || frame.poses.zip(start).any { (current, initial) ->
                        (current.position - initial.position).copy(z = 0f).length() > 2f
                    }
                    impacted = impacted || frame.impact > 1.8f
                }
            }
            assertTrue("D$sides travels", traveled)
            assertTrue("D$sides hits surfaces", impacted)
            assertTrue("D$sides settles", frame.finished)
            for ((i, pose) in frame.poses.withIndex()) {
                assertEquals(chosen[i], mesh.resultFace(pose.rotation).number)
                for (vertex in mesh.vertices) {
                    val point = pose.position + pose.rotation.apply(vertex)
                    assertTrue(point.z >= -0.001f)
                    assertTrue(kotlin.math.abs(point.x) <= tray.width / 2 + 0.02f)
                    assertTrue(kotlin.math.abs(point.y) <= tray.depth / 2 + 0.02f)
                }
            }
        }
    }

    @Test
    fun repeatedBoostsStartFromTheCurrentPositionAndSettleOnTheLatestResult() {
        val mesh = dieMeshes.getValue(6)
        val tray = TraySize(40f, 40f)
        val start = restingDice(1, mesh)
        var replay = DicePhysics(mesh, tray, start, Random(0)).record(listOf(1))
        for (face in 2..6) {
            val current = replay.sample(0.12f, 0.1f).poses
            val normal = DicePhysics(mesh, tray, current, Random(face)).advance(1f / 120f)
            replay = DicePhysics(mesh, tray, current, Random(face), boosted = true).record(listOf(face))

            val position = current.single().position
            assertEquals(position, replay.sample(0f, 0f).poses.single().position)
            val boosted = replay.sample(1f / 120f, 0f).poses.single().position
            val normalDistance = (normal.poses.single().position - position).copy(z = 0f).length()
            assertTrue((boosted - position).copy(z = 0f).length() > normalDistance)
        }
        val final = replay.sample(5f, 4f)
        assertTrue(final.finished)
        assertEquals(6, mesh.resultFace(final.poses.single().rotation).number)
    }

    @Test
    fun portraitTrayUsesTheAvailableHeight() {
        val settings = DiceSettings(1, 6, 0, DiceMaterial.Plastic, true, true, List(6) { 0.5f })
        val short = TrayProjection(400f, 450f, settings)
        val tall = TrayProjection(400f, 850f, settings)
        assertTrue(tall.tray.depth > short.tray.depth + 3f)
        assertTrue(tall.tray.width > 5f)
    }

    @Test
    fun poweredBoostSpinsFasterAndStillSettlesOnTheSampledFace() {
        val mesh = dieMeshes.getValue(6)
        val tray = TraySize(7f, 13f)
        val start = restingDice(1, mesh)
        val boost = DicePhysics(mesh, tray, start, Random(5), boosted = true).advance(0f)
        val powered = DicePhysics(mesh, tray, start, Random(5), boosted = true, power = 1).record(listOf(4))
        assertTrue(powered.sample(0f, 0f).spin > boost.spin * 1.65f)

        val landed = powered.sample(5f, 4f)
        assertTrue(landed.finished)
        assertEquals(0f, landed.spin, 0f)
        assertEquals(4, mesh.resultFace(landed.poses.single().rotation).number)
    }

    @Test
    fun meetingDiceChangeEachOthersTrajectory() {
        val mesh = dieMeshes.getValue(6)
        val start = restingDice(2, mesh)
        val tray = TraySize(18f, 18f)
        // The shared throw heads along Y. The two starting positions steer the dice toward each other.
        fun fixedRandom() = object : Random() {
            override fun nextBits(bitCount: Int) = if (bitCount >= 2) 1 shl (bitCount - 2) else 0
        }
        val alone = DicePhysics(mesh, tray, start.take(1), fixedRandom())
        val pair = DicePhysics(mesh, tray, start, fixedRandom())
        var changed = false
        repeat(72) {
            val one = alone.advance(1f / 120f).poses.first()
            val two = pair.advance(1f / 120f).poses.first()
            changed = changed || (one.position - two.position).length() > 0.25f
        }
        assertTrue(changed)
    }

    @Test
    fun weightedAndFairResultsReplayTheSamePhysicalThrow() {
        val mesh = dieMeshes.getValue(6)
        val start = restingDice(2, mesh)
        val tray = TraySize(10f, 12f)
        val first = DicePhysics(mesh, tray, start, Random(42)).record(listOf(1, 2))
        val second = DicePhysics(mesh, tray, start, Random(42)).record(listOf(6, 5))
        for (frame in 0..270) {
            val time = frame / 60f
            val previous = (frame - 1) / 60f
            val a = first.sample(time, previous)
            val b = second.sample(time, previous)
            assertEquals(a.impact, b.impact, 0f)
            a.poses.zip(b.poses).forEach { (one, two) ->
                assertEquals(one.position, two.position)
                val corners = mesh.vertices.map(two.rotation::apply)
                for (corner in mesh.vertices.map(one.rotation::apply)) {
                    assertTrue(corners.any { (it - corner).length() < 0.001f })
                }
            }
        }
        assertEquals(listOf(1, 2), first.sample(5f, 4f).poses.map { mesh.resultFace(it.rotation).number })
        assertEquals(listOf(6, 5), second.sample(5f, 4f).poses.map { mesh.resultFace(it.rotation).number })
    }
}
