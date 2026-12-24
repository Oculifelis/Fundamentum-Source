# Fundamentum

Source code of [Fundamentum](https://www.curseforge.com/minecraft/mc-mods/fundamentum), the shared groundwork under
Oculifelis's mods. It covers a raised health cap, data tables, mounts, grappling hooks, summons, whips, moons, sieges,
elemental damage, portal crafting, hiring, parties, event rules and conditional tags. Datapack JSON drives them.

On its own Fundamentum changes nothing in the game. Systems that touch vanilla or other mods, such as unify, the
raised health cap, weapon enchantments and accessory slots, stay off until the config or a mod turns them on. The
switches are in `config/fundamentum/fundamentum/systems.json5`. Unify has its own `unify.json5`.

Each Minecraft version is its own Gradle project (`neoforge-26.1.2`, `neoforge-26.2`, `neoforge-26.3`,
`neoforge-1.21.1`, `forge-1.20.1`). Build one with `./gradlew build` inside its folder.

Fundamentum is licensed under LGPL-3.0-or-later (`LICENSE`, `COPYING`). `CREDITS.md` holds the credits. Downloads and
the changelog are on CurseForge.
