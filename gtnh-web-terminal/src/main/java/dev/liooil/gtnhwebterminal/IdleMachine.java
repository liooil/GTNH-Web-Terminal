package dev.liooil.gtnhwebterminal;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

/** Explicit GTIdle device whitelist; never substitute a tier or a multiblock controller. */
final class IdleMachine {
    private static final UUID OWNER = new UUID(0L, 1L);

    private static final Map<String, ItemList> GT_TYPES = new HashMap<>();
    private static final Map<Integer, String> VISUAL_TYPES = new HashMap<>();

    // First used by the running server, after GT has registered its machines. Never guess IDs from labels.
    static {
        GT_TYPES.put("boiler", ItemList.Machine_Bronze_Boiler);
        GT_TYPES.put("hpSolarBoiler", ItemList.Machine_HP_Solar);
        GT_TYPES.put("smelter", ItemList.Machine_Bronze_AlloySmelter);
        GT_TYPES.put("macerator", ItemList.Machine_Bronze_Macerator);
        GT_TYPES.put("compressor", ItemList.Machine_Bronze_Compressor);
        GT_TYPES.put("extractor", ItemList.Machine_Bronze_Extractor);
        GT_TYPES.put("turbine", ItemList.Generator_Steam_Turbine_LV);
        GT_TYPES.put("mvSteamTurbine", ItemList.Generator_Steam_Turbine_MV);
        GT_TYPES.put("lvCombustionGenerator", ItemList.Generator_Diesel_LV);
        GT_TYPES.put("mvCombustionGenerator", ItemList.Generator_Diesel_MV);
        GT_TYPES.put("hvCombustionGenerator", ItemList.Generator_Diesel_HV);
        GT_TYPES.put("mvGasTurbine", ItemList.Generator_Gas_Turbine_MV);
        GT_TYPES.put("transformerMVLV", ItemList.Transformer_MV_LV);
        GT_TYPES.put("batteryBuffer4by4LV", ItemList.Battery_Buffer_4by4_LV);
        GT_TYPES.put("batteryBuffer4by4MV", ItemList.Battery_Buffer_4by4_MV);
        GT_TYPES.put("pumpLV", ItemList.Pump_LV);
        GT_TYPES.put("assembler", ItemList.Machine_LV_Assembler);
        GT_TYPES.put("lvElectricFurnace", ItemList.Machine_LV_E_Furnace);
        GT_TYPES.put("lvForgeHammer", ItemList.Machine_LV_Hammer);
        GT_TYPES.put("lvFormingPress", ItemList.Machine_LV_Press);
        GT_TYPES.put("lvPackager", ItemList.Machine_LV_Boxinator);
        GT_TYPES.put("hvAssembler", ItemList.Machine_HV_Assembler);
        GT_TYPES.put("lvAlloySmelter", ItemList.Machine_LV_AlloySmelter);
        GT_TYPES.put("lvBender", ItemList.Machine_LV_Bender);
        GT_TYPES.put("lvBrewery", ItemList.Machine_LV_Brewery);
        GT_TYPES.put("lvCanner", ItemList.Machine_LV_Canner);
        GT_TYPES.put("lvCentrifuge", ItemList.Machine_LV_Centrifuge);
        GT_TYPES.put("lvChemicalReactor", ItemList.Machine_LV_ChemicalReactor);
        GT_TYPES.put("lvCircuitAssembler", ItemList.Machine_LV_CircuitAssembler);
        GT_TYPES.put("lvCompressor", ItemList.Machine_LV_Compressor);
        GT_TYPES.put("lvCutter", ItemList.Machine_LV_Cutter);
        GT_TYPES.put("lvDistillery", ItemList.Machine_LV_Distillery);
        GT_TYPES.put("lvElectrolyzer", ItemList.Machine_LV_Electrolyzer);
        GT_TYPES.put("lvFluidCanner", ItemList.Machine_LV_FluidCanner);
        GT_TYPES.put("lvFluidExtractor", ItemList.Machine_LV_FluidExtractor);
        GT_TYPES.put("lvFluidSolidifier", ItemList.Machine_LV_FluidSolidifier);
        GT_TYPES.put("lvLaserEngraver", ItemList.Machine_LV_LaserEngraver);
        GT_TYPES.put("lvLathe", ItemList.Machine_LV_Lathe);
        GT_TYPES.put("lvMacerator", ItemList.Machine_LV_Macerator);
        GT_TYPES.put("lvMiner", ItemList.Machine_LV_Miner);
        GT_TYPES.put("lvMixer", ItemList.Machine_LV_Mixer);
        GT_TYPES.put("lvOreWasher", ItemList.Machine_LV_OreWasher);
        GT_TYPES.put("lvPolarizer", ItemList.Machine_LV_Polarizer);
        GT_TYPES.put("lvSifter", ItemList.Machine_LV_Sifter);
        GT_TYPES.put("lvWiremill", ItemList.Machine_LV_Wiremill);
        GT_TYPES.put("mvAssembler", ItemList.Machine_MV_Assembler);
        GT_TYPES.put("mvCentrifuge", ItemList.Machine_MV_Centrifuge);
        GT_TYPES.put("mvChemicalBath", ItemList.Machine_MV_ChemicalBath);
        GT_TYPES.put("mvChemicalReactor", ItemList.Machine_MV_ChemicalReactor);
        GT_TYPES.put("mvCircuitAssembler", ItemList.Machine_MV_CircuitAssembler);
        GT_TYPES.put("mvCutter", ItemList.Machine_MV_Cutter);
        GT_TYPES.put("mvElectrolyzer", ItemList.Machine_MV_Electrolyzer);
        GT_TYPES.put("mvExtruder", ItemList.Machine_MV_Extruder);
        GT_TYPES.put("mvLaserEngraver", ItemList.Machine_MV_LaserEngraver);
        GT_TYPES.put("mvMixer", ItemList.Machine_MV_Mixer);

        for (Map.Entry<String, ItemList> entry : GT_TYPES.entrySet()) {
            ItemStack stack = machine(entry.getValue());
            if (stack != null) VISUAL_TYPES.put(stack.getItemDamage(), entry.getKey());
        }
    }

    private IdleMachine() {}

    static String visualType(int metaTileId) {
        return VISUAL_TYPES.get(metaTileId);
    }

    static ItemStack resolve(String type) {
        if (type == null) return null;
        switch (type) {
            case "bench": return new ItemStack(Blocks.crafting_table);
            case "furnace": return new ItemStack(Blocks.furnace);
            case "cauldron": return new ItemStack(Items.cauldron);
            default:
                ItemList entry = GT_TYPES.get(type);
                return entry == null ? null : machine(entry);
        }
    }

    private static ItemStack machine(ItemList entry) {
        if (!entry.hasBeenSet()) return null;
        ItemStack stack = entry.get(1L);
        if (stack == null || stack.getItem() == null || GregTechAPI.sBlockMachines == null
            || Block.getBlockFromItem(stack.getItem()) != GregTechAPI.sBlockMachines) return null;
        int id = stack.getItemDamage();
        if (id <= 0 || id > Short.MAX_VALUE || id >= GregTechAPI.METATILEENTITIES.length
            || GregTechAPI.METATILEENTITIES[id] == null) return null;
        return stack;
    }

    static boolean basic(String type) {
        return "bench".equals(type) || "furnace".equals(type) || "cauldron".equals(type);
    }

    static boolean place(WorldServer w, int x, int y, int z, String type, int energy, boolean paused) {
        PlatformSite site = PlatformSite.at(w, x >> 4, z >> 4);
        if (site == null || !(basic(type) ? site.allowsBasic(x, y, z) : site.allowsMachine(x, y, z))) return false;
        ItemStack stack = resolve(type);
        if (stack == null || !w.isAirBlock(x, y, z) || w.getTileEntity(x, y, z) != null) return false;

        // Vanilla cauldrons have a separate item, not an ItemBlock.
        Block block = "cauldron".equals(type) ? Blocks.cauldron : Block.getBlockFromItem(stack.getItem());
        boolean gt = block == GregTechAPI.sBlockMachines;
        short id = (short) stack.getItemDamage();
        int meta = gt ? GregTechAPI.METATILEENTITIES[id].getTileEntityBaseType() : 0;
        if (!w.setBlock(x, y, z, block, meta, 3)) return false;

        boolean valid = false;
        try {
            if (w.getBlock(x, y, z) != block) return false;
            TileEntity tile = w.getTileEntity(x, y, z);
            if (gt) {
                valid = tile instanceof BaseMetaTileEntity
                    && initialize((BaseMetaTileEntity) tile, id, energy, paused);
            } else {
                valid = block == Blocks.furnace ? tile instanceof TileEntityFurnace : tile == null;
            }
            return valid;
        } finally {
            if (!valid && w.getBlock(x, y, z) == block) w.setBlockToAir(x, y, z);
        }
    }

    private static boolean initialize(BaseMetaTileEntity base, short id, int energy, boolean paused) {
        base.setInitialValuesAsNBT(null, id);
        IMetaTileEntity machine = base.getMetaTileEntity();
        if (machine == null || base.getMetaTileID() != id || machine.getBaseMetaTileEntity() != base) return false;

        // Like the fixture, supply an owner before GT looks up default mode preferences.
        base.setOwnerName("GTIdle Import");
        base.setOwnerUuid(OWNER);
        base.setFrontFacing(ForgeDirection.WEST);
        machine.initDefaultModes(null);
        long capacity = base.getEUCapacity();
        // GT checks the roof and all four sides, even for machines that are paused.
        if (capacity > 0 && base.isRainExposed()) return false;
        if (paused) base.disableWorking();
        else base.enableWorking();
        long eu = Math.max(0L, Math.min(energy, capacity));
        if (!base.setStoredEU(eu) || base.getStoredEU() != eu || base.isAllowedToWork() == paused) return false;
        base.markDirty();
        return true;
    }
}
