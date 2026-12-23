package xyz.nexoria.nexoadder;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.NoteBlock;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Custom blocks are note blocks: instrument=banjo, powered=false, note = the item's "block" number. */
final class CustomBlocks implements Listener {
    private final NexoAdder plugin;
    private final Map<Integer, ConfigurationSection> definitions = new HashMap<>();

    CustomBlocks(NexoAdder plugin) {
        this.plugin = plugin;
    }

    private final Map<Integer, ItemStack> byNote = new HashMap<>();
    private final Map<NamespacedKey, Integer> byModel = new HashMap<>();

    static NoteBlock state(Instrument instrument, int note, boolean powered) {
        NoteBlock data = (NoteBlock) Material.NOTE_BLOCK.createBlockData();
        data.setInstrument(instrument);
        data.setNote(new Note(note));
        data.setPowered(powered);
        return data;
    }

    void clear() {
        byNote.clear();
        byModel.clear();
        definitions.clear();
    }

    boolean register(int note, ItemStack item, ConfigurationSection def) {
        if (note < 0 || note > 23 || byNote.putIfAbsent(note, item) != null) return false;
        definitions.put(note, def);
        byModel.put(item.getItemMeta().getItemModel(), note);
        return true;
    }

    private ItemStack drop(Block block) {
        BlockData data = block.getBlockData();
        if (!(data instanceof NoteBlock n) || n.getInstrument() != Instrument.BANJO) return null;
        ItemStack item = byNote.get((int) n.getNote().getId());
        return item == null ? null : item.asOne();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        // Leave vanilla note blocks alone unless custom blocks are configured
        if (byNote.isEmpty() || e.getBlockPlaced().getType() != Material.NOTE_BLOCK) return;
        var meta = e.getItemInHand().getItemMeta();
        Integer note = meta.hasItemModel() ? byModel.get(meta.getItemModel()) : null;
        e.getBlockPlaced().setBlockData(note != null
                ? state(Instrument.BANJO, note, false)
                : state(Instrument.PIANO, 0, false), false);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        ItemStack item = drop(e.getBlock());
        if (item == null) return;
        e.setDropItems(false);
        e.setExpToDrop(0);
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return;

        int note = ((NoteBlock) e.getBlock().getBlockData()).getNote().getId();
        ConfigurationSection def = definitions.get(note);
        ItemStack hand = e.getPlayer().getInventory().getItemInMainHand();
        String tool = def.getString("tool");
        if (tool != null && !hand.getType().name().endsWith("_" + tool.toUpperCase(Locale.ROOT))) return;

        ConfigurationSection drops = def.getConfigurationSection("drops");
        if (drops != null && !hand.containsEnchantment(Enchantment.SILK_TOUCH)) {
            String id = drops.getString("item", "");
            ItemStack custom = plugin.items().get(id);
            Material material = Material.matchMaterial(id);
            if (custom != null) item = custom.clone();
            else if (material != null) item = new ItemStack(material);
            int min = Math.max(1, drops.getInt("min", 1));
            int max = Math.max(min, drops.getInt("max", min));
            item.setAmount(ThreadLocalRandom.current().nextInt(min, max + 1));
            e.setExpToDrop(drops.getInt("xp", 0));
        }
        e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), item);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && drop(e.getClickedBlock()) != null)
            e.setUseInteractedBlock(Event.Result.DENY);
    }

    @EventHandler
    public void onNote(NotePlayEvent e) {
        if (drop(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> drop(b) != null)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> drop(b) != null)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        explode(e.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        explode(e.blockList());
    }

    private void explode(List<Block> blocks) {
        blocks.removeIf(b -> {
            ItemStack item = drop(b);
            if (item == null) return false;
            b.setType(Material.AIR);
            b.getWorld().dropItemNaturally(b.getLocation(), item);
            return true;
        });
    }
}
