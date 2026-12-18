# Development


## Table of Contents

- [Project Structure](#project-structure)
- [Architecture Overview](#architecture-overview)
- [Key Classes](#key-classes)
- [Mixins](#mixins)
- [Networking](#networking)
- [Data Persistence](#data-persistence)
- [Configuration](#configuration)
- [Building](#building)
- [Development](#development)
- [26.3 API Notes](#263-api-notes)
- [Contributing](#contributing)
- [License](#license)

---

## Project Structure

src/
├── main/
│ ├── java/osaidii/eternalpotions/
│ │ ├── EternalPotions.java — main entrypoint, events, commands
│ │ ├── EternalState.java — SavedData for King thrones + activity log
│ │ ├── BrewingStandAccess.java — duck interface for brewTime + fuel
│ │ ├── BrewWaypoints.java — live brew tracker + waypoint registry
│ │ ├── BrewWaypointTransmitter.java — one waypoint transmitter per brew
│ │ ├── effect/
│ │ │ └── EternalEffects.java — four custom MobEffect registrations
│ │ ├── item/
│ │ │ ├── ModItems.java — item registration
│ │ │ └── EternalPotionItem.java — drink logic, effect selection
│ │ ├── network/
│ │ │ ├── EternalNetworking.java — payload registration + receivers
│ │ │ ├── ConfigPresencePayload.java — S2C config-phase presence probe
│ │ │ ├── ClientVersionPayload.java — C2S play-phase version report
│ │ │ ├── KingsDataPayload.java — S2C King data packet
│ │ │ └── BrewTimerPayload.java — S2C brew timer packet
│ │ └── mixin/
│ │ ├── BrewingStandMixin.java — brew timer + GUI lock (2 classes)
│ │ ├── EternalResistanceMixin.java
│ │ ├── LocatorBarGateMixin.java — forces the locator bar on for every player
│ │ ├── MilkPreserveMixin.java
│ │ ├── TotemSaveMixin.java
│ │ ├── VanillaEffectBlockMixin.java
│ │ └── VanillaEffectNerfMixin.java — halves vanilla Speed / Strength / Regen / Resistance
│ └── resources/
│ ├── fabric.mod.json
│ ├── eternal-potions.mixins.json
│ ├── assets/eternal-potions/ — lang, models, textures, particles
│ └── data/eternal-potions/ — recipes
└── client/
├── java/osaidii/eternalpotions/
│ ├── client/
│ │ ├── EternalPotionsClient.java — client entrypoint, /kings, version report
│ │ ├── KingsScreen.java — leaderboard GUI
│ │ ├── EternalPotionTooltip.java — rainbow tooltip
│ │ └── BrewTimerClientCache.java — client-side timer cache keyed by waypoint UUID
│ └── mixin/
│ └── LocatorBarTimerMixin.java — draws the brew timer above each waypoint sprite
└── resources/
└── eternal-potions.client.mixins.json — client-only mixin config

---

## Architecture Overview

The mod is split into **main** (server + common) and **client** source sets via Loom's `splitEnvironmentSourceSets()`. The server-side code owns all game logic; the client only handles rendering and the `/kings` command.

**Seven core systems:**

1. **Effect system** — four custom `MobEffect` subclasses registered to `BuiltInRegistries.MOB_EFFECT`. Each effect uses attribute modifiers (`addAttributeModifiers` / `removeAttributeModifiers`) or tick-based logic (`shouldApplyEffectTickThisTick` + `applyEffectTick`). Two mixins handle the parts that can't be expressed through the effect API: `EternalResistanceMixin` for damage reduction, and `VanillaEffectNerfMixin` for halving the vanilla equivalents.

2. **King system** — a `SavedData` instance stored on the overworld's `DataStorage`, keyed by `eternal-potions:kings`. Tracks a UUID + display name per effect. The server broadcasts a `KingsDataPayload` to all clients on every change.

3. **Brewing system** — a mixin on `BrewingStandBlockEntity` intercepts `serverTick`, detects Eternal Shard in slot 3, and overrides the 400-tick vanilla brew with a 12000-tick (10-minute) brew. Slot centering consolidates potions to slot 1 and locks the GUI via a second mixin on `AbstractContainerMenu.clicked`.

4. **Waypoint system** — `BrewWaypoints` tracks every active brew by `GlobalPos`. Each brew registers a `BrewWaypointTransmitter` with the server's `ServerWaypointManager`, so it appears on the client's locator bar. Each transmitter has a deterministic UUID derived from its dimension and block position. Transmitters are untracked when the brew ends or the stand is destroyed. `LocatorBarGateMixin` forces `ServerWaypointManager.isLocatorBarEnabledFor` to always return true, so the bar is visible to all players without a recovery compass.

5. **Timer display system** — the server broadcasts `BrewTimerPayload` once per second, carrying `(UUID, ticksLeft)` pairs. The client caches them in `BrewTimerClientCache`. A client-side mixin on `LocatorBar.lambda$extractRenderState$1` draws the timer text above each waypoint sprite at the same screen coordinates vanilla uses. The timer is skipped if the sprite would fall outside the bar's visible width.

6. **Version gate system** — the server sends `ConfigPresencePayload` during the config phase. Clients that can't receive it are kicked with a Modrinth download link. Clients that can receive it go on to send `ClientVersionPayload` during the play phase. If the versions don't match, the server disconnects them with a message telling them exactly which version to install. Disconnecting in the play phase produces a clean "Disconnected" screen on the client, unlike config-phase disconnects which display as raw socket errors.

7. **Activity log system** — `EternalState` stores a bounded list of `LogEntry` records (timestamp + message), capped at 200. Every effect grant/downgrade/remove, king crown/dethrone, and death is recorded. OPs read it with `/eternal log activity` and clear it with `/eternal log activity clear`. `/eternal log current [player]` shows a player's current eternal effects. The log persists across restarts via the same `EternalState` codec as the kings.

---

## Key Classes

### `EternalPotions`

The `ModInitializer`. Registers:
- Effects, items, particles.
- `CreativeModeTabEvents` for creative tab entries.
- `ServerConfigurationConnectionEvents.BEFORE_CONFIGURE` — kicks clients without the mod.
- `ServerPlayConnectionEvents.JOIN` — refreshes King names, sends the welcome message on first join, sends the current brew timers.
- `ServerLivingEntityEvents.AFTER_DEATH` — logs the death, dethrones, removes effects, drops shard.
- `ServerTickEvents.END_SERVER_TICK` — welcome queue, particles, ghost-king cleanup, brew waypoint tick, `broadcastKings` and `broadcastBrewTimers` every 20 ticks.
- `PlayerBlockBreakEvents.BEFORE` — prevents breaking a brewing stand mid-brew.
- The `/eternal` command tree via `CommandRegistrationCallback`.

Public static helpers:
- `eternalInstance(Holder<MobEffect>, int amplifier)` — builds the standard infinite-duration effect instance.
- `effectName(Holder<MobEffect>)` — translatable effect name component.
- `getModVersion()` — reads the version string from Fabric Loader.
- `getState(MinecraftServer)` — fetches or creates the `EternalState` SavedData.
- `broadcastKings(MinecraftServer)` — sends the King list to all players.
- `broadcastBrewTimers(MinecraftServer)` — sends the active brew timers to all players.
- `checkThrones(MinecraftServer, EternalState)` — announces when all four thrones are filled.
- `parseEffect(String)` — command argument → effect holder.

Private static state:
- `WELCOME_QUEUES` — tracks which players are mid-welcome-message and which page is next.
- `STAND_START_RETRY` — remembers the last position each OP tried to `/eternal stand start` in an unloaded chunk, so a second attempt at the same spot force-loads instead of failing again.

Private static helpers:
- `logName(Holder<MobEffect>)` — strips the `eternal_` prefix from an effect's path for readable log messages.
- `showEternalEffects(CommandSourceStack, ServerPlayer)` — renders the current-effect list for `/eternal log current`.
- `showActivityLog(CommandSourceStack, int)` — renders the last N log entries with timestamps for `/eternal log activity`.
- `clearActivityLog(CommandSourceStack)` — wipes the log and marks the state dirty.

### `EternalState`

Extends `SavedData`. Holds:
- `Map<String, UUID> kings` — throne holder UUID per effect.
- `Map<String, String> kingNames` — cached display name per effect.
- `List<String> welcomedPlayers` — first-join message tracking.
- `boolean allThronesAnnounced` — persists the "all four thrones" announcement across restarts.
- `List<LogEntry> activityLog` — the activity log, bounded to `MAX_LOG_ENTRIES` (200).
- Nested record `LogEntry(long timestamp, String message)` with its own codec (fields `"t"` and `"m"`).

Codec is a `RecordCodecBuilder` — the `activityLog` field is `optionalFieldOf("activityLog", List.of())`, so old saves without it load cleanly.

Key methods:
- `crownKing(effectId, uuid, name)` / `removeKing(effectId)` — throne mutations.
- `isSlotEmpty(effectId)` — throne availability check.
- `addLog(String message)` — appends a timestamped entry, trims to `MAX_LOG_ENTRIES`.
- `hasBeenWelcomed(uuid)` / `markWelcomed(uuid)` — first-join message tracking.
- `setAllThronesAnnounced(boolean)` — persists the announcement flag across restarts.

### `EternalEffects`

Static initializer with four `Holder<MobEffect>` fields. Each effect is a private static nested class. Registered by name to `BuiltInRegistries.MOB_EFFECT` with IDs like `eternal-potions:eternal_speed`.

Values:
- Eternal Speed: +15% / +25% / +40% movement (custom — lower than vanilla at level I to keep FOV sane)
- Eternal Strength: +3 / +6 / +9 attack damage
- Eternal Regeneration: heal every 50 / 25 / 12 ticks
- Eternal Resistance: 20% / 40% / 60% reduction

`EternalRegenerationEffect` **must** override `shouldApplyEffectTickThisTick(int duration, int amplifier)` — the default returns `false`, and `applyEffectTick` is only invoked when the gate returns `true`. For infinite-duration effects, `duration` is `entity.tickCount`, so `duration % interval == 0` fires at the right cadence.

### `EternalPotionItem`

Overrides `use`, `onUseTick`, `finishUsingItem`, `getUseAnimation`, `getUseDuration`. `onUseTick` plays the drinking sound every 8 ticks. `finishUsingItem` picks a random eligible effect from `BIG_FOUR`, applies it, and crowns the player if the new amplifier is 2.

### `BrewWaypoints` and `BrewWaypointTransmitter`

`BrewWaypoints` is a static registry keyed by `GlobalPos`. It holds two maps — one for the live tick count of each active brew, one for the waypoint transmitter. `startBrew` is a no-op if the position is already tracked. `tick` is called from the server tick loop for each level, pruning any transmitter whose brew has finished.

`BrewWaypointTransmitter` implements `WaypointTransmitter`. Its `isTransmittingWaypoint()` asks `BrewWaypoints` whether its position still has an active brew. `waypointIcon()` uses `WaypointStyleAssets.DEFAULT`.

The transmitter holds a **deterministic UUID**, computed from `dimension + block position` via `UUID.nameUUIDFromBytes`. This UUID is what ties the waypoint packet on the client to the timer value in `BrewTimerPayload`. Both sides derive the same UUID without needing to send it separately.

`makeWaypointConnectionWith(ServerPlayer)` returns an anonymous `BlockConnection` whose `connect()` sends `ClientboundTrackedWaypointPacket.addWaypointPosition(id, icon, pos)` to the receiving player, and whose `disconnect()` sends `removeWaypoint(id)`. This is how the waypoint actually reaches the client.

### `BrewTimerPayload`

`CustomPacketPayload` record carrying a `List<Entry>`, where each `Entry` is `(UUID id, int ticksLeft)`. Registered S2C. Broadcast once per second from `EternalPotions.broadcastBrewTimers`. Received on the client in `EternalPotionsClient` and stored in `BrewTimerClientCache`.

The UUID in each entry is the same deterministic UUID the transmitter computes. That's how the client-side mixin matches a drawing waypoint to its timer.

### `BrewTimerClientCache`

Client-only static cache. `update(List<Entry>)` replaces the whole map. `get(TrackedWaypoint)` extracts the UUID from the waypoint's `Either<UUID, String>` identifier and looks up the timer. `clear()` resets on disconnect.

### `ConfigPresencePayload`

Empty `CustomPacketPayload` record. Registered S2C in the **configuration phase**. Its only purpose is to exist — the server checks `ServerConfigurationNetworking.canSend(handler, ConfigPresencePayload.TYPE)` to determine if the connecting client has the mod. Clients without the mod can't receive it, so they're kicked with a Modrinth download link before any vanilla registry sync error can appear.

### `ClientVersionPayload`

`CustomPacketPayload` record carrying the client's mod version string. Registered C2S in the **play phase**. Sent by the client on `ClientPlayConnectionEvents.JOIN`. The server's receiver compares it against `EternalPotions.getModVersion()` and disconnects on mismatch.

The reason this runs in the play phase rather than the config phase is UX: config-phase disconnects display as raw "Internal Exception" errors on the client, while play-phase disconnects display the actual message on a proper Disconnected screen.

### `KingsDataPayload`

`CustomPacketPayload` record. Stream codec writes a varint size, then for each entry a UTF string for effect ID and King name. Uses `RegistryFriendlyByteBuf`.

### `BrewingStandAccess`

Duck interface implemented by `BrewingStandMixin` to expose private fields of `BrewingStandBlockEntity` without reflective access.

```java
public interface BrewingStandAccess {
    int eternalPotions$getBrewTime();
    void eternalPotions$setBrewTime(int value);
    void eternalPotions$setFuel(int value);
}
│ └── LocatorBarTimerMixin.java — draws the brew timer above each waypoint sprite
└── resources/
└── eternal-potions.client.mixins.json — client-only mixin config
