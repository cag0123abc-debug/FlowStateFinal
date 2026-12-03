package com.flowstate.pokemonworld.world

/** Resources that can be collected from the starter island. */
enum class IslandResource {
    WOOD,
    STONE,
    BERRIES
}

/**
 * Immutable inventory snapshot. Missing entries represent zero quantity.
 * Negative quantities are rejected so invalid state cannot enter a save.
 */
data class ResourceInventory(
    val quantities: Map<IslandResource, Int> = emptyMap()
) {
    init {
        require(quantities.values.all { it >= 0 }) {
            "Inventory quantities cannot be negative."
        }
    }

    fun count(resource: IslandResource): Int = quantities[resource] ?: 0

    fun add(resource: IslandResource, quantity: Int): ResourceInventory {
        require(quantity > 0) { "Added quantity must be positive." }
        return copy(quantities = quantities + (resource to (count(resource) + quantity)))
    }

    fun spend(resource: IslandResource, quantity: Int): ResourceInventory? {
        require(quantity > 0) { "Spent quantity must be positive." }
        val current = count(resource)
        if (current < quantity) return null
        return copy(quantities = quantities + (resource to (current - quantity)))
    }
}

/** A harvestable resource deposit placed on a compatible terrain tile. */
data class ResourceNode(
    val id: String,
    val resource: IslandResource,
    val position: TileCoordinate,
    val remaining: Int,
    val capacity: Int
) {
    init {
        require(id.isNotBlank()) { "Resource node id cannot be blank." }
        require(capacity > 0) { "Resource node capacity must be positive." }
        require(remaining in 0..capacity) {
            "Remaining resource must be between zero and capacity."
        }
    }

    val isDepleted: Boolean get() = remaining == 0
}

data class ResourceGatherResult(
    val node: ResourceNode,
    val inventory: ResourceInventory,
    val gathered: Int
)

/**
 * Pure resource rules. Gathering is deterministic and independent of UI,
 * Android, or frame timing, so the same rules can later serve jobs and crafting.
 */
object IslandResourceSystem {
    fun gather(
        map: WorldMap,
        node: ResourceNode,
        inventory: ResourceInventory,
        requested: Int = 1
    ): ResourceGatherResult? {
        require(requested > 0) { "Requested gather amount must be positive." }
        if (node.isDepleted || !map.isInside(node.position)) return null

        val terrain = map.terrainAt(node.position)
        val compatible = when (node.resource) {
            IslandResource.WOOD -> terrain == TerrainType.FOREST
            IslandResource.STONE -> terrain == TerrainType.ROCK
            IslandResource.BERRIES -> terrain == TerrainType.GRASS
        }
        if (!compatible) return null

        val gathered = minOf(requested, node.remaining)
        return ResourceGatherResult(
            node = node.copy(remaining = node.remaining - gathered),
            inventory = inventory.add(node.resource, gathered),
            gathered = gathered
        )
    }
}

/** Deterministic starter deposits: up to three of each resource type. */
object IslandResourceFactory {
    fun createStarterNodes(map: WorldMap): List<ResourceNode> {
        val candidates = mutableMapOf<IslandResource, MutableList<TileCoordinate>>()
        for (resource in IslandResource.values()) candidates[resource] = mutableListOf()

        for (y in 0 until map.height) {
            for (x in 0 until map.width) {
                val tile = TileCoordinate(x, y)
                when (map.terrainAt(tile)) {
                    TerrainType.FOREST -> candidates.getValue(IslandResource.WOOD).add(tile)
                    TerrainType.ROCK -> candidates.getValue(IslandResource.STONE).add(tile)
                    TerrainType.GRASS -> candidates.getValue(IslandResource.BERRIES).add(tile)
                    else -> Unit
                }
            }
        }

        return IslandResource.values().flatMap { resource ->
            candidates.getValue(resource).take(3).mapIndexed { index, tile ->
                val capacity = when (resource) {
                    IslandResource.WOOD -> 4
                    IslandResource.STONE -> 3
                    IslandResource.BERRIES -> 5
                }
                ResourceNode(
                    id = "${resource.name.lowercase()}-${tile.x}-${tile.y}",
                    resource = resource,
                    position = tile,
                    remaining = capacity,
                    capacity = capacity
                )
            }
        }
    }
}
