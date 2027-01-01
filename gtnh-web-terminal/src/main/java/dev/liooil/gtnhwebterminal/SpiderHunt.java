package dev.liooil.gtnhwebterminal;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.PlayerInventoryAccess.Handle;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldServer;

/** Server-thread only. No entity, client clock, autonomous attacks or client-supplied combat stats. */
final class SpiderHunt {
    private static final Map<UUID, SpiderHunt> PLAYERS = new HashMap<>();
    private static final Random LOOT = new Random();
    private static long ticks;
    private long lastUse = ticks, saved, due;
    private BattleStore store;
    private boolean resume;

    static SpiderHunt restore(WorldServer w, UUID id) {
        return PLAYERS.computeIfAbsent(id, key -> {
            SpiderHunt h = new SpiderHunt();
            try {
                h.store = new BattleStore(w.getSaveHandler().getWorldDirectory().toPath(),key);
                h.resume = h.store.data.foodPending;
            } catch (Exception failure) {
                GtnhWebTerminal.LOG.error("Cannot open battle for {}",key,failure);
            }
            return h;
        });
    }

    static boolean blocksMining(UUID uuid) {
        SpiderHunt hunt = PLAYERS.get(uuid);
        return hunt != null && hunt.store!=null && hunt.store.data.locked();
    }

    static void tick(MinecraftServer server) {
        ticks++;
        Iterator<Map.Entry<UUID, SpiderHunt>> iterator = PLAYERS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, SpiderHunt> entry = iterator.next();
            SpiderHunt hunt = entry.getValue();
            UUID id = entry.getKey();
            if (hunt.store == null || hunt.store.blocked) continue;
            Battle b = hunt.store.data;
            if (b.clocked() || hunt.due!=0 || hunt.resume) {
                boolean active = PlotClaims.claimed(server,id);
                b.tick(active);
                // Only the detached body needs a food timer. Never apply elapsed ticks across routing changes.
                if (!active) {
                    if (hunt.due!=0) hunt.resume=true;
                    hunt.due=0;
                } else if (hunt.due!=0 || hunt.resume) {
                    if (PlayerInventoryAccess.live(server,id)!=null) {
                        hunt.due=0;
                        hunt.resume=false;
                    } else if (hunt.resume) {
                        hunt.resume=false;
                        hunt.checkpoint(server,id);
                    } else if (ticks>=hunt.due) hunt.checkpoint(server,id);
                }
            }
            if (!b.locked() && !b.clocked() && !hunt.resume && hunt.due == 0 && ticks-hunt.lastUse>12000)
                iterator.remove();
        }
    }

    static void reset(MinecraftServer server) {
        for (Map.Entry<UUID, SpiderHunt> e : PLAYERS.entrySet()) {
            SpiderHunt hunt = e.getValue();
            if (hunt.store==null || hunt.store.blocked) continue;
            if (hunt.due != 0 && PlotClaims.claimed(server,e.getKey())) hunt.checkpoint(server,e.getKey());
            if (java.nio.file.Files.exists(hunt.store.file)) try { hunt.store.checkpoint(); }
            catch (java.io.IOException ex) { GtnhWebTerminal.LOG.error("Cannot save battle",ex); }
        }
        discard();
    }

    static void discard() {
        PLAYERS.clear();
        ticks = 0;
    }

    private static boolean regeneration(WorldServer world) {
        return world.getGameRules().getGameRuleBooleanValue("naturalRegeneration");
    }

    // Reopen at commit time, never cache a player NBT or inventory between ticks. Passive
    // reads project elapsed ticks from the last persisted timer without restarting it.
    private HuntVitals current(Handle handle, WorldServer world) {
        HuntVitals v = handle.vitals();
        if (!handle.online && due != 0)
            v.advance((int) Math.min(80, ticks - saved), regeneration(world), world.difficultySetting);
        return v;
    }

    private void schedule(HuntVitals v, WorldServer world) {
        int delay = v.invulnerable || v.health <= 0 ? 0 : v.delay(regeneration(world));
        saved = ticks;
        due = delay > 0 ? ticks + delay : 0;
        store.data.foodPending = due!=0;
    }

    private void checkpoint(MinecraftServer server, UUID uuid) {
        try {
            Handle h = PlayerInventoryAccess.open(server, uuid, null);
            if (h.online || !h.exists) { due = 0; return; }
            WorldServer world = server.worldServers[0];
            HuntVitals v = current(h, world);
            if (due!=0) new BackpackTxn(server,h).commitHunt(v,null);
            schedule(v, world);
        } catch (ActionProblem | RuntimeException | LinkageError e) {
            due = 0; // Retry from disk on the next observation, never spin on a bad save.
            GtnhWebTerminal.LOG.warn("Could not save food timer for {}", uuid, e);
        }
    }

    static float enemyDamage(AdventureEnemy who, EnumDifficulty difficulty) {
        return who == null ? 0 : AdventureEnemy.damageAfterDifficulty(who.attack, difficulty);
    }

    static float reduced(float damage, int armor) {
        return damage * (25 - Math.min(25, Math.max(0, armor))) / 25F;
    }

    static void describe(MinecraftServer server, Handle h, JsonObject inventory) {
        WorldServer world = server.worldServers[0];
        SpiderHunt hunt = restore(world,h.uuid);
        if (hunt.store!=null && !hunt.store.blocked)
            inventory.add("hunt",hunt.status(h,world));
    }

    private static String token(Battle b, Handle h, HuntVitals v) {
        StringBuilder s = new StringBuilder(b.token).append('/').append(v.health).append('/')
            .append(v.maxHealth).append('/').append(v.food.getFoodLevel()).append('/').append(v.food.getSaturationLevel());
        for (ItemStack item : h.inventory.armorInventory) s.append('/').append(SlotStamp.of(item));
        return UUID.nameUUIDFromBytes(s.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static boolean valid(Battle b, ItemStack[] slots) {
        return (b.weapon<0 || b.weaponStamp.equals(SlotStamp.of(slots[b.weapon])))
            && (b.shield<0 || b.shieldStamp.equals(SlotStamp.of(slots[b.shield])));
    }

    private static final String[] LABELS = {"腐肉","线","蜘蛛眼","箭","骨头","末影珍珠","金粒","恶魂之泪","火药"};
    private static final java.util.List<String> GOODS = java.util.Arrays.asList("rotten_flesh","string","spider_eye","arrow",
        "bone","ender_pearl","gold_nugget","ghast_tear","gunpowder");

    private static String loot(Battle b, boolean actual) {
        String[] ids = b.drops();
        int[] qty = b.quantities();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (int i=0;i<ids.length;i++) if (!actual || qty[i]>0)
            names.add(LABELS[GOODS.indexOf(ids[i])] + (actual ? " ×"+qty[i] : ""));
        return names.isEmpty() ? "无" : String.join("、",names);
    }

    private static void collect(Battle b,BackpackTxn bag) throws ActionProblem {
        Battle.check(b.pendingLoot && b.state.equals("victory"),"没有待取战利品");
        int[] qty = b.quantities();
        String[] ids = b.drops();
        for (int i=0;i<ids.length;i++) if (qty[i]>0) {
            net.minecraft.item.Item item = (net.minecraft.item.Item) net.minecraft.item.Item.itemRegistry.getObject("minecraft:"+ids[i]);
            Battle.check(item!=null,"战利品注册缺失");
            bag.add(new ItemStack(item,qty[i]));
        }
        b.pendingLoot=false;
        b.note="已入包 · "+loot(b,true);
    }

    private JsonObject status(Handle h, WorldServer world) {
        lastUse = ticks;
        Battle b = store.data;
        AdventureEnemy enemy = AdventureEnemy.named(b.enemy);
        HuntVitals v = current(h,world);
        if (!h.online && b.foodPending && due==0) resume=true;
        JsonObject out = new JsonObject();
        out.addProperty("token",token(b,h,v));
        out.addProperty("state",b.state);
        out.addProperty("miningLocked",b.locked());
        out.addProperty("health",v.health);
        out.addProperty("maxHealth",v.maxHealth);
        out.addProperty("region",Battle.ROUTES[b.route]);
        out.addProperty("food",v.food.getFoodLevel());
        out.addProperty("saturation",v.food.getSaturationLevel());
        out.addProperty("foodTimer",v.foodTag().getInteger("foodTickTimer"));
        out.addProperty("naturalRegeneration",regeneration(world));
        out.addProperty("canHeal",v.canHeal(regeneration(world)));
        out.addProperty("canPlay",v.health>0 && !v.invulnerable);
        int armor = HuntGear.armor(h.inventory.armorInventory);
        out.addProperty("armor",armor);
        ItemStack[] slots=h.inventory.mainInventory;
        ItemStack weapon=b.weapon<0 ? null : ItemStack.copyItemStack(slots[b.weapon]);
        boolean ready=valid(b,slots);
        float damage=0;
        try { if (ready) damage=HuntGear.damage(weapon); }
        catch (RuntimeException | LinkageError bad) { ready=false; }
        int block=ready && b.shield>=0 ? HuntGear.shield(slots[b.shield]) : 0;
        int ammo=0;
        for (int i=0;i<36;i++) if (arrow(slots[i])) ammo+=slots[i].stackSize;
        out.addProperty("ammo",ammo);
        out.addProperty("validKit",ready);
        out.addProperty("weapon",b.weapon);
        out.addProperty("shield",b.shield);
        out.addProperty("block",block);
        out.addProperty("bow",HuntGear.bow(weapon));
        out.addProperty("drawn",b.drawn);
        out.addProperty("reach",HuntGear.reach(weapon));
        out.addProperty("damage",reduced(damage,b.defense()));
        out.addProperty("interval",10);
        out.addProperty("cooldown",b.cooldown);
        out.addProperty("mealCooldown",b.meal);
        out.addProperty("enemy",b.enemy);
        out.addProperty("enemyName",enemy==null ? "等待侦察" : enemy.name);
        out.addProperty("spiderHealth",b.hp);
        out.addProperty("spiderMax",enemy==null ? 0 : enemy.health);
        out.addProperty("difficulty",world.difficultySetting.name());
        float raw=enemyDamage(enemy,world.difficultySetting);
        out.addProperty("spiderDamage",raw);
        out.addProperty("afterArmor",reduced(Math.max(0,raw-block),armor));
        out.addProperty("guardLoss",reduced(Math.max(0,raw-block)*0.5f,armor));
        out.addProperty("spiderInterval",enemy==null ? 0 : enemy.interval);
        out.addProperty("spiderCooldown",b.recovery);
        out.addProperty("dealt",b.dealt);
        out.addProperty("taken",b.taken);
        out.addProperty("turn",b.turn);
        out.addProperty("intent",b.intent());
        out.addProperty("pinned",b.pinned);
        out.addProperty("distance",b.distance);
        out.addProperty("note",b.note);
        out.addProperty("potential",loot(b,false));
        out.addProperty("pendingLoot",b.pendingLoot);
        return out;
    }

    private static boolean arrow(ItemStack s) {
        return s!=null && s.getItem()==Items.arrow && !s.hasTagCompound() && s.getItemDamage()==0;
    }

    static JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        String type=ServerActions.requireString(request,"type");
        WorldServer world=server.worldServers[0];
        SpiderHunt hunt=restore(world,uuid);
        if (hunt.store==null || hunt.store.blocked) throw new ActionProblem(503,"战斗存档待核对");
        Handle h=PlayerInventoryAccess.open(server, uuid, name);
        Battle.check(h.exists,"请先初始化背包");
        if ("hunt.status".equals(type)) return hunt.status(h,world);
        Battle before=hunt.store.data;
        HuntVitals v=hunt.current(h,world);
        Battle.check(token(before,h,v).equals(ServerActions.requireString(request,"token")),"回合、身体或护甲已变化，请刷新");
        Battle b=hunt.store.edit();
        String move=type.substring(5);
        BackpackTxn bag=new BackpackTxn(server,h);
        ItemStack[] armor=new ItemStack[4];
        for (int i=0;i<4;i++) armor[i]=ItemStack.copyItemStack(h.inventory.armorInventory[i]);
        boolean won=false, ranged=false, body=false;
        if ("flee".equals(move)) {
            b.leave(false);
        } else {
            Battle.check(v.health>0 && !v.invulnerable,"需要可行动的生存角色");
            if (b.locked() || move.equals("start"))
                Battle.check(world.difficultySetting!=EnumDifficulty.PEACEFUL,"和平难度下请撤离");
            if ("start".equals(move)) {
                int route=ServerActions.requireInt(request,"route");
                Battle.check(route>=0 && route<Battle.ROUTES.length,"无效路线");
                Battle.check(v.health>1,"生命过低，请补给后再出发");
                b.scout(route,AdventureEnemy.roll(route,LOOT),LOOT.nextLong());
                HandMining.cancel(uuid);
                v.food.addExhaustion(0.6f);
                body=true;
            } else if (move.equals("engage") || move.equals("ambush")) {
                Battle.check(valid(b,bag.slots),"请重新选择装备");
                boolean ambush=move.equals("ambush");
                Battle.check(!ambush || v.food.getFoodLevel()>=7,"伏击需要饱食度至少 7");
                b.engage(ambush);
                v.food.addExhaustion(ambush ? 3F : 0.3F);
                body=true;
            } else if ("repair".equals(move)) {
                Battle.check(!b.fighting() && !b.pendingLoot,"请先离开战斗并领取战利品");
                int first=slot(request,bag), second=ServerActions.requireInt(request,"second");
                Battle.check(second>=0 && second<36 && SlotStamp.of(bag.slots[second]).equals(
                    ServerActions.requireString(request,"secondStamp")),"第二件装备已变化");
                HuntGear.repair(bag.slots,first,second,world);
                b.note="合修完成，已放回 #"+first+"。请重新确认装备。";
            } else if ("collect".equals(move)) {
                collect(b,bag);
            } else {
                boolean fight=b.fighting();
                Battle.check(!fight || b.cooldown==0,"行动间隔未到");
                if ("arm".equals(move)) {
                    arm(b,bag,request);
                } else if ("eat".equals(move)) {
                    Battle.check(b.meal==0,"正在进食，请稍候");
                    Battle.check(h.onlinePlayer==null || !h.onlinePlayer.isUsingItem(),
                        "正在使用物品，请完成后再进食");
                    HuntGear.eat(bag,slot(request,bag),v,h);
                    b.meal=32;
                } else if ("equip".equals(move) || "unequip".equals(move)) {
                    int index=ServerActions.requireInt(request,"armor");
                    Battle.check(index>=0 && index<4 && SlotStamp.of(armor[index]).equals(
                        ServerActions.requireString(request,"armorStamp")),"装备已变化");
                    if ("equip".equals(move)) HuntGear.equip(h.inventory,bag.slots,armor,slot(request,bag),index);
                    else {
                        Battle.check(armor[index]!=null,"装备槽为空");
                        bag.add(armor[index]);
                        armor[index]=null;
                    }
                } else Battle.check(fight,"请先进入战斗");
                if (fight) {
                    ranged=b.weapon>=0 && HuntGear.bow(bag.slots[b.weapon]);
                    won=turn(b,move,bag,armor,v,world);
                } else b.note="准备完成。";
                body=fight || !move.equals("arm");
            }
        }
        Battle.check(PlotClaims.claimed(server,uuid),"需要运行中的申领地");
        if (body) b.foodPending=v.delay(regeneration(world))>0;
        BattleStore.Publish publish=body ? ()->{
            Battle.check(token(before,h,hunt.current(h,world)).equals(ServerActions.requireString(request,"token")),
                "身体或护甲已变化，请刷新");
            bag.commitHunt(v,armor);
        } : (move.equals("collect") || move.equals("repair")) ? bag::commit : null;
        try { hunt.store.commit(before,b,publish); }
        catch (java.io.IOException failure) {
            hunt.store.blocked=true;
            GtnhWebTerminal.LOG.error("Unconfirmed battle for {}",uuid,failure);
            throw new ActionProblem(503,"战斗保存待核对，勿重试");
        }
        if (won) QuestEvents.victory(uuid,AdventureEnemy.named(b.enemy),ranged);
        if (body) {
            hunt.resume=false;
            if (!h.online) hunt.schedule(v,world);
            else hunt.due=0;
            if (v.mealSync!=null) try { v.mealSync.run(); }
            catch (RuntimeException | LinkageError error) { GtnhWebTerminal.LOG.error("Meal sync failed",error); }
        }
        JsonObject result=new JsonObject();
        result.addProperty("state",b.state);
        result.addProperty("miningLocked",b.locked());
        result.addProperty("note",b.note);
        return result;
    }

    private static void arm(Battle b, BackpackTxn bag, JsonObject req) throws ActionProblem {
        int weapon=ServerActions.requireInt(req,"weapon");
        int shield=ServerActions.requireInt(req,"shield");
        Battle.check(weapon>=-1 && weapon<36 && shield>=-1 && shield<36,"无效装备槽");
        ItemStack w=weapon<0 ? null : bag.slots[weapon];
        if (weapon>=0) Battle.check(HuntGear.weapon(w) && HuntGear.damage(w.copy())>0 &&
            SlotStamp.of(w).equals(ServerActions.requireString(req,"weaponStamp")),"武器已变化或不可用");
        if (shield>=0) Battle.check(shield!=weapon && HuntGear.reach(w)==1 && HuntGear.shield(bag.slots[shield])>0 &&
            SlotStamp.of(bag.slots[shield]).equals(ServerActions.requireString(req,"shieldStamp")),"盾牌已变化或双手武器不可举盾");
        b.weapon=weapon;
        b.shield=shield;
        b.drawn=false;
        remember(b,bag.slots);
    }

    private static void remember(Battle b,ItemStack[] slots) {
        if (b.weapon>=0 && slots[b.weapon]==null) b.weapon=-1;
        if (b.shield>=0 && slots[b.shield]==null) b.shield=-1;
        b.weaponStamp=b.weapon<0 ? "" : SlotStamp.of(slots[b.weapon]);
        b.shieldStamp=b.shield<0 ? "" : SlotStamp.of(slots[b.shield]);
    }

    static boolean turn(Battle b,String move,BackpackTxn bag,ItemStack[] armor,HuntVitals v,WorldServer world)
        throws ActionProblem {
        Battle.check(valid(b,bag.slots),"装备槽发生变化，请重新整备");
        AdventureEnemy enemy=AdventureEnemy.named(b.enemy);
        ItemStack held=b.weapon<0 ? null : bag.slots[b.weapon];
        boolean attack=move.equals("attack"), bow=HuntGear.bow(held);
        if (move.equals("draw") || (attack && bow)) {
            Battle.check(bow && b.drawn==attack,"请先装备普通弓并拉弓");
            int i=0;
            while (i<bag.slots.length && !arrow(bag.slots[i])) i++;
            Battle.check(i<bag.slots.length,"需要普通箭");
            if (attack && --bag.slots[i].stackSize==0) bag.slots[i]=null;
        }
        b.drawn=move.equals("draw");
        float hit=attack ? reduced(HuntGear.damage(ItemStack.copyItemStack(held)),b.defense()) : 0;
        boolean counter=b.resolve(move,hit,HuntGear.reach(held),enemy.interval);
        if (attack && b.weapon>=0) bag.slots[b.weapon]=HuntGear.swing(held);
        float raw=counter ? enemyDamage(enemy,world.difficultySetting) : 0;
        if (raw>0 && b.shield>=0) raw=HuntGear.block(bag.slots,b.shield,b.shieldStamp,raw);
        boolean guard=move.equals("guard");
        if (guard) raw*=0.5f;
        float loss=reduced(raw,HuntGear.armor(armor));
        if (raw>0) HuntGear.wearArmor(armor,raw);
        v.food.addExhaustion((guard ? 0.6F : 0.3F)+(loss>0 ? 0.3F : 0));
        if (b.weapon>=0 && bag.slots[b.weapon]==null) b.note+=" · 武器损坏，已改为空手";
        if (b.shield>=0 && bag.slots[b.shield]==null) b.note+=" · 盾牌损坏";
        remember(b,bag.slots);
        b.taken=loss;
        if (loss>=v.health) {
            v.health=Math.min(1,v.health);
            b.leave(true);
        } else {
            v.health-=loss;
            if (b.hp<=0) {
                b.pendingLoot=world.getGameRules().getGameRuleBooleanValue("doMobLoot")
                    && java.util.Arrays.stream(b.quantities()).sum()>0;
                if (!b.pendingLoot) b.note="没有掉落。";
                else {
                    // Try the complete bundle. A failed second add must not publish the first one.
                    ItemStack[] baseline=new ItemStack[bag.slots.length];
                    for(int i=0;i<baseline.length;i++) baseline[i]=ItemStack.copyItemStack(bag.slots[i]);
                    try { collect(b,bag); }
                    catch (ActionProblem full) {
                        System.arraycopy(baseline,0,bag.slots,0,baseline.length);
                        b.note="腾出背包再领取 · "+loot(b,true);
                    }
                }
                return true;
            }
            if (b.turn>=30) {
                b.leave(false);
                b.note="追踪时间已尽，撤回工坊。";
            }
        }
        return false;
    }

    private static int slot(JsonObject request, BackpackTxn bag) throws ActionProblem {
        int slot=ServerActions.requireInt(request,"slot");
        if (slot<0 || slot>=bag.slots.length || !SlotStamp.of(bag.slots[slot]).equals(ServerActions.requireString(request,"stamp")))
            throw new ActionProblem(409,"背包物品已变化");
        return slot;
    }
}
