package xyz.nexoria.nexoadder;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Read-only search of other plugins' configs for things that depend on ItemsAdder. */
final class Scanner {
    private static final Pattern TOKEN = Pattern.compile(":([a-z0-9_]+):|%img_([a-z0-9_:\\-]+)%|(?i:itemsadder)");

    static int scan(Path plugins, Path data) throws IOException {
        YamlConfiguration glyphs = YamlConfiguration.loadConfiguration(data.resolve("imported/glyphs.yml").toFile());
        List<String> report = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(plugins)) {
            files = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().matches(".*\\.(yml|yaml|json|conf|properties|txt)"))
                    .filter(p -> !p.startsWith(plugins.resolve("ItemsAdder")) && !p.startsWith(data))
                    .sorted().toList();
        }
        for (Path file : files) {
            List<String> lines;
            try {
                if (Files.size(file) > 1_000_000) continue;
                lines = Files.readAllLines(file);
            } catch (IOException e) {
                continue; // binary or not UTF-8
            }
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = TOKEN.matcher(lines.get(i));
                while (m.find()) {
                    String problem = null;
                    if (m.group(1) != null) {
                        if (glyphs.contains(m.group(1))) problem = "replace with %img_" + m.group(1) + "%";
                    } else if (m.group(2) != null) {
                        if (!m.group(2).startsWith("offset_") && !glyphs.contains(m.group(2))) problem = "unknown image";
                    } else problem = "refers to ItemsAdder";
                    if (problem != null)
                        report.add(plugins.relativize(file) + ":" + (i + 1) + "  " + m.group() + "  -> " + problem);
                }
            }
        }
        Files.createDirectories(data);
        Files.write(data.resolve("scan-report.txt"), report);
        return report.size();
    }
}
