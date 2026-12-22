package com.waylays.incursion;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The incursion's meteors and bolts: seen from far, never saved. */
public final class IncursionEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, IncursionMod.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<IncursionMeteor>> METEOR = ENTITIES.register("meteor",
            () -> EntityType.Builder.<IncursionMeteor>of(IncursionMeteor::new, MobCategory.MISC).sized(1f, 1f).clientTrackingRange(20).updateInterval(1)
                    .fireImmune().build("meteor"));
    public static final DeferredHolder<EntityType<?>, EntityType<IncursionBolt>> BOLT = ENTITIES.register("bolt",
            () -> EntityType.Builder.<IncursionBolt>of(IncursionBolt::new, MobCategory.MISC).sized(1f, 1f).clientTrackingRange(16).updateInterval(20)
                    .fireImmune().build("bolt"));

    private IncursionEntities() {}
}
