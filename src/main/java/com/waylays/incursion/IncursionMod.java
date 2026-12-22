package com.waylays.incursion;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

/**
 * Incursion: another world comes down the sky and strikes ours, told as a film (game masters, {@code /incursion}). See
 * {@link Incursion} for how it goes, {@link IncursionWorld} for what it does to the world, and the client package for
 * what is seen and heard.
 */
@Mod(IncursionMod.MODID)
public final class IncursionMod {
    public static final String MODID = "incursion";
    public static final Logger LOGGER = LogUtils.getLogger();

    public IncursionMod(IEventBus modBus) {
        IncursionSounds.SOUNDS.register(modBus);
        IncursionEntities.ENTITIES.register(modBus);
        modBus.addListener(IncursionMod::onPayloads);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }

    private static void onPayloads(RegisterPayloadHandlersEvent event) {
        Incursion.payloads(event.registrar("1"));
    }

    /** The command, on the game's own bus. */
    @EventBusSubscriber(modid = MODID)
    public static final class Commands {
        private Commands() {}

        @SubscribeEvent
        public static void onCommands(RegisterCommandsEvent event) {
            Incursion.register(event.getDispatcher());
        }
    }
}
