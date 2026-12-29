package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import static dev.liooil.gtnhwebterminal.Ranch.require;

/** Private resource patches. No world generation, wall clock, coordinates or player avatar. */
final class Expedition {
    enum Site {
        GREAT("古树坡","粗枝下有宽叶幼苗。采苗要保留母树。","axe",0,40,12,2),
        SILVER("银叶溪","溪边有银色叶脉。留两段树干再取苗。","axe",1,60,10,2),
        BOG("湿地浅滩","沙面冒泡，先试探边缘。每趟最多装十六份。","shovel",1,35,32,0),
        GROVE("竹林","风声中有空节碰撞。砍茎后等待再生。","axe",0,25,32,0);

        final String label, clue, tool;
        final int meta, travel, capacity, seedlings;
        Site(String label,String clue,String tool,int meta,int travel,int capacity,int seedlings) {
            this.label=label;this.clue=clue;this.tool=tool;this.meta=meta;
            this.travel=travel;this.capacity=capacity;this.seedlings=seedlings;
        }
        String item() {
            return this==BOG?"BiomesOPlenty:mud":this==GROVE?"BiomesOPlenty:bamboo":"Thaumcraft:blockMagicalLog";
        }
    }

    static final class Patch {
        int left, plants;
        long recover;
        boolean known;
        void refill(Site site) {left=site.capacity; plants=site.seedlings; recover=0;}
    }

    final Patch[] patches=new Patch[Site.values().length];
    Site current;
    long ready;
    int load;
    boolean scouting;
    String note="先查线索，再决定带哪种工具。每次采集按份数磨损工具。";

    Expedition() {
        for (Site s:Site.values()) {
            Patch p=patches[s.ordinal()]=new Patch();
            p.refill(s);
        }
    }

    void validate() {
        if (patches.length!=Site.values().length || load<0 || load>16 || ready<0)
            throw new IllegalArgumentException("expedition");
        for (Site s:Site.values()) {
            Patch p=patches[s.ordinal()];
            if (p==null || p.left<0 || p.left>s.capacity || p.plants<0 || p.plants>s.seedlings || p.recover<0)
                throw new IllegalArgumentException("patch");
        }
    }

    JsonArray routes(long now) {
        JsonArray rows=new JsonArray();
        for (Site s:Site.values()) {
            Patch p=patches[s.ordinal()];
            JsonObject row=new JsonObject();
            row.addProperty("id",s.ordinal());
            row.addProperty("label",s.label);
            row.addProperty("clue",s.clue);
            row.addProperty("tool",s.tool);
            row.addProperty("seconds",s.travel);
            row.addProperty("known",p.known);
            if (p.known) {
                row.addProperty("resource",s.item()+"@"+s.meta);
                row.addProperty("left",current!=s && p.recover!=0 && p.recover<=now?s.capacity:p.left);
                row.addProperty("plants",current!=s && p.recover!=0 && p.recover<=now?s.seedlings:p.plants);
                row.addProperty("recover",Math.max(0,p.recover-now));
            }
            rows.add(row);
        }
        return rows;
    }

    void act(String op,int id,long now,Ranch.Goods goods) throws Ranch.Failure {
        require(id>=0 && id<patches.length,"没有这条路线");
        Site s=Site.values()[id];
        Patch p=patches[id];
        if ("depart".equals(op)) {
            require(current==null && now>=ready,"请先结束上一趟行程并等候返程");
            if (p.recover!=0 && now>=p.recover) p.refill(s);
            require(p.left>0,"资源正在恢复");
            current=s;
            scouting=!p.known;
            load=0;
            ready=now+20L*(scouting?15:s.travel);
            note=scouting?"查找地表痕迹，十五秒后勘察。":"沿已知路线出发。";
            return;
        }
        require(current==s,"路线已变化");
        if ("return".equals(op)) {
            current=null;
            scouting=false;
            ready=now+200;
            if (load>0 && p.recover==0) p.recover=now+6000;
            note="十秒返程。已收获物资保留，离开后资源休养。";
            return;
        }
        require(now>=ready,"尚未到达或正在整理工具");
        if ("enter".equals(op)) {
            require(scouting,"已进入");
            p.known=true;
            scouting=false;
            ready=now+s.travel*20L;
            note="路线已记录，前往"+s.label+"。";
            return;
        }
        require(!scouting,"请先勘察");
        if ("seedling".equals(op)) {
            require(p.plants>0 && p.left>=2 && load<16,"需至少两段母树、可采幼苗和空余负重");
            goods.receive("Thaumcraft:blockCustomPlant",1,s.meta);
            p.plants--;
            load++;
            note="移取一株幼苗。";
        } else {
            require("cut".equals(op)||"bundle".equals(op),"未知野采动作");
            int n="cut".equals(op)?1:4;
            require(p.left>=n && load+n<=16,"余量或本趟额度不足，请逐份采集或返程");
            goods.spend(s.tool,n);
            goods.receive(s.item(),n,s.meta);
            p.left-=n;
            load+=n;
            note="收取 "+n+" 份，已用工具。";
        }
        p.recover=0; // Only a completed return can start renewal. Camping never refills a patch.
        ready=now+("bundle".equals(op)?160:60);
    }
}