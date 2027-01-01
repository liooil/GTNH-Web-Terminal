package dev.liooil.gtnhwebterminal;

import java.util.BitSet;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.management.ServerConfigurationManager;

/** Compiled solely against the standalone harness' data doubles. */
public final class QuestLiveCheck {
    static final class Data extends net.minecraft.entity.player.EntityPlayerMP {}
    static final class Routing extends net.minecraft.server.MinecraftServer {
        final ServerConfigurationManager manager = new ServerConfigurationManager();
        @Override public ServerConfigurationManager getConfigurationManager() { return manager; }
    }

    private static void stale(BackpackTxn txn) throws Exception {
        try { txn.quest(0,0,"stale",true); throw new AssertionError("stale write"); }
        catch (ServerActions.ActionProblem e) { assert e.status==409; }
    }

    public static void main(String[] args) throws Exception {
        var server = new Routing();
        var data = new Data();
        var registry = Item.itemRegistry;
        var item = new Item();
        var add = registry.getClass().getDeclaredMethod("add",int.class,String.class,Object.class,BitSet.class);
        add.setAccessible(true);
        add.invoke(registry,501,"minecraft:test_apple",item,new BitSet());
        data.inventory.mainInventory[0]=new ItemStack(item,4);
        data.data.setString("extension","intact");
        server.manager.playerEntityList.add(data);
        var handle = PlayerInventoryAccess.open(server,data.id,"fixture");
        assert handle.online && handle.inventory==data.inventory;
        var staleSlot = new BackpackTxn(server,handle);
        data.inventory.mainInventory[0].stackSize++;
        stale(staleSlot);
        var staleXp = new BackpackTxn(server,handle);
        data.experienceLevel=7;
        stale(staleXp);
        var grant = new BackpackTxn(server,handle);
        grant.add(new ItemStack(item,2));
        grant.quest(1,17,"grant",true);
        assert PlayerInventoryAccess.questPending(handle) && data.inventory.mainInventory[0].stackSize==5;
        stale(new BackpackTxn(server,handle));
        PlayerInventoryAccess.finishQuest(server,handle);
        assert data.inventory.mainInventory[0].stackSize==7 && !PlayerInventoryAccess.questPending(handle);
        assert data.experienceLevel==9 && data.experienceTotal==17 && data.playerNetServerHandler.sent==1;
        assert data.data.getString("extension").equals("intact");
        try { PlayerInventoryAccess.finishQuest(server,handle); throw new AssertionError("double payout"); }
        catch (ServerActions.ActionProblem e) { assert e.status==409; }
        data.playerNetServerHandler.netManager.open=false;
        stale(new BackpackTxn(server,handle));
        server.manager.playerEntityList.clear();
        stale(new BackpackTxn(server,handle));
        var disk = PlayerInventoryAccess.open(server,data.id,"fixture");
        assert !disk.online && disk.inventory.mainInventory[0].stackSize==7;
        assert PlayerInventoryAccess.experienceOf(disk).getInteger("XpLevel")==9;
        var old = new BackpackTxn(server,disk);
        server.manager.playerEntityList.add(data);
        stale(old);
        server.manager.playerEntityList.clear();
        var debit = new BackpackTxn(server,disk);
        debit.slots[0].stackSize-=2;
        debit.quest(0,0,"submit",false);
        var reload = PlayerInventoryAccess.open(server,data.id,"fixture");
        assert PlayerInventoryAccess.questPending(reload) && reload.inventory.mainInventory[0].stackSize==5;
        stale(new BackpackTxn(server,reload));
        PlayerInventoryAccess.finishQuest(server,disk);
        stale(new BackpackTxn(server,reload));
        System.out.println("PASS live routing, stale slot/XP, XP packet, disconnect, disk readback and pending replay");
        server.integrated=true;
        var host=new Data();
        server.manager.playerEntityList.add(host);
        var current=PlayerInventoryAccess.open(server,host.id,"fixture");
        var reward=new BackpackTxn(server,current);
        reward.add(new ItemStack(item,1));
        reward.quest(0,0,"claim/test",true);
        PlayerInventoryAccess.finishQuest(server,current);
        PlayerInventoryAccess.checkHostReceipt(server,current);
        var persisted=host.data.getCompoundTag("PlayerPersisted");
        var previous=persisted.getString("GTWebHostQuest");
        assert !previous.isEmpty();
        var again=new BackpackTxn(server,current);
        again.quest(0,0,"submit/test",false);
        PlayerInventoryAccess.finishQuest(server,current);
        PlayerInventoryAccess.checkHostReceipt(server,current);
        persisted.setString("GTWebHostQuest",previous); // level.dat one transaction behind
        stale(new BackpackTxn(server,current));
        assert host.inventory.mainInventory[0].stackSize==1;
        System.out.println("PASS integrated owner receipt rejects older world player NBT without replay");
    }
}
