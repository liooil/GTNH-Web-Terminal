package dev.liooil.gtnhwebterminal;

import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import cpw.mods.fml.common.Loader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

/** One NORMAL ticket per running workshop. Never retain a ticket merely because Forge saved it. */
final class WorkshopTickets implements ForgeChunkManager.OrderedLoadingCallback {
    private static final Map<UUID, Ticket> held = new HashMap<>();
    private static boolean su, waiting;

    static void install() {
        su = Loader.isModLoaded("serverutilities");
        ForgeChunkManager.setForcedChunkLoadingCallback(GtnhWebTerminal.instance, new WorkshopTickets());
    }

    static void checkServer(MinecraftServer server) {
        if (!su) return;
        try { waiting = NativeClaims.initializing(server); }
        catch (RuntimeException | LinkageError incompatible) { waiting = true; }
    }

    static boolean waiting() { return waiting; }

    static boolean clear(ChunkCoordIntPair pos) {
        if (!su) return true;
        if (waiting) return false;
        try {
            return NativeClaims.clear(pos);
        } catch (RuntimeException | LinkageError incompatible) {
            return false;
        }
    }

    @Override public List<Ticket> ticketsLoaded(List<Ticket> tickets, World world, int max) {
        return Collections.emptyList();
    }

    @Override public void ticketsLoaded(List<Ticket> tickets, World world) {}

    static boolean holds(WorldServer world, UUID id, ChunkCoordIntPair pos) {
        Ticket ticket = held.get(id);
        return ticket != null && ticket.world == world && ticket.getChunkList().contains(pos)
            && world.getPersistentChunks().containsEntry(pos, ticket)
            && world.getPersistentChunks().get(pos).size() == 1;
    }

    static boolean conflict(WorldServer world, UUID id, ChunkCoordIntPair pos) {
        return world.getPersistentChunks().containsKey(pos) && !holds(world, id, pos);
    }

    static boolean start(WorldServer world, UUID id, ChunkCoordIntPair pos) {
        if (holds(world, id, pos)) return true;
        release(id);
        // No second ticket over an existing SU, GT or other external loader.
        if (!clear(pos) || world.getPersistentChunks().containsKey(pos)) return false;
        boolean ok = false;
        try {
            Ticket ticket = ForgeChunkManager.requestTicket(GtnhWebTerminal.instance, world, ForgeChunkManager.Type.NORMAL);
            if (ticket == null) return false;
            held.put(id, ticket);
            ticket.getModData().setString("TerminalClaim", id.toString());
            ForgeChunkManager.forceChunk(ticket, pos);
            if (SnapshotCollector.loadedChunk(world, pos.chunkXPos, pos.chunkZPos) == null)
                world.theChunkProviderServer.loadChunk(pos.chunkXPos, pos.chunkZPos);
            ok = holds(world, id, pos) && clear(pos)
                && SnapshotCollector.loadedChunk(world, pos.chunkXPos, pos.chunkZPos) != null;
            return ok;
        } catch (RuntimeException failure) {
            GtnhWebTerminal.LOG.error("Unable to load Terminal workshop " + id, failure);
            return false;
        } finally {
            if (!ok) release(id);
        }
    }

    static void release(UUID id) {
        Ticket ticket = held.remove(id);
        if (ticket != null) ForgeChunkManager.releaseTicket(ticket);
    }

    static void discard() { held.clear(); waiting = false; }

    static void stop() {
        for (UUID id : held.keySet().toArray(new UUID[0])) release(id);
    }
}
