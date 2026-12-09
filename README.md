# Unstable PVP Practice

A Fabric mod for Minecraft 1.21.1 that turns singleplayer into an arena practice mode. Pick a level, choose how many bots and which kit, then fight real PrimeBot AI opponents.

## How it plays

1. On the title screen, the singleplayer button reads **Play**.
2. **Play Levels** shows six arena cards with item icons: Forest, Stone, Nether, End, Snow and Desert.
3. Select an arena and press **Play**.
4. Choose a bot count (1-20), a kit and a difficulty (Novice / Intermediate / Expert / Master), then **Start Match**.
5. Fight the PrimeBot opponents inside the selected superflat arena. You and the bots are placed on standable surface ground, with every bot within 50 blocks of you.
6. Press **P** any time for the practice menu: **Pause Match**, **Resume Match**, **Stop Game**, or back to the game.

When every opponent is defeated the victory title and a congrats message play in game, the timer stops, and the match stays open in a `WON` state. Press **Esc** (or **P**) for **Play Again**, **Return to Lobby** or **Back to Game** - nothing is torn down until you choose, and Return to Lobby restores your original inventory.

Pausing freezes the timer and every opponent's AI, and damage is disabled while paused. A paused match is saved to the world, so you can leave the world, reopen it later and resume or stop it from the P menu. The remaining opponents are rebuilt when you resume; PrimeBot's internal AI state is not serialized, so a resumed match is an approximate reconstruction.

Stopping a match restores your original inventory and position exactly once and removes the saved match.

## Learning from fights

Every practice match is recorded with the bundled dataset recorder: both you and the bots, every tick, including position, health, hunger, armor, hotbar, effects, actions and damage events. Recordings land in `logs/primebot-dataset`.

When a match ends the recording is analyzed on a background thread. A report (`<recording>.analysis.md`) is written next to it with per-side statistics (accuracy, sprint and air hits, healing and pearl timing, damage) and proposed changes with confidence levels. Bounded lessons - pearl-retreat health, consume threshold and small goal-weight multipliers - are saved to `config/unstablepvppractice/adaptive.json` and applied to future bots automatically. Delete that file to reset the bots to their defaults.

## Requirements

- Minecraft 1.21.1
- Fabric Loader 0.16.14+
- Fabric API
- Java 21

## Arenas

Each level is a **superflat world** generated from that arena's own palette in `arenas.json` and installed into your `saves` folder on first play. A base `level.dat` template ships in `assets/unstablepvppractice/templates/level.dat`; the mod rewrites its generator settings, spawn, border and gamerules per arena.

| Level | Surface | Below | Biome |
|---|---|---|---|
| Forest | grass_block | dirt x3, stone x80, bedrock | forest |
| Stone | stone_bricks | cobblestone x3, stone x80, bedrock | windswept_hills |
| Nether | netherrack | soul_sand x3, netherrack x80, bedrock | nether_wastes |
| End | end_stone | purpur_block x3, end_stone x80, bedrock | the_end |
| Snow | snow_block | packed_ice x3, stone x80, bedrock | snowy_plains |
| Desert | sand | sandstone x3, stone x80, bedrock | desert |

The field is infinite (normal chunk generation) with a world border `border_radius` blocks from spawn - 1000 by default, i.e. a 2000-block-wide border. Layers are listed top-down in `arenas.json` (surface first, bedrock last); the flat generator stacks them bottom-up. Change a level's blocks, biome, spawn or border there; the world is built from that entry the first time you play it. To regenerate an arena after editing, delete its save folder (`UnstablePVP_<Level>`) from Prism's saves.

## Kits

Kits come from the bundled kit files (`kits.json` and `kits/primebot_kits.json`). The library covers the common practice modes: Sword, Axe, Combo, Gapple, NoDebuff, Crystal, Web, Bow, NethPot, SMP, DiamondPot, UHC, Mace, Elytra Mace, Duelist and the community kits.

## Bot AI

Bots run the PrimeBot decision engine (goal scoring for melee, shield-break, ranged, mace, crystal, sustain, survival and pursuit) with the difficulty profile you pick. Each bot's goal weights are then lightly biased by what its kit can actually do - an axe+shield kit leans toward shield-break, a crystal kit toward explosive assault, a bow kit toward ranged pressure - with one modest multiplier per goal so tactics never compound into an obsession. Combat decision math itself is unchanged; the bias only nudges which goal wins. When hurt, bots eat or self-splash to heal, and at low health with an opponent nearby they spend an ender pearl to reset the distance before topping up. A player descending onto them from above also triggers a defensive pearl, and a bot that takes hits mid-mace-dive aborts the dive (the elytra is stowed once it is grounded and the chestplate comes back).

## Development

- `./gradlew build` compiles, runs the JUnit tests and produces `build/libs/unstablepvppractice-0.1.0.jar`.
- All builds and launcher tests run on GitHub Actions; see `.github/workflows/`.
- The PrimeBot AI lives in `src/main/java/com/frameflags/unstablepvppractice/primebot/` and is initialized as a second mod entrypoint.

## Credits

Derived from [FrameFlags/UnstableSMPPractice](https://github.com/FrameFlags/UnstableSMPPractice), including its PrimeBot AI package. Licensed MIT.
