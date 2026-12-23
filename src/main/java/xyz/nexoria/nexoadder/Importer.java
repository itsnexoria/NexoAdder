package xyz.nexoria.nexoadder;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Converts ItemsAdder "contents" into plugins/NexoAdder/imported. Never writes to ItemsAdder. */
final class Importer {
    private final Path contents, out, assets;
    private final YamlConfiguration result = new YamlConfiguration();
    private final Map<String, String> dictionary = new HashMap<>();
    private final JsonArray fonts = new JsonArray();
    private final YamlConfiguration glyphNames = new YamlConfiguration();
    private YamlConfiguration glyphCache = new YamlConfiguration();
    final List<String> problems = new ArrayList<>();
    private final Map<Path, String> legacyModels = new LinkedHashMap<>();
    int items, glyphs;

    Importer(File itemsAdder, File nexo) {
        contents = itemsAdder.toPath().resolve("contents");
        out = nexo.toPath().resolve("imported");
        assets = out.resolve("assets");
    }

    void run() throws IOException {
        if (!Files.isDirectory(contents)) throw new IOException("Not found: " + contents);
        if (Files.exists(out)) {
            try (Stream<Path> old = Files.walk(out)) {
                for (Path p : old.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        Files.createDirectories(assets);
        Path storage = contents.resolveSibling("storage");
        // The characters ItemsAdder actually assigned, so existing ranks and menus keep working
        glyphCache = YamlConfiguration.loadConfiguration(storage.resolve("font_images_unicode_cache.yml").toFile());

        List<Path> files;
        try (Stream<Path> walk = Files.walk(contents)) {
            files = walk.filter(Files::isRegularFile).sorted().toList();
        }

        // 1. resource pack files. ItemsAdder accepts three folder layouts.
        for (Path file : files) {
            List<String> parts = new ArrayList<>();
            contents.relativize(file).forEach(p -> parts.add(p.toString()));
            if (parts.size() < 3) continue;
            String folder = parts.get(0);
            String target;
            boolean legacyLayout = false;
            if (parts.get(1).equals("resourcepack")) {
                if (parts.size() < 4) continue;
                // resourcepack/assets/<ns>/...  or  resourcepack/<ns>/...
                target = String.join("/", parts.subList(parts.get(2).equals("assets") ? 3 : 2, parts.size()));
            } else if (parts.get(1).equals("textures") || parts.get(1).equals("models") || parts.get(1).equals("sounds")) {
                // <folder>/textures/...  where the folder name is the namespace
                target = folder + "/" + String.join("/", parts.subList(1, parts.size()));
                legacyLayout = true;
            } else continue;
            Path to = assets.resolve(target);
            Files.createDirectories(to.getParent());
            Files.copy(file, to, StandardCopyOption.REPLACE_EXISTING);
            if (legacyLayout && target.endsWith(".json")) legacyModels.put(to, folder);
            if (target.endsWith(".mcmeta")) {
                // Minecraft rejects "true" in quotes, and the texture then shows purple and black
                String meta = Files.readString(to);
                Files.writeString(to, meta.replaceAll(
                        "\"(interpolate|blur|clamp)\"\\s*:\\s*\"(true|false)\"", "\"$1\": $2"));
            }
        }
        // Old-layout models may name their textures without a namespace
        for (var entry : legacyModels.entrySet()) qualify(entry.getKey(), entry.getValue());

        // 2. configs
        List<YamlConfiguration> configs = new ArrayList<>();
        // ItemsAdder's own configs: only their font images (menu backgrounds etc.) are wanted
        Set<YamlConfiguration> internal = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Path file : files) {
            if (!file.toString().endsWith(".yml")) continue;
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.loadFromString(Files.readString(file).replace("\uFEFF", ""));
            } catch (Exception e) {
                problems.add("Unreadable: " + file);
                continue;
            }
            ConfigurationSection words = y.getConfigurationSection("dictionary");
            if (words != null) {
                if (file.getFileName().toString().equals("en.yml"))
                    words.getKeys(false).forEach(k -> dictionary.put(k, words.getString(k)));
            } else {
                configs.add(y);
                if (contents.relativize(file).startsWith("_iainternal")) internal.add(y);
            }
        }

        for (YamlConfiguration y : configs) {
            String ns = y.getString("info.namespace");
            if (ns == null) continue;
            ConfigurationSection images = y.getConfigurationSection("font_images");
            if (images != null)
                for (String id : images.getKeys(false)) glyph(ns, id, images.getConfigurationSection(id));
            if (internal.contains(y)) continue;
            equipment(ns, y.getConfigurationSection("equipments"));
            equipment(ns, y.getConfigurationSection("armors_rendering"));
            ConfigurationSection list = y.getConfigurationSection("items");
            if (list != null)
                for (String id : list.getKeys(false)) item(ns, id, list.getConfigurationSection(id));
        }
        // Characters ItemsAdder assigned that no config defines any more
        for (String key : glyphCache.getKeys(false))
            if (!glyphNames.contains(key)) problems.add("Glyph in storage but not imported: " + key);

        JsonObject advances = new JsonObject();
        for (int bit = 0; bit <= 10; bit++) {
            advances.addProperty(String.valueOf((char) (0xF800 + bit)), -(1 << bit));
            advances.addProperty(String.valueOf((char) (0xF820 + bit)), 1 << bit);
        }
        JsonObject spaces = new JsonObject();
        spaces.addProperty("type", "space");
        spaces.add("advances", advances);
        fonts.add(spaces);
        glyphNames.save(out.resolve("glyphs.yml").toFile());
        legacy(storage.resolve("items_ids_cache.yml"));

        // Menu plugins type spacing characters in the default font, but some packs define them separately
        Path fontDir = assets.resolve("minecraft/font");
        if (Files.isDirectory(fontDir)) {
            List<Path> extra;
            try (Stream<Path> list = Files.list(fontDir)) {
                extra = list.filter(p -> p.toString().endsWith(".json")
                        && !p.getFileName().toString().equals("default.json")).sorted().toList();
            }
            for (Path file : extra)
                for (var provider : json(file).getAsJsonArray("providers"))
                    if (provider.getAsJsonObject().get("type").getAsString().equals("space")) fonts.add(provider);
        }

        JsonObject font = new JsonObject();
        font.add("providers", fonts);
        write(out.resolve("font.json"), new Gson().toJson(font));
        atlas();
        result.save(out.resolve("items.yml").toFile());
    }

    private static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file).replace("\uFEFF", "")).getAsJsonObject();
    }

    private void qualify(Path model, String ns) throws IOException {
        try {
            JsonObject root = json(model);
            JsonObject textures = root.getAsJsonObject("textures");
            if (textures == null) return;
            for (String key : List.copyOf(textures.keySet())) {
                String value = textures.get(key).getAsString();
                if (!value.startsWith("#") && !value.contains(":")
                        && Files.exists(assets.resolve(ns + "/textures/" + value + ".png")))
                    textures.addProperty(key, ns + ":" + value);
            }
            write(model, new Gson().toJson(root));
        } catch (RuntimeException e) {
            problems.add("Bad model: " + model);
        }
    }

    /**
     * Minecraft only loads textures from item/ and block/ by default. Every other
     * texture a model uses has to be listed in an atlas, or it shows purple and black.
     */
    private void atlas() throws IOException {
        Set<String> sprites = new TreeSet<>();
        List<Path> models;
        try (Stream<Path> walk = Files.walk(assets)) {
            models = walk.filter(p -> p.toString().endsWith(".json")
                    && assets.relativize(p).getNameCount() > 2
                    && assets.relativize(p).getName(1).toString().equals("models")).toList();
        }
        for (Path model : models) {
            try {
                JsonObject textures = json(model).getAsJsonObject("textures");
                if (textures == null) continue;
                for (var texture : textures.entrySet()) {
                    String value = texture.getValue().getAsString();
                    if (value.startsWith("#")) continue;
                    String[] id = value.contains(":") ? value.split(":", 2) : new String[]{"minecraft", value};
                    if (id[1].startsWith("item/") || id[1].startsWith("block/")) continue;
                    if (Files.exists(assets.resolve(id[0] + "/textures/" + id[1] + ".png")))
                        sprites.add(id[0] + ":" + id[1]);
                    else if (!id[0].equals("minecraft"))
                        problems.add("Missing texture " + value + " used by " + assets.relativize(model));
                }
            } catch (RuntimeException e) {
                problems.add("Bad model: " + model);
            }
        }
        Path file = assets.resolve("minecraft/atlases/blocks.json");
        JsonObject root = Files.exists(file) ? json(file) : new JsonObject();
        if (!root.has("sources")) root.add("sources", new JsonArray());
        for (String sprite : sprites) {
            JsonObject source = new JsonObject();
            source.addProperty("type", "minecraft:single");
            source.addProperty("resource", sprite);
            root.getAsJsonArray("sources").add(source);
        }
        write(file, new Gson().toJson(root));
    }

    private void legacy(Path cache) throws IOException {
        YamlConfiguration old = YamlConfiguration.loadConfiguration(cache.toFile());
        YamlConfiguration map = new YamlConfiguration();
        for (String material : old.getKeys(false)) {
            ConfigurationSection ids = old.getConfigurationSection(material);
            if (ids == null) continue;
            ids.getKeys(false).forEach(id -> map.set(material + "." + ids.getInt(id), id));
        }
        map.save(out.resolve("legacy.yml").toFile());
    }

    private void item(String ns, String id, ConfigurationSection s) throws IOException {
        if (s == null || !s.getBoolean("enabled", true)) return;
        if (!ns.matches("[a-z0-9_.-]+") || !id.matches("[a-z0-9_-]+")) {
            problems.add("Invalid id: " + ns + ":" + id);
            return;
        }
        String material = s.getString("resource.material", "PAPER");
        String model = s.getString("resource.model_path");
        if (model == null || s.getBoolean("resource.generate")) {
            List<String> textures = s.getStringList("resource.textures");
            String texture = textures.isEmpty()
                    ? s.getString("resource.texture", model != null ? model : id) : textures.get(0);
            texture = texture.replace(".png", "");
            model = "nexo_generated/" + id;
            String parent = material.matches(".*(SWORD|AXE|HOE|SHOVEL)") ? "handheld" : "generated";
            write(assets.resolve(ns + "/models/" + model + ".json"),
                    "{\"parent\":\"minecraft:item/" + parent + "\",\"textures\":{\"layer0\":\"" + ns + ":" + texture + "\"}}");
        }
        model = model.replace(".json", "");
        write(assets.resolve(ns + "/items/" + id + ".json"), "{\"model\":" + definition(ns, model, material) + "}");

        String path = "items." + ns.replace(".", "_") + "." + id;
        ConfigurationSection to = result.createSection(path);
        String name = s.getString("display_name", s.getString("name", id));
        to.set("name", dictionary.getOrDefault(name, name));
        to.set("legacy", true);
        to.set("material", material);
        if (s.contains("lore")) to.set("lore", s.getStringList("lore").stream()
                .map(line -> dictionary.getOrDefault(line, line)).toList());
        if (s.contains("durability.max_custom_durability"))
            to.set("durability", s.getInt("durability.max_custom_durability"));
        ConfigurationSection modifiers = s.getConfigurationSection("attribute_modifiers");
        if (modifiers != null)
            for (String key : modifiers.getKeys(true))
                if (!modifiers.isConfigurationSection(key)) to.set("attributes." + key, modifiers.get(key));
        String armor = s.getString("specific_properties.armor.custom_armor", s.getString("equipment.id"));
        if (armor != null) {
            to.set("armor", armor.contains(":") ? armor : ns + ":" + armor);
        }
        if (s.getBoolean("behaviours.hat")) to.set("hat", true);
        if (s.contains("behaviours.furniture")) {
            to.set("furniture", true);
            to.set("solid", s.getBoolean("behaviours.furniture.solid"));
        }
        items++;
    }

    private String ref(String ns, String model) {
        return "{\"type\":\"minecraft:model\",\"model\":\"" + ns + ":" + model + "\"}";
    }

    /** The state model if ItemsAdder's suffixed file exists, else the base model. */
    private String variant(String ns, String model, String suffix) {
        boolean exists = Files.exists(assets.resolve(ns + "/models/" + model + suffix + ".json"));
        return ref(ns, exists ? model + suffix : model);
    }

    private String definition(String ns, String model, String material) {
        String base = ref(ns, model);
        String condition = "{\"type\":\"minecraft:condition\",\"property\":\"minecraft:";
        return switch (material) {
            case "SHIELD" -> condition + "using_item\",\"on_false\":" + base
                    + ",\"on_true\":" + variant(ns, model, "_blocking") + "}";
            case "FISHING_ROD" -> condition + "fishing_rod/cast\",\"on_false\":" + base
                    + ",\"on_true\":" + variant(ns, model, "_cast") + "}";
            case "BOW" -> condition + "using_item\",\"on_false\":" + base
                    + ",\"on_true\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:use_duration\",\"scale\":0.05,"
                    + "\"fallback\":" + variant(ns, model, "_0") + ",\"entries\":[{\"threshold\":0.65,\"model\":"
                    + variant(ns, model, "_1") + "},{\"threshold\":0.9,\"model\":" + variant(ns, model, "_2") + "}]}}";
            case "CROSSBOW" -> "{\"type\":\"minecraft:select\",\"property\":\"minecraft:charge_type\",\"cases\":["
                    + "{\"when\":\"arrow\",\"model\":" + variant(ns, model, "_charged") + "},"
                    + "{\"when\":\"rocket\",\"model\":" + variant(ns, model, "_firework") + "}],"
                    + "\"fallback\":" + condition + "using_item\",\"on_false\":" + base
                    + ",\"on_true\":{\"type\":\"minecraft:range_dispatch\",\"property\":\"minecraft:crossbow/pull\","
                    + "\"fallback\":" + variant(ns, model, "_0") + ",\"entries\":[{\"threshold\":0.58,\"model\":"
                    + variant(ns, model, "_1") + "},{\"threshold\":1.0,\"model\":" + variant(ns, model, "_2") + "}]}}}";
            default -> base;
        };
    }

    private void equipment(String ns, ConfigurationSection list) throws IOException {
        if (list == null) return;
        for (String name : list.getKeys(false)) {
            JsonObject layers = new JsonObject();
            layer(ns, name, list.getString(name + ".layer_1"), "humanoid", layers);
            layer(ns, name, list.getString(name + ".layer_2"), "humanoid_leggings", layers);
            JsonObject json = new JsonObject();
            json.add("layers", layers);
            write(assets.resolve(ns + "/equipment/" + name + ".json"), new Gson().toJson(json));
        }
    }

    private void layer(String ns, String name, String texture, String type, JsonObject layers) throws IOException {
        if (texture == null) return;
        Path from = assets.resolve(ns + "/textures/" + texture.replace(".png", "") + ".png");
        if (!Files.exists(from)) {
            problems.add("Missing armor texture: " + from);
            return;
        }
        Path to = assets.resolve(ns + "/textures/entity/equipment/" + type + "/" + name + ".png");
        Files.createDirectories(to.getParent());
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
        JsonObject entry = new JsonObject();
        entry.addProperty("texture", ns + ":" + name);
        JsonArray array = new JsonArray();
        array.add(entry);
        layers.add(type, array);
    }

    private void glyph(String ns, String id, ConfigurationSection s) {
        String symbol = glyphCache.getString(ns + ":" + id, s == null ? null : s.getString("symbol"));
        String path = s == null ? null : s.getString("path");
        if (symbol == null || path == null) {
            problems.add("Font image without symbol: " + ns + ":" + id);
            return;
        }
        String file = path.replace(".png", "") + ".png";
        if (!Files.exists(assets.resolve(ns + "/textures/" + file))) {
            problems.add("Missing font texture: " + ns + ":" + file);
            return;
        }
        int height = s.getInt("scale_ratio", 9);
        JsonObject provider = new JsonObject();
        provider.addProperty("type", "bitmap");
        provider.addProperty("file", ns + ":" + file);
        provider.addProperty("height", height);
        provider.addProperty("ascent", Math.min(height, s.getInt("y_position", 8)));
        JsonArray chars = new JsonArray();
        chars.add(symbol);
        provider.add("chars", chars);
        fonts.add(provider);
        glyphNames.set(ns + ":" + id, symbol);
        if (!glyphNames.contains(id)) glyphNames.set(id, symbol);
        else problems.add("Two images named " + id + ", use %img_" + ns + ":" + id + "%");
        glyphs++;
    }

    /** Merges imported assets into the pack. Returns the font providers to add to default.json. */
    static List<String> pack(File data, Set<String> written, Sink sink) throws IOException {
        List<String> providers = new ArrayList<>();
        Path root = data.toPath().resolve("imported");
        if (!Files.isDirectory(root)) return providers;
        List<Path> fontFiles = new ArrayList<>(List.of(root.resolve("font.json")));
        try (Stream<Path> walk = Files.walk(root.resolve("assets"))) {
            for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
                String name = "assets/" + root.resolve("assets").relativize(file).toString().replace('\\', '/');
                if (name.equals("assets/minecraft/font/default.json")) fontFiles.add(file);
                else if (written.add(name)) sink.put(name, Files.readAllBytes(file));
            }
        }
        for (Path file : fontFiles) {
            if (!Files.exists(file)) continue;
            String text = Files.readString(file, StandardCharsets.UTF_8).replace("\uFEFF", "");
            JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("providers")
                    .forEach(p -> providers.add(p.toString()));
        }
        return providers;
    }

    interface Sink {
        void put(String path, byte[] bytes) throws IOException;
    }

    private static void write(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }
}
