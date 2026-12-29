package dev.liooil.gtnhwebterminal;

import net.minecraft.nbt.NBTTagCompound;
import java.util.function.IntPredicate;

/** Arithmetic shared by detached checks and the commit path. */
final class QuestRules {
    private QuestRules() {}

    static int[] initial(int[] prior, int[] need, boolean debit, boolean group) {
        int[] out = prior.clone();
        if (!debit) for (int i = 0; i < out.length; i++) if (group || out[i] < need[i]) out[i] = 0;
        return out;
    }

    static boolean valid(int[] have, int[] need) {
        if (need.length == 0 || have.length != need.length) return false;
        for (int i = 0; i < need.length; i++) if (need[i] <= 0 || have[i] < 0) return false;
        return true;
    }

    static boolean met(int[] have, int[] need, boolean any) {
        if (!valid(have, need)) return false;
        for (int i = 0; i < need.length; i++) if ((have[i] >= need[i]) == any) return any;
        return !any;
    }

    // Allocate each unit once, even if an ore entry and an exact stack both match it.
    static int allocate(int count, int[] have, int[] need, IntPredicate matches, boolean any) {
        int remaining = count;
        for (int i = 0; i < need.length && remaining > 0; i++) {
            if (have[i] >= need[i] || !matches.test(i)) continue;
            int n = Math.min(remaining, need[i] - have[i]);
            have[i] += n;
            remaining -= n;
            if (any && have[i] >= need[i]) break;
        }
        return count - remaining;
    }

    static long due(long claimed, int ticks, boolean relative) {
        if (ticks < 0) return Long.MAX_VALUE;
        long period = ticks * 50L;
        return (!relative && period > 0 ? claimed - claimed % period : claimed) + period;
    }

    static int cap(int level) {
        return level >= 30 ? 62 + (level - 30) * 7 : level >= 15 ? 17 + (level - 15) * 3 : 17;
    }

    static void experience(NBTTagCompound root, int levels, int points) {
        if (levels == 0 && points == 0) return;
        int level = Math.addExact(root.getInteger("XpLevel"), levels);
        float fraction = root.getFloat("XpP");
        int total = root.getInteger("XpTotal");
        if (levels < 0 || points < 0 || level < levels || level > 300000000 || total < 0
            || !(fraction >= 0 && fraction < 1)) throw new IllegalArgumentException("Invalid XP");
        int add = Math.min(Integer.MAX_VALUE - total, points);
        fraction += (float) add / cap(level);
        while (fraction >= 1) {
            fraction = (fraction - 1) * cap(level);
            fraction /= cap(++level);
        }
        root.setFloat("XpP", fraction);
        root.setInteger("XpLevel", level);
        root.setInteger("XpTotal", total + add);
    }
}
