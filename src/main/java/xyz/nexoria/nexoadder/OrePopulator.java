package xyz.nexoria.nexoadder;

import org.bukkit.Instrument;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Places custom ores in newly generated chunks only. */
final class OrePopulator extends BlockPopulator implements Listener {
    private record Ore(BlockData data, String world, int veins, int size, int minY, int maxY) {}

    private volatile List<Ore> ores = List.of(); // read from worldgen threads

    void load(ConfigurationSection items) {
        List<Ore> list = new ArrayList<>();
        for (String id : items.getKeys(false)) {
            ConfigurationSection o = items.getConfigurationSection(id + ".ore");
            int note = items.getInt(id + ".block", -1);
            if (o == null || note < 0 || note > 23) continue;
            int minY = o.getInt("min-y", -32);
            list.add(new Ore(CustomBlocks.state(Instrument.BANJO, note, false), o.getString("world", "world"),
                    o.getInt("veins", 6), o.getInt("size", 4), minY, Math.max(minY, o.getInt("max-y", 32))));
        }
        ores = List.copyOf(list);
    }

    @EventHandler
    public void onWorld(WorldInitEvent e) {
        e.getWorld().getPopulators().add(this);
    }

    @Override
    public void populate(WorldInfo world, Random random, int chunkX, int chunkZ, LimitedRegion region) {
        for (Ore ore : ores) {
            if (!ore.world().equals(world.getName())) continue;
            for (int v = 0; v < ore.veins(); v++) {
                int x = chunkX * 16 + random.nextInt(16);
                int z = chunkZ * 16 + random.nextInt(16);
                int y = ore.minY() + random.nextInt(ore.maxY() - ore.minY() + 1);
                for (int i = 0; i < ore.size(); i++) {
                    if (region.isInRegion(x, y, z)) {
                        Material type = region.getType(x, y, z);
                        if (type == Material.STONE || type == Material.DEEPSLATE)
                            region.setBlockData(x, y, z, ore.data());
                    }
                    switch (random.nextInt(3)) {
                        case 0 -> x += random.nextBoolean() ? 1 : -1;
                        case 1 -> y += random.nextBoolean() ? 1 : -1;
                        default -> z += random.nextBoolean() ? 1 : -1;
                    }
                }
            }
        }
    }
}
