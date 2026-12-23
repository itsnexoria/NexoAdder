package xyz.nexoria.nexoadder;

import com.google.gson.*;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Builds the Geyser v2 item mappings and a Bedrock pack with item icons from the generated Java pack. */
final class Bedrock {
    final List<String> needIcons = new ArrayList<>();
    int count;
    private ZipFile javaPack;

    void build(File data, Map<String, ItemStack> items) throws IOException {
        Path out = data.toPath().resolve("bedrock");
        Files.createDirectories(out);
        JsonObject mappings = new JsonObject();
        JsonObject textureData = new JsonObject();

        try (ZipFile source = new ZipFile(new File(data, "generated/pack.zip"));
             ZipOutputStream pack = new ZipOutputStream(Files.newOutputStream(out.resolve("nexoadder.mcpack")))) {
            javaPack = source;
            for (var entry : items.entrySet()) {
                String[] id = entry.getKey().split(":", 2);
                String key = id[0] + "." + id[1].replace('/', '_');
                BufferedImage icon = icon(data, id[0], id[1]);
                if (icon == null) continue;

                ByteArrayOutputStream png = new ByteArrayOutputStream();
                ImageIO.write(icon, "png", png);
                put(pack, "textures/items/" + key + ".png", png.toByteArray());
                JsonObject texture = new JsonObject();
                texture.addProperty("textures", "textures/items/" + key);
                textureData.add(key, texture);

                ItemStack item = entry.getValue();
                String base = item.getType().getKey().toString();
                if (!mappings.has(base)) mappings.add(base, new JsonArray());
                mappings.getAsJsonArray(base).add(definition(entry.getKey(), key, item));
                count++;
            }

            JsonObject atlas = new JsonObject();
            atlas.addProperty("resource_pack_name", "nexoadder");
            atlas.addProperty("texture_name", "atlas.items");
            atlas.add("texture_data", textureData);
            put(pack, "textures/item_texture.json", bytes(atlas));
            put(pack, "manifest.json", manifest());
        }

        JsonObject root = new JsonObject();
        root.addProperty("format_version", 2);
        root.add("items", mappings);
        Files.write(out.resolve("geyser_mappings.json"), bytes(root));
        Files.write(out.resolve("needs-icons.txt"), needIcons);
    }

    private JsonObject definition(String model, String key, ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        JsonObject def = new JsonObject();
        def.addProperty("type", "definition");
        def.addProperty("model", model);
        def.addProperty("bedrock_identifier", "nexoadder:" + key);
        JsonObject options = new JsonObject();
        options.addProperty("icon", key);
        options.addProperty("creative_category", "items");
        options.addProperty("display_handheld",
                item.getType().name().matches(".*(SWORD|AXE|HOE|SHOVEL)|MACE|TRIDENT"));
        def.add("bedrock_options", options);

        JsonObject components = new JsonObject();
        if (meta.hasMaxStackSize()) components.addProperty("minecraft:max_stack_size", meta.getMaxStackSize());
        if (meta instanceof Damageable d && d.hasMaxDamage())
            components.addProperty("minecraft:max_damage", d.getMaxDamage());
        Material type = item.getType();
        // Hats: a wearable base item that normally stacks
        if (!type.getEquipmentSlot().isArmor() && meta.hasEquippable()) {
            JsonObject equippable = new JsonObject();
            equippable.addProperty("slot", "head");
            components.add("minecraft:equippable", equippable);
            components.addProperty("minecraft:max_stack_size", 1);
        }
        if (!components.isEmpty()) def.add("components", components);
        return def;
    }

    /** bedrock-icons/<ns>/<id>.png wins; otherwise the texture of the Java model. */
    private BufferedImage icon(File data, String ns, String id) throws IOException {
        File custom = new File(data, "bedrock-icons/" + ns + "/" + id + ".png");
        if (custom.isFile()) return ImageIO.read(custom);
        JsonElement definition = read("assets/" + ns + "/items/" + id + ".json");
        String model = definition == null ? null : firstModel(definition);

        Map<String, String> textures = new LinkedHashMap<>();
        boolean solid = false;
        for (int depth = 0; model != null && depth < 8; depth++) {
            JsonElement json = read(path(model, "models", ".json"));
            if (json == null) break;
            JsonObject object = json.getAsJsonObject();
            solid |= object.has("elements");
            if (object.has("textures"))
                object.getAsJsonObject("textures").entrySet()
                        .forEach(t -> textures.putIfAbsent(t.getKey(), t.getValue().getAsString()));
            model = object.has("parent") ? object.get("parent").getAsString() : null;
        }
        String texture = textures.get("layer0");
        if (texture == null)
            texture = textures.entrySet().stream()
                    .filter(t -> !t.getKey().equals("particle") && !t.getValue().startsWith("#"))
                    .map(Map.Entry::getValue).findFirst().orElse(null);
        if (texture == null) return null;

        ZipEntry entry = javaPack.getEntry(path(texture, "textures", ".png"));
        if (entry == null) return null;
        // A 3D model's texture sheet is only a stand-in for a drawn icon
        if (solid) needIcons.add(ns + "/" + id);
        try (InputStream in = javaPack.getInputStream(entry)) {
            BufferedImage image = ImageIO.read(in);
            if (image != null && image.getHeight() > image.getWidth())
                image = image.getSubimage(0, 0, image.getWidth(), image.getWidth()); // first animation frame
            return image;
        }
    }

    private static String path(String reference, String folder, String extension) {
        String[] parts = reference.contains(":") ? reference.split(":", 2) : new String[]{"minecraft", reference};
        return "assets/" + parts[0] + "/" + folder + "/" + parts[1] + extension;
    }

    private static String firstModel(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject o = element.getAsJsonObject();
            if (o.has("type") && o.get("type").getAsString().equals("minecraft:model"))
                return o.get("model").getAsString();
            for (var child : o.entrySet()) {
                String found = firstModel(child.getValue());
                if (found != null) return found;
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                String found = firstModel(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private JsonElement read(String path) throws IOException {
        ZipEntry entry = javaPack.getEntry(path);
        if (entry == null) return null;
        try (InputStream in = javaPack.getInputStream(entry)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\uFEFF", ""));
        }
    }

    private static byte[] manifest() {
        // The version must rise on every build or Bedrock clients keep their cached pack
        long now = System.currentTimeMillis() / 1000;
        String version = "[1," + now / 86400 + "," + now % 86400 + "]";
        String header = UUID.nameUUIDFromBytes("nexoadder-pack".getBytes(StandardCharsets.UTF_8)).toString();
        String module = UUID.nameUUIDFromBytes("nexoadder-module".getBytes(StandardCharsets.UTF_8)).toString();
        return ("{\"format_version\":2,\"header\":{\"name\":\"NexoAdder\",\"description\":\"NexoAdder items\",\"uuid\":\""
                + header + "\",\"version\":" + version + ",\"min_engine_version\":[1,21,0]},"
                + "\"modules\":[{\"type\":\"resources\",\"uuid\":\"" + module + "\",\"version\":" + version + "}]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bytes(JsonObject json) {
        return new GsonBuilder().setPrettyPrinting().create().toJson(json).getBytes(StandardCharsets.UTF_8);
    }

    private static void put(ZipOutputStream zip, String path, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(bytes);
        zip.closeEntry();
    }
}
