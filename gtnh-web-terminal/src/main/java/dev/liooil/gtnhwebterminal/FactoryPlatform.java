package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.List;

import gregtech.api.metatileentity.BaseMetaTileEntity;
import net.minecraft.block.Block;
import net.minecraft.command.CommandException;
import net.minecraft.init.Blocks;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.world.SpawnerAnimals;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;

/** Explicit OP command only. No tick hooks, chunk tickets, or HTTP routes. */
final class FactoryPlatform {
    private static final int Y = 200;
    private final WorldServer world;
    private final int x0, z0, mx, mz;

    FactoryPlatform(WorldServer world) {
        this.world = world;
        ChunkCoordinates spawn = world.getSpawnPoint();
        mx = spawn.posX + 8;
        mz = spawn.posZ + 8;
        x0 = mx & ~15;
        z0 = mz & ~15;
        if (world.provider.dimensionId != 0 || !world.getChunkProvider().chunkExists(mx >> 4, mz >> 4)) {
            throw new CommandException("Load the overworld fixture chunk first");
        }
        if (mx <= x0 || mx + 1 >= x0 + 15 || mz <= z0 || mz >= z0 + 15) {
            throw new CommandException("Fixture crosses the fence line; refusing to build");
        }
        if (world.getBlock(mx + 1, Y, mz) != Blocks.chest
            || !(world.getTileEntity(mx + 1, Y, mz) instanceof TileEntityChest)) {
            throw new CommandException("Expected the original chest at the fixture position");
        }
    }

    private static final int TOP = Y + PlatformPlan.ROOF;

    private Block planned(int x, int y, int z) {
        return PlatformPlan.block(x - x0, y - Y, z - z0);
    }

    private boolean open(int x, int y, int z) {
        Block b = world.getBlock(x, y, z);
        return b == Blocks.air || b == Blocks.snow_layer;
    }

    private boolean replaceable(int x, int y, int z) {
        return world.getTileEntity(x, y, z) == null && (open(x, y, z)
            || PlatformPlan.legacyBlock(x - x0, y - Y, z - z0, world.getBlock(x, y, z)));
    }

    String run(String mode) {
        boolean install = !"check".equals(mode);
        boolean restore = "restore".equals(mode);
        boolean missingMachine = open(mx, Y, mz) && world.getTileEntity(mx, Y, mz) == null;
        if (!missingMachine && !(world.getTileEntity(mx, Y, mz) instanceof BaseMetaTileEntity)) {
            throw new CommandException("Machine position is occupied; no changes");
        }
        if (missingMachine && install && !restore) {
            throw new CommandException("Fixture machine missing. Use platform restore for the demo site only");
        }
        TileEntityChest chest = (TileEntityChest) world.getTileEntity(mx + 1, Y, mz);
        ItemStack[] contents = new ItemStack[chest.getSizeInventory()];
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = chest.getStackInSlot(i);
            contents[i] = stack == null ? null : stack.copy();
        }

        List<ChunkCoordinates> missing = new ArrayList<>();
        for (int y = Y - 1; y <= TOP; y++) {
            for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                if (y == Y && z == mz && (x == mx || x == mx + 1)) continue;
                Block desired = planned(x, y, z);
                Block actual = world.getBlock(x, y, z);
                if (actual == desired || (y == Y - 1 && actual == Blocks.grass)) continue;
                if (desired == Blocks.air && actual == Blocks.snow_layer) continue;
                if (!replaceable(x, y, z)) {
                    throw new CommandException("Obstruction at " + x + "," + y + "," + z + "; no changes");
                }
                missing.add(new ChunkCoordinates(x, y, z));
            }
        }
        if (!install && (!missing.isEmpty() || missingMachine)) {
            throw new CommandException("Missing platform blocks=" + missing.size() + " machineMissing=" + missingMachine);
        }
        int count = 0;
        for (ChunkCoordinates p : missing) {
            Block b = planned(p.posX, p.posY, p.posZ);
            if (!replaceable(p.posX, p.posY, p.posZ)
                || !world.setBlock(p.posX, p.posY, p.posZ, b, b == Blocks.torch ? 5 : 0, 3)
                || world.getBlock(p.posX, p.posY, p.posZ) != b) {
                throw new CommandException("Stopped after " + count + " blocks at " + p.posX + "," + p.posY + "," + p.posZ);
            }
            count++;
        }
        // No power until the full roof and the adjacent precipitation columns are verified.
        int spawnable = 0, roof = 0, lamps = 0, wet = 0;
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            Block cover = world.getBlock(x, TOP, z);
            if (cover == planned(x, TOP, z)) roof++;
            if (cover == Blocks.glowstone) lamps++;
            if (world.getPrecipitationHeight(x, z) <= TOP) wet++;
            if (SpawnerAnimals.canCreatureTypeSpawnAtLocation(EnumCreatureType.monster, world, x, TOP + 1, z)) {
                spawnable++;
            }
        }
        if (roof != PlatformPlan.SIZE * PlatformPlan.SIZE || wet != 0 || spawnable != 0) {
            throw new CommandException("Roof failed: matching=" + roof + " wet=" + wet + " spawnable=" + spawnable);
        }
        if (missingMachine) {
            try {
                if (world.getBlock(mx, Y, mz) == Blocks.snow_layer) world.setBlockToAir(mx, Y, mz);
                ServerActions.placeFixtureMachine(world, mx, Y, mz);
            } catch (ServerActions.ActionProblem e) {
                throw new CommandException(e.getMessage());
            }
        }
        BaseMetaTileEntity base = (BaseMetaTileEntity) world.getTileEntity(mx, Y, mz);
        if (base == null || base.isRainExposed()) throw new CommandException("GT machine is not sheltered");
        if (chest != world.getTileEntity(mx + 1, Y, mz)) throw new CommandException("Chest changed");
        for (int i = 0; i < contents.length; i++) {
            if (!ItemStack.areItemStacksEqual(contents[i], chest.getStackInSlot(i))) throw new CommandException("Chest contents changed");
        }
        return verify(count) + " roof=" + roof + " glowstone=" + lamps + " spawnable=" + spawnable + " wet=" + wet
            + " rainExposed=false chestUnchanged=true restored=" + missingMachine;
    }

    private String verify(int count) {
        int min = 15, dark = 0, torches = 0, fences = 0, grass = 0, dirt = 0;
        int tx = x0 + 6, tz = z0 + 10;
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            if (world.getBlock(x, Y - 1, z) == Blocks.grass) grass++;
            if (world.getBlock(x, Y - 1, z) == Blocks.dirt) dirt++;
            Block base = world.getBlock(x, Y, z);
            if (base == Blocks.fence) fences++;
            if (base == Blocks.torch || world.getBlock(x, Y + 1, z) == Blocks.torch) torches++;
            // Check the feet level on grass, and also the tops of the two existing blocks.
            int feet = open(x, Y, z) || base == Blocks.torch ? Y : Y + 1;
            int light = world.getSavedLightValue(EnumSkyBlock.Block, x, feet, z);
            min = Math.min(min, light);
            if (light < 8) dark++;
        }
        if (grass + dirt != 256 || fences != 60 || dark > 0 || !open(tx, Y, tz)
            || world.getBlock(tx, Y + 1, tz) != Blocks.air) {
            throw new CommandException("Not verified: grass=" + grass + " fence=" + fences + " minLight=" + min + " dark=" + dark + "; check again before teleporting");
        }
        return "Platform verified: placed=" + count + " grass=" + grass + " dirt=" + dirt + " fence=" + fences + " torch=" + torches
            + " minBlockLight=" + min + " dark=" + dark + " landing=" + tx + "," + Y + "," + tz + " dim=0";
    }
}
