package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;

/** Only committed server operations publish evidence. Never read a client-supplied item or kill. */
final class QuestEvents {
    /**
     * Reserved server-side contracts. There is deliberately no HTTP decoder or credit path yet.
     * A future producer must resolve the committed action in its own durable journal, check
     * the actor and consume the action id once. No task id or completion flag is evidence.
     */
    interface Receipt {
        UUID actionId();
        UUID actor();
        long committedTick();
    }

    // The expedition's paid route and reached destination, never a player's client position.
    interface Arrival extends Receipt {
        UUID expeditionId();
        int dimension();
        double x();
        double y();
        double z();
    }

    // Resolve distinct participants and distances against the server encounter at that arrival.
    interface Meeting extends Arrival {
        UUID encounterId();
        java.util.Set<UUID> participants();
    }

    // Validate the unlock and cost against the owning mod's real research state.
    interface Research extends Receipt {
        String modId();
        String researchKey();
    }

    // For future machine transfers, verify a committed tank delta, including tags and returns.
    interface FluidTransfer extends Receipt {
        UUID workshopId();
        net.minecraftforge.fluids.FluidStack transferred();
    }

    private static final ThreadLocal<QuestEvents> CURRENT = new ThreadLocal<>();
    final List<ItemStack> crafts = new ArrayList<>();
    ItemStack smelt;
    private UUID winner;
    private AdventureEnemy defeated;
    private boolean projectile;
    String killSource() { return projectile ? "arrow" : "player"; }
    private Ranch.Animal hunted;

    static void hunted(UUID actor, Ranch.Animal animal) {
        QuestEvents events = CURRENT.get();
        if (events == null || events.published || events.hunted != null || animal.penned
            || !animal.adult() || animal.id <= 0 || animal.hp != 0) return;
        events.winner = actor;
        events.hunted = animal;
    }

    Class<?> killType(UUID actor) {
        if (!actor.equals(winner)) return null;
        if (hunted == null) return defeated == null ? null : defeated.entityClass;
        switch (hunted.species) {
            case PIG: return net.minecraft.entity.passive.EntityPig.class;
            case COW: return net.minecraft.entity.passive.EntityCow.class;
            case SHEEP: return net.minecraft.entity.passive.EntitySheep.class;
            case CHICKEN: return net.minecraft.entity.passive.EntityChicken.class;
            default: return null;
        }
    }
    private boolean published, consumed;
    boolean harvested;

    static QuestEvents begin() {
        QuestEvents out = new QuestEvents();
        CURRENT.set(out);
        return out;
    }

    static void end() { CURRENT.remove(); }
    static void crafted(ItemStack stack) { if (CURRENT.get() != null) CURRENT.get().crafts.add(stack.copy()); }
    static void smelted(ItemStack stack) { if (CURRENT.get() != null) CURRENT.get().smelt = stack.copy(); }
    static void victory(UUID actor, AdventureEnemy enemy) { victory(actor,enemy,false); }
    static void victory(UUID actor, AdventureEnemy enemy, boolean projectile) {
        QuestEvents events = CURRENT.get();
        if (events == null || events.published || events.defeated != null) return;
        events.winner = actor;
        events.defeated = enemy;
        events.projectile = projectile;
    }

    AdventureEnemy victoryOf(UUID actor) {
        return actor.equals(winner) ? defeated : null;
    }

    boolean take() {
        if (consumed) return false;
        consumed = true;
        return true;
    }
    static void harvested() { if (CURRENT.get() != null) CURRENT.get().harvested = true; }

    boolean committed(String type) {
        switch (type) {
            case "ranch.trail.cut": case "ranch.trail.bundle": case "ranch.trail.seedling": return true;
            case "ranch.garden.gather": case "ranch.garden.harvest": case "ranch.garden.keep":
            case "ranch.garden.lift": case "ranch.garden.cut": case "ranch.garden.fill": return true;
            case "ranch.strike": return hunted != null;
            case "ranch.water": case "ranch.butcher": case "ranch.collect": case "ranch.milk": case "ranch.shear": return true;
            case "mine.tick": case "mine.heartbeat": return harvested;
            case "mine.explore": case "mine.remove": case "plot.claim":
            case "craft.execute": case "build.place": case "build.remove": case "platform.build":
            case "hunt.repair": case "hunt.collect": case "hunt.attack": case "hunt.equip": case "hunt.unequip": case "hunt.eat":
            case "hunt.start": case "hunt.flee": case "machine.setWorking": case "inventory.move":
            case "foundry.load": case "foundry.take": case "foundry.fuel": case "foundry.pour":
            case "foundry.convert": case "foundry.lava": return true;
            default: return false;
        }
    }

    void publish(MinecraftServer server, UUID player, String name, String type, JsonObject result) {
        if (published || !Config.allowProgression || !committed(type)) return;
        published = true;
        if (!"craft.execute".equals(type)) crafts.clear();
        if (!"inventory.move".equals(type)) smelt = null;
        if (!"hunt.attack".equals(type)) defeated = null;
        if (!"ranch.strike".equals(type)) hunted = null;
        try {
            QuestEngine.advance(server, player, name, this);
        } catch (Exception | LinkageError e) {
            // The original action has committed. Never turn it into a retryable action failure.
            result.addProperty("questWarning", "原操作已生效，任务同步未确认，请勿重复提交");
            GtnhWebTerminal.LOG.warn("Quest update after {} for {}", type, player, e);
        }
    }
}
