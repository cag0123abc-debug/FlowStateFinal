package com.flowstate.pokemonworld.world

import kotlin.math.cos
import kotlin.math.sin

/** Creates reproducible starter islands without relying on random runtime state. */
object IslandMapFactory {
    // The starter island is deliberately larger than the original prototype so
    // the camera can reveal more coastline, biomes, and future building space.
    const val STARTER_WIDTH = 128
    const val STARTER_HEIGHT = 128

    fun createStarterIsland(
        width: Int = STARTER_WIDTH,
        height: Int = STARTER_HEIGHT,
        seed: Int = 1
    ): WorldMap {
        require(width >= 16) { "Island maps must be at least 16 tiles wide." }
        require(height >= 16) { "Island maps must be at least 16 tiles high." }

        val centerX = (width - 1) / 2.0
        val centerY = (height - 1) / 2.0
        val radiusX = width * 0.34
        val radiusY = height * 0.31

        val tiles = ArrayList<TerrainType>(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val nx = (x - centerX) / radiusX
                val ny = (y - centerY) / radiusY
                val angle = kotlin.math.atan2(ny, nx)
                val ripple = (
                    sin(angle * 3.0 + seed * 0.17) * 0.035 +
                    cos(angle * 5.0 - seed * 0.11) * 0.022
                )
                val distance = kotlin.math.sqrt(nx * nx + ny * ny) + ripple
                val variation = coordinateNoise(x, y, seed)

                val terrain = when {
                    distance > 1.10 -> TerrainType.DEEP_WATER
                    distance > 0.94 -> TerrainType.SHALLOW_WATER
                    distance > 0.82 -> TerrainType.SAND
                    distance < 0.48 && variation > 0.63 -> TerrainType.ROCK
                    distance < 0.72 && variation > 0.76 -> TerrainType.FOREST
                    else -> TerrainType.GRASS
                }
                tiles += terrain
            }
        }
        return WorldMap(width, height, tiles)
    }

    private fun coordinateNoise(x: Int, y: Int, seed: Int): Double {
        val mixed = x * 374761393 + y * 668265263 + seed * 1442695041
        val hashed = (mixed xor (mixed ushr 13)) * 1274126177
        return ((hashed xor (hashed ushr 16)) and 0x7fffffff).toDouble() / Int.MAX_VALUE.toDouble()
    }
}
