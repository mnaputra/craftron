package io.github.mnaputra.craftron.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.nio.file.Path;

/**
 * Loader-agnostic platform bridge implemented by Fabric and NeoForge adapters.
 */
public interface IPlatformHelper {

    String getPlatformName();

    boolean isClientEnvironment();

    Path getGameDirectory();

    void sendToServer(CustomPacketPayload payload);

    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    /**
     * Sends a payload to every player who has the chunk of a block entity loaded.
     *
     * @param except player to leave out, or {@code null}
     */
    default void sendToTracking(BlockEntity blockEntity, CustomPacketPayload payload, ServerPlayer except) {
        if (blockEntity.getLevel() instanceof ServerLevel level) {
            ChunkPos chunk = ChunkPos.containing(blockEntity.getBlockPos());
            for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
                if (player != except) {
                    sendToPlayer(player, payload);
                }
            }
        }
    }
}
