package dev.liooil.gtnhwebterminal;

import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import betterquesting.storage.PlayerProgressJson;
import com.google.gson.*;
import bq_standard.tasks.factory.*;
import bq_standard.rewards.factory.*;
import betterquesting.questing.tasks.TaskRegistry;
import betterquesting.questing.rewards.RewardRegistry;

/** Copy-only reader. No requests, writes to saves, live player or server startup. */
public final class DeploymentCheck {
    public static void check(String uuid) throws Exception {
        Path cfg=Path.of("config","gtnhwebterminal.cfg");
        var original=Files.readAllBytes(cfg);
        Config.synchronizeConfiguration(cfg.toFile());
        assert Config.enabled && Config.allowProgression && Config.allowPlatformBuild;
        assert Config.httpPort==8767 && Config.webLocale.equals("zh_CN") && Config.microsoftClientId.isEmpty();
        assert Config.sessionHours==12 && !Config.secureCookies && Config.maxNodes==900;
        assert Config.containerRadius==96 && Config.includeChests && Config.maxWorkshopChunks==4;
        assert Arrays.equals(original,Files.readAllBytes(cfg));
        Path defaults=Path.of("config","fresh.cfg");
        Config.synchronizeConfiguration(defaults.toFile());
        assert Files.readString(defaults).contains("I:maxWorkshopChunks=4");
        assert !Config.allowProgression&&!Config.allowPlatformBuild;
        Config.synchronizeConfiguration(cfg.toFile());
        assert Config.allowProgression&&Config.allowPlatformBuild;
        assert Arrays.equals(original,Files.readAllBytes(cfg));
        System.out.println("PASS old config byte stable, fresh defaults generated, maxWorkshopChunks=4");
        FirstChapterCheck.setupBlocks();
        KitchenCheck.init();
        UUID user=UUID.fromString(uuid);
        Path bag=Path.of("playerdata",uuid+".dat"),progress=Path.of("QuestProgress",uuid+".json");
        byte[] inventory=Files.readAllBytes(bag),json=Files.readAllBytes(progress);
        try(var in=Files.newInputStream(bag)){
            var tag=CompressedStreamTools.readCompressed(in);
            assert tag.hasKey("Inventory",9);
            assert !tag.hasKey("GTWebQuestPending");
            assert !tag.getCompoundTag("ForgeData").getCompoundTag("PlayerPersisted").hasKey("GTWebQuestPending");
            System.out.println("test save inventory rows="+tag.getTagList("Inventory",10).tagCount()
                +" import queue="+tag.getCompoundTag("GtWebIdleBag").getTagList("Pending",10).tagCount());
        }
        var data=new JsonParser().parse(Files.readString(progress)).getAsJsonObject();
        assert data.get("version").getAsInt()==3;
        var quests=data.getAsJsonObject("quests");
        var root=new JsonParser().parse(Files.readString(Path.of("definitions.json"))).getAsJsonObject();
        for(var entry:root.getAsJsonObject("questDatabase:9").entrySet()){
            var q=entry.getValue().getAsJsonObject();
            var key=FirstChapterCheck.key(q);
            if(key.getMostSignificantBits()==0 && quests.has("~"+key.getLeastSignificantBits())){
                FirstChapterCheck.register(q);
                FirstChapterCheck.definitions.put(key,q);
            }
        }
        var t=TaskRegistry.INSTANCE;
        t.register(FactoryTaskRetrieval.INSTANCE);
        t.register(FactoryTaskOptionalRetrieval.INSTANCE);
        t.register(FactoryTaskCrafting.INSTANCE);
        t.register(FactoryTaskCheckbox.INSTANCE);
        t.register(FactoryTaskHunt.INSTANCE);
        var r=RewardRegistry.INSTANCE;
        r.register(FactoryRewardItem.INSTANCE);
        r.register(FactoryRewardChoice.INSTANCE);
        r.register(FactoryRewardXP.INSTANCE);
        FirstChapterCheck.load();
        assert QuestEngine.DB.size()==quests.entrySet().size();
        try(var reader=Files.newBufferedReader(progress)){
            var list=PlayerProgressJson.readRecord(reader,user).progress();
            assert list.tagCount()==quests.entrySet().size();
            QuestEngine.DB.readLoadedProgressFromNBT(list,true);
        }
        int claimed=0,counts=0;
        for(UUID id:FirstChapterCheck.definitions.keySet()){
            var q=QuestEngine.quest(id);
            var obj=quests.getAsJsonObject("~"+id.getLeastSignificantBits());
            assert q.hasClaimed(user)==obj.has("claimedAt");
            if(q.hasClaimed(user)){claimed++;assert !QuestEngine.claimable(q,user);}
            for(var task:obj.getAsJsonObject("tasks").entrySet()){
                var target=(bq_standard.tasks.TaskRetrieval)q.getTasks().getValue(Integer.parseInt(task.getKey()));
                var state=task.getValue().getAsJsonArray();
                assert target.isComplete(user)==(state.get(1).getAsInt()!=0);
                int[] expected=new Gson().fromJson(state.get(2),int[].class);
                assert Arrays.equals(target.getUsersProgress(user),expected);
                counts++;
            }
        }
        assert claimed==2;
        for(int i=0;i<1301;i++) QuestEngine.tick(FirstChapterCheck.server);
        assert Arrays.equals(inventory,Files.readAllBytes(bag))&&Arrays.equals(json,Files.readAllBytes(progress));
        System.out.println("PASS BQ3 existing entries="+QuestEngine.DB.size()+" claimed="+claimed+" task arrays="+counts+" no pending; unchanged after idle");
    }
}
