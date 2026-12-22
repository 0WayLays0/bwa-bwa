package com.waylays.incursion;

import com.waylays.incursion.IncursionEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A bolt of an incursion striking the ground: only its light and its sound (what it does where it strikes is
 * IncursionWorld's): drawn as a branched bolt from the storm down to the ground, flickering, lighting the whole land up
 * as it flashes (the game's own flash of the sky). Gone after a few ticks; never saved.
 */
public class IncursionBolt extends Entity {
    /** How many ticks it lasts. */
    public static final int LIFE = 14;
    private static final EntityDataAccessor<Integer> SEED = SynchedEntityData.defineId(IncursionBolt.class, EntityDataSerializers.INT);

    public IncursionBolt(EntityType<? extends IncursionBolt> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SEED, 0);
    }

    /** What its branches are worked out from (the same on every screen). */
    public int seed() {
        return this.entityData.get(SEED);
    }

    /** One striking {@code at} (the ground), heard from far off. */
    public static void strike(ServerLevel level, Vec3 at, RandomSource r) {
        IncursionBolt b = IncursionEntities.BOLT.get().create(level);
        if (b == null) {
            return;
        }
        b.moveTo(at.x, at.y, at.z, 0, 0);
        b.entityData.set(SEED, r.nextInt());
        level.addFreshEntity(b);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 10000, .8f + r.nextFloat() * .2f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 2, .5f + r.nextFloat() * .2f);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            // The whole land lit up as it flashes
            if (this.tickCount <= 2 || this.tickCount == 5 || this.tickCount == 8) {
                level().setSkyFlashTime(2);
            }
        } else if (this.tickCount > LIFE) {
            discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 400 * 400;
    }
}
