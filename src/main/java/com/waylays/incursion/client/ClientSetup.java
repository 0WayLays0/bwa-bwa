package com.waylays.incursion.client;

import com.waylays.incursion.IncursionEntities;
import com.waylays.incursion.IncursionMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** The incursion's renderers. */
@EventBusSubscriber(modid = IncursionMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {}

    @SubscribeEvent
    public static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(IncursionEntities.METEOR.get(), IncursionMeteorRenderer::new);
        event.registerEntityRenderer(IncursionEntities.BOLT.get(), IncursionBoltRenderer::new);
    }
}
