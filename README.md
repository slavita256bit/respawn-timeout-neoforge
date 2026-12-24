# Respawn Timeout (NeoForge)

A progressive respawn timeout system for NeoForge Minecraft servers. Players face increasingly longer respawn timeouts with each death.

**Server-only**: clients do NOT need this mod installed to connect. All logic runs on the server and only vanilla packets are sent.

## Features

- **Progressive timeout tiers** (default): first 3 deaths are free, then:
  - Death 4: 1 minute
  - Death 5: 5 minutes
  - Death 6+: capped at 5 minutes (the hard cap)
- **Hard cap on any timeout**: `maxTimeoutSeconds` (default 300 = 5 minutes) clamps every timeout, including tiers
- **Everything editable in-game via commands** — changes apply instantly and are saved to the config file automatically; no file editing needed
- **Daily death count reduction** (default: -1 death per day)
- **Frozen spectator** at the death location with a **live tab-list countdown**
- **English and Russian** translations, with English fallback text for clients that don't have the mod

## Configuration

The config file is located at `config/respawntimeout-server.toml` after first run. You normally never need to edit it — use the in-game commands below. Manual edits are picked up automatically by NeoForge's config file watcher.

```toml
[general]
    enabled = true
    freeDeaths = 3
    dailyReductionEnabled = true
    dailyReductionAmount = 1

[tiers]
    timeoutTiers = [
        "4:60",
        "5:300"
    ]

[fallback]
    # Hard cap on ANY timeout, including tiers (default: 5 minutes)
    maxTimeoutSeconds = 300
    # Additional seconds per death beyond the last tier (default: 1 minute)
    timeoutIncrementSeconds = 60
```

## Commands

All admin commands require permission level 2 (op). Every `/respawntimeout` command is also available as `/rt`.

### Player management

| Command | Description |
|---------|-------------|
| `/respawntimeout get [player]` | Show death count and timeout status |
| `/respawntimeout set <player> <deaths>` | Set a player's death count |
| `/respawntimeout add <player> [amount]` | Add deaths to a player |
| `/respawntimeout reduce <player> [amount]` | Reduce a player's death count |
| `/respawntimeout reset <player>` | Reset all data for a player |
| `/respawntimeout clear <player>` | Clear active timeout for a player |
| `/respawntimeout respawn <player>` | Force respawn a timed-out player |

### Configuration (instant + saved automatically)

| Command | Description |
|---------|-------------|
| `/respawntimeout tier <death> <seconds>` | Add/update a timeout tier (e.g. `tier 6 120`) |
| `/respawntimeout removetier <death>` | Remove a timeout tier |
| `/respawntimeout free <count>` | Number of initial deaths with no timeout |
| `/respawntimeout max <seconds>` | Hard cap on any timeout; also regenerates the tier progression as a linear ramp that reaches the cap exactly at death #10 (fine-tune single tiers afterwards with `tier`/`removetier`) |
| `/respawntimeout increment <seconds>` | Seconds added per death beyond the last tier |
| `/respawntimeout daily <amount>` | Daily death-count reduction (0 = off) |
| `/respawntimeout toggle` | Enable/disable the mod (disabling releases all frozen players) |
| `/respawntimeout tiers` | List all tiers + the current cap |
| `/respawntimeout settings` | Show all current values |
| `/rt` (bare) | Show your own stats — no permission required |

## How It Works

1. When a player dies, their death count is incremented
2. The timeout for that death count is calculated from the configured tiers, clamped to the hard cap
3. If a timeout applies, the player respawns in **spectator mode, frozen at their death location** (one block above where they died) — they can look around but cannot move
4. A **live countdown is shown in the tab list** next to the frozen player's name (visible to everyone), refreshed every second
5. A server tick handler derives frozen state from persisted data every tick (self-healing) and snaps frozen players back to their death spot if they drift
6. When a timeout expires, the player is restored to their previous game mode and teleported to their spawn point
7. Daily reduction (if enabled) reduces all players' death counts once per day
8. Death location, remaining time, and previous game mode persist across relogs and server restarts

## Reliability (restarts & crashes)

- All state lives in the world's `SavedData` (`data/respawntimeout_data.dat`) and uses absolute timestamps, so timeouts keep counting correctly across restarts — time spent offline counts toward the timeout
- After every timeout-related change (death, expiration, admin command), the mod forces an immediate disk save via `DimensionDataStorage.save()`, so a crash loses at most the current tick instead of up to 5 minutes of auto-save progress
- On server start, active timeouts are recovered from disk and logged
- On login, a still-active timeout re-freezes the player at their death spot; a timeout that expired while offline releases the player **at the spawn point** (same as online expiry) and restores their previous game mode (even if they were persisted in spectator when the server went down)
- The tab-list countdown uses `ServerPlayer.refreshTabListName()`, which re-fires the name event every second (vanilla caches the tab name per entity, so manual packets would show a stale time)
- On every login, all online timed-out players' tab names are recomputed from persisted data and re-broadcast, so after a restart or reconnect every client sees fresh countdowns

## Server-only / client compatibility

- NeoForge 21.x negotiates only **network channels** during connection — there is no mod-list exchange, so clients are never rejected for missing this mod
- The mod registers **no custom payload handlers** and sends only **vanilla packets** (chat, player info, teleport, game mode)
- Player-facing messages use `translatableWithFallback`: clients with the mod installed see localized text (English/Russian), clients without it see readable English instead of raw translation keys
- Command tab-completion works for all clients — the server sends the command tree during login

## Building

```bash
export JAVA_HOME=/path/to/jdk21
./gradlew build
```

The compiled JAR will be in `build/libs/`.

## Requirements

- Minecraft 1.21.1
- NeoForge 21.1.x (server side only)
- Java 21

## License

MIT
