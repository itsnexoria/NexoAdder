package xyz.nexoria.nexoadder;

import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Re-points old ItemsAdder stacks (material + custom model data) at the new model. Nothing else changes. */
final class LegacyConverter implements Listener {
    private final NexoAdder plugin;
    private YamlConfiguration map = new YamlConfiguration();

    LegacyConverter(NexoAdder plugin) {
        this.plugin = plugin;
    }

    void load() {
        map = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "imported/legacy.yml"));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        convert(e.getPlayer().getInventory());
        convert(e.getPlayer().getEnderChest());
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        convert(e.getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player) || !plugin.getConfig().getBoolean("convert-old-items")) return;
        ItemStack stack = e.getItem().getItemStack();
        if (convert(stack)) e.getItem().setItemStack(stack);
    }

    private void convert(Inventory inventory) {
        if (!plugin.getConfig().getBoolean("convert-old-items")) return;
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (contents[slot] != null && convert(contents[slot])) inventory.setItem(slot, contents[slot]);
        }
    }

    @SuppressWarnings("deprecation")
    private boolean convert(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        if (convertStored(meta)) {
            item.setItemMeta(meta);
            meta = item.getItemMeta();
            convertSelf(item, meta);
            return true;
        }
        return convertSelf(item, meta);
    }

    /** Items inside shulker boxes and bundles. */
    private boolean convertStored(ItemMeta meta) {
        boolean changed = false;
        if (meta instanceof BlockStateMeta box && box.hasBlockState()
                && box.getBlockState() instanceof ShulkerBox shulker) {
            ItemStack[] contents = shulker.getInventory().getContents();
            for (ItemStack stored : contents) if (stored != null) changed |= convert(stored);
            if (changed) {
                shulker.getInventory().setContents(contents);
                box.setBlockState(shulker);
            }
        } else if (meta instanceof BundleMeta bundle && bundle.hasItems()) {
            List<ItemStack> contents = new ArrayList<>(bundle.getItems());
            for (ItemStack stored : contents) changed |= convert(stored);
            if (changed) bundle.setItems(contents);
        }
        return changed;
    }

    @SuppressWarnings("deprecation")
    private boolean convertSelf(ItemStack item, ItemMeta meta) {
        if (!meta.hasCustomModelData()) return false;
        String id = map.getString(item.getType().name() + "." + meta.getCustomModelData());
        ItemStack template = id == null ? null : plugin.items().get(id);
        if (template == null) return false;
        NamespacedKey model = NamespacedKey.fromString(id);
        if (meta.hasItemModel() && meta.getItemModel().equals(model)) return false;
        meta.setItemModel(model);
        // Give custom durability back, keeping the same fraction of wear
        if (meta instanceof Damageable old && !old.hasMaxDamage()
                && template.getItemMeta() instanceof Damageable target && target.hasMaxDamage()) {
            int vanilla = item.getType().getMaxDurability();
            int damage = vanilla > 0 ? (int) ((long) old.getDamage() * target.getMaxDamage() / vanilla) : 0;
            old.setMaxDamage(target.getMaxDamage());
            old.setDamage(damage);
        }
        item.setItemMeta(meta);
        var equippable = template.getData(DataComponentTypes.EQUIPPABLE);
        if (equippable != null) item.setData(DataComponentTypes.EQUIPPABLE, equippable);
        plugin.getLogger().info("Converted old item " + id);
        return true;
    }
}
