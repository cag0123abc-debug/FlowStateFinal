package com.flowstate.pokemonworld.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ResidentWandererTest {
    @Test
    fun residentMovesExactlyOneCardinalTileOntoWalkableTerrain() {
        val map = IslandMapFactory.createStarterIsland()
        val resident = WorldResidentFactory.createStarterResident(map)
        val initial = ResidentMotionState(resident)

        val next = ResidentWanderer.advance(map, initial)
        val dx = kotlin.math.abs(next.resident.position.x - resident.position.x)
        val dy = kotlin.math.abs(next.resident.position.y - resident.position.y)

        assertEquals(1, dx + dy)
        assertTrue(map.isWalkable(next.resident.position))
        assertEquals(1L, next.stepCount)
    }

    @Test
    fun movementIsDeterministicForTheSameState() {
        val map = IslandMapFactory.createStarterIsland(seed = 42)
        val initial = ResidentMotionState(WorldResidentFactory.createStarterResident(map))

        assertEquals(
            ResidentWanderer.advance(map, initial),
            ResidentWanderer.advance(map, initial)
        )
    }

    @Test
    fun residentFacesTheDirectionOfTravel() {
        val map = IslandMapFactory.createStarterIsland()
        val initial = ResidentMotionState(WorldResidentFactory.createStarterResident(map))
        val next = ResidentWanderer.advance(map, initial)
        val dx = next.resident.position.x - initial.resident.position.x
        val dy = next.resident.position.y - initial.resident.position.y

        val expectedFacing = when {
            dx > 0 -> ResidentFacing.RIGHT
            dx < 0 -> ResidentFacing.LEFT
            dy > 0 -> ResidentFacing.DOWN
            else -> ResidentFacing.UP
        }
        assertEquals(expectedFacing, next.facing)
    }

    @Test
    fun residentDoesNotMoveFromAnUnwalkableTile() {
        val waterMap = WorldMap(3, 3, List(9) { TerrainType.DEEP_WATER })
        val state = ResidentMotionState(
            WorldResident("test-resident", "Pikachu", TileCoordinate(1, 1))
        )

        assertSame(state, ResidentWanderer.advance(waterMap, state))
    }

    @Test
    fun residentStaysPutWhenAllAdjacentTilesAreBlocked() {
        val tiles = MutableList(9) { TerrainType.DEEP_WATER }
        tiles[4] = TerrainType.GRASS
        val map = WorldMap(3, 3, tiles)
        val state = ResidentMotionState(
            WorldResident("test-resident", "Pikachu", TileCoordinate(1, 1))
        )

        val next = ResidentWanderer.advance(map, state)
        assertEquals(state, next)
    }

    @Test
    fun negativeStepCountsAreRejected() {
        val resident = WorldResident("test-resident", "Pikachu", TileCoordinate(1, 1))
        try {
            ResidentMotionState(resident, stepCount = -1L)
            throw AssertionError("Expected negative step count to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
