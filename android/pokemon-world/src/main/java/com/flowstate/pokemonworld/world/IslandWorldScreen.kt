package com.flowstate.pokemonworld.world

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.max
import kotlin.math.sin

private const val LOGICAL_WIDTH = 240f
private const val LOGICAL_HEIGHT = 160f
private const val ISLAND_TILE_SIZE = 16f
private const val STARTING_ZOOM = 0.4f
private const val STARTING_CAMERA_Y_OFFSET_TILES = 8f

private val LOGICAL_VIEWPORT = ViewportSize(LOGICAL_WIDTH, LOGICAL_HEIGHT)

/**
 * Renders the world through a fixed 240x160 logical viewport, then scales it
 * by an integer factor. This preserves crisp handheld-style pixel edges while
 * the camera continues to pan and zoom across the larger island.
 */
@Composable
fun IslandWorldScreen(
    map: WorldMap = remember { IslandMapFactory.createStarterIsland() },
    modifier: Modifier = Modifier
) {
    val initialResident = remember(map) { WorldResidentFactory.createStarterResident(map) }
    var motion by remember(map) { mutableStateOf(ResidentMotionState(initialResident)) }
    var resourceNodes by remember(map) {
        mutableStateOf(IslandResourceFactory.createStarterNodes(map))
    }
    var inventory by remember(map) { mutableStateOf(ResourceInventory()) }
    var harvestNotice by remember(map) { mutableStateOf("Tap a tree, stone, or berry bush to gather") }
    var autoWalk by remember(map) { mutableStateOf(false) }
    val residentTileX by animateFloatAsState(
        targetValue = motion.resident.position.x.toFloat(),
        animationSpec = tween(durationMillis = 360),
        label = "resident-tile-x"
    )
    val residentTileY by animateFloatAsState(
        targetValue = motion.resident.position.y.toFloat(),
        animationSpec = tween(durationMillis = 360),
        label = "resident-tile-y"
    )

    LaunchedEffect(map, autoWalk) {
        while (autoWalk) {
            delay(1100L)
            motion = ResidentWanderer.advance(map, motion)
        }
    }

    val residentAnimation = rememberInfiniteTransition(label = "resident-idle")
    val bobPhase by residentAnimation.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1250),
            repeatMode = RepeatMode.Restart
        ),
        label = "resident-bob"
    )
    val residentBobOffset = sin(bobPhase) * 1.0f

    var camera by remember(map) {
        mutableStateOf(
            WorldCamera(
                position = WorldPoint(
                    map.width * ISLAND_TILE_SIZE / 2f,
                    (map.height / 2f - STARTING_CAMERA_Y_OFFSET_TILES) * ISLAND_TILE_SIZE
                ),
                zoom = STARTING_ZOOM
            )
        )
    }

    Box(
        modifier = modifier.fillMaxSize().background(Color(0xFF183F58))
    ) {
        Canvas(
            modifier = Modifier.fillMaxSize().pointerInput(map) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    val renderScale = floor(
                        min(size.width / LOGICAL_WIDTH, size.height / LOGICAL_HEIGHT)
                    ).coerceAtLeast(1f)
                    val offsetX = (size.width - LOGICAL_WIDTH * renderScale) / 2f
                    val offsetY = (size.height - LOGICAL_HEIGHT * renderScale) / 2f
                    val logicalAnchor = ScreenPoint(
                        (centroid.x - offsetX) / renderScale,
                        (centroid.y - offsetY) / renderScale
                    )
                    val zoomed = camera.zoomAt(
                        requestedZoom = camera.zoom * zoomChange,
                        anchor = logicalAnchor,
                        viewport = LOGICAL_VIEWPORT
                    )
                    camera = zoomed.panByScreenDelta(
                        pan.x / renderScale,
                        pan.y / renderScale
                    ).clampToMap(map, ISLAND_TILE_SIZE, LOGICAL_VIEWPORT)
                }
            }.pointerInput(map, camera) {
                detectTapGestures { tap ->
                    val renderScale = floor(
                        min(size.width / LOGICAL_WIDTH, size.height / LOGICAL_HEIGHT)
                    ).coerceAtLeast(1f)
                    val offsetX = (size.width - LOGICAL_WIDTH * renderScale) / 2f
                    val offsetY = (size.height - LOGICAL_HEIGHT * renderScale) / 2f
                    val logicalTap = ScreenPoint(
                        (tap.x - offsetX) / renderScale,
                        (tap.y - offsetY) / renderScale
                    )
                    if (logicalTap.x !in 0f..LOGICAL_WIDTH || logicalTap.y !in 0f..LOGICAL_HEIGHT) {
                        return@detectTapGestures
                    }
                    val tapRadius = max(7f, ISLAND_TILE_SIZE * camera.zoom * 0.7f)
                    val nearest = IslandResourceHitTest.findNodeAtScreenPoint(
                        nodes = resourceNodes,
                        point = logicalTap,
                        camera = camera,
                        viewport = LOGICAL_VIEWPORT,
                        tileSize = ISLAND_TILE_SIZE,
                        tapRadius = tapRadius
                    )
                    if (nearest == null) {
                        harvestNotice = "Tap a visible tree, stone, or berry bush"
                        return@detectTapGestures
                    }
                    val result = IslandResourceSystem.gather(map, nearest, inventory)
                    if (result == null) {
                        harvestNotice = "This ${nearest.resource.displayName} deposit is depleted"
                    } else {
                        resourceNodes = resourceNodes.map { node ->
                            if (node.id == nearest.id) result.node else node
                        }
                        inventory = result.inventory
                        harvestNotice = "+${result.gathered} ${nearest.resource.displayName}"
                    }
                }
            }
        ) {
            drawRect(Color(0xFF183F58))
            val renderScale = floor(
                min(size.width / LOGICAL_WIDTH, size.height / LOGICAL_HEIGHT)
            ).coerceAtLeast(1f)
            val offsetX = (size.width - LOGICAL_WIDTH * renderScale) / 2f
            val offsetY = (size.height - LOGICAL_HEIGHT * renderScale) / 2f

            withTransform({
                translate(left = offsetX, top = offsetY)
                scale(renderScale, renderScale, pivot = Offset.Zero)
            }) {
                drawRect(Color(0xFF78C7D1), size = androidx.compose.ui.geometry.Size(LOGICAL_WIDTH, LOGICAL_HEIGHT))

                val topLeft = camera.screenToWorld(ScreenPoint(0f, 0f), LOGICAL_VIEWPORT)
                val bottomRight = camera.screenToWorld(
                    ScreenPoint(LOGICAL_WIDTH, LOGICAL_HEIGHT),
                    LOGICAL_VIEWPORT
                )
                val firstX = floor(topLeft.x / ISLAND_TILE_SIZE).toInt().coerceAtLeast(0)
                val firstY = floor(topLeft.y / ISLAND_TILE_SIZE).toInt().coerceAtLeast(0)
                val lastX = ceil(bottomRight.x / ISLAND_TILE_SIZE).toInt().coerceAtMost(map.width)
                val lastY = ceil(bottomRight.y / ISLAND_TILE_SIZE).toInt().coerceAtMost(map.height)

                for (y in firstY until lastY) {
                    for (x in firstX until lastX) {
                        val terrain = map.terrainAt(TileCoordinate(x, y)) ?: continue
                        val tileTopLeft = camera.worldToScreen(
                            WorldPoint(x * ISLAND_TILE_SIZE, y * ISLAND_TILE_SIZE),
                            LOGICAL_VIEWPORT
                        )
                        val tileSize = ISLAND_TILE_SIZE * camera.zoom
                        drawPixelTerrainTile(
                            terrain = terrain,
                            x = tileTopLeft.x,
                            y = tileTopLeft.y,
                            tileSize = tileSize,
                            variation = ((x * 37 + y * 61) xor (x * y * 13)) and 7
                        )
                    }
                }

                resourceNodes.forEach { node ->
                    val nodeWorld = WorldPoint(
                        (node.position.x + 0.5f) * ISLAND_TILE_SIZE,
                        (node.position.y + 0.5f) * ISLAND_TILE_SIZE
                    )
                    val nodeScreen = camera.worldToScreen(nodeWorld, LOGICAL_VIEWPORT)
                    if (nodeScreen.x in -24f..(LOGICAL_WIDTH + 24f) &&
                        nodeScreen.y in -24f..(LOGICAL_HEIGHT + 24f)
                    ) {
                        drawResourceNode(node, Offset(nodeScreen.x, nodeScreen.y), camera.zoom)
                    }
                }

                val residentWorld = WorldPoint(
                    (residentTileX + 0.5f) * ISLAND_TILE_SIZE,
                    (residentTileY + 0.5f) * ISLAND_TILE_SIZE
                )
                val residentScreen = camera.worldToScreen(residentWorld, LOGICAL_VIEWPORT)
                if (residentScreen.x in -32f..(LOGICAL_WIDTH + 32f) &&
                    residentScreen.y in -36f..(LOGICAL_HEIGHT + 36f)
                ) {
                    drawStarterResident(
                        Offset(
                            residentScreen.x,
                            residentScreen.y + residentBobOffset * camera.zoom
                        ),
                        camera.zoom
                    )
                }

                drawRect(
                    color = Color(0x99507878),
                    topLeft = Offset.Zero,
                    size = androidx.compose.ui.geometry.Size(LOGICAL_WIDTH, LOGICAL_HEIGHT),
                    style = Stroke(width = 1f)
                )
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            shape = MaterialTheme.shapes.large,
            color = Color(0xEFFFFFFF),
            shadowElevation = 4.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                Text("Your Island", style = MaterialTheme.typography.titleMedium, color = Color(0xFF24483D))
                Text(
                    "128 × 128 world  •  240 × 160 view",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF55766A)
                )
                Text(
                    "Wood ${inventory.count(IslandResource.WOOD)}   Stone ${inventory.count(IslandResource.STONE)}   Berries ${inventory.count(IslandResource.BERRIES)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF55766A)
                )
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            shape = MaterialTheme.shapes.large,
            color = Color(0xEFFFFFFF),
            shadowElevation = 4.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text("Island resident", style = MaterialTheme.typography.labelSmall, color = Color(0xFF55766A))
                Text(motion.resident.species, style = MaterialTheme.typography.titleSmall, color = Color(0xFF24483D))
                Text(
                    "Tile ${motion.resident.position.x}, ${motion.resident.position.y}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF55766A)
                )
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
            shape = MaterialTheme.shapes.large,
            color = Color(0xF2FFFFFF),
            shadowElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = { motion = ResidentWanderer.advance(map, motion) }) {
                        Text("Move 1 tile")
                    }
                    Button(onClick = { autoWalk = !autoWalk }) {
                        Text(if (autoWalk) "Pause" else "Auto-walk")
                    }
                    Button(onClick = {
                        autoWalk = false
                        motion = ResidentMotionState(initialResident)
                    }) {
                        Text("Reset")
                    }
                }
                Text(
                    "$harvestNotice  •  ${(camera.zoom * 100).toInt()}% zoom",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF24483D)
                )
            }
        }
    }
}

/** Each 16x16 terrain tile is built from an 8x8 grid of chunky pixel clusters. */
private fun DrawScope.drawPixelTerrainTile(
    terrain: TerrainType,
    x: Float,
    y: Float,
    tileSize: Float,
    variation: Int
) {
    val base = terrainColor(terrain)
    drawRect(base, Offset(x, y), androidx.compose.ui.geometry.Size(tileSize + 0.1f, tileSize + 0.1f))
    val pattern = when (terrain) {
        TerrainType.GRASS -> listOf(
            "........", "..g.....", "........", ".....g..",
            "........", ".g......", "........", "......g."
        )
        TerrainType.FOREST -> listOf(
            "...fff..", "..fffff.", ".ffffff.", "..fffff.",
            "...fff..", "........", ".ff.....", "..f....."
        )
        TerrainType.SAND -> listOf(
            "........", "........", "...s....", "........",
            "......s.", "........", ".s......", "........"
        )
        TerrainType.ROCK -> listOf(
            "........", "...rr...", "..rrrr..", ".rrrrrr.",
            ".rrrrrr.", "..rrrr..", "...rr...", "........"
        )
        TerrainType.SHALLOW_WATER -> listOf(
            "........", "ww......", "........", "....ww..",
            "........", "..ww....", "........", "......ww"
        )
        TerrainType.DEEP_WATER -> listOf(
            "........", "........", "....d...", "........",
            "........", ".d......", "........", "......d."
        )
    }
    val palette = when (terrain) {
        TerrainType.GRASS -> mapOf('g' to Color(0xFF6DAD62))
        TerrainType.FOREST -> mapOf('f' to Color(0xFF276D4B))
        TerrainType.SAND -> mapOf('s' to Color(0xFFD8B978))
        TerrainType.ROCK -> mapOf('r' to Color(0xFF777F83))
        TerrainType.SHALLOW_WATER -> mapOf('w' to Color(0xFF9BE0DC))
        TerrainType.DEEP_WATER -> mapOf('d' to Color(0xFF3989A8))
    }
    val pixelSize = tileSize / 8f
    val rowOffset = variation % 4
    pattern.forEachIndexed { row, line ->
        line.forEachIndexed { column, symbol ->
            val color = palette[symbol] ?: return@forEachIndexed
            val shift = if (terrain == TerrainType.SAND && row % 2 == 0) rowOffset else 0
            drawRect(
                color = color,
                topLeft = Offset(x + ((column + shift) % 8) * pixelSize, y + row * pixelSize),
                size = androidx.compose.ui.geometry.Size(pixelSize, pixelSize)
            )
        }
    }
}

/** Temporary pixel-styled placeholder; proper animated Pokémon sprites come later. */
private fun DrawScope.drawStarterResident(center: Offset, scale: Float) {
    fun p(x: Float, y: Float) = Offset(center.x + x * scale, center.y + y * scale)
    fun r(x: Float, y: Float, w: Float, h: Float, color: Color) {
        drawRect(color, p(x, y), androidx.compose.ui.geometry.Size(w * scale, h * scale))
    }
    val outline = Color(0xFF8B5B24)
    val yellow = Color(0xFFFFD84D)
    drawRect(Color(0x550F463C), p(-9f, 8f), androidx.compose.ui.geometry.Size(18f * scale, 3f * scale))
    r(-8f, -14f, 4f, 12f, outline)
    r(4f, -14f, 4f, 12f, outline)
    r(-7f, -13f, 2f, 9f, yellow)
    r(5f, -13f, 2f, 9f, yellow)
    r(5f, -15f, 3f, 4f, Color(0xFF4A342A))
    r(-8f, -3f, 16f, 11f, outline)
    r(-7f, -2f, 14f, 9f, yellow)
    r(-4f, 0f, 3f, 2f, Color(0xFFFFEA8A))
    r(-7f, 7f, 5f, 3f, outline)
    r(2f, 7f, 5f, 3f, outline)
    r(-8f, 0f, 3f, 3f, Color(0xFFE85B58))
    r(5f, 0f, 3f, 3f, Color(0xFFE85B58))
    r(-4f, -1f, 1f, 2f, Color(0xFF302D2B))
    r(3f, -1f, 1f, 2f, Color(0xFF302D2B))
    r(7f, 3f, 5f, 3f, outline)
    r(10f, 1f, 4f, 4f, Color(0xFFFFC94A))
}

/** Small pixel-art deposits; each sprite visibly changes as its stock runs down. */
private fun DrawScope.drawResourceNode(node: ResourceNode, center: Offset, scale: Float) {
    fun pixel(x: Float, y: Float, width: Float, height: Float, color: Color) {
        drawRect(
            color = color,
            topLeft = Offset(center.x + x * scale, center.y + y * scale),
            size = androidx.compose.ui.geometry.Size(width * scale, height * scale)
        )
    }

    pixel(-7f, 5f, 14f, 2f, Color(0x55304B38))
    when (node.resource) {
        IslandResource.WOOD -> {
            if (node.isDepleted || node.remaining == 1) {
                pixel(-4f, 1f, 8f, 4f, Color(0xFF79563A))
                pixel(-2f, 1f, 4f, 2f, Color(0xFFB88B55))
                if (node.isDepleted) pixel(2f, -1f, 3f, 2f, Color(0xFF987144))
            } else {
                val canopy = if (node.remaining == 2) Color(0xFF4E9856) else Color(0xFF347C4C)
                pixel(-2f, -3f, 4f, 8f, Color(0xFF79563A))
                pixel(-5f, -6f, 10f, 7f, canopy)
                pixel(-3f, -9f, 6f, 4f, if (node.remaining == node.capacity) Color(0xFF65AD5B) else canopy)
                pixel(-7f, -3f, 4f, 4f, canopy)
                pixel(3f, -4f, 4f, 5f, canopy)
                pixel(-4f, -6f, 2f, 2f, Color(0xFF8CC96A))
            }
        }
        IslandResource.STONE -> {
            val color = if (node.isDepleted) Color(0xFF696F72) else Color(0xFF858E8C)
            if (node.remaining >= 2) pixel(-6f, -3f, 8f, 8f, color)
            if (node.remaining >= 3) pixel(0f, -6f, 7f, 9f, Color(0xFF9CA5A0))
            if (node.remaining >= 1) pixel(4f, 0f, 4f, 5f, color)
            if (!node.isDepleted) {
                pixel(-4f, -2f, 3f, 2f, Color(0xFFC5C9B9))
                pixel(2f, -5f, 2f, 2f, Color(0xFFD5D6C1))
            } else {
                pixel(-1f, -1f, 2f, 4f, Color(0xFF4D5557))
            }
        }
        IslandResource.BERRIES -> {
            val leaves = if (node.isDepleted) Color(0xFF668A4C) else Color(0xFF4E934F)
            pixel(-6f, -1f, 12f, 6f, leaves)
            pixel(-4f, -4f, 8f, 5f, if (node.isDepleted) Color(0xFF799257) else Color(0xFF66A958))
            pixel(-2f, -6f, 4f, 3f, leaves)
            pixel(-2f, 4f, 2f, 3f, Color(0xFF6A573A))
            val berrySpots = listOf(Offset(-4f, -2f), Offset(1f, -4f), Offset(4f, 0f), Offset(0f, 1f))
            berrySpots.take(minOf(node.remaining, berrySpots.size)).forEach { spot ->
                pixel(spot.x, spot.y, 2f, 2f, Color(0xFFCC5262))
                pixel(spot.x, spot.y, 1f, 1f, Color(0xFFFFA16C))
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
