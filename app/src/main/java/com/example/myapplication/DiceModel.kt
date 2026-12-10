package com.example.myapplication

import kotlin.random.Random

internal val diceSides = listOf(4, 6, 8, 10, 12, 20)

internal fun faceOdds(weights: List<Float>): List<Double> {
    val total = weights.sumOf { it.toDouble() }
    return weights.map { if (total > 0) it / total else 1.0 / weights.size }
}

internal fun rollDice(count: Int, odds: List<Double>, random: Random = Random): List<Int> =
    List(count) {
        var draw = random.nextDouble()
        val index = odds.indexOfFirst { chance ->
            draw -= chance
            draw < 0
        }
        (if (index >= 0) index else odds.indexOfLast { it > 0 }) + 1
    }

internal fun totalOdds(count: Int, odds: List<Double>): List<Double> {
    var distribution = listOf(1.0)
    repeat(count) {
        val next = DoubleArray(distribution.size + odds.size)
        distribution.forEachIndexed { total, probability ->
            odds.forEachIndexed { face, chance -> next[total + face + 1] += probability * chance }
        }
        distribution = next.toList()
    }
    return distribution
}
