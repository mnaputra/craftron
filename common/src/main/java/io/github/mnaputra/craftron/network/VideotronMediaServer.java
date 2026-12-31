package io.github.mnaputra.craftron.network;

import io.github.mnaputra.craftron.CraftronConstants;
import io.github.mnaputra.craftron.browser.media.MediaHttpServer;
import io.github.mnaputra.craftron.browser.media.ServerMediaStore;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.platform.CraftronServices;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Authoritative Minecraft-server lifecycle coordinator for Phase 7A.1 server-hosted media signage:
 * owns the {@link ServerMediaStore} under {@code craftron-media/} and the {@link MediaHttpServer}.
 */
public final class VideotronMediaServer {
    public static final String MEDIA_DIR_NAME = "craftron-media";
    private static final long BYTES_PER_MIB = 1024L * 1024L;

    private static volatile ServerMediaStore mediaStore;
    private static volatile MediaHttpServer httpServer;

    private VideotronMediaServer() {}

    public static synchronized void onServerStarted(MinecraftServer server) {
        onServerStopping();
        CraftronServerConfig.MediaConfig cfg = CraftronServerConfig.get().media();
        if (!cfg.enableMediaSignage()) {
            CraftronConstants.LOGGER.info(
                    "Craftron Media Signage is disabled in config/craftron-server.json (enableMediaSignage=false)");
            return;
        }
        Path rootDir = CraftronServices.PLATFORM.getGameDirectory().resolve(MEDIA_DIR_NAME);
        long maxFileBytes = cfg.maxMediaFileMb() * BYTES_PER_MIB;
        long maxTotalBytes = cfg.maxTotalMediaMb() * BYTES_PER_MIB;
        ServerMediaStore store = new ServerMediaStore(rootDir, maxFileBytes, maxTotalBytes);
        try {
            int indexed = store.scanDirectory();
            MediaHttpServer http = new MediaHttpServer(store, cfg.mediaHttpPort(), cfg.mediaAdminToken());
            http.start();
            mediaStore = store;
            httpServer = http;
            CraftronConstants.LOGGER.info(
                    "Craftron Media Signage ready on HTTP port {} ({} assets in {})",
                    http.boundPort(), indexed, rootDir);
        } catch (IOException e) {
            CraftronConstants.LOGGER.error(
                    "Failed to start Craftron MediaHttpServer on port {}; media signage disabled",
                    cfg.mediaHttpPort(), e);
            mediaStore = null;
            httpServer = null;
        }
    }

    public static synchronized void onServerStopping() {
        MediaHttpServer http = httpServer;
        httpServer = null;
        mediaStore = null;
        if (http != null) {
            http.close();
        }
    }

    public static ServerMediaStore store() {
        return mediaStore;
    }

    public static MediaHttpServer httpServer() {
        return httpServer;
    }

    public static boolean isRunning() {
        MediaHttpServer http = httpServer;
        return http != null && http.isRunning();
    }

    public static int boundPort() {
        MediaHttpServer http = httpServer;
        return http != null ? http.boundPort() : CraftronServerConfig.get().media().mediaHttpPort();
    }
}
