package com.flowstate.pokemonworld.world

import org.junit.Assert.assertEquals
import org.junit.Test

class WorldCameraTest {
    private val viewport = ViewportSize(800f, 600f)

    @Test
    fun worldAndScreenTransformsAreInverses() {
        val camera = WorldCamera(WorldPoint(500f, 320f), zoom = 1.75f)
        val world = WorldPoint(120f, 900f)

        val screen = camera.worldToScreen(world, viewport)
        val restored = camera.screenToWorld(screen, viewport)

        assertEquals(world.x, restored.x, 0.001f)
        assertEquals(world.y, restored.y, 0.001f)
    }

    @Test
    fun panningUsesScreenDeltaScaledByZoom() {
        val camera = WorldCamera(WorldPoint(400f, 300f), zoom = 2f)
        val moved = camera.panByScreenDelta(40f, -20f)

        assertEquals(380f, moved.position.x, 0.001f)
        assertEquals(310f, moved.position.y, 0.001f)
    }

    @Test
    fun zoomAtKeepsAnchorWorldPositionStable() {
        val camera = WorldCamera(WorldPoint(400f, 300f), zoom = 1f)
        val anchor = ScreenPoint(180f, 210f)
        val before = camera.screenToWorld(anchor, viewport)
        val afterCamera = camera.zoomAt(2.25f, anchor, viewport)
        val after = afterCamera.screenToWorld(anchor, viewport)

        assertEquals(before.x, after.x, 0.001f)
        assertEquals(before.y, after.y, 0.001f)
    }

    @Test
    fun zoomIsClampedToSupportedRange() {
        val camera = WorldCamera(WorldPoint(400f, 300f))
        assertEquals(WorldCamera.MIN_ZOOM, camera.zoomAt(0.01f, ScreenPoint(0f, 0f), viewport).zoom)
        assertEquals(WorldCamera.MAX_ZOOM, camera.zoomAt(9f, ScreenPoint(0f, 0f), viewport).zoom)
    }

    @Test
    fun cameraClampsToMapAndCentersWhenViewportIsLargerThanMap() {
        val map = WorldMap(20, 20, List(400) { TerrainType.GRASS })
        val camera = WorldCamera(WorldPoint(-500f, 9000f))
        val clamped = camera.clampToMap(map, tileSize = 32f, viewport = viewport)

        assertEquals(320f, clamped.position.x, 0.001f)
        assertEquals(340f, clamped.position.y, 0.001f)
    }
}
