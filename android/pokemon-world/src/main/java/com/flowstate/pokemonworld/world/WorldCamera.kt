package com.flowstate.pokemonworld.world

import kotlin.math.max
import kotlin.math.min

data class WorldPoint(val x: Float, val y: Float)
data class ScreenPoint(val x: Float, val y: Float)
data class ViewportSize(val width: Float, val height: Float) {
    init {
        require(width >= 0f && height >= 0f) { "Viewport dimensions cannot be negative." }
    }
}

/**
 * Camera transform for a top-down 2D world.
 * position is the world-space point displayed at the viewport's center.
 */
data class WorldCamera(
    val position: WorldPoint,
    val zoom: Float = 1f
) {
    companion object {
        // The low end lets the complete 128x128 island fit in the 240x160 view.
        const val MIN_ZOOM = 0.075f
        const val MAX_ZOOM = 5f
    }

    init {
        require(zoom.isFinite() && zoom in MIN_ZOOM..MAX_ZOOM) {
            "Zoom must be between $MIN_ZOOM and $MAX_ZOOM."
        }
        require(position.x.isFinite() && position.y.isFinite()) {
            "Camera position must be finite."
        }
    }

    fun worldToScreen(point: WorldPoint, viewport: ViewportSize): ScreenPoint {
        return ScreenPoint(
            viewport.width / 2f + (point.x - position.x) * zoom,
            viewport.height / 2f + (point.y - position.y) * zoom
        )
    }

    fun screenToWorld(point: ScreenPoint, viewport: ViewportSize): WorldPoint {
        return WorldPoint(
            position.x + (point.x - viewport.width / 2f) / zoom,
            position.y + (point.y - viewport.height / 2f) / zoom
        )
    }

    fun panByScreenDelta(deltaX: Float, deltaY: Float): WorldCamera {
        require(deltaX.isFinite() && deltaY.isFinite()) { "Pan delta must be finite." }
        return copy(
            position = WorldPoint(
                position.x - deltaX / zoom,
                position.y - deltaY / zoom
            )
        )
    }

    /** Zoom around a logical-screen point so the world beneath the fingers stays anchored. */
    fun zoomAt(
        requestedZoom: Float,
        anchor: ScreenPoint,
        viewport: ViewportSize
    ): WorldCamera {
        require(requestedZoom.isFinite()) { "Requested zoom must be finite." }
        val anchorWorldBefore = screenToWorld(anchor, viewport)
        val next = copy(zoom = max(MIN_ZOOM, min(MAX_ZOOM, requestedZoom)))
        val anchorWorldAfter = next.screenToWorld(anchor, viewport)
        return next.copy(
            position = WorldPoint(
                next.position.x + anchorWorldBefore.x - anchorWorldAfter.x,
                next.position.y + anchorWorldBefore.y - anchorWorldAfter.y
            )
        )
    }

    /** Keep the camera within the map, centering an axis if the viewport exceeds it. */
    fun clampToMap(
        map: WorldMap,
        tileSize: Float,
        viewport: ViewportSize
    ): WorldCamera {
        require(tileSize > 0f && tileSize.isFinite()) {
            "Tile size must be positive and finite."
        }
        val halfWorldWidth = viewport.width / (2f * zoom)
        val halfWorldHeight = viewport.height / (2f * zoom)
        val mapWidth = map.width * tileSize
        val mapHeight = map.height * tileSize
        val x = if (halfWorldWidth * 2f >= mapWidth) {
            mapWidth / 2f
        } else {
            position.x.coerceIn(halfWorldWidth, mapWidth - halfWorldWidth)
        }
        val y = if (halfWorldHeight * 2f >= mapHeight) {
            mapHeight / 2f
        } else {
            position.y.coerceIn(halfWorldHeight, mapHeight - halfWorldHeight)
        }
        return copy(position = WorldPoint(x, y))
    }
}
