# Unstable PVP Practice

A Fabric mod for Minecraft 1.21.1 that turns singleplayer into an arena practice mode. Pick a level, choose how many bots and which kit, then fight real PrimeBot AI opponents.

## How it plays

1. On the title screen, the singleplayer button reads **Play**.
2. **Play Levels** shows six arena cards with item icons: Forest, Stone, Nether, End, Snow and Desert.
3. Select an arena and press **Play**.
4. Choose a bot count (1-20) and a kit, then **Start Match**.
5. Fight the PrimeBot opponents in the generated arena.
6. Press **P** any time for the practice menu: **Pause Match**, **Resume Match**, **Stop Game**, or back to the game.

Pausing freezes the timer and every opponent's AI, and damage is disabled while paused. A paused match is saved to the world, so you can leave the world, reopen it later and resume or stop it from the P menu. The remaining opponents are rebuilt when you resume; PrimeBot's internal AI state is not serialized, so a resumed match is an approximate reconstruction.

Stopping a match restores your original inventory and position exactly once and removes the saved match.

## Requirements

- Minecraft 1.21.1
- Fabric Loader 0.16.14+
- Fabric API
- Java 21

## Arenas

Arenas are data-driven (`src/main/resources/unstablepvppractice/arenas.json`): each entry has a name, description, icon item and a block palette for the floor, walls, pillars and accents. The arena is generated in a fixed region of the current world, so no world downloads are needed.

## Kits

Kits come from the bundled kit files (`kits.json` and `kits/primebot_kits.json`), including NethPot, SMP, DiamondPot, Crystal, UHC, Mace, Duelist and the community kits.

## Development

- `./gradlew build` compiles, runs the JUnit tests and produces `build/libs/unstablepvppractice-0.1.0.jar`.
- All builds and launcher tests run on GitHub Actions; see `.github/workflows/`.
- The PrimeBot AI lives in `src/main/java/com/frameflags/unstablepvppractice/primebot/` and is initialized as a second mod entrypoint.

## Credits

Derived from [FrameFlags/UnstableSMPPractice](https://github.com/FrameFlags/UnstableSMPPractice), including its PrimeBot AI package. Licensed MIT.
