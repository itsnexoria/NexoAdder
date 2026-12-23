# NexoAdder

Custom items, armour, icons and resource packs for Paper 1.21.11, plus NexoPacks for Velocity.

> Not fully tested in game. Set up and migrate on a copy of your server first, and keep a backup.

## Build (Java 21+)

    mvn clean package                  # target/NexoAdder-0.1.0.jar  -> each Paper server
    cd velocity && mvn clean package   # target/NexoPacks-0.1.0.jar  -> Velocity

## Setup

1. Put NexoAdder in each backend's `plugins/`. PlaceholderAPI is optional, needed for `%img_..%`.
2. Start the server once to create the configs.
3. Put NexoPacks in Velocity's `plugins/` and start it once.
4. Edit `plugins/nexopacks/config.properties` (below) and restart Velocity.
5. Open the port from that file in your firewall.

## Migrate from ItemsAdder

1. Back up the server, including player data.
2. Keep the `plugins/ItemsAdder` folder (`contents` and `storage`), remove the ItemsAdder jar.
3. Run `/na import` and read the console for problems.
4. Set `convert-old-items: true`, then `/na reload`.
5. Put the server's `plugins/NexoAdder/generated/pack.zip` in the proxy config, join and check.
6. Run `/na scan`, then fix the lines listed in `plugins/NexoAdder/scan-report.txt` (it changes nothing itself).

Repeat on each server. `/na import` replaces `plugins/NexoAdder/imported/`, so don't edit files there.

To test: an old sword, a bow (draw it), worn armour, a rank icon and a GUI.

### What does not carry over
- Placed furniture, custom blocks and crops
- Item permissions, HUDs, emotes, custom mobs
- Custom durability on old items is estimated from vanilla wear; check a used item
- Items on the ground convert when picked up

Old items are matched by material and custom model data. Another plugin using the same pair would be converted too.

## Bedrock players (Geyser)

1. Run `/na import`, then `/na bedrock`.
2. Copy `plugins/NexoAdder/bedrock/geyser_mappings.json` into Geyser's `custom_mappings/` folder and `nexoadder.mcpack` into its `packs/` folder. Geyser on Velocity uses `plugins/Geyser-Velocity/`.
3. Set `enable-custom-content: true` in Geyser's config and restart it.
4. Repeat after items change.

3D models show a flat stand-in. To give one a proper icon, put a PNG at `plugins/NexoAdder/bedrock-icons/<namespace>/<id>.png` (names are listed in `bedrock/needs-icons.txt`) and run `/na bedrock` again.

Not supported for Bedrock yet: 3D held models, worn armour textures, rank icons, custom GUIs, and draw or cast animations.

## plugins/NexoAdder/config.yml

| Line | What it does | What to put |
|---|---|---|
| `namespace` | Prefix for your own items in `items.yml` | Leave `nexoadder`; changing it breaks items already given |
| `pack.url` | Direct link the backend sends to players | `""` when using NexoPacks |
| `pack.host.enabled` | Backend hosts its own pack | `false` when using NexoPacks |
| `pack.host.address` | Public IP or domain for backend hosting | `""` when using NexoPacks |
| `pack.host.port` | Port for backend hosting | `8163`, or any free open port |
| `convert-old-items` | Gives old ItemsAdder items the new model | `true` after testing the import |

New settings are added automatically after updates. Your values are kept.

## plugins/nexopacks/config.properties (Velocity)

| Line | What it does | What to put |
|---|---|---|
| `public-url` | Address players download from | `http://YOUR-IP-OR-DOMAIN:8163`, no trailing slash |
| `port` | Port NexoPacks listens on | Same port as in `public-url` |
| `server.<name>` | Packs for one server | `<name>` as in `velocity.toml`; zip paths separated by commas |

Example:

    public-url=http://play.example.com:8163
    port=8163
    server.lobby=packs/shared.zip,packs/lobby.zip
    server.smp=packs/shared.zip,packs/smp.zip

Paths are relative to `plugins/nexopacks/` or absolute. A server with no line gets no pack.
Items that travel between servers, and rank icons, must be in every server's packs.
Restart Velocity after editing. A replaced zip is picked up on the next server switch.

## plugins/NexoAdder/items.yml (your own new items)

Add entries under `items:`, using lowercase ids. Updates never overwrite this file.

| Line | What to put |
|---|---|
| `name` | Display name, MiniMessage (`<red>Ruby`) |
| `material` | Bukkit material, e.g. `DIAMOND_SWORD` |
| `texture` | PNG file in `textures/` |
| `model` | Optional model JSON in `models/`; it should use texture `<namespace>:item/<id>` |
| `handheld` | `true` for tools and weapons |
| `lore` | List of lines |
| `glow`, `unbreakable`, `hat` | `true` or `false` |
| `max-stack` | 1 to 99 |
| `durability` | Maximum durability |
| `attributes` | Bonuses by slot: `{mainhand: {attack_damage: 8, attack_speed: -2.4}, head: {armor: 3}}` |
| `food` | `{nutrition: 6, saturation: 6, always: false}` |
| `armor` | Set name; needs `textures/armor/<set>.png` and `<set>_leggings.png` |
| `recipe` | `type: shaped` (`shape`, `ingredients`), `shapeless` (`ingredients` list) or `furnace` (`input`, `time`, `xp`) |
| `furniture`, `solid`, `seat` | Furniture toggle, barrier toggle, seat height |
| `block` | 0 to 23, material `NOTE_BLOCK` |
| `tool`, `drops`, `ore` | Block only: required tool, loot, world generation |

Custom blocks also need `block-updates.disable-noteblock-updates: true` in `config/paper-global.yml`.

## plugins/NexoAdder/emojis.yml

| Line | What to put |
|---|---|
| `emojis.<name>` | Lowercase name, typed in chat as `:name:` |
| `texture` | PNG file in `textures/` |
| `height` | Size in chat, usually `9` |
| `ascent` | Vertical position, no higher than `height`, usually `8` |

Custom sounds: put `.ogg` files (lowercase names) in `sounds/`.

## Commands (permission `nexoadder.admin`)

`/na import` · `/na scan` · `/na reload` · `/na menu` · `/na list` · `/na give <player> <id> [amount]` · `/na emojis` · `/na sound <player> <name>`
