package com.flowstate.pokemonworld.world

/** Cardinal direction a resident is facing after its most recent move. */
enum class ResidentFacing {
    UP, RIGHT, DOWN, LEFT
}

/**
 * Small, serializable simulation state for a resident.
 *
 * stepCount is deliberately part of the state so wandering remains
 * deterministic and can later be restored from a save without random state.
 */
data class ResidentMotionState(
    val resident: WorldResident,
    val facing: ResidentFacing = ResidentFacing.DOWN,
    val stepCount: Long = 0L
) {
    init {
        require(stepCount >= 0L) { "Resident step count cannot be negative." }
    }
}

/**
 * Deterministic, one-tile-at-a-time wandering.
 *
 * The simulation knows only about walkable terrain. It does not depend on
 * Compose, frame timing, or Android, so it can be tested independently and
 * later driven by a game clock.
 */
object ResidentWanderer {
    private data class Direction(
        val facing: ResidentFacing,
        val dx: Int,
        val dy: Int
    )

    private val directions = listOf(
        Direction(ResidentFacing.UP, 0, -1),
        Direction(ResidentFacing.RIGHT, 1, 0),
        Direction(ResidentFacing.DOWN, 0, 1),
        Direction(ResidentFacing.LEFT, -1, 0)
    )

    fun advance(map: WorldMap, state: ResidentMotionState): ResidentMotionState {
        val current = state.resident.position
        if (!map.isWalkable(current)) return state

        val startIndex = (state.stepCount % directions.size).toInt()
        for (offset in directions.indices) {
            val direction = directions[(startIndex + offset) % directions.size]
            val destination = TileCoordinate(
                current.x + direction.dx,
                current.y + direction.dy
            )
            if (map.isWalkable(destination)) {
                val nextCount = if (state.stepCount == Long.MAX_VALUE) 0L
                else state.stepCount + 1L
                return state.copy(
                    resident = state.resident.copy(position = destination),
                    facing = direction.facing,
                    stepCount = nextCount
                )
            }
        }
        return state
    }
}
