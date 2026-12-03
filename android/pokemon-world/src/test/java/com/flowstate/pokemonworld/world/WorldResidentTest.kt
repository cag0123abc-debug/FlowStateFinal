package com.flowstate.pokemonworld.world

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class WorldResidentTest {
    @Test
    fun starterResidentSpawnsOnWalkableGrass() {
        val map = IslandMapFactory.createStarterIsland()
        val resident = WorldResidentFactory.createStarterResident(map)
        assertEquals("Pikachu", resident.species)
        assertEquals("starter-resident-pikachu", resident.id)
        assertTrue(map.isInside(resident.position))
        assertEquals(TerrainType.GRASS, map.terrainAt(resident.position))
        assertTrue(map.isWalkable(resident.position))
    }

    @Test
    fun starterPlacementIsDeterministic() {
        val map = IslandMapFactory.createStarterIsland(seed = 42)
        assertEquals(WorldResidentFactory.createStarterResident(map), WorldResidentFactory.createStarterResident(map))
    }

    @Test
    fun blankResidentIdentityAndSpeciesAreRejected() {
        val tile = TileCoordinate(1, 1)
        assertThrows(IllegalArgumentException::class.java) { WorldResident(" ", "Pikachu", tile) }
        assertThrows(IllegalArgumentException::class.java) { WorldResident("id", " ", tile) }
    }
}
