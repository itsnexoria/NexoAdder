package xyz.nexoria.nexoadder;

import org.bukkit.inventory.ItemStack;

/** For other plugins. */
public final class NexoAdderAPI {
    static NexoAdder plugin;

    private NexoAdderAPI() {}

    /** A copy of the item for an id such as "nexoadder:ruby", or null. */
    public static ItemStack getItem(String id) {
        ItemStack item = plugin == null ? null : plugin.items().get(id);
        return item == null ? null : item.clone();
    }

    /** The custom id of a stack, or null. */
    public static String getId(ItemStack item) {
        if (plugin == null || item == null || !item.hasItemMeta() || !item.getItemMeta().hasItemModel()) return null;
        String id = item.getItemMeta().getItemModel().toString();
        return plugin.items().containsKey(id) ? id : null;
    }
}
