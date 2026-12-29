package dev.liooil.gtnhwebterminal;

import java.util.HashMap;
import java.util.Map;
import static dev.liooil.gtnhwebterminal.Ranch.require;

/** Owner's managed beds, not Minecraft crop blocks. All counters use the bound ranch's active time. */
final class Garden {
    enum Crop {
        CARROT("胡萝卜","minecraft:carrot","minecraft:carrot",0,120),
        POTATO("马铃薯","minecraft:potato","minecraft:potato",0,140),
        WHEAT("小麦","minecraft:wheat_seeds","minecraft:wheat",0,120),
        RASPBERRY("覆盆子","Natura:BerryBush","Natura:berry",0,160),
        BLUE("蓝莓","Natura:BerryBush","Natura:berry",1,160),
        BLACK("黑莓","Natura:BerryBush","Natura:berry",2,160),
        MALO("马洛莓","Natura:BerryBush","Natura:berry",3,160),
        TEA("茶树","harvestcraft:teaseedItem","harvestcraft:tealeafItem",0,180),
        GRAPE("葡萄","harvestcraft:grapeseedItem","harvestcraft:grapeItem",0,180),
        PAM_BLUE("园艺蓝莓","harvestcraft:blueberryseedItem","harvestcraft:blueberryItem",0,160),
        OAK("橡树","minecraft:sapling","minecraft:apple",0,360),
        APPLE("苹果树","harvestcraft:pamappleSapling","minecraft:apple",0,240),
        SNOW("雪坡","minecraft:snowball","minecraft:snowball",0,0);
        final String label, seed, fruit;
        final int meta, seconds;
        Crop(String label,String seed,String fruit,int meta,int seconds) {
            this.label=label; this.seed=seed; this.fruit=fruit; this.meta=meta; this.seconds=seconds;
        }
        boolean tree() { return this==OAK || this==APPLE; }
        boolean bush() { return seed.equals("Natura:BerryBush"); }
        boolean root() { return this==CARROT || this==POTATO; }
        String plant() { return seed+"@"+meta; }
    }

    static final class Bed {
        Crop crop;
        int growth, moisture;
        boolean tilled;
    }
    final Bed[] beds=new Bed[6];
    int light, water, dew;
    Crop trip;
    long returnAt;
    Map<Crop,Long> revisit=new HashMap<>();
    String note="从田埂找种，收集泥土开床。露水可以维持一小片田。";

    void validate() {
        if (beds.length!=6 || water<0 || water>48 || revisit==null) throw new IllegalArgumentException("garden");
        for (Bed b:beds) if (b!=null && (b.growth<0 || b.moisture<0 || b.moisture>600
            || b.crop==Crop.SNOW || b.growth>(b.crop==null?0:b.crop.seconds)))
            throw new IllegalArgumentException("bed");
    }

    void second() {
        if (++dew>=60) {
            dew=0;
            if (water<6) water++;
        }
        for (Bed b:beds) {
            if (b==null || b.crop==null || b.growth>=b.crop.seconds || light<9 || b.moisture==0) continue;
            b.growth++;
            b.moisture--;
        }
    }

    void act(String op, Crop kind, int index, long now, Ranch.Goods goods) throws Ranch.Failure {
        if ("survey".equals(op)) {
            require(kind!=null && kind!=Crop.APPLE && trip==null, "请先领取上一趟采集物，苹果苗需在厨房嫁接");
            require(now>=revisit.getOrDefault(kind,0L),"该生境尚在恢复");
            trip=kind;
            returnAt=now+(kind==Crop.SNOW?1200:600);
            note="已循迹出发，回来后领取。";
            return;
        }
        if ("cancel".equals(op)) {
            require(trip!=null,"当前没有采集计划");
            revisit.put(trip,now+3600);
            trip=null;
            note="已放弃此趟收获，生境进入恢复期。";
            return;
        }
        if ("gather".equals(op)) {
            require(trip!=null && now>=returnAt,"尚未返回");
            goods.receive(trip.seed,trip==Crop.SNOW?4:1,trip.meta);
            revisit.put(trip,now+3600);
            note="已取得"+trip.label+(trip==Crop.SNOW?"的雪球":"种源");
            trip=null;
            return;
        }
        if ("fill".equals(op)) {
            require(water<=24,"储水槽装不下整桶");
            goods.spend("water",1);
            water+=24;
            note="补水 24 份，已返空容器。";
            return;
        }
        require(index>=0 && index<beds.length,"无效农床");
        Bed b=beds[index];
        if ("bed".equals(op)) {
            require(b==null,"已开垦");
            goods.spend("minecraft:dirt@0",2);
            beds[index]=new Bed();
            note="开垦完成，播种后记得浇水。";
            return;
        }
        require(b!=null,"请先开床");
        if ("sow".equals(op)) {
            require(kind!=null && kind!=Crop.SNOW && b.crop==null,"需要空床和种源");
            goods.spend(kind.plant(),1);
            b.crop=kind;
            note="已种下"+kind.label;
            return;
        }
        if ("till".equals(op)) {
            require(!b.tilled && b.crop==null,"只能翻耕未整地的空床");
            goods.spend("hoe",1);
            b.tilled=true;
            note="已翻耕。下次浇水可多保湿一分钟。";
            return;
        }
        if ("water".equals(op)) {
            require(water>0 && b.moisture<=(b.tilled?420:480),"等待集露、补水，或等土壤变干");
            water--;
            b.moisture+=b.tilled?180:120;
            note=b.tilled?"翻耕保水三分钟。":"补充两分钟生长用水。";
            b.tilled=false;
            return;
        }
        Crop c=b.crop;
        require(c!=null,"农床为空");
        boolean ripe=b.growth==c.seconds;
        if ("lift".equals(op)) {
            require(c.tree() || c.bush(),"只有木本植物与灌木可移栽");
            goods.receive(c.seed,1,c.meta);
            b.crop=null;
            b.growth=0;
            note="植株已回收，原生长进度清空。";
            return;
        }
        require(ripe,"尚未成熟");
        switch (op) {
            case "cut":
                require(!c.root(),"块根请选留种收获");
                goods.receive(c.seed,c.tree()?1:2,c.meta);
                if (!c.bush() && !c.tree()) b.crop=null;
                note="本季用于繁种，不另收果实。";
                break;
            case "harvest":
            case "keep":
                boolean keep=op.equals("keep");
                // A managed right-click harvest leaves a living plant, never both a free seed and a full crop.
                goods.receive(c.fruit,c.bush() || c==Crop.OAK?1:keep && c.root()?2:3,c.meta);
                if (!keep && !c.bush() && !c.tree()) b.crop=null;
                note="收成已入包。"+(b.crop==null?"地块已腾空。":"植株留田再生。");
                break;
            default: throw new Ranch.Failure("未知园艺操作");
        }
        b.growth=0;
    }
}
