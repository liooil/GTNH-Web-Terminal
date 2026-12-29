package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Private ecology. All times count only ticks of the bound, authorized workshop. */
final class Ranch {
    static final int CAP = 10, HERD = 6, GROW = 24000, PERIOD = 1200;
    enum Species {
        PIG(10), COW(10), SHEEP(8), CHICKEN(4);
        final int hp;
        Species(int hp) { this.hp = hp; }
    }

    static final class Animal {
        long id, parent;
        Species species;
        String origin;
        boolean penned, separate;
        int age, color, wool, milk, egg, rest;
        float hp;
        long seed;
        boolean adult() { return age == 0; }
        boolean ready() { return adult() && rest == 0 && !separate; }
    }

    static final class Herd {
        int alarm, recovery;
    }

    static final class Failure extends Exception {
        Failure(String reason) { super(reason); }
    }

    // Only the server adapter can supply a payment or compute weapon damage.
    interface Goods {
        void spend(String item, int amount) throws Failure;
        void receive(String item, int amount, int meta) throws Failure;
        default boolean reach() throws Failure { return false; }
        float strike() throws Failure;
    }

    Expedition expedition = new Expedition();
    Garden garden = new Garden();
    int version = 1;
    UUID owner, claim;
    int cx, cz;
    long revision, ticks, nextId, target, cared, readyAt;
    boolean pen, grass;
    int food, water, eggs, distance, fright, trust, hatch;
    List<Long> layers = new ArrayList<>();
    String note = "选择林缘、水边、草坡或灌丛，循迹发现野群。";
    Herd[] herds = new Herd[4];
    List<Animal> animals = new ArrayList<>();
    transient Animal victory;

    static void require(boolean ok, String message) throws Failure {
        if (!ok) throw new Failure(message);
    }

    Animal find(long id) {
        for (Animal a : animals) if (a.id == id) return a;
        return null;
    }

    private Animal spawn(Species s, String origin, long parent, boolean young, Random r) {
        Animal a = new Animal();
        a.id = ++nextId;
        a.parent = parent;
        a.species = s;
        a.origin = origin;
        a.age = young ? GROW : 0;
        a.hp = s.hp;
        a.seed = r.nextLong();
        if (s == Species.SHEEP) {
            int n = r.nextInt(100);
            a.color = n < 5 ? 15 : n < 10 ? 7 : n < 15 ? 8 : n < 18 ? 12 : r.nextInt(500) == 0 ? 6 : 0;
        }
        a.egg = 6000 + r.nextInt(6000);
        animals.add(a);
        return a;
    }

    int count(boolean penned, Species kind, boolean adults) {
        int n = 0;
        for (Animal a : animals)
            if (a.penned == penned && (kind == null || a.species == kind) && (!adults || a.adult())) n++;
        return n;
    }

    private int breedingHens() {
        int n = 0;
        for (Animal a : animals) if (a.species == Species.CHICKEN && a.penned && a.ready()) n++;
        return n;
    }

    int stock() { return count(true, null, false); }
    boolean fed() { return pen && food >= stock() && water >= stock() && stock() > 0; }
    boolean room() { return stock() + (hatch > 0 ? 1 : 0) < CAP; }

    // Run a second at a time, with no catch-up from wall time. Hunger is a production stop.
    void tick(Random r) {
        if (++ticks % 20 != 0) return;
        garden.second();
        for (Species s : Species.values()) {
            Herd h = herds[s.ordinal()];
            if (h == null) continue;
            if (h.alarm > 0 && ticks % 600 == 0) h.alarm--;
            int n = count(false, s, false);
            if (n >= HERD || h.alarm > 0) h.recovery = 0;
            else {
                boolean pair = count(false, s, true) >= 2;
                h.recovery += 20;
                if (h.recovery >= (pair ? 3600 : 12000)) {
                    spawn(s, pair ? "野生繁育" : "邻区迁入", 0, pair, r);
                    h.recovery = 0;
                    revision++;
                }
            }
        }
        boolean active = fed();
        boolean crowded = stock() >= CAP;
        boolean produce = active && (!crowded || ticks % 40 == 0);
        for (Animal a : animals) {
            if (a.penned && !active) continue;
            if (a.age > 0) {
                a.age -= 20;
                if (a.age == 0) revision++;
            }
            if (!a.penned) {
                if (a.id != target && ticks % 1200 == 0) a.hp = Math.min(a.species.hp, a.hp + 1);
                continue;
            }
            if (a.rest > 0) a.rest -= 20;
            if (!produce || a.separate || !a.adult()) continue;
            if (a.wool > 0 && grass) a.wool -= 20;
            if (a.milk > 0) a.milk -= 20;
            if (a.species == Species.CHICKEN && eggs < 16 && (a.egg -= 20) <= 0) {
                eggs++;
                layers.add(a.id);
                a.egg = 6000 + r.nextInt(6000);
            }
        }
        if (active && ticks % PERIOD == 0) {
            food -= stock();
            water -= stock();
        }
        if (active && hatch > 0 && (hatch -= 20) == 0) {
            spawn(Species.CHICKEN, "孵化", incubatorParent, true, r).penned = true;
            revision++;
        }
    }

    long incubatorParent;

    private void leave(int alarm) {
        Animal a = find(target);
        Herd group = herds[a.species.ordinal()];
        group.alarm = Math.min(5, group.alarm + alarm);
        if (alarm > 0) group.recovery = 0;
        target = 0;
        distance = fright = trust = 0;
        readyAt = ticks + 40;
    }

    private void drops(Animal a, Goods g) throws Failure {
        Random r = new Random(a.seed); // Fixed at birth, including a failed full-backpack attempt.
        switch (a.species) {
            case PIG: g.receive("porkchop", 1 + r.nextInt(3), 0); break;
            case COW:
                g.receive("leather", r.nextInt(3), 0);
                g.receive("beef", 1 + r.nextInt(3), 0);
                break;
            case CHICKEN:
                g.receive("feather", r.nextInt(3), 0);
                g.receive("chicken", 1, 0);
                break;
            case SHEEP:
                if (a.wool == 0) g.receive("wool", 1, a.color);
                g.receive("mutton", 1 + r.nextInt(3), 0);
                break;
        }
    }

    // Apply on a detached copy. The adapter publishes it only after all slot checks succeed.
    void act(String op, Species s, long id, Goods g, Random r) throws Failure {
        victory = null;
        Animal a = find(id);
        if (target != 0) {
            require(a != null && target == id && !a.penned, "追踪目标已改变");
            if (op.equals("leave")) {
                leave(fright > 0 ? 1 : 0);
                note = "已退回营地，未带走动物。";
                return;
            }
            require(ticks >= readyAt, "动作尚在冷却");
            readyAt = ticks + 20;
            switch (op) {
                case "sneak":
                    require(distance > 0, "已经接近");
                    distance--;
                    fright++;
                    note = "靠近一步，注意惊慌值。";
                    break;
                case "wait":
                    require(fright > 0, "它很平静");
                    fright = Math.max(0, fright - 3);
                    readyAt = ticks + 80;
                    note = "伏低静候，四秒后再行动。";
                    break;
                case "bait":
                    g.spend("feed", 1);
                    trust++;
                    distance = 0;
                    fright = 0;
                    note = "诱饵让它靠近了。可以引入牧栏或猎取。";
                    break;
                case "capture":
                    require(pen && room(), "需要已建牧栏和空位");
                    require(distance == 0 && trust >= (a.adult() ? 1 : 2) && a.hp == a.species.hp, "只能引入健康个体，成年投喂一次，幼年两次");
                    leave(1);
                    a.penned = true;
                    if (a.species == Species.COW) a.milk = Math.max(a.milk,2400);
                    note = "已引入牧栏，请补充草料和饮水。";
                    break;
                case "strike":
                    require(a.adult() && (distance == 0 || distance == 1 && g.reach()), "只猎取近身成年动物，木矛可隔一步");
                    float damage = g.strike();
                    require(damage > 0 && Float.isFinite(damage), "工具不可用");
                    a.hp = Math.max(0, a.hp - damage);
                    if (a.hp == 0) {
                        drops(a, g);
                        leave(2);
                        animals.remove(a);
                        victory = a;
                        note = "猎获 #" + a.id + "，野群警觉升高。";
                    } else {
                        distance = 1;
                        fright += count(false, a.species, true) >= 3 ? 3 : 2;
                        note = "命中后它退开一步。静候可降低惊慌。";
                    }
                    break;
                default: throw new Failure("请先结束追踪");
            }
            if (target != 0 && fright >= 6) {
                leave(2);
                note = "惊慌达到 6，目标逃回野群，没有猎物。";
            }
            return;
        }
        switch (op) {
            case "scout":
                require(s != null && herds[s.ordinal()] == null, "该区域已经发现");
                herds[s.ordinal()] = new Herd();
                for (int i = 0; i < 4; i++) spawn(s, "野外发现", 0, i == 3, r);
                note = "发现野群。留下两只成体有利于种群恢复。";
                return;
            case "track":
                require(a != null && !a.penned && ticks >= readyAt, "目标不在野外或尚未脱离上次追踪");
                target = id;
                int alarm = herds[a.species.ordinal()].alarm;
                distance = 2 + alarm;
                fright = Math.min(4, alarm + (a.adult() ? 0 : 1));
                note = "发现目标。惊慌到 6 会逃走。";
                return;
            case "build":
                require(!pen, "牧栏已经建好");
                g.spend("logs", 4);
                pen = true;
                note = "已用四根原木围出牧栏，附草料槽、饮水槽和蛋箱。";
                return;
            case "dismantle":
                require(pen && stock() == 0 && hatch == 0 && eggs == 0, "请先清空动物和蛋箱");
                pen = false;
                food = water = 0;
                note = "已拆除，耗材不返还。";
                return;
            default: require(pen, "请先建牧栏或开始追踪");
        }
        switch (op) {
            case "feed":
                require(food <= 84, "料槽余量充足");
                g.spend("feed", 1);
                food += 12;
                cared = ticks;
                note = "草料 +12";
                return;
            case "water":
                require(water <= 72, "水槽余量充足");
                g.spend("water", 1);
                water += 24;
                cared = ticks;
                note = "饮水 +24，空桶已返还";
                return;
            case "collect":
                require(eggs > 0, "没有可收的蛋");
                g.receive("egg", eggs, 0);
                eggs = 0;
                layers.clear();
                note = "鸡蛋已收入背包。";
                return;
            case "incubate":
                require(eggs > 0 && hatch == 0 && room() && fed() && breedingHens() >= 2, "需两只成年鸡、鸡蛋、空位和供给");
                eggs--;
                hatch = 6000;
                incubatorParent = layers.remove(0);
                note = "已留蛋，供给充足时五分钟孵化。";
                return;
            default: require(a != null && a.penned, "栏内没有该个体");
        }
        switch (op) {
            case "separate":
                a.separate = !a.separate;
                note = a.separate ? "隔离休养，仍耗用口粮。" : "已归群。";
                break;
            case "release":
                require(count(false, a.species, false) < HERD, "野群已达承载量");
                a.penned = a.separate = false;
                note = "已放归当地野群。";
                break;
            case "breed":
                require(a.species != Species.CHICKEN && a.ready() && room() && fed(), "需可配对成体、供给和空位");
                Animal mate = null;
                for (Animal b : animals)
                    if (b != a && b.penned && b.ready() && b.species == a.species) { mate = b; break; }
                require(mate != null, "缺少另一只可繁殖的同种成体");
                g.spend("feed", 2);
                a.rest = mate.rest = 6000;
                Animal child = spawn(a.species, "牧栏出生", a.id, true, r);
                child.penned = true;
                child.color = r.nextBoolean() ? a.color : mate.color;
                note = "配对成功，幼畜 #" + child.id + " 入栏。";
                break;
            case "milk":
                require(a.species == Species.COW && a.ready() && fed() && a.milk == 0, "奶牛尚未就绪");
                g.spend("bucket", 1);
                a.milk = 6000;
                a.rest = 2400;
                note = "牛奶已装桶，暂缓配种。";
                break;
            case "shear":
                require(a.species == Species.SHEEP && a.adult() && !a.separate && a.wool == 0 && fed(), "羊毛尚未就绪");
                g.spend("shears", 1);
                g.receive("wool", 1 + new Random(a.seed).nextInt(3), a.color);
                a.wool = 3600;
                note = "剪毛完成，草地与供给齐全时恢复。";
                break;
            case "butcher":
                require(a.adult() && (a.species != Species.SHEEP || a.wool == 0), "幼畜或尚未长毛的羊不能屠宰");
                drops(a, g);
                animals.remove(a);
                note = "已屠宰 #" + id + "。生产收获不计猎杀。";
                break;
            default: throw new Failure("未知牧场操作");
        }
    }
}
