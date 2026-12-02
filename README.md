# IntegratedRpgSystem (Velocity proxy side)

IntegratedRpgSystem is the plugin that runs my multi-server Minecraft RPG network. The network is set up like floors in a tower: each server is a floor, and players move between floors, minigames and hubs while keeping their place in the game. This repo is the **proxy side**, the part that runs on Velocity and decides where players go.

**Portfolio page:** [gregguu.github.io/projects/integrated-rpg-system](https://gregguu.github.io/projects/integrated-rpg-system/)

## Why I built it

A normal proxy just connects players to servers. For an RPG spread over several servers I needed more: queues when a floor is full, players coming back to the floor they left, parties moving together, and minigame servers that start and stop on their own depending on how many people want to play. This plugin does all of that, and the game servers talk to it over a plugin message channel and Redis.

The network first ran on Waterfall, which isn't maintained anymore. This is the port of the proxy side to Velocity, its replacement. The game server side didn't need to change.

## What it does

- **Queues**: regular queues for single servers and cluster queues for floors. Each has a buffer size, a send interval and an optional permission, and players with a higher priority get in first. If you drop off while waiting you keep your spot for 5 minutes.
- **Coming back to your floor**: the proxy remembers the last server you were on (per cluster) and sends you back there when you join.
- **Floor unlocks**: floors can need a permission, like `sao_floor_2`, so you can't skip ahead.
- **Parties and friends**: parties warp together, and friends can see who's online and where.
- **Minigames that scale themselves**: minigame servers are created and deleted through the Pterodactyl panel API depending on demand, then registered with the proxy on the fly. Instances it didn't create are left alone.
- **Maintenance mode**: lock a server and players get sent somewhere else with a message.
- **Commands**: `/play`, `/hub` (`/lobby`), `/spectate`, `/broadcast`, and `/irpg` for status, reload, maintenance, queues and minigames.

## How it works

- Game servers send requests (join a queue, play a minigame, warp a party, report player counts) over the `rpg:integrated` plugin message channel.
- Player and server data that more than one server needs (last server, transfer targets, player counts, Pterodactyl ids) lives in Redis.
- Repeating jobs (queue ticks, minigame scaling, party cleanup) never overlap themselves: if a slow Redis or panel call is still going, the next run is skipped.

```
src/main/java/com/greg/rpg/integrated/velocity/
├── queue/       priority queues for servers and clusters
├── minigame/    Pterodactyl scaling and minigame instances
├── data/        Redis, player data, server data
├── messaging/   plugin message channel with the game servers
├── party/       party warps and cleanup
├── friends/     online presence and skins for friend heads
├── commands/    /play, /hub, /spectate, /broadcast, /irpg
├── listeners/   join, server switch, kick and disconnect handling
└── config/      config.yml loading
```

## Moving from Waterfall to Velocity

Most classes swap BungeeCord API calls for Velocity ones one for one (`tests/port.py` did that part), and the main class, event listener, command base and config loading were written by hand. A few things needed extra care:

- BungeeCord's `ServerConnectEvent` is two events on Velocity: `PlayerChooseInitialServerEvent` on join and `ServerPreConnectEvent` for everything else.
- Commands still show for everyone and say "You do not have permission" like before, instead of Velocity's default of hiding them.
- Velocity's scheduler can start a task again while the last run is still going, so the plugin guards against that.
- Velocity keeps its config in `plugins/integratedrpgsystem/`. On first start the old Waterfall `config.yml` is copied over if it's next to it.

Three small differences are left on purpose: a command typed with one trailing space shows help instead of "Unknown subcommand", a broken config value where a section should be reads as empty instead of crashing, and a player refused by a server while already in the hub stays put without BungeeCord's "already connected" line.

**Known issue:** the transfer target is written to Redis in the background and read back when the connection starts. If the read wins, the old target can stick around for 5 minutes and catch the player's next unrelated connection. It's the same on both proxies. Writing it synchronously in `PlayerDataManager.setTransferTarget` would fix it.

## Testing

There's no live Velocity proxy in the tests, so `tests/` runs the original plugin on a fake BungeeCord and this port on a fake Velocity (real Velocity API classes and events, fired in the order Velocity fires them), both against a real Redis. It plays the same scenarios to both and compares everything: messages, connections, registered servers and what's left in Redis. That covers joins, queues, coming back to your floor, maintenance, kicks, 110 commands, 69 tab completions and launching a minigame against a fake panel. See [`tests/README.md`](tests/README.md).

## Building

Java 21. It compiles against the Velocity API (`com.velocitypowered:velocity-api`, from the PaperMC repo) plus the shared classes from the main IntegratedRpgSystem jar (`common` and the bundled Jedis and Gson under `lib`), which aren't in this repo. Put the main jar on the classpath, build this package, and add `src/main/resources/velocity-plugin.json` to the jar.

## Installing

1. Put the jar in the Velocity `plugins/` folder (the game servers keep the same jar as before).
2. Server names in `velocity.toml` under `[servers]` have to match the plugin's `config.yml`.
3. Velocity has no permissions of its own, so install the Velocity build of your permissions plugin (LuckPerms) with the same data. Floor unlocks, staff, queue and minigame permissions are all checked on the proxy.
