package dev.liooil.gtnhwebterminal;

import static betterquesting.api.properties.NativeProps.*;
import betterquesting.api.enums.EnumQuestVisibility;
import betterquesting.questing.QuestInstance;
import betterquesting.questing.QuestLineDatabase;
import bq_standard.rewards.RewardQuestCompletion;
import com.google.gson.JsonObject;
import java.util.*;

/** Exercise the installed BQ UUID codec with synthetic web-only labels. */
final class QuestTextCheck {
    private static final UUID ZERO = new UUID(0,0);
    private static final String FIRST = "夹具任务";

    private static JsonObject node(UUID player, String type) throws Exception {
        JsonObject in = new JsonObject();
        in.addProperty("line",ZERO.toString());
        for (var row : QuestView.read(type,in,player).getAsJsonArray("nodes"))
            if (row.getAsJsonObject().get("id").getAsString().equals(ZERO.toString())) return row.getAsJsonObject();
        throw new AssertionError("missing node");
    }

    private static void hidden(JsonObject row) {
        assert !row.has("nameOriginal") && !row.has("descriptionOriginal");
        String content = row.toString();
        assert content.contains("隐藏任务") && !content.contains(FIRST) && !content.contains("夹具正文")
            && !content.contains("Your First Night") && !content.contains("English body") : content;
    }

    static void check(UUID player) throws Exception {
        assert QuestText.NAME.key(ZERO).equals("betterquesting.quest.AAAAAAAAAAAAAAAAAAAAAA.name");
        assert QuestText.LINE_DESCRIPTION.key(new UUID(-34,-56))
            .equals("betterquesting.questline._________97_________yA.desc");
        assert Config.webLocale.equals("zh_CN");
        GtnhI18n.install(Map.of(QuestText.NAME.key(ZERO), FIRST, QuestText.DESCRIPTION.key(ZERO), "夹具正文%n%n后文",
            QuestText.LINE_NAME.key(ZERO), "夹具章节", QuestText.LINE_DESCRIPTION.key(ZERO), "夹具引言"));
        var q = new QuestInstance();
        q.setProperty(NAME,"§9§lYour First Night");
        q.setProperty(DESC,"English body %n %%");
        QuestEngine.DB.put(ZERO,q);
        var line = QuestLineDatabase.INSTANCE.get(ZERO);
        line.setProperty(NAME,"And So, It Begins");
        line.setProperty(DESC,"First chapter");
        line.createNew(ZERO);
        var l = QuestView.read("quest.lines",new JsonObject(),player).getAsJsonArray("lines").get(0).getAsJsonObject();
        assert l.get("name").getAsString().equals("夹具章节") && l.get("nameOriginal").getAsString().equals("And So, It Begins");
        assert l.get("description").getAsString().startsWith("夹具引言") && l.get("descriptionOriginal").getAsString().equals("First chapter");
        UUID reference = new UUID(-34,-56);
        var linked = new QuestInstance();
        linked.setRequirements(List.of(ZERO));
        var reward = new RewardQuestCompletion();
        reward.questNum=ZERO;
        linked.getRewards().add(0,reward);
        QuestEngine.DB.put(reference,linked);
        var detail = QuestView.detail(ZERO,player);
        var ref = QuestView.detail(reference,player);
        for (var row : List.of(detail,node(player,"quest.map"),node(player,"quest.state"),
            ref.getAsJsonArray("requires").get(0).getAsJsonObject())) {
            assert row.get("name").getAsString().equals(FIRST) && row.get("nameOriginal").getAsString().equals("Your First Night") : row;
            if (row!=detail) assert !row.has("description") && !row.has("descriptionOriginal");
        }
        assert ref.getAsJsonArray("rewards").toString().contains("完成 "+FIRST);
        assert detail.get("description").getAsString().startsWith("夹具正文\n\n");
        assert detail.get("descriptionOriginal").getAsString().equals("English body %n %%");
        assert q.getProperty(NAME).equals("§9§lYour First Night");
        UUID blocker=new UUID(8,123);
        QuestEngine.DB.put(blocker,new QuestInstance());
        q.setRequirements(List.of(blocker));
        for (var visibility : List.of(EnumQuestVisibility.HIDDEN,EnumQuestVisibility.SECRET)) {
            q.setProperty(VISIBILITY,visibility);
            assert !q.isUnlocked(player);
            hidden(QuestView.detail(ZERO,player));
            hidden(node(player,"quest.map"));
            hidden(node(player,"quest.state"));
            var parent=QuestView.detail(reference,player);
            hidden(parent.getAsJsonArray("requires").get(0).getAsJsonObject());
            assert parent.getAsJsonArray("rewards").toString().contains("完成 隐藏任务");
        }
        System.out.println("PASS synthetic zh_CN dictionary, UUID, chapters, map/state, detail, prerequisites, linked reward and HIDDEN/SECRET");

        var dictionary=GtnhI18n.class.getDeclaredField("dictionary");
        dictionary.setAccessible(true);
        String key=QuestText.DESCRIPTION.key(ZERO);
        dictionary.set(null,Map.of(QuestText.NAME.key(ZERO),"相同",key,"§2中文"));
        var mixed=new JsonObject();
        QuestText.NAME.put(mixed,ZERO,"相同");
        QuestText.DESCRIPTION.put(mixed,ZERO,"English");
        assert !mixed.has("nameOriginal") && !mixed.has("nameFallback") && mixed.has("descriptionOriginal");
        for (Map<String,String> map : List.of(Map.<String,String>of(),Map.of(key,""),Map.of(key,"  "),
                Map.of(key,key),Map.of(key,"§3"),new HashMap<String,String>() {
                    public String get(Object ignored) { throw new IllegalStateException("fixture"); }
                })) {
            dictionary.set(null,map);
            JsonObject row=new JsonObject();
            QuestText.DESCRIPTION.put(row,ZERO,"§1English%n");
            assert row.get("description").getAsString().equals("English%n") && row.get("descriptionFallback").getAsBoolean();
            assert !row.has("descriptionOriginal");
        }
        dictionary.set(null,Map.of(key,"§c文本%n%%n %%%n %s %1$d %q % [url]<img>[/url]"));
        var row=new JsonObject();
        QuestText.DESCRIPTION.put(row,ZERO,"English");
        assert row.get("description").getAsString().equals("文本\n%n %\n %s %1$d %q % [url]<img>[/url]") : row;
        var empty=new JsonObject();
        QuestText.DESCRIPTION.put(empty,ZERO,"");
        assert empty.get("description").getAsString().isEmpty() && !empty.has("descriptionOriginal");
        Config.webLocale="en_US";
        GtnhI18n.install(Map.of());
        assert GtnhI18n.name(key).equals(key);
        var english=new JsonObject();
        QuestText.NAME.put(english,ZERO,"§9Your First Night");
        assert english.entrySet().size()==1 && english.get("name").getAsString().equals("Your First Night");
        System.out.println("PASS empty/missing/self/exception fallback, single-pass escapes, empty source and en_US");
    }
}
