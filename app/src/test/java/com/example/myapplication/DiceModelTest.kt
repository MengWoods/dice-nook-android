package com.example.myapplication

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class DiceModelTest {
    @Test
    fun weightedOddsAreNormalizedAndZeroWeightFacesNeverRoll() {
        val odds = faceOdds(listOf(0f, 0.25f, 0.75f, 0f))
        assertEquals(listOf(0.0, 0.25, 0.75, 0.0), odds)
        val rolls = rollDice(10_000, odds, Random(12))
        assertEquals(0.25, rolls.count { it == 2 } / 10_000.0, 0.02)
        assertEquals(0, rolls.count { it == 1 || it == 4 })
    }

    @Test
    fun twoFairDiceTotalsPeakAtSeven() {
        val totals = totalOdds(2, faceOdds(List(6) { 0.5f }))
        assertEquals(1.0, totals.sum(), 1e-12)
        assertEquals(1.0 / 36, totals[2], 1e-12)
        assertEquals(6.0 / 36, totals[7], 1e-12)
        assertEquals(1.0 / 36, totals[12], 1e-12)
    }

    @Test
    fun weightedDiceTotalsExcludeImpossibleOutcomes() {
        val totals = totalOdds(3, faceOdds(listOf(0f, 0f, 1f, 0f)))
        assertEquals(1.0, totals.sum(), 0.0)
        assertEquals(1.0, totals[9], 0.0)
    }
}
