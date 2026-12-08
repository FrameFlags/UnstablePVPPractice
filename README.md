# Unstable PVP Practice

A Fabric mod for Minecraft 1.21.1 that lets you practice Unstable SMP fights in singleplayer.

## Maps

The mod generates breakable arenas for practice. For the original Unstable SMP maps, download them from these free sources:

| Map | Source | Download |
|-----|--------|----------|
| Unstable SMP Law Battle | 9Minecraft | https://www.9minecraft.net/unstable-smp-law-battle-map/ |
| Unstable SMP Law Battle | CurseForge | https://www.curseforge.com/minecraft/worlds/unstable-smp-law-battle |
| NULL Fight Simulator | Planet Minecraft | https://www.planetminecraft.com/project/null-fight-simulator-unstable-smp/ |
| NULL Fight Simulator V2 | CurseForge | https://www.curseforge.com/minecraft/worlds/unstable-smp-null-simulator-v2 |
| Unstable SMP Final Law Battle | MinecraftMaps | https://www.minecraftmaps.com/game-maps/unstable-smp-final-law-battle-simulator |
| Unstable SMP Law Fight (modpack) | Modrinth | https://modrinth.com/modpack/unstablesmp-law-fight |

The modpack is licensed ARR for its code, but the maps themselves are from public Unstable SMP events and are freely available.

## Kits

Four kits are included, matching the Unstable SMP community kits:

- **LAW Chunky** - Diamond armor with Protection IV, Sharpness V sword
- **FrameFrags** - Netherite armor with Protection IV, Sharpness V sword
- **Weembu** - Netherite armor with Protection IV, Sharpness V sword + bow
- **TheobaldTheBird** - Netherite armor with Protection IV, Sharpness V sword + crossbow

## Features

- Two-stage selection: Map Select -> Gear Select -> Start Fight
- Three arena types: Default (stone brick), Nether (netherrack), End (end stone)
- Vanilla zombie/wither skeleton bots with custom gear
- Hostile mob suppression (passive mobs untouched)
- Breakable arenas that reset between fights
- Win screen with elapsed time
- Kit persistence across Next Level and Retry
- Singleplayer screen replacement (press P in-world to reopen)

## Installation

1. Install Fabric Loader 0.16.14 for Minecraft 1.21.1
2. Download Fabric API 0.107.0+1.21.1
3. Place both JARs in your `mods/` folder
4. Launch with the Fabric 1.21.1 profile

## CI

All builds and tests run on GitHub Actions. No local testing.
- Build workflow: compiles, runs JUnit tests, verifies jar
- Runtime test: launches Minecraft with and without the mod to verify loading
