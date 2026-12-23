package xyz.nexoria.nexoadder;

import org.bukkit.Instrument;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PackBuilder {
    static File build(File data, String ns, ConfigurationSection items,
                      ConfigurationSection icons, Map<String, Character> emojis) throws IOException {
        File out = new File(data, "generated/pack.zip");
        out.getParentFile().mkdirs();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(out.toPath()))) {
            Set<String> written = new HashSet<>();
            put(zip, written, "pack.mcmeta", "{\"pack\":{\"description\":\"NexoAdder\",\"min_format\":75,\"max_format\":75}}");
            Map<Integer, String> blocks = new HashMap<>();
            Set<String> done = new HashSet<>();
            for (String id : items.getKeys(false)) {
                String file = items.getString(id + ".texture", id);
                File texture = new File(data, "textures/" + (file.endsWith(".png") ? file : file + ".png"));
                if (!id.matches("[a-z0-9_]+") || !texture.isFile()) continue;
                String base = "assets/" + ns + "/";
                if (items.contains(id + ".block")) {
                    blocks.putIfAbsent(items.getInt(id + ".block"), ns + ":block/" + id);
                    put(zip, written, base + "items/" + id + ".json",
                            "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + ns + ":block/" + id + "\"}}");
                    put(zip, written, base + "models/block/" + id + ".json",
                            "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"" + ns + ":block/" + id + "\"}}");
                    put(zip, written, base + "textures/block/" + id + ".png", Files.readAllBytes(texture.toPath()));
                    continue;
                }
                String parent = items.getBoolean(id + ".handheld") ? "handheld" : "generated";
                put(zip, written, base + "items/" + id + ".json",
                        "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + ns + ":item/" + id + "\"}}");
                File model = new File(data, "models/" + items.getString(id + ".model", ""));
                if (model.isFile()) put(zip, written, base + "models/item/" + id + ".json", Files.readAllBytes(model.toPath()));
                else put(zip, written, base + "models/item/" + id + ".json",
                        "{\"parent\":\"minecraft:item/" + parent + "\",\"textures\":{\"layer0\":\"" + ns + ":item/" + id + "\"}}");
                put(zip, written, base + "textures/item/" + id + ".png", Files.readAllBytes(texture.toPath()));
            }
            for (String id : items.getKeys(false)) {
                String armor = items.getString(id + ".armor", "");
                File body = new File(data, "textures/armor/" + armor + ".png");
                File legs = new File(data, "textures/armor/" + armor + "_leggings.png");
                if (!armor.matches("[a-z0-9_]+") || !body.isFile() || !legs.isFile() || !done.add(armor)) continue;
                String layer = "[{\"texture\":\"" + ns + ":" + armor + "\"}]";
                put(zip, written, "assets/" + ns + "/equipment/" + armor + ".json",
                        "{\"layers\":{\"humanoid\":" + layer + ",\"humanoid_leggings\":" + layer + "}}");
                String base = "assets/" + ns + "/textures/entity/equipment/";
                put(zip, written, base + "humanoid/" + armor + ".png", Files.readAllBytes(body.toPath()));
                put(zip, written, base + "humanoid_leggings/" + armor + ".png", Files.readAllBytes(legs.toPath()));
            }
            StringBuilder providers = new StringBuilder();
            for (var emoji : emojis.entrySet()) {
                String name = emoji.getKey();
                int height = icons.getInt(name + ".height", 9);
                put(zip, written, "assets/" + ns + "/textures/font/" + name + ".png",
                        Files.readAllBytes(new File(data, "textures/" + icons.getString(name + ".texture")).toPath()));
                if (!providers.isEmpty()) providers.append(',');
                providers.append("{\"type\":\"bitmap\",\"file\":\"").append(ns).append(":font/").append(name)
                        .append(".png\",\"height\":").append(height)
                        .append(",\"ascent\":").append(Math.min(height, icons.getInt(name + ".ascent", 8)))
                        .append(",\"chars\":[\"").append(String.format("\\u%04x", (int) emoji.getValue())).append("\"]}");
            }
            for (String provider : Importer.pack(data, written, (path, bytes) -> put(zip, new HashSet<>(), path, bytes))) {
                if (!providers.isEmpty()) providers.append(',');
                providers.append(provider);
            }
            if (!providers.isEmpty())
                put(zip, written, "assets/minecraft/font/default.json", "{\"providers\":[" + providers + "]}");

            File[] sounds = new File(data, "sounds").listFiles((dir, n) -> n.matches("[a-z0-9_]+\\.ogg"));
            if (sounds != null && sounds.length > 0) {
                StringBuilder json = new StringBuilder("{");
                for (File sound : sounds) {
                    String name = sound.getName().replace(".ogg", "");
                    put(zip, written, "assets/" + ns + "/sounds/" + name + ".ogg", Files.readAllBytes(sound.toPath()));
                    if (json.length() > 1) json.append(',');
                    json.append('"').append(name).append("\":{\"sounds\":[\"").append(ns).append(':').append(name).append("\"]}");
                }
                put(zip, written, "assets/" + ns + "/sounds.json", json.append('}').toString());
            }
            if (!blocks.isEmpty()) put(zip, written, "assets/minecraft/blockstates/note_block.json", noteStates(blocks));
        }
        return out;
    }

    private static String noteStates(Map<Integer, String> blocks) {
        StringBuilder json = new StringBuilder("{\"variants\":{");
        for (Instrument instrument : Instrument.values())
            for (int note = 0; note < 24; note++)
                for (boolean powered : new boolean[]{false, true}) {
                    String state = CustomBlocks.state(instrument, note, powered).getAsString();
                    String key = state.substring(state.indexOf('[') + 1, state.length() - 1);
                    String model = instrument == Instrument.BANJO && !powered
                            ? blocks.getOrDefault(note, "minecraft:block/note_block")
                            : "minecraft:block/note_block";
                    json.append('"').append(key).append("\":{\"model\":\"").append(model).append("\"},");
                }
        json.setLength(json.length() - 1);
        return json.append("}}").toString();
    }

    private static void put(ZipOutputStream zip, Set<String> written, String path, String text) throws IOException {
        put(zip, written, path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(ZipOutputStream zip, Set<String> written, String path, byte[] bytes) throws IOException {
        if (!written.add(path)) return; // zip entries must be unique
        ZipEntry entry = new ZipEntry(path);
        entry.setTime(0); // stable SHA-1 across reloads
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
}
