package dev.liooil.gtnhwebterminal;

import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Loaded only on the physical client. A remote WorldClient never creates a runtime. */
public final class ClientProxy extends CommonProxy {
    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        clientDirectory = Minecraft.getMinecraft().mcDataDir;
        FMLCommonHandler.instance().bus().register(this);
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        observe();
    }

    @SubscribeEvent
    public void renderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) observe();
    }

    private void observe() {
        WebTerminalRuntime current = runtime;
        if (current == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        IntegratedServer server = mc.getIntegratedServer();
        if (server == null || server != current.server() || !mc.isSingleplayer()) return;
        if (mc.theWorld == null || mc.getNetHandler() == null) return;
        // Render END precedes Minecraft's pause flag update. Check the actual GUI as well.
        boolean menu = mc.currentScreen != null && mc.currentScreen.doesGuiPauseGame();
        current.tasks.sample(!server.getPublic() && (mc.isGamePaused() || menu));
    }
}
