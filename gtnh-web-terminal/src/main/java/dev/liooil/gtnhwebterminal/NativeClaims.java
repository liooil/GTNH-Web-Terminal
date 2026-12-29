package dev.liooil.gtnhwebterminal;

import net.minecraft.world.ChunkCoordIntPair;
import serverutils.ServerUtilitiesConfig;
import serverutils.data.ClaimedChunks;
import serverutils.lib.math.ChunkDimPos;

/** Loaded only when SU is installed. A positive result can only deny access. */
final class NativeClaims {
    static boolean clear(ChunkCoordIntPair pos) {
        return ClaimedChunks.isActive() && ServerUtilitiesConfig.world.chunk_loading
            && !ServerUtilitiesConfig.world.blockDimension(0)
            && ClaimedChunks.instance.getChunk(new ChunkDimPos(pos.chunkXPos, pos.chunkZPos, 0)) == null;
    }
}
