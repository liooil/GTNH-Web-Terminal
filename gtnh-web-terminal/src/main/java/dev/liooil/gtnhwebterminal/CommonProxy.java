package dev.liooil.gtnhwebterminal;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import net.minecraft.server.dedicated.DedicatedServer;

public class CommonProxy {

    private WebTerminalRuntime runtime;

    public void preInit(FMLPreInitializationEvent event) {
        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());
        // Discard saved Terminal tickets even if progression was disabled between boots.
        if (event.getSide().isServer()) WorkshopTickets.install();
        GtnhWebTerminal.LOG.info("GTNH Web Terminal {} loaded (server-only web service).", Tags.VERSION);
    }

    public void init(FMLInitializationEvent event) {
    }

    public void postInit(FMLPostInitializationEvent event) {}

    public void serverStarting(FMLServerStartingEvent event) {
        if (!(event.getServer() instanceof DedicatedServer)) {
            GtnhWebTerminal.LOG.info("Skipping the web service on an integrated server.");
            return;
        }
        if (!Config.enabled) {
            GtnhWebTerminal.LOG.info("Disabled by config; not starting the web service.");
            return;
        }
        runtime = new WebTerminalRuntime(event.getServer());
        runtime.start();
        event.registerServerCommand(new CommandGtWeb(runtime));
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        if (runtime != null) {
            runtime.stop();
            runtime = null;
        }
    }
}
