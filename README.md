# Apathy Weapons

Paper plugins for the Apathy SMP, ported from the Fabric mods.

| Plugin | Command | What it does |
|---|---|---|
| **Lances** 2.0.0 | `/lance single\|barrage [1-36]`, `/lance reload` | Single-use rods. *Lance* calls one strike that digs a deep crater; *Lance Barrage* calls a 64-block storm of bolts and pulses. Settings in `plugins/Lances/config.yml`. |
| **Pandora** 1.1.0 | `/pandora` | A box that blinds every other player within 64 blocks for 30 s and stops them sprinting. 30 s cooldown. |
| **Cretan** 1.1.0 | `/cretan [barrage]` | Bow of Destruction: arrows explode where they land. Barrage (or crouching on release) adds four more blasts along the arrow's path. |

Permissions: `lances.admin`, `pandora.admin`, `cretan.admin` (op by default) for the give commands. Using the items needs no permission.

## Builds for both server versions
Built against the Paper **1.21.11** API with Java 21, so the same jars load on 1.21.11 and on 26.x (tested on Paper 26.3).

## Changes from the Fabric mods
- Damage is real explosion damage with the player as the cause: armour, Blast Protection and Resistance reduce it, and kills are credited to the player ("was struck by X's Lance").
- Block breaking goes through the normal explosion events, so WorldGuard regions are respected and CoreProtect logs (and can roll back) craters.
- The terrain blasts never hurt or push anyone; only the weapon's own damage does.
- Lances are never cast as fishing rods; Pandora is never placed as a chest.

## Build
```
./gradlew build
```
Jars land in `lances/build/libs`, `pandora/build/libs`, `cretan/build/libs`.

## Release
Push a tag (`git tag v1.0.0 && git push --tags`); the `release` workflow attaches the three jars to a GitHub release.
