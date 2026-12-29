# Fractured Minirounds

A **server-side only** Fabric mod for running minigame "minirounds" on a Life Series server.
Players need nothing installed: only the server needs the mod jar and Fabric API.

| | |
|---|---|
| Mod id | `frct-mini` |
| Package | `gay.duxo.miniround` (entrypoint `gay.duxo.miniround.FracturedMinirounds`) |
| Minecraft | **26.2 and 26.3 from one jar** (compiled against 26.2, tested on both) |
| Java | 25 |
| Requires | Fabric Loader, **Fabric API >= 0.170.0** (hard `depends` in `fabric.mod.json`) |
| Optional | Life Series mod (lives, `/lives`, `lives_N` teams); its resource pack provides the `lifeseries:*` sounds |

Custom sounds/models are expected to come from a resource pack (`miniround:*`, `lifeseries:*`). The server never needs them.

> **Folder note:** every source file declares `package gay.duxo.miniround;`. If the files sit in `src/main/java/gay/duxo/`, move them
> into a `miniround` subfolder to match (Gradle doesn't mind, but it's tidier).

---

## What it does

**Rounds** - `/miniround start [--kits] [--nokit] [--buildcomp:<minutes>]`, `/miniround stop`
- Start resets coins. Flags are parsed in `MiniroundCommands.start` and stored in `Round` (`Round.hasFlag`, `Round.value`).
- No flag: everyone gets the kit in slot 1. `--kits`: everyone picks (menu returns on ESC; ESC with a selection takes it). `--nokit`: nothing.
- Late joiners are handled for kits and the build competition.

**Coins** (`Coins`, `CoinAnimator`, `Rewards`, `Multipliers`, `Stats`)
- Scoreboard `coins`. Kill reward + the victim's bounty coins are added, then multiplied, as one payout (`Rewards.onDeath`).
- Multipliers: x1.1 per win, x1.2 per win in the streak, x1.5 on final life, plus manual ones (`/miniround multiplier <player|*> add|remove|list ...`, `reset`).
- A **final kill** steals all the victim's coins (not multiplied). Multipliers never apply to gift/remove/set.
- Action bar counter is always on (`coin_bar`), animates with ease-out and walks through multipliers; temporary messages go through `CoinAnimator.message`.
- Scoreboards `wins`, `win_streak`. `/miniround coins add|remove|set` (ops), `/miniround coins gift <player> <n>`.

**GUIs (all server-side chest menus built on `Gui`)**
- Shop `/miniround shop`, Bounty Board `/miniround bounty` (coins and Life Series lives), Rules `/rules`, Kits `/miniround kits` (+ `/kr` to restore an unsaved kit draft), Reports `/miniround report <player>` (chest + anvil text input).
- Edit modes are toggled with a brush in the bottom-right corner (ops only).
- Kits: armor + offhand + hotbar + inventory + icon (`Kit`, `KitData`, `KitEditor` drafts, `KitCustomMenu`, `KitSettingsMenu`). Old shulker-box kits convert on load.

**Final deaths** (`FinalDeath`, `WinSequence`, `WinFinish`, `ExplosionImmunity`)
- Player on team `lives_1` who would die: cancel death, heal, 0.2 s knockback, freeze 1 s, particles, then die for real with the original damage. Totems are respected.
- Last-two-alive final death: tick rate drops and eases back, winner title, then auto `/miniround stop` (`win_*` settings).
- Players on `lives_1` take no explosion damage (knockback still applies).
- Indirect kills (falls, etc.) credit the last attacker within `indirect_kill_seconds` (`Killers`).

**Build competition** (`BuildComp`, `BuildTeams`, `BuildCompMenu`, `BuildJudgeMenu`)
- `--buildcomp:30` -> Compete / Don't Compete menu after the kit menu. One global clock (starts when everyone answered, undecided players are dropped after 2 min), shown next to the coins, green -> yellow -> red.
- Countdown: "ends in.." at 0:07, then 3/2/1/end 1.5 s apart (the timer slows to match). Uses `lifeseries:*` sounds.
- `/build team create|invite|accept|leave|kick|sethome`, `/build judge` (ops): left-click cycles other / first / last, right-click teleports to the team home, bottom button announces results (title sequence, prize coins, last place goes on the purple **Naughty List** team until sunset, with explaining chat messages).
- `LivesTeams` handles the Naughty List and puts players back on `lives_N` when they die / at sunset / when a round starts or stops.

**Respawn Star** (`RespawnStar`, `ReviveMenu`, `ReviveManager`)
- A nether star tagged with custom data. `/miniround give <player> respawn_star [n]`. Right-click opens the Revive Menu (heads of online `lives_0` players, click twice).
- The dead player picks a kit, harmless lightning builds up, short pause, final bolt, `/lives set <player> 1`, dropped 50 blocks up with slow falling.
- Spectators can't click menus, so the target is temporarily moved next to the reviver in adventure mode (invisible, frozen, resistant).

**Mace** (`MaceLimiter`): 2 minute cooldown after any mace hit (checked at attack time, so attribute swapping still triggers it) and a 10-heart cap per hit. `/mace cooldown|nerf add|remove|list <player>` manages exemptions.

**Config and presets**
- Every setting lives in one list: `MiniroundConfig.SETTINGS` (bool / int / double). Add a field + one line and the command, tab-complete, saving, loading and presets all pick it up. Use `/miniround config [<setting> [value]]`.
- `/miniround preset add|set|remove|list <name>` snapshots settings + kits + rules + shop into `config/miniround-presets/<name>.json`.

## Data files (`config/miniround/`)
`config.json`, `shop.json`, `kits.json`, `rules.json`, `bounties.json`, `multipliers.json`, `mace.json`. Not saved: build teams, kit drafts, active revives.

## Code map
| Area | Classes |
|---|---|
| Entry / commands / config | `FracturedMinirounds`, `MiniroundCommands`, `MiniroundConfig`, `Presets`, `Round` |
| Coins / rewards | `Coins`, `CoinAnimator`, `Rewards`, `Multipliers`, `Stats`, `Killers`, `Fmt`, `Sounds` |
| GUI base | `Gui` (click interception, `lockSlotsExcept`, item helpers) |
| Shop / bounty / rules | `ShopMenu`, `ShopData`, `BountyBoardMenu`, `BountyTargetMenu`, `BountyEditMenu`, `BountyData`, `Bounties`, `RulesMenu`, `RulesData` |
| Kits | `Kit`, `KitData`, `KitManager`, `KitMenu`, `KitCustomMenu`, `KitSettingsMenu`, `KitEditor` |
| Reports | `Reports`, `ReportReasonMenu`, `ReportConfirmMenu`, `ReportAnvilMenu` |
| Lives / deaths | `Teams`, `LifeSeries`, `LivesTeams`, `FinalDeath`, `WinSequence`, `WinFinish`, `ExplosionImmunity`, `MaceLimiter` |
| Build competition | `BuildComp`, `BuildTeams`, `BuildCompMenu`, `BuildJudgeMenu` |
| Respawn Star | `RespawnStar`, `ReviveMenu`, `ReviveManager` |

Event order matters in `FracturedMinirounds.onInitialize`: `MaceLimiter.allowDeath` runs **before** `FinalDeath.allowDeath`; `Rewards.onDeath` -> `FinalDeath.afterDeath` -> `Killers.clear` in that order.

## Life Series integration
Lives are **read** from the `Lives` scoreboard objective and **changed** with the `/lives` command (`LifeSeries`), so the mod keeps its own bookkeeping. Teams: `lives_N` (alive), `lives_0` / `watcher` (dead), plus our `naughty_list`.
Team names are constants in `Teams`.

## Conventions / gotchas for 26.x (important)
The assistant that wrote this could **not compile**; every build error was found by building and pasting the output back. Lessons so far:
- Minecraft 26.x is unobfuscated (Mojang names). Renames seen: `Identifier` (was `ResourceLocation`), `ContainerInput` (was `ClickType`), permissions via `player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`, damage via `hurtServer`, `playNotifySound` and `setInvulnerable` are gone.
- Some constants are missing or unreliable (stained glass panes, `EntityType.LIGHTNING_BOLT`). **Look items up by id**: `Gui.item("name")` / `Gui.pane("color")`, `BuiltInRegistries.X.getValue(Identifier...)`.
- Components that changed shape (`ChargedProjectiles`, `use_cooldown`) are built from JSON through their codec instead of constructors.
- For anything with an uncertain API, the code runs a **vanilla command** with suppressed output (`performPrefixedCommand`): `title`, `particle`, `team`, `tp`, `effect`, `playsound`, `lives`.
- Server-only custom items = vanilla item + `custom_data` tag + name/lore (see `RespawnStar`). Never rely on client-side models unless a resource pack provides them.
- Spectators cannot click inside menus (the server ignores it); that is why revives use the adventure-mode workaround.



## Building

`gradle.properties`: build against Minecraft 26.2 and a Fabric API build for 26.2; `fabric.mod.json` allows `~26.2` and `~26.3`.