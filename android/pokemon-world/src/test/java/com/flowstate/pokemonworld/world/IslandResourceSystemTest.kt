package com.flowstate.pokemonworld.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandResourceSystemTest {
    @Test
    fun starterNodesAreDeterministicAndUseCompatibleTerrain() {
        val map = IslandMapFactory.createStarterIsland(seed = 42)
        val first = IslandResourceFactory.createStarterNodes(map)
        val second = IslandResourceFactory.createStarterNodes(map)

        assertEquals(first, second)
        assertTrue(first.isNotEmpty())
        assertTrue(first.size <= 9)
        first.forEach { node ->
            val terrain = map.terrainAt(node.position)
            when (node.resource) {
                IslandResource.WOOD -> assertEquals(TerrainType.FOREST, terrain)
                IslandResource.STONE -> assertEquals(TerrainType.ROCK, terrain)
                IslandResource.BERRIES -> assertEquals(TerrainType.GRASS, terrain)
            }
            assertTrue(node.remaining > 0)
            assertEquals(node.capacity, node.remaining)
        }
    }

    @Test
    fun gatheringMovesResourcesIntoInventoryAndDepletesNode() {
        val map = WorldMap(3, 3, List(9) { TerrainType.FOREST })
        val node = ResourceNode(
            id = "wood-1-1",
            resource = IslandResource.WOOD,
            position = TileCoordinate(1, 1),
            remaining = 3,
            capacity = 3
        )

        val result = IslandResourceSystem.gather(map, node, ResourceInventory(), requested = 2)

        assertEquals(2, result?.gathered)
        assertEquals(1, result?.node?.remaining)
        assertEquals(2, result?.inventory?.count(IslandResource.WOOD))
        assertFalse(result?.node?.isDepleted ?: true)
    }

    @Test
    fun gatheringCannotCollectMoreThanNodeContains() {
        val map = WorldMap(1, 1, listOf(TerrainType.ROCK))
        val node = ResourceNode(
            id = "stone-0-0",
            resource = IslandResource.STONE,
            position = TileCoordinate(0, 0),
            remaining = 2,
            capacity = 2
        )

        val result = IslandResourceSystem.gather(map, node, ResourceInventory(), requested = 8)

        assertEquals(2, result?.gathered)
        assertEquals(0, result?.node?.remaining)
        assertTrue(result?.node?.isDepleted == true)
        assertEquals(2, result?.inventory?.count(IslandResource.STONE))
    }

    @Test
    fun depletedOrTerrainMismatchedNodesCannotBeGathered() {
        val grassMap = WorldMap(1, 1, listOf(TerrainType.GRASS))
        val mismatched = ResourceNode(
            id = "stone-0-0",
            resource = IslandResource.STONE,
            position = TileCoordinate(0, 0),
            remaining = 2,
            capacity = 2
        )
        val depleted = mismatched.copy(remaining = 0)

        assertNull(IslandResourceSystem.gather(grassMap, mismatched, ResourceInventory()))
        assertNull(IslandResourceSystem.gather(grassMap, depleted, ResourceInventory()))
    }

    @Test
    fun inventoryRejectsOverspendingAndSupportsAddingAndSpending() {
        val inventory = ResourceInventory().add(IslandResource.BERRIES, 5)

        assertNull(inventory.spend(IslandResource.BERRIES, 6))
        val spent = inventory.spend(IslandResource.BERRIES, 2)

        assertEquals(5, inventory.count(IslandResource.BERRIES))
        assertEquals(3, spent?.count(IslandResource.BERRIES))
    }
}
