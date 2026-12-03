package com.flowstate.pokemonworld.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldMapTest {
    @Test
    fun starterIslandDefaultsToHighDetail128By128World() {
        val map = IslandMapFactory.createStarterIsland()
        assertEquals(128, map.width)
        assertEquals(128, map.height)
        assertEquals(16_384, map.allTerrain().size)
    }

    @Test
    fun starterIslandIsDeterministicAndContainsLandAndWater() {
        val first = IslandMapFactory.createStarterIsland(seed = 42)
        val second = IslandMapFactory.createStarterIsland(seed = 42)

        assertEquals(first.allTerrain(), second.allTerrain())
        assertTrue(first.allTerrain().any { it == TerrainType.GRASS })
        assertTrue(first.allTerrain().any { it == TerrainType.SAND })
        assertTrue(first.allTerrain().any { it == TerrainType.DEEP_WATER })
    }

    @Test
    fun starterIslandRejectsTooSmallDimensions() {
        try {
            IslandMapFactory.createStarterIsland(width = 8, height = 64)
            throw AssertionError("Expected invalid island dimensions to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun terrainLookupAndWalkabilityRespectMapBounds() {
        val map = WorldMap(
            width = 2,
            height = 2,
            tiles = listOf(
                TerrainType.GRASS, TerrainType.DEEP_WATER,
                TerrainType.SAND, TerrainType.ROCK
            )
        )

        assertNotNull(map.terrainAt(TileCoordinate(0, 0)))
        assertTrue(map.isWalkable(TileCoordinate(0, 0)))
        assertTrue(map.isWalkable(TileCoordinate(0, 1)))
        assertFalse(map.isWalkable(TileCoordinate(1, 0)))
        assertFalse(map.isWalkable(TileCoordinate(1, 1)))
        assertNull(map.terrainAt(TileCoordinate(-1, 0)))
        assertFalse(map.isWalkable(TileCoordinate(2, 0)))
    }

    @Test
    fun mapRejectsIncorrectBackingTileCount() {
        try {
            WorldMap(2, 2, listOf(TerrainType.GRASS))
            throw AssertionError("Expected invalid tile count to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
