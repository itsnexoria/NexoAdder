package xyz.nexoria.nexoadder;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/** %img_<name>% and %img_offset_<pixels>%, matching ItemsAdder's placeholders. */
final class Placeholders extends PlaceholderExpansion {
    private final NexoAdder plugin;

    Placeholders(NexoAdder plugin) {
        this.plugin = plugin;
    }

    @Override public String getIdentifier() { return "img"; }
    @Override public String getAuthor() { return "Nexoria"; }
    @Override public String getVersion() { return "1"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params.startsWith("offset_")) {
            try {
                return offset(Integer.parseInt(params.substring(7)));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return plugin.glyph(params);
    }

    /** Builds a pixel shift from the power-of-two space characters U+F800 (negative) and U+F820 (positive). */
    static String offset(int pixels) {
        int left = Math.min(Math.abs(pixels), 2047);
        int base = pixels < 0 ? 0xF800 : 0xF820;
        StringBuilder out = new StringBuilder();
        for (int bit = 10; bit >= 0; bit--)
            if ((left & (1 << bit)) != 0) out.append((char) (base + bit));
        return out.toString();
    }
}
