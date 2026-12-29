package dev.liooil.gtnhwebterminal;

import java.util.List;
import java.util.Random;

import com.gtnewhorizon.gtnhlib.util.data.ImmutableBlockMeta;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import gregtech.api.enums.Materials;
import gregtech.api.enums.StoneType;
import gregtech.common.ores.GTOreAdapter;
import gregtech.common.ores.OreInfo;
import net.minecraft.item.ItemStack;

/** Resolve only the server-generated material. GT owns the registered harvest level and drops. */
final class MiningOre {
    static List<ItemStack> harvest(String ore, ItemStack pick, long seed) throws ActionProblem {
        try (OreInfo<Materials> info = OreInfo.getNewInfo()) {
            info.isSmall = ore.startsWith("~");
            info.material = Materials.get(info.isSmall ? ore.substring(1) : ore);
            info.isNatural = true;
            info.stoneType = StoneType.Stone;
            if (info.material == Materials._NULL) throw new ActionProblem(409, "当前矿物未注册");
            ImmutableBlockMeta block = GTOreAdapter.INSTANCE.getBlock(info);
            if (block == null) throw new ActionProblem(409, "当前矿物没有有效矿石方块");
            int needed = block.getBlock().getHarvestLevel(block.getBlockMeta());
            requireLevel(pick.getItem().getHarvestLevel(pick, "pickaxe"), needed);
            List<ItemStack> drops = GTOreAdapter.INSTANCE.getOreDrops(new Random(seed), info, false, 0);
            if (drops.isEmpty()) throw new ActionProblem(409, "矿石没有有效掉落");
            return drops;
        } catch (RuntimeException | LinkageError e) {
            throw new ActionProblem(409, "GT 矿石解析失败，未采集");
        }
    }

    static void requireLevel(int actual, int needed) throws ActionProblem {
        if (actual < needed) throw new ActionProblem(409, "需要采掘等级 " + needed + " 的镐，当前等级 " + actual);
    }
}
