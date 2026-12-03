# Pokémon World module

This is the isolated native Android library module for the Pokémon World 2D island-builder game.

## Current status

- Registered as the Gradle project `:pokemon-world`.
- Uses its own namespace: `com.flowstate.pokemonworld`.
- Targets the same Android SDK, minimum Android version, Java version, Kotlin version, and Compose BOM as FlowState.
- It is intentionally **not yet a runtime dependency of `:app`**. Creating and compiling this module must not change FlowState navigation, application startup, databases, user settings, or existing Pokémon companion behavior.
- The prototype screen now draws deterministic wood, stone, and berry deposits on compatible island tiles. Tap a deposit to gather one unit; the HUD shows inventory counts and depleted deposits change appearance.
- Deposit hit testing uses the camera transform, so taps continue to target the same world object after panning and zooming. Starter deposits are spaced apart and placed near the opening camera view.
- Resource inventories and depletion are currently held for the life of the screen only. Versioned persistence is a later milestone.

## Planned internal boundaries

As features are implemented, keep the game separated into these areas:

- **domain** — island rules, residents, jobs, resources, crafting recipes, upgrades, and progression; no Android UI dependencies.
- **data** — versioned world saves, repositories, offline-production timestamps, and safe migrations.
- **simulation** — deterministic resource production and world-time calculations, independent of rendering.
- **rendering** — 2D camera, map layers, sprites, animation, placement, and touch input.
- **ui** — menus and management screens surrounding the playable world.

The first playable milestone should be a small, self-contained island prototype. Do not add every planned gameplay system at once.

## Architecture constraints

- The game owns its world save data; it must not reuse or modify FlowState's assignment, notes, schedule, or companion-preference storage.
- Offline production must be calculated from persisted timestamps when the world is reopened, not by keeping a background process alive.
- Resource calculations must be bounded and deterministic so clock changes, long absences, and repeated app launches cannot create unbounded rewards.
- Rendering must be isolated from simulation and persistence so performance can be optimized without rewriting game rules.
- The module must not request permissions, add app navigation, or change the APK's package ID merely by existing.
- Connect it to FlowState only in a later, separately tested integration task.

## Current resource interaction

- Wood appears as a small tree, stone as a rock cluster, and berries as a bush with visible fruit.
- Tap the object to collect one unit. The count appears in the island panel; repeated taps reduce the object's size or contents until it reaches its depleted appearance.
- Pan to explore and pinch to zoom as before. At close zoom, deposits use camera-aware screen hit testing.
- JVM tests cover deposit placement near the initial view, terrain compatibility, depletion and inventory rules, and hit testing after camera movement.
