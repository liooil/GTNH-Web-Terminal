package dev.liooil.gtnhwebterminal;

import java.util.Random;
import java.util.UUID;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One private, server-authored encounter. Timers count active claim ticks, AI counts paid actions. */
final class Battle {
    static final String[] ROUTES = {"林缘","废矿","断壁遗迹"};
    int version = 1;
    UUID owner;
    String token = UUID.randomUUID().toString();
    String state = "idle", enemy = "", note = "选择路线，先侦察再接战。";
    int route, distance, turn, recovery, cooldown, meal, weapon = -1, shield = -1;
    String weaponStamp = "", shieldStamp = "";
    float hp, dealt, taken;
    boolean pinned, charged, pendingLoot, drawn, foodPending;
    long seed;

    boolean fighting() { return state.equals("fighting"); }
    boolean scouting() { return state.equals("scout"); }
    boolean locked() { return fighting() || scouting(); }
    boolean clocked() { return cooldown > 0 || meal > 0; }
    void tick(boolean active) {
        if (!active) return;
        if (cooldown > 0) --cooldown;
        if (meal > 0) --meal;
    }

    static void check(boolean ok, String message) throws ActionProblem {
        if (!ok) throw new ActionProblem(409, message);
    }

    static boolean accepts(int route, String id) {
        if (route == 0) return id.equals("zombie") || id.equals("spider");
        if (route == 1) return id.equals("spider") || id.equals("skeleton");
        return route == 2 && !id.equals("spider");
    }

    void scout(int area, AdventureEnemy target, long roll) throws ActionProblem {
        check(!locked() && !pendingLoot && cooldown == 0, "请先结束遭遇、取回战利品并等候休整");
        check(target != null && accepts(area,target.id), "该路线暂无支持的敌人");
        route = area;
        distance = area + 2;
        enemy = target.id;
        hp = target.health;
        seed = roll;
        state = "scout";
        charged = pinned = false;
        recovery = turn = 0;
        dealt = taken = 0;
        note = "已发现单个目标。可备战、绕行，或消耗额外体力伏击。";
    }

    void engage(boolean ambush) throws ActionProblem {
        check(scouting(), "请先侦察");
        state = "fighting";
        if (ambush) {
            distance = 1;
            recovery = 10;
        }
        note = ambush ? "伏击成功，贴近并抢先一拍。" : "保持侦察距离，选择第一步。";
    }

    void leave(boolean defeat) throws ActionProblem {
        check(locked(), "没有可撤离的遭遇");
        cooldown = defeat ? 160 : scouting() ? 40 : 80;
        state = defeat ? "defeat" : "fled";
        pinned = charged = drawn = false;
        note = defeat ? "负伤退场。休整、进食并恢复生命后再出发。" : "放弃这次遭遇，休整后可继续侦察。";
    }

    String intent() {
        if (!locked()) return "已结束";
        if (recovery > 0) return "重整";
        if (enemy.equals("skeleton")) return charged ? "放箭" : "拉弓";
        if (enemy.equals("ghast")) return charged ? "火球" : "蓄火";
        if (distance <= 1) return enemy.equals("spider") ? "撕咬" : "近击";
        if (enemy.equals("spider")) return "扑缠";
        if (enemy.equals("enderman")) return "闪现贴身";
        if (enemy.equals("pigzombie")) return "疾进";
        return "逼近";
    }

    int defense() { return enemy.equals("zombie") || enemy.equals("pigzombie") ? 2 : 0; }

    // One action costs ten tactical ticks. Real time never consumes enemy intent.
    boolean resolve(String move, float hit, int reach, int interval) throws ActionProblem {
        check(fighting() && cooldown == 0, "回合尚未就绪");
        String plan = intent();
        boolean guard = move.equals("guard");
        dealt = taken = 0;
        if (move.equals("attack")) {
            check(hit > 0 && distance <= reach, "武器不可用或距离过远");
            dealt = Math.min(hit, hp);
            hp -= dealt;
        } else if (move.equals("close") || move.equals("back")) {
            check(!pinned, "被缠住了，可防守或攻击解围");
            int next = distance + (move.equals("close") ? -1 : 1);
            check(next >= 1 && next <= 4, "已在距离边界");
            distance = next;
        } else check(guard || move.equals("draw") || move.equals("eat") || move.equals("arm") ||
            move.equals("equip") || move.equals("unequip"), "无效回合");
        pinned = false;
        turn++;
        cooldown = move.equals("eat") ? 32 : 10;
        if (hp <= 0) {
            state = "victory";
            note = "目标倒下，战斗结束。";
            return false;
        }
        note = "敌方 · " + plan;
        boolean strike = false;
        if (recovery > 0) recovery -= 10;
        else if (plan.equals("拉弓") || plan.equals("蓄火")) charged = true;
        else if (charged) {
            charged = false;
            strike = true;
            recovery = Math.max(0,interval - 20);
        } else if (plan.equals("近击") || plan.equals("撕咬")) {
            strike = distance == 1;
            if (!strike) note = "后退避开攻击。";
            recovery = interval - 10;
        } else if (plan.equals("扑缠")) {
            distance = Math.max(1, distance - 2);
            pinned = distance == 1 && !guard;
            if (guard) note = "站稳挡住扑缠。";
        } else if (plan.equals("闪现贴身")) distance = 1;
        else distance = Math.max(1, distance - (plan.equals("疾进") ? 2 : 1));
        return strike;
    }

    // No Looting, rare gear, entity events or retrospective re-rolls.
    String[] drops() {
        switch (enemy) {
            case "zombie": return new String[]{"rotten_flesh"};
            case "spider": return new String[]{"string","spider_eye"};
            case "skeleton": return new String[]{"arrow","bone"};
            case "enderman": return new String[]{"ender_pearl"};
            case "pigzombie": return new String[]{"rotten_flesh","gold_nugget"};
            case "ghast": return new String[]{"ghast_tear","gunpowder"};
            default: return new String[0];
        }
    }

    int[] quantities() {
        Random r = new Random(seed);
        switch (enemy) {
            case "zombie": return new int[]{r.nextInt(3)};
            case "spider": return new int[]{r.nextInt(3), r.nextInt(3)==0 ? 1 : 0};
            case "skeleton": return new int[]{r.nextInt(3),r.nextInt(3)};
            case "enderman": return new int[]{r.nextInt(2)};
            case "pigzombie": return new int[]{r.nextInt(2),r.nextInt(2)};
            case "ghast": return new int[]{r.nextInt(2),r.nextInt(3)};
            default: return new int[0];
        }
    }
}
