package dev.liooil.gtnhwebterminal;

import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

/** A single server-thread visit to a real smeltery. No progress simulation or recipe output synthesis. */
final class GlassFoundry {
    private final WorldServer world;
    private final int x, y, z;
    private final TileEntity controller, tank, drain, faucet, basin;
    private final IInventory furnace;
    private final ISidedInventory casting;
    private final IFluidTank fuelTank, metals;
    private final ForgeDirection right;
    private final BackpackTxn bag;
    private final GlassRecipes recipes;
    private final boolean formed;

    static JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        if (uuid == null) throw new ActionProblem(403, "请先登录");
        if (server.worldServers == null || server.worldServers.length == 0 || server.worldServers[0] == null)
            throw new ActionProblem(409, "主世界尚未加载");
        try {
            GlassFoundry station = new GlassFoundry(server, request, uuid, name);
            String action = request.get("type").getAsString();
            State state = station.new State();
            if ("foundry.status".equals(action)) return state.describe();
            if (!station.formed) throw new ActionProblem(409, "请等待冶炼炉成型并检查排液口、龙头和浇铸盆");
            state.perform(action);
            return station.new State().describe();
        } catch (ReflectiveOperationException | LinkageError ex) {
            throw new ActionProblem(409, "当前匠魂或凿子接口不可用：" + ex.getClass().getSimpleName());
        }
    }

    private static int coord(JsonObject request, String key) throws ActionProblem {
        JsonElement v = request.get(key);
        if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
            try {
                int n = Integer.parseInt(v.getAsString());
                if (n >= -30000000 && n < 30000000) return n;
            } catch (NumberFormatException ignored) { }
        }
        throw new ActionProblem(400, "冶炼炉坐标无效：" + key);
    }

    private GlassFoundry(MinecraftServer server, JsonObject request, UUID uuid, String name)
        throws ActionProblem, ReflectiveOperationException {
        world = server.worldServers[0];
        x = coord(request, "x");
        y = coord(request, "y");
        z = coord(request, "z");
        if (y != PlatformPlan.Y + 1 || (request.has("dim") && coord(request, "dim") != 0))
            throw new ActionProblem(400, "请指定主世界平台上的控制器坐标");
        if (!PlotClaims.owns(world, uuid, x >> 4, z >> 4) || PlatformSite.at(world, x >> 4, z >> 4) == null)
            throw new ActionProblem(403, "请选择自己已加载的平台");
        controller = part(x, y, z, "SmelteryLogic");
        ForgeDirection face = facing(controller);
        if (face.offsetY != 0 || face == ForgeDirection.UNKNOWN) throw new ActionProblem(409, "控制器朝向无效");
        right = face.getRotation(ForgeDirection.UP);
        int cx = x - face.offsetX, cz = z - face.offsetZ;
        tank = part(cx - right.offsetX, y, cz - right.offsetZ, "LavaTankLogic");
        drain = part(cx + right.offsetX, y, cz + right.offsetZ, "SmelteryDrainLogic");
        faucet = part(cx + 2 * right.offsetX, y, cz + 2 * right.offsetZ, "FaucetLogic");
        basin = part(faucet.xCoord, y - 1, faucet.zCoord, "CastingBasinLogic");
        furnace = (IInventory) controller;
        casting = (ISidedInventory) basin;
        metals = (IFluidTank) controller;
        fuelTank = (IFluidTank) tank.getClass().getField("tank").get(tank);
        formed = controller.getClass().getField("validStructure").getBoolean(controller)
            && facing(drain) == right && facing(faucet) == right && belongs(tank) && belongs(drain);
        recipes = new GlassRecipes();
        bag = BackpackTxn.open(server, uuid, name);
    }

    private TileEntity part(int px, int py, int pz, String type) throws ActionProblem {
        if ((px >> 4) != (x >> 4) || (pz >> 4) != (z >> 4)) throw new ActionProblem(403, "冶炼炉必须位于同一平台");
        TileEntity tile = world.getTileEntity(px, py, pz);
        if (tile == null || tile.isInvalid() || !("tconstruct.smeltery.logic." + type).equals(tile.getClass().getName()))
            throw new ActionProblem(409, "请检查冶炼炉蓝图组件：" + type);
        return tile;
    }

    private boolean belongs(TileEntity part) throws ReflectiveOperationException {
        Object master = part.getClass().getMethod("getMasterPosition").invoke(part);
        return master != null && (Boolean) master.getClass().getMethod("equalCoords", int.class, int.class, int.class)
            .invoke(master, x, y, z) && (Boolean) part.getClass().getMethod("hasValidMaster").invoke(part);
    }

    private static ForgeDirection facing(TileEntity part) throws ReflectiveOperationException {
        return (ForgeDirection) part.getClass().getMethod("getForgeDirection").invoke(part);
    }

    private boolean running() throws ReflectiveOperationException {
        return (Boolean) faucet.getClass().getMethod("getActive").invoke(faucet)
            || faucet.getClass().getField("liquid").get(faucet) != null;
    }

    private ItemStack remove(int index) {
        ItemStack unit = bag.slots[index].splitStack(1);
        if (bag.slots[index].stackSize == 0) bag.slots[index] = null;
        return unit;
    }

    // The blueprint's unplaced tank is empty. Simulate on a detached native tank, never on the world.
    static boolean hasStarterFuel(ItemStack[] slots) throws ReflectiveOperationException, ActionProblem {
        GlassRecipes recipes = new GlassRecipes();
        IFluidHandler empty = (IFluidHandler) Class.forName("tconstruct.smeltery.logic.LavaTankLogic")
            .getConstructor().newInstance();
        for (ItemStack stack : slots) {
            if (acceptedFuel(stack, recipes, empty) != null) return true;
        }
        return false;
    }

    private static FluidStack acceptedFuel(ItemStack stack, GlassRecipes recipes, IFluidHandler handler)
        throws ReflectiveOperationException {
        if (stack == null || stack.stackSize <= 0 || stack.hasTagCompound()) return null;
        FluidStack fluid = FluidContainerRegistry.getFluidForFilledItem(GlassRecipes.one(stack));
        if (fluid == null || fluid.amount <= 0 || !recipes.fuel(fluid.getFluid())
            || !handler.canFill(ForgeDirection.UP, fluid.getFluid())
            || handler.fill(ForgeDirection.UP, fluid, false) != fluid.amount) return null;
        return fluid;
    }

    private final class State {
        private int dust, clear, glass, inputs, moltenMb;
        private int dustSlot = -1, clearSlot = -1, fuelSlot = -1, chiselSlot = -1, free = -1;
        private FluidStack fuel;
        private final ItemStack output = casting.getStackInSlot(1);
        private final FluidStack liquid = ((IFluidTank) basin).getFluid();
        private final int basinMb = liquid == null ? 0 : liquid.amount;
        private final boolean pouring, ready, canPour, canLoad;

        State() throws ReflectiveOperationException {
            IFluidHandler handler = (IFluidHandler) tank;
            for (int i = 0; i < bag.slots.length; i++) {
                ItemStack s = bag.slots[i];
                if (s == null) continue;
                if (GlassRecipes.dust(s)) {
                    dust += s.stackSize;
                    if (dustSlot < 0 && recipes.melts(s)) dustSlot = i;
                } else if (GlassRecipes.clear(s)) {
                    clear += s.stackSize;
                    if (!s.hasTagCompound()) clearSlot = i;
                } else if (GlassRecipes.vanilla(s)) glass += s.stackSize;
                if (formed && fuelSlot < 0) {
                    fuel = acceptedFuel(s, recipes, handler);
                    if (fuel != null) fuelSlot = i;
                }
            }
            if (clearSlot >= 0 && formed) {
                for (int i = 0; i < bag.slots.length; i++) {
                    ItemStack s = bag.slots[i];
                    if (s == null) continue;
                    try {
                        if (GlassRecipes.chisel(world, s.copy(), GlassRecipes.one(bag.slots[clearSlot]), false) != null) {
                            chiselSlot = i;
                            break;
                        }
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        // A missing optional conversion must not prevent inspecting or collecting real casts.
                        break;
                    }
                }
            }
            boolean compatible = true;
            for (int i = 0; i < furnace.getSizeInventory(); i++) {
                ItemStack s = furnace.getStackInSlot(i);
                if (s == null) {
                    if (dustSlot >= 0 && free < 0 && furnace.isItemValidForSlot(i, GlassRecipes.one(bag.slots[dustSlot])))
                        free = i;
                } else if (GlassRecipes.dust(s)) inputs += s.stackSize;
                else compatible = false;
            }
            FluidStack bottom = metals.getFluid();
            if (bottom != null && recipes.molten.isFluidEqual(bottom)) moltenMb = bottom.amount;
            canLoad = formed && compatible && free >= 0 && metals.getFluidAmount() == moltenMb
                && metals.getCapacity() - moltenMb >= (inputs + 1L) * recipes.molten.amount;
            pouring = running();
            ready = GlassRecipes.clear(output) && output.stackSize == 1 && liquid == null;
            int need = recipes.blockAmount - basinMb;
            boolean empty = casting.getStackInSlot(0) == null && output == null;
            canPour = formed && !pouring && empty && need > 0 && moltenMb >= need
                && (liquid == null || recipes.molten.isFluidEqual(liquid))
                && ((IFluidHandler) drain).canDrain(right, recipes.molten.getFluid());
        }

        JsonObject describe() throws ReflectiveOperationException {
            JsonObject j = new JsonObject();
            j.addProperty("x", x);
            j.addProperty("y", y);
            j.addProperty("z", z);
            j.addProperty("formed", formed);
            j.addProperty("slots", furnace.getSizeInventory());
            j.addProperty("inputs", inputs);
            j.addProperty("fuelMb", fuelTank.getFluidAmount());
            j.addProperty("fuelTicks", controller.getClass().getField("useTime").getInt(controller));
            j.addProperty("temperature", (Integer) controller.getClass().getMethod("getInternalTemperature").invoke(controller));
            j.addProperty("meltingPoint", recipes.meltingPoint);
            j.addProperty("moltenMb", moltenMb);
            j.addProperty("capacityMb", metals.getCapacity());
            j.addProperty("perDustMb", recipes.molten.amount);
            j.addProperty("perBlockMb", recipes.blockAmount);
            j.addProperty("pouring", pouring);
            j.addProperty("basinMb", basinMb);
            j.addProperty("ready", ready);
            j.addProperty("dust", dust);
            j.addProperty("clear", clear);
            j.addProperty("glass", glass);
            j.addProperty("canFuel", fuelSlot >= 0);
            j.addProperty("canLoad", canLoad);
            j.addProperty("canPour", canPour);
            j.addProperty("canTake", formed && ready && casting.canExtractItem(1, output, ForgeDirection.DOWN.ordinal()));
            j.addProperty("canConvert", chiselSlot >= 0);
            return j;
        }

        void perform(String action) throws ActionProblem, ReflectiveOperationException {
            switch (action) {
                case "foundry.load":
                    if (!canLoad) throw new ActionProblem(409, "缺少玻璃粉，或炉内没有空位及足够的熔液空间");
                    transfer(furnace, free, remove(dustSlot));
                    break;
                case "foundry.take":
                    if (!ready || !casting.canExtractItem(1, output, ForgeDirection.DOWN.ordinal()))
                        throw new ActionProblem(409, "浇铸盆暂无可取出的透明玻璃");
                    bag.add(output.copy());
                    transfer(casting, 1, null);
                    break;
                case "foundry.fuel":
                    refuel();
                    break;
                case "foundry.pour":
                    if (!canPour) throw new ActionProblem(409, "熔融玻璃不足，或龙头、浇铸盆正忙");
                    // setActive starts the native simulated drain/fill and casting event chain.
                    faucet.getClass().getMethod("setActive", boolean.class).invoke(faucet, true);
                    if (!running()) throw new ActionProblem(409, "匠魂龙头拒绝浇铸");
                    faucet.markDirty();
                    controller.markDirty();
                    basin.markDirty();
                    break;
                case "foundry.convert":
                    if (chiselSlot < 0) throw new ActionProblem(409, "需要透明玻璃和可用的 Chisel 凿子");
                    ItemStack tool = bag.slots[chiselSlot];
                    ItemStack result = GlassRecipes.chisel(world, tool, remove(clearSlot), true);
                    if (result == null) throw new ActionProblem(409, "没有注册的玻璃凿刻转换");
                    if (tool.stackSize == 0) bag.slots[chiselSlot] = null;
                    bag.add(result);
                    bag.commit();
                    break;
                default: throw new ActionProblem(400, "未知冶炼操作");
            }
        }

        private void transfer(IInventory inventory, int slot, ItemStack insert) throws ActionProblem {
            ItemStack before = inventory.getStackInSlot(slot);
            boolean committed = false;
            try {
                if (insert == null) {
                    if (!ItemStack.areItemStacksEqual(before, inventory.decrStackSize(slot, 1)))
                        throw new ActionProblem(409, "浇铸盆产物已变化");
                } else inventory.setInventorySlotContents(slot, insert);
                if (!ItemStack.areItemStacksEqual(insert, inventory.getStackInSlot(slot)))
                    throw new ActionProblem(409, "原生库存拒绝转移");
                inventory.markDirty();
                bag.commit();
                committed = true;
            } finally {
                if (!committed) {
                    inventory.setInventorySlotContents(slot, before);
                    inventory.markDirty();
                }
            }
        }

        private void refuel() throws ActionProblem {
            if (fuelSlot < 0) throw new ActionProblem(409, "需要可用的岩浆桶和足够的燃料槽空间");
            ItemStack empty = FluidContainerRegistry.drainFluidContainer(remove(fuelSlot));
            // Iguana Tweaks registers a zero-count empty for a single-use hot clay bucket.
            if (empty != null && empty.stackSize > 0) bag.add(empty);
            IFluidHandler handler = (IFluidHandler) tank;
            int before = fuelTank.getFluidAmount();
            boolean committed = false;
            try {
                if (handler.fill(ForgeDirection.UP, fuel, true) != fuel.amount
                    || fuelTank.getFluidAmount() - before != fuel.amount)
                    throw new ActionProblem(409, "燃料槽未接受完整容器");
                tank.markDirty();
                bag.commit();
                committed = true;
            } finally {
                if (!committed && fuelTank.getFluidAmount() > before) {
                    handler.drain(ForgeDirection.UP, fuelTank.getFluidAmount() - before, true);
                    tank.markDirty();
                }
            }
        }
    }
}
