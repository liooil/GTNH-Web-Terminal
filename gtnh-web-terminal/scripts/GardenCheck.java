package dev.liooil.gtnhwebterminal;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.UUID;
import static dev.liooil.gtnhwebterminal.RanchCheck.*;

public class GardenCheck {
    static int count(String key) {return BackpackTxn.items.getOrDefault(key,0);}
    static int growth() throws Exception {
        return status().getAsJsonObject("garden").getAsJsonArray("beds").get(0).getAsJsonObject().get("growth").getAsInt();
    }
    public static void main(String[] args) throws Exception {
        act("settle",0);
        RanchService.stop();
        RanchStore store=new RanchStore(Path.of("."),user);
        var legacy=RanchStore.JSON.toJsonTree(store.data).getAsJsonObject();
        legacy.remove("garden");
        legacy.remove("expedition");
        Files.writeString(store.file,legacy.toString());
        assert read().garden.beds[0]==null;
        call("garden.survey",0,"CARROT");
        tick(599);denied("garden.gather",0);tick(1);
        RanchGoods.full=true; denied("garden.gather",0);RanchGoods.full=false;
        RanchService.stop();
        assert read().garden.trip==Garden.Crop.CARROT;
        act("garden.gather",0);
        denied("garden.gather",0);
        assert count("minecraft:carrot")==1;
        try{call("garden.survey",0,"CARROT");throw new AssertionError();}catch(ServerActions.ActionProblem expected){}
        act("garden.bed",0);
        call("garden.sow",0,"CARROT");
        assert BackpackTxn.debits==3;
        tick(600);assert growth()==0;
        act("garden.water",0);
        tick(1200);assert growth()==60;
        RanchService.stop();
        assert read().garden.beds[0].growth==60;
        PlotClaims.running=false;tick(3000);denied("garden.keep",0);
        PlotClaims.running=true;SnapshotCollector.loaded=false;tick(3000);
        SnapshotCollector.loaded=true;
        assert growth()==60;
        PlotClaims.claim=UUID.randomUUID(); tick(3000);
        assert !status().get("bound").getAsBoolean();
        act("settle",0);assert growth()==60;
        tick(1199);denied("garden.keep",0);tick(1);
        RanchGoods.full=true;denied("garden.keep",0);RanchGoods.full=false;
        BackpackTxn.stale=true;denied("garden.keep",0);BackpackTxn.stale=false;
        int old=RanchCheck.revision;
        act("garden.keep",0);
        RanchCheck.revision=old;denied("garden.keep",0);status();
        assert count("minecraft:carrot")==3 && growth()==0;
        act("garden.water",0);tick(2400);act("garden.harvest",0);
        assert count("minecraft:carrot")==6 && read().garden.beds[0].crop==null;
        for (Garden.Crop c:Garden.Crop.values()) {
            Garden g=new Garden();
            RanchGoods goods=new RanchGoods(new BackpackTxn(null,null),null);
            if(c!=Garden.Crop.APPLE) {
                g.act("survey",c,0,0,goods);
                g.act("gather",null,0,1200,goods);
            }
            if(c==Garden.Crop.SNOW)continue;
            g.act("bed",null,0,0,goods);
            g.act("sow",c,0,0,goods);
            g.act("fill",null,0,0,goods);
            for (int i=0;i<3;i++)g.act("water",null,0,0,goods);
            g.light=8;g.second();assert g.beds[0].growth==0;
            g.light=9;
            for(int i=0;i<c.seconds;i++)g.second();
            g.act("keep",null,0,0,goods);
            assert goods.bag.add.containsKey(c.fruit) && g.beds[0].crop==c;
            if (!c.root()){
                for(int i=0;i<3;i++)g.act("water",null,0,0,goods);
                for(int i=0;i<c.seconds;i++)g.second();
                g.act("cut",null,0,0,goods);
                if(c.tree()||c.bush())g.act("lift",null,0,0,goods);
                assert g.beds[0].crop==null && goods.bag.add.containsKey(c.seed);
            }
            g.validate();
        }
        call("garden.survey",0,"SNOW");
        act("garden.cancel",0);
        denied("garden.gather",0);
        assert count("minecraft:snowball")==0;
        act("garden.till",0);
        denied("garden.till",0);
        act("garden.water",0);
        assert read().garden.beds[0].moisture==180;
        for(Expedition.Site site:Expedition.Site.values()){
            int i=site.ordinal();
            act("trail.depart",i);
            denied("trail.bundle",i);
            tick(300);act("trail.enter",i);
            denied("trail.enter",i);
            PlotClaims.running=false; tick(4000);PlotClaims.running=true;
            SnapshotCollector.loaded=false;tick(4000);SnapshotCollector.loaded=true;
            denied("trail.cut",i);
            tick(site.travel*20);
            RanchService.stop();
            assert read().expedition.current==site;
            int debit=BackpackTxn.debits;
            RanchGoods.full=true;denied("trail.bundle",i);RanchGoods.full=false;
            BackpackTxn.stale=true;denied("trail.bundle",i);BackpackTxn.stale=false;
            assert debit==BackpackTxn.debits;
            int prior=RanchCheck.revision;
            act("trail.bundle",i);
            assert BackpackTxn.debits==debit+4;
            RanchCheck.revision=prior;denied("trail.bundle",i);status();
            denied("trail.cut",i);tick(160);
            if(site.seedlings>0) act("trail.seedling",i);
            else {
                denied("trail.seedling",i);
                for(int k=0;k<3;k++){act("trail.bundle",i);tick(160);}
                denied("trail.cut",i);
            }
            act("trail.return",i);
            denied("trail.depart",i);
            tick(6000);act("trail.depart",i);
            assert read().expedition.patches[i].left==site.capacity && !read().expedition.scouting;
            act("trail.return",i);tick(200);
        }
        assert count("BiomesOPlenty:mud")==16 && count("BiomesOPlenty:bamboo")==16;
        assert count("Thaumcraft:blockCustomPlant")==2 && count("Thaumcraft:blockMagicalLog")==8;
        assert QuestEvents.kills==0;
        System.out.println("PASS hoe, four expedition routes, cost, carry limit, cooldown, recovery, stale, full, restart and pause");
        assert Nutrition.factor(4,2,4)==1 && Nutrition.factor(8,3,4)==.5f && Nutrition.factor(17,3,4)==0;
        assert Nutrition.factor(13,6,4)==1 && !Nutrition.supports("1");
        System.out.println("PASS legacy, timed survey, water, light, 12 crops, snow, recovery, stale, capacity, claims, rebind, restart, nutrition");
    }
}