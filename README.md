# Apathy Weapons

Paper plugins for the Apathy SMP, ported from the Fabric mods.

| Plugin | Command | What it does |
|---|---|---|
| **Lances** 2.0.0 | `/lance single\|barrage [1-36]`, `/lance reload` | Single-use rods. *Lance* calls one strike that digs a deep crater; *Lance Barrage* calls a 64-block storm of bolts and pulses. Settings in `plugins/Lances/config.yml`. |
| **Pandora** 2.0.0 | `/pandora [I\|II\|III\|IV] [count]`, `/pandora all` | Four single-use trapped chests. Place one; when anyone opens it, it vanishes and every other player within 256 blocks gets its effect (I: Blindness 10 min, II: Slowness II 15 s, III: Poison 7 s, IV: Mining Fatigue 20 s). The placer is immune. Mining it gives it back. |
| **Cretan** 1.5.1 | `/cretan [normal\|barrage]` | Crossbow of Destruction. Cretan: one explosive bolt, breaks after 2 shots. Cretan Barrage: rings of power-8 blasts out to 64 blocks, breaks after 1 shot. |

Permissions: `lances.admin`, `pandora.admin`, `cretan.give` (op by default) for the give commands. Using the items needs no permission.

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
