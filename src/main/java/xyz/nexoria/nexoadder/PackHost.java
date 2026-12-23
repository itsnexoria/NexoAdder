package xyz.nexoria.nexoadder;

import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.concurrent.Executors;

/** Serves only the generated pack, nothing else. */
final class PackHost {
    private final HttpServer server;

    PackHost(File pack, int port) throws IOException {
        // Read once: matches the hash sent to players, and downloads share one copy
        byte[] bytes = Files.readAllBytes(pack.toPath());
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/pack.zip", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/zip");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        // Without an executor one slow download blocks every other player
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }

    void stop() {
        server.stop(0);
    }
}
