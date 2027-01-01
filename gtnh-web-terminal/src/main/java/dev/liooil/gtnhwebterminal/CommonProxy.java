package dev.liooil.gtnhwebterminal;

import java.io.File;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

public class CommonProxy {

    protected volatile WebTerminalRuntime runtime;
    protected File clientDirectory;

    public void preInit(FMLPreInitializationEvent event) {
        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());
        // Discard saved Terminal tickets even if progression was disabled between boots.
        WorkshopTickets.install();
        GtnhWebTerminal.LOG.info("GTNH Web Terminal {} loaded.", Tags.VERSION);
    }

    public void init(FMLInitializationEvent event) {
    }

    public void postInit(FMLPostInitializationEvent event) {}

    public void serverStarting(FMLServerStartingEvent event) {
        if (runtime != null) serverStopped();
        if (!Config.enabled) return;
        WebTerminalRuntime next = new WebTerminalRuntime(event.getServer());
        runtime = next;
        event.registerServerCommand(new CommandGtWeb(next));
    }

    public void serverStarted() {
        WebTerminalRuntime current = runtime;
        if (current != null && !current.start(clientDirectory)) runtime = null;
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        close(true);
    }

    public void serverStopped() {
        close(false); // Startup failure or crash: the world may already have unloaded.
    }

    private void close(boolean save) {
        WebTerminalRuntime current = runtime;
        runtime = null;
        if (current != null) current.stop(save);
    }
}
