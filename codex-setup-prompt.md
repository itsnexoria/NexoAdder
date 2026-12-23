# Codex setup prompt for NexoAdder

Fill in the values, then paste everything below into Codex from the project root.

---

## Task
Set up NexoAdder and NexoPacks on a **test copy** of my Minecraft network and migrate from ItemsAdder. Read `README.md` first and follow it.

## My values
- Test network folder: `<PATH>`
- Velocity folder: `<PATH>`
- Backend folders and their names in velocity.toml: `<name=PATH, ...>`
- Public IP or domain for packs: `<ADDRESS>`
- Pack port: `8163`

If any value is missing, ask me before starting.

## Project
- Root Maven project: Paper 1.21.11 plugin (`xyz.nexoria.nexoadder`), Java 21+
- `velocity/`: NexoPacks proxy plugin, sends packs per server
- It has not been fully tested in game. Expect bugs.

## Rules
- You have SSH with full access. That is not permission to use all of it.
- First run read-only commands only, then show me the hosts, folders, running services and your exact plan. Wait for my "go".
- Stop and ask before any stop, restart, delete, overwrite, `rm`, `mv`, permission change or config change outside the test folders.
- Never run Minecraft test copies on the live ports or databases. Change ports, and point plugins away from live MySQL/Redis, before first start.
- Keep a log of every command that changes something.
- Work only inside the folders above. Never touch the live server. If you can't tell whether a folder is the live one, stop and ask.
- Back up each server folder (worlds, player data, plugins) before changing it, and check the backup exists.
- Never delete or edit any original `plugins/ItemsAdder` data. On test copies you may only move its jar to the backup, and do step 5 (rename the old folder into the backup, then copy the lobby one in).
- Ask before opening firewall ports, installing system packages or using sudo.
- Don't remove features to get a build to pass. Fix the cause and show me the diff.

## Steps
1. Check `java -version` (21+) and `mvn -v`.
2. Run `mvn clean package` in the root and in `velocity/`.
3. Copy the jars to every backend's `plugins/` and to Velocity's `plugins/`.
4. Start and stop each server once to create configs.
5. The **lobby's** ItemsAdder folder is the source for every server (players currently get only the lobby's pack). Copy the lobby's `plugins/ItemsAdder/contents` and `storage`, without the jar, to each test backend. Back up any ItemsAdder folder already there first. Move ItemsAdder jars into the backup.
6. On each backend console run `na import`. Record counts and warnings. About 23 "Glyph in storage but not imported" warnings (`cheatsmp_guis`, `srealms_ranks`) are expected: the lobby has no files for them.
7. Set `convert-old-items: true`, keep `pack.url` empty and `pack.host.enabled: false`, then run `na reload`.
8. Copy the lobby's `plugins/NexoAdder/generated/pack.zip` to `plugins/nexopacks/packs/shared.zip`.
9. Ask me which servers need their own GUI textures. For each, build `packs/<server>.zip` with `pack.mcmeta` at the zip root (`{"pack":{"description":"<server> GUI","min_format":75,"max_format":75}}`) and only the textures I give you, e.g. `assets/minecraft/textures/gui/container/inventory.png` or `generic_54.png`. Don't invent artwork.
10. In `plugins/nexopacks/config.properties` set `public-url`, `port` and one line per backend: `server.<name>=packs/shared.zip` or `server.<name>=packs/shared.zip,packs/<name>.zip` (shared first).
11. Restart everything and check the logs.
12. Run `na scan` on each backend. Show me the `scan-report.txt` fixes and apply them after I approve.

## Verify
- Each pack URL downloads and its SHA-1 matches the file.
- No `Pack build failed`, `Cannot read pack`, `Bad imported item` or stack traces.

## Report
Give me: what changed, backup locations, import counts and warnings, errors left, and what I must check in game (old sword, bow draw, worn armour, Enderdragon set, rank icon, menu alignment, server switch). Don't claim anything works that you didn't verify.
