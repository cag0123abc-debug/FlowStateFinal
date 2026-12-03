package com.flowstate.pokemonworld.world

/** A resident's stable identity and location; rendering remains separate. */
data class WorldResident(
    val id: String,
    val species: String,
    val position: TileCoordinate
) {
    init {
        require(id.isNotBlank()) { "Resident id cannot be blank." }
        require(species.isNotBlank()) { "Resident species cannot be blank." }
    }
}

/** Deterministic starter placement on the nearest grass tile to island center. */
object WorldResidentFactory {
    fun createStarterResident(map: WorldMap): WorldResident {
        val centerX = map.width / 2
        val centerY = map.height / 2
        val grass = (0 until map.height).asSequence()
            .flatMap { y -> (0 until map.width).asSequence().map { x -> TileCoordinate(x, y) } }
            .filter { map.terrainAt(it) == TerrainType.GRASS }
            .minByOrNull { tile ->
                val dx = tile.x - centerX
                val dy = tile.y - centerY
                dx * dx + dy * dy
            } ?: error("Starter island must contain at least one grass tile.")
        return WorldResident("starter-resident-pikachu", "Pikachu", grass)
    }
}
