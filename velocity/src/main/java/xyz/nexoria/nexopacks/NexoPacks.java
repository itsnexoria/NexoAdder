package xyz.nexoria.nexopacks;

import com.google.inject.Inject;
import com.sun.net.httpserver.HttpServer;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.PlayerResourcePackStatusEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** Sends each backend server's resource packs from the proxy, skipping ones the player already has. */
public final class NexoPacks {
    private record Pack(UUID id, byte[] hash, String name, byte[] bytes, long modified) {}

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path data;
    private final Properties config = new Properties();
    private final Map<Path, Pack> cache = new ConcurrentHashMap<>();
    private final Map<String, byte[]> served = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, String>> applied = new ConcurrentHashMap<>();
    private HttpServer http;

    @Inject
    public NexoPacks(ProxyServer proxy, Logger logger, @DataDirectory Path data) {
        this.proxy = proxy;
        this.logger = logger;
        this.data = data;
    }

    @Subscribe
    public void onStart(ProxyInitializeEvent event) throws IOException {
        Path file = data.resolve("config.properties");
        if (!Files.exists(file)) {
            Files.createDirectories(data.resolve("packs"));
            Files.writeString(file, """
                    public-url=http://CHANGE-ME:8163
                    port=8163
                    # server.<name>=comma separated zips, relative to this folder or absolute
                    server.lobby=packs/shared.zip,packs/lobby.zip
                    """);
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            config.load(reader);
        }
        http = HttpServer.create(new InetSocketAddress(Integer.parseInt(config.getProperty("port", "8163"))), 0);
        http.createContext("/", exchange -> {
            try (exchange) {
                byte[] bytes = served.get(exchange.getRequestURI().getPath().substring(1));
                if (bytes == null) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.start();
        if (config.getProperty("public-url", "").contains("CHANGE-ME"))
            logger.warn("Set public-url in config.properties, packs will not download until you do");
    }

    @Subscribe
    public void onStop(ProxyShutdownEvent event) {
        if (http != null) http.stop(0);
    }

    private Pack read(Path path) {
        try {
            long modified = Files.getLastModifiedTime(path).toMillis();
            Pack old = cache.get(path);
            if (old != null && old.modified() == modified) return old;
            byte[] bytes = Files.readAllBytes(path);
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(bytes);
            String name = HexFormat.of().formatHex(hash) + ".zip";
            served.put(name, bytes);
            Pack pack = new Pack(UUID.nameUUIDFromBytes(path.toString().getBytes(StandardCharsets.UTF_8)),
                    hash, name, bytes, modified);
            cache.put(path, pack);
            return pack;
        } catch (Exception e) {
            logger.warn("Cannot read pack {}: {}", path, e.toString());
            return null;
        }
    }

    @Subscribe
    public void onSwitch(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        String server = player.getCurrentServer().map(c -> c.getServerInfo().getName()).orElse("");
        List<Pack> wanted = new ArrayList<>();
        for (String entry : config.getProperty("server." + server, "").split(",")) {
            if (entry.isBlank()) continue;
            Pack pack = read(data.resolve(entry.trim()).normalize());
            if (pack != null) wanted.add(pack);
        }
        Map<UUID, String> has = applied.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        for (UUID id : List.copyOf(has.keySet())) {
            if (wanted.stream().noneMatch(p -> p.id().equals(id))) {
                // Removing single packs needs a 1.20.3+ client (protocol 765)
                if (player.getProtocolVersion().getProtocol() >= 765) player.removeResourcePacks(id);
                has.remove(id);
            }
        }
        // Later packs override earlier ones, so once one is re-sent, re-send everything after it
        boolean resend = false;
        for (Pack pack : wanted) {
            if (!resend && pack.name().equals(has.get(pack.id()))) continue;
            resend = true;
            if (has.containsKey(pack.id()) && player.getProtocolVersion().getProtocol() >= 765)
                player.removeResourcePacks(pack.id());
            has.put(pack.id(), pack.name());
            player.sendResourcePackOffer(proxy
                    .createResourcePackBuilder(config.getProperty("public-url") + "/" + pack.name())
                    .setId(pack.id())
                    .setHash(pack.hash())
                    .build());
        }
    }

    @Subscribe
    public void onStatus(PlayerResourcePackStatusEvent event) {
        String status = event.getStatus().name();
        Map<UUID, String> has = applied.get(event.getPlayer().getUniqueId());
        // Offer it again on the next switch if it did not apply
        if (has != null && event.getPackId() != null && (status.startsWith("FAILED") || status.equals("DECLINED")))
            has.remove(event.getPackId());
    }

    @Subscribe
    public void onQuit(DisconnectEvent event) {
        applied.remove(event.getPlayer().getUniqueId());
    }
}
