package dev.liooil.gtnhwebterminal;

import java.util.UUID;
import betterquesting.api.questing.tasks.ITask;
import bq_standard.tasks.base.TaskProgressableBase;
import net.minecraft.nbt.*;

/** Merge one verified objective result via the expansion's native partial NBT contract.
 * The caller marks this UUID dirty after the merge. Never replace other players' progress. */
final class QuestProgress {
    private QuestProgress() {}

    @SuppressWarnings("unchecked")
    static void merge(ITask task, UUID id, Object value, boolean satisfied) {
        NBTTagCompound patch = new NBTTagCompound();
        if (value != null) {
            NBTTagCompound data = new NBTTagCompound();
            data.setString("uuid", id.toString());
            ((TaskProgressableBase<Object>)task).writeUserProgressToNBT(data, value);
            NBTTagList values = new NBTTagList();
            values.appendTag(data);
            patch.setTag("userProgress", values);
        }
        if (satisfied) {
            NBTTagList users = new NBTTagList();
            users.appendTag(new NBTTagString(id.toString()));
            patch.setTag("completeUsers", users);
        }
        task.readProgressFromNBT(patch, true);
        if (satisfied && !task.isComplete(id)) throw new IllegalStateException("BQ rejected task progress");
    }
}
