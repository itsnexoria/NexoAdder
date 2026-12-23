package xyz.nexoria.nexoadder;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Chat emojis and the item browser. */
final class Extras implements Listener {
    private final NexoAdder plugin;

    Extras(NexoAdder plugin) {
        this.plugin = plugin;
    }

    private static final class Menu implements InventoryHolder {
        final int page;
        Inventory inventory;
        Menu(int page) { this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
    }

    static void openMenu(NexoAdder plugin, Player player, int page) {
        List<ItemStack> all = List.copyOf(plugin.items().values());
        Menu menu = new Menu(page);
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("NexoAdder"));
        for (int i = 0; i < 45 && page * 45 + i < all.size(); i++)
            menu.inventory.setItem(i, all.get(page * 45 + i).clone());
        if (page > 0) menu.inventory.setItem(45, new ItemStack(Material.ARROW));
        if ((page + 1) * 45 < all.size()) menu.inventory.setItem(53, new ItemStack(Material.ARROW));
        player.openInventory(menu.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || e.getClickedInventory() != menu.inventory
                || !(e.getWhoClicked() instanceof Player p) || !p.hasPermission("nexoadder.admin")) return;
        if (e.getSlot() >= 45) {
            int page = menu.page + (e.getSlot() == 45 ? -1 : 1);
            Bukkit.getScheduler().runTask(plugin, () -> openMenu(plugin, p, page));
        } else p.getInventory().addItem(clicked.clone());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        plugin.emojis().forEach((name, glyph) -> e.message(e.message().replaceText(b -> b
                .matchLiteral(":" + name + ":")
                .replacement(Component.text(String.valueOf(glyph), NamedTextColor.WHITE)))));
    }
}
