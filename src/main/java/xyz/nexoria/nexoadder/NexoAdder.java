package xyz.nexoria.nexoadder;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.security.MessageDigest;
import java.nio.file.Files;
import java.util.*;

public final class NexoAdder extends JavaPlugin implements Listener {
    private final Map<String, ItemStack> items = new LinkedHashMap<>();
    private final List<NamespacedKey> recipes = new ArrayList<>();
    private final CustomBlocks blocks = new CustomBlocks(this);
    private byte[] packHash;
    private final Map<String, Character> emojis = new LinkedHashMap<>();
    private PackHost host;
    private final LegacyConverter converter = new LegacyConverter(this);
    private YamlConfiguration glyphs = new YamlConfiguration();
    private final OrePopulator ores = new OrePopulator();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "items.yml").exists()) {
            saveResource("items.yml", false);
            saveResource("textures/ruby.png", false);
        }
        if (!new File(getDataFolder(), "textures/ruby_block.png").exists())
            saveResource("textures/ruby_block.png", false);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(blocks, this);
        getServer().getPluginManager().registerEvents(new Furniture(this), this);
        getServer().getPluginManager().registerEvents(new Extras(this), this);
        if (!new File(getDataFolder(), "emojis.yml").exists()) saveResource("emojis.yml", false);
        for (String file : List.of("textures/ruby_ore.png", "textures/armor/ruby.png", "textures/armor/ruby_leggings.png"))
            if (!new File(getDataFolder(), file).exists()) saveResource(file, false);
        load();
        Bukkit.getWorlds().forEach(w -> w.getPopulators().add(ores));
        getServer().getPluginManager().registerEvents(ores, this);
        NexoAdderAPI.plugin = this;
        getServer().getPluginManager().registerEvents(converter, this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) new Placeholders(this).register();
    }

    @Override
    public void onDisable() {
        Bukkit.getWorlds().forEach(w -> w.getPopulators().remove(ores));
        NexoAdderAPI.plugin = null;
        if (host != null) host.stop();
    }

    Map<String, ItemStack> items() { return items; }

    Map<String, Character> emojis() { return emojis; }

    private final Map<String, ConfigurationSection> definitions = new HashMap<>();

    ConfigurationSection definition(String key) {
        return definitions.get(key);
    }

    String glyph(String name) {
        Character own = emojis.get(name);
        return own != null ? own.toString() : glyphs.getString(name);
    }

    private String packUrl() {
        String url = getConfig().getString("pack.url", "");
        String address = getConfig().getString("pack.host.address", "");
        if (url.isEmpty() && host != null && !address.isEmpty())
            url = "http://" + address + ":" + getConfig().getInt("pack.host.port", 8163) + "/pack.zip";
        return url;
    }

    private void sendPack(Player p) {
        String url = packUrl();
        if (!url.isEmpty() && packHash != null) p.setResourcePack(url, packHash);
    }

    private void load() {
        reloadConfig();
        // Adds settings introduced by updates; existing values are kept
        getConfig().options().copyDefaults(true);
        saveConfig();
        recipes.forEach(Bukkit::removeRecipe);
        recipes.clear();
        items.clear();
        definitions.clear();
        blocks.clear();
        packHash = null;

        String ns = getConfig().getString("namespace", "nexoadder");
        ConfigurationSection root = YamlConfiguration
                .loadConfiguration(new File(getDataFolder(), "items.yml"))
                .getConfigurationSection("items");
        loadImported();
        converter.load();
        glyphs = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "imported/glyphs.yml"));
        if (root == null) root = new YamlConfiguration();

        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            Material material = Material.matchMaterial(s.getString("material", "PAPER"));
            if (!id.matches("[a-z0-9_]+") || material == null) {
                getLogger().warning("Skipping invalid item: " + id);
                continue;
            }
            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            meta.itemName(MiniMessage.miniMessage().deserialize(s.getString("name", id)));
            meta.setItemModel(new NamespacedKey(ns, id));
            item.setItemMeta(meta);
            if (s.contains("block")) {
                if (material != Material.NOTE_BLOCK || !blocks.register(s.getInt("block"), item, s)) {
                    getLogger().warning("Skipping block " + id + ": needs material NOTE_BLOCK and a unique block: 0-23");
                    continue;
                }
            }
            applyOptions(item, s);
            items.put(ns + ":" + id, item);
            definitions.put(ns + ":" + id, s);
        }

        ores.load(root);

        // Recipes load after all items so they can reference each other
        for (String id : root.getKeys(false)) {
            ConfigurationSection r = root.getConfigurationSection(id + ".recipe");
            if (r == null || !items.containsKey(ns + ":" + id)) continue;
            try {
                NamespacedKey key = new NamespacedKey(this, id);
                String type = r.getString("type", "shaped");
                if (!type.equals("shaped")) {
                    ItemStack result = items.get(ns + ":" + id).asQuantity(r.getInt("amount", 1));
                    if (type.equals("furnace")) {
                        Bukkit.addRecipe(new FurnaceRecipe(key, result, choice(r.getString("input")),
                                (float) r.getDouble("xp", 0.1), r.getInt("time", 200)));
                    } else {
                        ShapelessRecipe shapeless = new ShapelessRecipe(key, result);
                        r.getStringList("ingredients").forEach(v -> shapeless.addIngredient(choice(v)));
                        Bukkit.addRecipe(shapeless);
                    }
                    recipes.add(key);
                    continue;
                }
                ShapedRecipe recipe = new ShapedRecipe(key, items.get(ns + ":" + id));
                recipe.shape(r.getStringList("shape").toArray(String[]::new));
                ConfigurationSection in = r.getConfigurationSection("ingredients");
                for (String c : in.getKeys(false)) {
                    recipe.setIngredient(c.charAt(0), choice(in.getString(c)));
                }
                Bukkit.addRecipe(recipe);
                recipes.add(key);
            } catch (Exception e) {
                getLogger().warning("Bad recipe for " + id + ": " + e.getMessage());
            }
        }

        try {
            emojis.clear();
            ConfigurationSection icons = YamlConfiguration
                    .loadConfiguration(new File(getDataFolder(), "emojis.yml"))
                    .getConfigurationSection("emojis");
            char next = '\uE900'; // above ItemsAdder's range
            if (icons != null)
                for (String name : icons.getKeys(false))
                    if (name.matches("[a-z0-9_]+") && new File(getDataFolder(),
                            "textures/" + icons.getString(name + ".texture")).isFile())
                        emojis.put(name, next++);
            File zip = PackBuilder.build(getDataFolder(), ns, root, icons, emojis);
            packHash = MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(zip.toPath()));
        } catch (Exception e) {
            getLogger().severe("Pack build failed: " + e.getMessage());
        }
        if (host != null) host.stop();
        host = null;
        if (getConfig().getBoolean("pack.host.enabled")) {
            try {
                host = new PackHost(new File(getDataFolder(), "generated/pack.zip"),
                        getConfig().getInt("pack.host.port", 8163));
            } catch (Exception e) {
                getLogger().severe("Pack host failed: " + e.getMessage());
            }
        }
        Bukkit.getOnlinePlayers().forEach(this::sendPack);
        getLogger().info("Loaded " + items.size() + " items");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendPack(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length > 0 ? args[0] : "";
        switch (sub) {
            case "reload" -> { load(); sender.sendMessage("Reloaded " + items.size() + " items."); }
            case "list" -> sender.sendMessage(String.join(", ", items.keySet()));
            case "import" -> {
                try {
                    Importer importer = new Importer(new File(getDataFolder().getParentFile(), "ItemsAdder"), getDataFolder());
                    importer.run();
                    importer.problems.forEach(getLogger()::warning);
                    load();
                    sender.sendMessage("Imported " + importer.items + " items and " + importer.glyphs
                            + " font images. Problems: " + importer.problems.size() + " (see console).");
                } catch (Exception e) {
                    getLogger().log(java.util.logging.Level.SEVERE, "Import failed", e);
                    sender.sendMessage("Import failed, see console.");
                }
            }
            case "scan" -> {
                try {
                    int found = Scanner.scan(getDataFolder().getParentFile().toPath(), getDataFolder().toPath());
                    sender.sendMessage(found + " lines need attention, see plugins/NexoAdder/scan-report.txt");
                } catch (Exception e) {
                    getLogger().log(java.util.logging.Level.SEVERE, "Scan failed", e);
                    sender.sendMessage("Scan failed, see console.");
                }
            }
            case "bedrock" -> {
                try {
                    Bedrock bedrock = new Bedrock();
                    bedrock.build(getDataFolder(), items);
                    sender.sendMessage("Bedrock: " + bedrock.count + " items written to plugins/NexoAdder/bedrock, "
                            + bedrock.needIcons.size() + " need drawn icons (needs-icons.txt).");
                } catch (Exception e) {
                    getLogger().log(java.util.logging.Level.SEVERE, "Bedrock build failed", e);
                    sender.sendMessage("Bedrock build failed, see console.");
                }
            }
            case "menu" -> {
                if (sender instanceof Player p) Extras.openMenu(this, p, 0);
            }
            case "emojis" -> sender.sendMessage(emojis.isEmpty() ? "None."
                    : ":" + String.join(": :", emojis.keySet()) + ":");
            case "sound" -> {
                Player p = args.length > 2 ? Bukkit.getPlayerExact(args[1]) : null;
                if (p == null) return false;
                p.playSound(p.getLocation(), getConfig().getString("namespace", "nexoadder") + ":" + args[2], 1, 1);
            }
            case "give" -> {
                if (args.length < 3) return false;
                Player p = Bukkit.getPlayerExact(args[1]);
                ItemStack item = items.get(args[2].contains(":") ? args[2]
                        : getConfig().getString("namespace", "nexoadder") + ":" + args[2]);
                if (p == null || item == null) sender.sendMessage("Unknown player or item.");
                else {
                    ItemStack stack = item.clone();
                    if (args.length > 3 && args[3].matches("\\d{1,3}")) stack.setAmount(Math.max(1, Integer.parseInt(args[3])));
                    p.getInventory().addItem(stack);
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private void loadImported() {
        ConfigurationSection all = YamlConfiguration
                .loadConfiguration(new File(getDataFolder(), "imported/items.yml"))
                .getConfigurationSection("items");
        if (all == null) return;
        for (String ns : all.getKeys(false)) {
            for (String id : all.getConfigurationSection(ns).getKeys(false)) {
                ConfigurationSection s = all.getConfigurationSection(ns + "." + id);
                try {
                    Material material = Material.matchMaterial(s.getString("material", "PAPER"));
                    ItemStack item = new ItemStack(material);
                    ItemMeta meta = item.getItemMeta();
                    meta.itemName(legacy(s.getString("name", id)));
                    meta.setItemModel(new NamespacedKey(ns, id));
                    item.setItemMeta(meta);
                    applyOptions(item, s);
                    items.put(ns + ":" + id, item);
                    definitions.put(ns + ":" + id, s);
                } catch (Exception e) {
                    getLogger().warning("Bad imported item " + ns + ":" + id + ": " + e.getMessage());
                }
            }
        }
    }

    private static Component legacy(String text) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text.replace('\u00a7', '&'))
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private RecipeChoice choice(String value) {
        ItemStack custom = items.get(value);
        return custom != null ? new RecipeChoice.ExactChoice(custom)
                : new RecipeChoice.MaterialChoice(Material.matchMaterial(value));
    }

    private void applyOptions(ItemStack item, ConfigurationSection s) {
        ItemMeta meta = item.getItemMeta();
        if (s.contains("lore")) meta.lore(s.getStringList("lore").stream()
                .map(line -> s.getBoolean("legacy") ? legacy(line) : MiniMessage.miniMessage().deserialize(line))
                .toList());
        if (s.contains("durability") && meta instanceof Damageable damageable) {
            damageable.setMaxDamage(s.getInt("durability"));
            meta.setMaxStackSize(1);
        }
        ConfigurationSection attributes = s.getConfigurationSection("attributes");
        if (attributes != null) addAttributes(meta, attributes);
        if (s.getBoolean("glow")) meta.setEnchantmentGlintOverride(true);
        if (s.getBoolean("unbreakable")) meta.setUnbreakable(true);
        if (s.contains("max-stack")) meta.setMaxStackSize(Math.max(1, Math.min(99, s.getInt("max-stack"))));
        item.setItemMeta(meta);
        if (s.contains("armor") || s.getBoolean("hat")) {
            EquipmentSlot slot = s.getBoolean("hat") ? EquipmentSlot.HEAD : item.getType().getEquipmentSlot();
            var equippable = Equippable.equippable(slot);
            String armor = s.getString("armor");
            if (armor != null) equippable.assetId(NamespacedKey.fromString(armor.contains(":") ? armor
                    : getConfig().getString("namespace", "nexoadder") + ":" + armor));
            item.setData(DataComponentTypes.EQUIPPABLE, equippable.build());
        }
        if (s.contains("food")) {
            item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().build());
            item.setData(DataComponentTypes.FOOD, FoodProperties.food()
                    .nutrition(s.getInt("food.nutrition", 4))
                    .saturation((float) s.getDouble("food.saturation", 2))
                    .canAlwaysEat(s.getBoolean("food.always")).build());
        }
    }

    private void addAttributes(ItemMeta meta, ConfigurationSection slots) {
        for (String slot : slots.getKeys(false)) {
            EquipmentSlotGroup group = EquipmentSlotGroup.getByName(slot);
            ConfigurationSection values = slots.getConfigurationSection(slot);
            if (group == null || values == null) continue;
            for (String name : values.getKeys(false)) {
                Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(name));
                if (attribute != null) meta.addAttributeModifier(attribute, new AttributeModifier(
                        new NamespacedKey(this, slot + "_" + name), values.getDouble(name),
                        AttributeModifier.Operation.ADD_NUMBER, group));
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        List<String> options = switch (args.length) {
            case 1 -> List.of("give", "import", "scan", "bedrock", "menu", "list", "emojis", "sound", "reload");
            case 3 -> args[0].equals("give") ? List.copyOf(items.keySet()) : List.of();
            default -> null;
        };
        return options == null ? null
                : options.stream().filter(o -> o.contains(args[args.length - 1])).toList();
    }
}
