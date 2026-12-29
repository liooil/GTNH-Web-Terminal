package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityGhast;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.monster.EntitySkeleton;
import net.minecraft.entity.monster.EntitySpider;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.util.WeightedRandom;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.biome.BiomeGenBase;

/** Simplified turn-based stats, copied from the relevant 1.7.10 entity classes. */
final class AdventureEnemy {
    final String id, name;
    final Class<? extends EntityLiving> entityClass;
    final float health;
    final float attack;
    final int interval;

    private AdventureEnemy(String id, String name, Class<? extends EntityLiving> entityClass, float health, float attack, int interval) {
        this.id = id; this.name = name; this.entityClass = entityClass;
        this.health = health; this.attack = attack; this.interval = interval;
    }

    private static final AdventureEnemy ZOMBIE = new AdventureEnemy("zombie", "僵尸", EntityZombie.class, 20, 3, 20);
    private static final AdventureEnemy SPIDER = new AdventureEnemy("spider", "蜘蛛", EntitySpider.class, 16, 2, 20);
    private static final AdventureEnemy SKELETON = new AdventureEnemy("skeleton", "骷髅", EntitySkeleton.class, 20, 2, 40);
    private static final AdventureEnemy ENDERMAN = new AdventureEnemy("enderman", "末影人", EntityEnderman.class, 40, 7, 20);
    private static final AdventureEnemy PIG_ZOMBIE = new AdventureEnemy("pigzombie", "僵尸猪人", EntityPigZombie.class, 20, 5, 20);
    // A ghast fires at counter 20, then resets to -40: 60 ticks to its next shot.
    // 6 is its normal-difficulty direct fireball hit in the simplified model.
    private static final AdventureEnemy GHAST = new AdventureEnemy("ghast", "恶魂", EntityGhast.class, 10, 6, 60);
    private static final AdventureEnemy[] ALL = { ZOMBIE, SPIDER, SKELETON, ENDERMAN, PIG_ZOMBIE, GHAST };

    static AdventureEnemy forClass(Class<?> cls) {
        if (cls == null) return null;
        // Several 1.7.10 mobs inherit from another hostile mob (notably
        // EntityPigZombie extends EntityZombie).  Resolve exact registrations
        // first; otherwise the broad zombie entry steals pig-zombie spawns and
        // silently applies the wrong health, damage and weight in the roster.
        for (AdventureEnemy enemy : ALL) {
            if (enemy.entityClass == cls) return enemy;
        }
        for (AdventureEnemy enemy : ALL) {
            if (enemy.entityClass.isAssignableFrom(cls)) {
                // Share combat stats, but keep the actual spawn class for exact BQ hunt rules.
                return new AdventureEnemy(enemy.id, enemy.name, cls.asSubclass(EntityLiving.class),
                    enemy.health, enemy.attack, enemy.interval);
            }
        }
        return null;
    }

    static final class Choice {
        final AdventureEnemy enemy;
        final int weight;
        Choice(AdventureEnemy enemy, int weight) { this.enemy = enemy; this.weight = weight; }
    }

    static String regionId(int dimension) {
        return dimension == -1 ? "nether" : dimension == 1 ? "end" : dimension == 0 ? "overworld" : "other";
    }

    static String regionName(int dimension) {
        return dimension == -1 ? "下界" : dimension == 1 ? "末地" : dimension == 0 ? "主世界" : "未知区域";
    }

    /** Uses the actual registered 1.7.10 hostile spawn list and its weights, filtered to supported mobs. */
    static List<Choice> pool(int dimension) {
        BiomeGenBase biome = dimension == -1 ? BiomeGenBase.hell : dimension == 1 ? BiomeGenBase.sky
            : dimension == 0 ? BiomeGenBase.plains : null;
        List<Choice> result = new ArrayList<Choice>();
        if (biome == null) return result;
        List<BiomeGenBase.SpawnListEntry> list = biome.getSpawnableList(EnumCreatureType.monster);
        for (BiomeGenBase.SpawnListEntry entry : list) {
            AdventureEnemy enemy = forClass(entry.entityClass);
            if (enemy != null && entry.itemWeight > 0) result.add(new Choice(enemy, entry.itemWeight));
        }
        return result;
    }

    static AdventureEnemy named(String id) {
        for (AdventureEnemy e : ALL) if (e.id.equals(id)) return e;
        return null;
    }

    static AdventureEnemy roll(int route, Random random) {
        List<Choice> choices = pool(0);
        // Do not label a modded subclass with unverified drops or variant data.
        choices.removeIf(c -> c.enemy != named(c.enemy.id) || !Battle.accepts(route,c.enemy.id));
        if (choices.isEmpty()) return null;
        List<BiomeGenBase.SpawnListEntry> weighted = new ArrayList<BiomeGenBase.SpawnListEntry>();
        for (Choice c : choices) weighted.add(new BiomeGenBase.SpawnListEntry(c.enemy.entityClass, c.weight, 1, 1));
        // WorldEntitySpawner / WeightedRandom is the game’s own weighted picker, not uniform choice.
        BiomeGenBase.SpawnListEntry picked = WeightedRandom.getRandomItem(random, weighted);
        return picked == null ? null : forClass(picked.entityClass);
    }

    static JsonArray poolJson(int dimension) {
        JsonArray arr = new JsonArray();
        for (Choice choice : pool(dimension)) {
            JsonObject o = new JsonObject();
            o.addProperty("id", choice.enemy.id);
            o.addProperty("name", choice.enemy.name);
            o.addProperty("weight", choice.weight);
            arr.add(o);
        }
        return arr;
    }

    static float damageAfterDifficulty(float base, EnumDifficulty difficulty) {
        // EntityPlayer.attackEntityFrom: difficulty-scaled mob damage.
        switch (difficulty) {
            case PEACEFUL: return 0;
            case EASY: return base / 2.0F + 1.0F;
            case HARD: return base * 1.5F;
            default: return base;
        }
    }
}
