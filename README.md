# Unstable PVP Practice

A Fabric mod for Minecraft 1.21.1 that turns singleplayer into an arena practice mode. Pick a level, choose how many bots and which kit, then fight real PrimeBot AI opponents.

## How it plays

1. On the title screen, the singleplayer button reads **Play**.
2. **Play Levels** shows six arena cards with item icons: Forest, Stone, Nether, End, Snow and Desert.
3. Select an arena and press **Play**.
4. Choose a bot count (1-20), a kit and a difficulty (Novice / Intermediate / Expert / Master), then **Start Match**.
5. Fight the PrimeBot opponents inside the selected real map. You and the bots are placed on standable surface ground, with every bot within 50 blocks of you.
6. Press **P** any time for the practice menu: **Pause Match**, **Resume Match**, **Stop Game**, or back to the game.

When every opponent is defeated the victory title and a congrats message play in game, the timer stops, and the match stays open in a `WON` state - nothing is torn down until you press **Stop Game** yourself (which restores your original inventory).

Pausing freezes the timer and every opponent's AI, and damage is disabled while paused. A paused match is saved to the world, so you can leave the world, reopen it later and resume or stop it from the P menu. The remaining opponents are rebuilt when you resume; PrimeBot's internal AI state is not serialized, so a resumed match is an approximate reconstruction.

Stopping a match restores your original inventory and position exactly once and removes the saved match.

## Requirements

- Minecraft 1.21.1
- Fabric Loader 0.16.14+
- Fabric API
- Java 21

## Arenas

Each level is a **real Minecraft PvP map** bundled as a world save and installed into your `saves` folder on first play. Arenas are data-driven (`src/main/resources/unstablepvppractice/arenas.json`): each entry names the world zip, its save folder, an icon, a spawn hint and a credit.

| Level | Real map | Source |
|---|---|---|
| Forest | Militia | CasualModernPGM/ModernMaps |
| Stone | The High Road: Quake | CasualModernPGM/ModernMaps |
| Nether | Pandemic | qlados/PGM-maps |
| End | Finis | qlados/PGM-maps |
| Snow | Cordillera | zzufx/zzuf-maps |
| Desert | Oasis | qlados/PGM-maps |

The maps are community PvP maps redistributed for personal practice use; each card and this table credit the source. Drop another world zip into `assets/unstablepvppractice/worlds/` and add an entry to `arenas.json` to add your own level.

## Kits

Kits come from the bundled kit files (`kits.json` and `kits/primebot_kits.json`). The library covers the common practice modes: Sword, Axe, Combo, Gapple, NoDebuff, Crystal, Web, Bow, NethPot, SMP, DiamondPot, UHC, Mace, Elytra Mace, Duelist and the community kits.

## Bot AI

Bots run the PrimeBot decision engine (goal scoring for melee, shield-break, ranged, mace, crystal, sustain, survival and pursuit) with the difficulty profile you pick. Each bot's goal weights are then lightly biased by what its kit can actually do - an axe+shield kit leans toward shield-break, a crystal kit toward explosive assault, a bow kit toward ranged pressure - with one modest multiplier per goal so tactics never compound into an obsession. Combat decision math itself is unchanged; the bias only nudges which goal wins.

## Development

- `./gradlew build` compiles, runs the JUnit tests and produces `build/libs/unstablepvppractice-0.1.0.jar`.
- All builds and launcher tests run on GitHub Actions; see `.github/workflows/`.
- The PrimeBot AI lives in `src/main/java/com/frameflags/unstablepvppractice/primebot/` and is initialized as a second mod entrypoint.

## Credits

Derived from [FrameFlags/UnstableSMPPractice](https://github.com/FrameFlags/UnstableSMPPractice), including its PrimeBot AI package. Licensed MIT.
