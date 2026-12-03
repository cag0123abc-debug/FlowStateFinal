package com.flowstate.pokemonworld.world

/**
 * Terrain stored in a single island map cell.
 *
 * Keep this model independent of Android and Compose so world rules can be
 * tested on the JVM and reused by rendering, pathfinding, and save systems.
 */
enum class TerrainType {
    DEEP_WATER,
    SHALLOW_WATER,
    SAND,
    GRASS,
    FOREST,
    ROCK
}

/** Integer grid coordinate. The origin is the island map's top-left corner. */
data class TileCoordinate(val x: Int, val y: Int)

/**
 * Immutable, row-major tile map.
 *
 * The constructor validates the backing data once. Callers cannot mutate the
 * supplied tile list after construction because it is defensively copied.
 */
class WorldMap(
    val width: Int,
    val height: Int,
    tiles: List<TerrainType>
) {
    private val cells: List<TerrainType>

    init {
        require(width > 0) { "World map width must be positive." }
        require(height > 0) { "World map height must be positive." }
        require(tiles.size == width * height) {
            "Expected ${width * height} terrain cells, received ${tiles.size}."
        }
        cells = tiles.toList()
    }

    fun isInside(coordinate: TileCoordinate): Boolean =
        coordinate.x in 0 until width && coordinate.y in 0 until height

    fun terrainAt(coordinate: TileCoordinate): TerrainType? {
        if (!isInside(coordinate)) return null
        return cells[coordinate.y * width + coordinate.x]
    }

    fun isWalkable(coordinate: TileCoordinate): Boolean =
        when (terrainAt(coordinate)) {
            TerrainType.SAND, TerrainType.GRASS, TerrainType.FOREST -> true
            TerrainType.DEEP_WATER, TerrainType.SHALLOW_WATER,
            TerrainType.ROCK, null -> false
        }

    fun allTerrain(): List<TerrainType> = cells.toList()
}
