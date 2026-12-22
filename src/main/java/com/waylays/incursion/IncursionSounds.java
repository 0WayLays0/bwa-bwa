package com.waylays.incursion;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The incursion's sounds (original, from tools/incursion_assets.py): the drone, the hits, quakes, cracks, thunder, the rush, the impact, the ringing. */
public final class IncursionSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, IncursionMod.MODID);

    public static final DeferredHolder<SoundEvent, SoundEvent> DRONE = register("drone");
    public static final DeferredHolder<SoundEvent, SoundEvent> BRAAM = register("braam");
    public static final DeferredHolder<SoundEvent, SoundEvent> QUAKE = register("quake");
    public static final DeferredHolder<SoundEvent, SoundEvent> CRACK = register("crack");
    public static final DeferredHolder<SoundEvent, SoundEvent> THUNDER = register("thunder");
    public static final DeferredHolder<SoundEvent, SoundEvent> RUSH = register("rush");
    public static final DeferredHolder<SoundEvent, SoundEvent> IMPACT = register("impact");
    public static final DeferredHolder<SoundEvent, SoundEvent> RING = register("ring");
    public static final DeferredHolder<SoundEvent, SoundEvent> HEARTBEAT = register("heartbeat");
    public static final DeferredHolder<SoundEvent, SoundEvent> WIND = register("wind");
    public static final DeferredHolder<SoundEvent, SoundEvent> METEOR_FALL = register("meteor_fall");
    public static final DeferredHolder<SoundEvent, SoundEvent> METEOR_IMPACT = register("meteor_impact");
    public static final DeferredHolder<SoundEvent, SoundEvent> GLASS = register("glass");
    public static final DeferredHolder<SoundEvent, SoundEvent> TYPE = register("type");

    private IncursionSounds() {}

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(IncursionMod.id(name)));
    }
}
