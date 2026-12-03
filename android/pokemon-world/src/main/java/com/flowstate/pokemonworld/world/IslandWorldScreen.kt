package com.flowstate.pokemonworld.world

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor

private const val ISLAND_TILE_SIZE = 32f

/**
 * First playable-world rendering milestone: a scrollable, pinch-zoomable
 * top-down island. It deliberately owns no save data or game simulation.
 */
@Composable
fun IslandWorldScreen(
    map: WorldMap = remember { IslandMapFactory.createStarterIsland() },
    modifier: Modifier = Modifier
) {
    var viewport by remember { mutableStateOf(ViewportSize(0f, 0f)) }
    var camera by remember(map) {
        mutableStateOf(
            WorldCamera(
                position = WorldPoint(
                    map.width * ISLAND_TILE_SIZE / 2f,
                    map.height * ISLAND_TILE_SIZE / 2f
                )
            )
        )
    }

    Box(
        modifier = modifier.fillMaxSize()
            .background(Color(0xFF78C7D1))
            .onSizeChanged { size: IntSize ->
                viewport = ViewportSize(size.width.toFloat(), size.height.toFloat())
                camera = camera.clampToMap(map, ISLAND_TILE_SIZE, viewport)
            }
    ) {
        Canvas(
            modifier = Modifier.fillMaxSize().pointerInput(map) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    val currentViewport = viewport
                    if (currentViewport.width > 0f && currentViewport.height > 0f) {
                        val zoomed = camera.zoomAt(
                            requestedZoom = camera.zoom * zoomChange,
                            anchor = ScreenPoint(centroid.x, centroid.y),
                            viewport = currentViewport
                        )
                        camera = zoomed.panByScreenDelta(pan.x, pan.y)
                            .clampToMap(map, ISLAND_TILE_SIZE, currentViewport)
                    }
                }
            }
        ) {
            drawRect(Color(0xFF78C7D1))
            if (viewport.width <= 0f || viewport.height <= 0f) return@Canvas

            val topLeft = camera.screenToWorld(ScreenPoint(0f, 0f), viewport)
            val bottomRight = camera.screenToWorld(
                ScreenPoint(size.width, size.height), viewport
            )
            val firstX = floor(topLeft.x / ISLAND_TILE_SIZE).toInt().coerceAtLeast(0)
            val firstY = floor(topLeft.y / ISLAND_TILE_SIZE).toInt().coerceAtLeast(0)
            val lastX = ceil(bottomRight.x / ISLAND_TILE_SIZE).toInt().coerceAtMost(map.width)
            val lastY = ceil(bottomRight.y / ISLAND_TILE_SIZE).toInt().coerceAtMost(map.height)

            for (y in firstY until lastY) {
                for (x in firstX until lastX) {
                    val terrain = map.terrainAt(TileCoordinate(x, y)) ?: continue
                    val tileTopLeft = camera.worldToScreen(
                        WorldPoint(x * ISLAND_TILE_SIZE, y * ISLAND_TILE_SIZE), viewport
                    )
                    val tileBottomRight = camera.worldToScreen(
                        WorldPoint((x + 1) * ISLAND_TILE_SIZE, (y + 1) * ISLAND_TILE_SIZE),
                        viewport
                    )
                    val left = tileTopLeft.x
                    val top = tileTopLeft.y
                    val tileWidth = tileBottomRight.x - left
                    val tileHeight = tileBottomRight.y - top

                    drawRect(
                        color = terrainColor(terrain),
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(tileWidth + 0.5f, tileHeight + 0.5f)
                    )

                    val variation = ((x * 37 + y * 61) xor (x * y * 13)) and 7
                    when (terrain) {
                        TerrainType.GRASS, TerrainType.FOREST -> {
                            if (variation < 3) drawCircle(
                                color = if (terrain == TerrainType.GRASS) Color(0xFF6DAD62)
                                else Color(0xFF276D4B),
                                radius = (1.2f + variation * 0.25f) * camera.zoom,
                                center = Offset(
                                    left + tileWidth * (0.25f + variation * 0.06f),
                                    top + tileHeight * (0.35f + variation * 0.04f)
                                )
                            )
                        }
                        TerrainType.SAND -> if (variation == 1 || variation == 5) {
                            drawCircle(
                                color = Color(0xFFD8B978),
                                radius = 1.1f * camera.zoom,
                                center = Offset(left + tileWidth * 0.68f, top + tileHeight * 0.62f)
                            )
                        }
                        TerrainType.ROCK -> {
                            drawCircle(
                                color = Color(0xFF777F83),
                                radius = tileWidth * 0.22f,
                                center = Offset(left + tileWidth * 0.5f, top + tileHeight * 0.5f)
                            )
                            drawCircle(
                                color = Color(0xFFADB4B4),
                                radius = tileWidth * 0.09f,
                                center = Offset(left + tileWidth * 0.43f, top + tileHeight * 0.39f)
                            )
                        }
                        TerrainType.SHALLOW_WATER -> if (variation == 2 || variation == 6) {
                            drawLine(
                                color = Color(0x667FE0DF),
                                start = Offset(left + tileWidth * 0.2f, top + tileHeight * 0.55f),
                                end = Offset(left + tileWidth * 0.72f, top + tileHeight * 0.55f),
                                strokeWidth = 1.2f * camera.zoom
                            )
                        }
                        TerrainType.DEEP_WATER -> Unit
                    }
                }
            }

            drawRect(
                color = Color(0x55345F59),
                topLeft = Offset.Zero,
                size = size,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
            shape = MaterialTheme.shapes.large,
            color = Color(0xEFFFFFFF),
            shadowElevation = 4.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("Your Island", style = MaterialTheme.typography.titleMedium, color = Color(0xFF24483D))
                Text(
                    "Starter island  •  ${map.width} × ${map.height}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF55766A)
                )
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            shape = CircleShape,
            color = Color(0xEFFFFFFF),
            shadowElevation = 3.dp
        ) {
            Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    "Drag to move  •  Pinch to zoom  •  ${(camera.zoom * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF24483D)
                )
            }
        }
    }
}

private fun terrainColor(terrain: TerrainType): Color = when (terrain) {
    TerrainType.DEEP_WATER -> Color(0xFF4A9DB8)
    TerrainType.SHALLOW_WATER -> Color(0xFF70C5CF)
    TerrainType.SAND -> Color(0xFFE8D19A)
    TerrainType.GRASS -> Color(0xFF83C878)
    TerrainType.FOREST -> Color(0xFF397D57)
    TerrainType.ROCK -> Color(0xFF929B9A)
}
