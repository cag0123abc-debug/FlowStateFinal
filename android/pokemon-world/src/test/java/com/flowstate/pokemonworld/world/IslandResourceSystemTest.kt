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
    fun starterViewContainsVisibleDepositsForEveryResource() {
        val map = IslandMapFactory.createStarterIsland()
        val nodes = IslandResourceFactory.createStarterNodes(map)

        IslandResource.values().forEach { resource ->
            assertTrue(
                "$resource should have a deposit near the starting camera view",
                nodes.any { node ->
                    node.resource == resource &&
                        node.position.x in 45..82 &&
                        node.position.y in 44..68
                }
            )
        }
    }

    @Test
    fun resourceTapHitTestTracksCameraPanAndZoom() {
        val map = IslandMapFactory.createStarterIsland()
        val node = IslandResourceFactory.createStarterNodes(map)
            .first { it.resource == IslandResource.BERRIES }
        val viewport = ViewportSize(240f, 160f)
        val nodeWorld = WorldPoint((node.position.x + 0.5f) * 16f, (node.position.y + 0.5f) * 16f)
        val camera = WorldCamera(
            position = nodeWorld,
            zoom = 0.4f
        ).zoomAt(
            requestedZoom = 1.25f,
            anchor = ScreenPoint(170f, 90f),
            viewport = viewport
        ).panByScreenDelta(12f, -8f).clampToMap(map, 16f, viewport)
        val nodeCenter = camera.worldToScreen(
            nodeWorld,
            viewport
        )

        val hit = IslandResourceHitTest.findNodeAtScreenPoint(
            nodes = listOf(node),
            point = nodeCenter,
            camera = camera,
            viewport = viewport,
            tileSize = 16f,
            tapRadius = 7f
        )
        val miss = IslandResourceHitTest.findNodeAtScreenPoint(
            nodes = listOf(node),
            point = ScreenPoint(nodeCenter.x + 8f, nodeCenter.y + 8f),
            camera = camera,
            viewport = viewport,
            tileSize = 16f,
            tapRadius = 7f
        )

        assertEquals(node.id, hit?.id)
        assertNull(miss)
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
