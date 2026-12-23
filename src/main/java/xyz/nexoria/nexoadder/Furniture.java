package xyz.nexoria.nexoadder;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/** Furniture = ItemDisplay for looks + Interaction for clicks, with optional barrier and seat. */
final class Furniture implements Listener {
    private final NexoAdder plugin;
    private final NamespacedKey idKey, displayKey, seatKey;

    Furniture(NexoAdder plugin) {
        this.plugin = plugin;
        idKey = new NamespacedKey(plugin, "furniture");
        displayKey = new NamespacedKey(plugin, "display");
        seatKey = new NamespacedKey(plugin, "seat");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND
                || item == null || e.useItemInHand() == Event.Result.DENY) return;
        var meta = item.getItemMeta();
        if (!meta.hasItemModel()) return;
        String id = meta.getItemModel().toString();
        ConfigurationSection def = plugin.definition(id);
        if (!plugin.items().containsKey(id) || def == null || !def.getBoolean("furniture")) return;
        e.setCancelled(true);
        Block target = e.getClickedBlock().getRelative(e.getBlockFace());
        if (e.getBlockFace() != BlockFace.UP || !target.isEmpty()
                || !target.getWorld().getNearbyEntitiesByType(Interaction.class,
                        target.getLocation().add(0.5, 0.5, 0.5), 0.4).isEmpty()) return;

        float yaw = Math.round(e.getPlayer().getLocation().getYaw() / 90f) * 90f + 180f;
        Location center = target.getLocation().add(0.5, 0.5, 0.5);
        center.setYaw(yaw);
        ItemDisplay display = target.getWorld().spawn(center, ItemDisplay.class,
                d -> d.setItemStack(item.asOne()));
        target.getWorld().spawn(target.getLocation().add(0.5, -0.01, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(1.02f);
            i.setInteractionHeight(1.02f);
            i.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
            i.getPersistentDataContainer().set(displayKey, PersistentDataType.STRING, display.getUniqueId().toString());
        });
        if (def.getBoolean("solid")) target.setType(Material.BARRIER);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) item.subtract();
    }

    @EventHandler
    public void onHit(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction hit)) return;
        var data = hit.getPersistentDataContainer();
        String id = data.get(idKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        if (e.getPlayer().getGameMode() == GameMode.ADVENTURE) return;
        Entity display = Bukkit.getEntity(UUID.fromString(data.get(displayKey, PersistentDataType.STRING)));
        ItemStack drop = plugin.items().get(id);
        if (display != null) display.remove();
        Block block = hit.getLocation().add(0, 0.5, 0).getBlock();
        if (block.getType() == Material.BARRIER) block.setType(Material.AIR);
        if (drop != null && e.getPlayer().getGameMode() != GameMode.CREATIVE)
            hit.getWorld().dropItemNaturally(block.getLocation(), drop.clone());
        hit.remove();
    }

    @EventHandler
    public void onSit(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Interaction hit)) return;
        String id = hit.getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        ConfigurationSection def = id == null ? null : plugin.definition(id);
        if (def == null || !def.contains("seat") || e.getPlayer().isSneaking()
                || e.getPlayer().isInsideVehicle()) return;
        Location at = hit.getLocation().add(0, def.getDouble("seat"), 0);
        ItemDisplay seat = hit.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(seatKey, PersistentDataType.BOOLEAN, true);
        });
        seat.addPassenger(e.getPlayer());
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (e.getDismounted().getPersistentDataContainer().has(seatKey)) e.getDismounted().remove();
    }
}
