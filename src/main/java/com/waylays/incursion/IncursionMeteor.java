package com.waylays.incursion;

import com.waylays.incursion.IncursionEntities;
import com.waylays.incursion.IncursionSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A meteor of an incursion: a burning rock of the other world tearing down our sky at a slant, a trail of fire and
 * smoke behind it, heard as it comes; where it strikes, the game's own explosion (the ground blasted out, fires), molten
 * rock and its glowing core left in the crater, a column of smoke. Who is caught in it is hurt but never killed (see
 * IncursionWorld#onDetonate). Its size (1.4 to 6.6) sets how big it looks and how hard it strikes. The small ones
 * (under 1: the rain of fire of the last minutes) only set fire where they fall. Never saved.
 */
public class IncursionMeteor extends Entity {
    private static final EntityDataAccessor<Float> SIZE = SynchedEntityData.defineId(IncursionMeteor.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> SEED = SynchedEntityData.defineId(IncursionMeteor.class, EntityDataSerializers.INT);

    public IncursionMeteor(EntityType<? extends IncursionMeteor> type, Level level) {
        super(type, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SIZE, 2f);
        builder.define(SEED, 0);
    }

    public float size() {
        return this.entityData.get(SIZE);
    }

    public int seed() {
        return this.entityData.get(SEED);
    }

    /** How hard it strikes (the explosion's power). */
    public float power() {
        return 2.6f + size() * 1.25f;
    }

    /**
     * One more, coming down somewhere round {@code around}: most of them the size of a house, some larger, now and then a
     * huge one; from far up, at a slant, fast.
     */
    public static void launch(ServerLevel level, Vec3 around, RandomSource r, float approach) {
        IncursionMeteor m = IncursionEntities.METEOR.get().create(level);
        if (m == null) {
            return;
        }
        float roll = r.nextFloat();
        float size = roll < .62f ? 1.4f + r.nextFloat() : roll < .92f ? 2.8f + r.nextFloat() * 1.4f : 5f + r.nextFloat() * 1.6f;
        double ang = r.nextDouble() * Math.PI * 2, dist = 8 + r.nextDouble() * 90;
        double tx = around.x + Math.cos(ang) * dist, tz = around.z + Math.sin(ang) * dist;
        int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(tx), Mth.floor(tz));
        double from = r.nextDouble() * Math.PI * 2, slope = Math.toRadians(55 + r.nextDouble() * 20), up = 170;
        double back = up / Math.tan(slope);
        Vec3 start = new Vec3(tx + Math.cos(from) * back, ty + up, tz + Math.sin(from) * back);
        Vec3 way = new Vec3(tx, ty, tz).subtract(start).normalize().scale(2.2 + r.nextDouble() * 1.3);
        m.moveTo(start.x, start.y, start.z, r.nextFloat() * 360, 0);
        m.setDeltaMovement(way);
        m.entityData.set(SIZE, size);
        m.entityData.set(SEED, r.nextInt());
        level.addFreshEntity(m);
        level.playSound(null, m, IncursionSounds.METEOR_FALL.get(), SoundSource.WEATHER, 6 + size, .8f + r.nextFloat() * .3f);
    }

    /** Whether it is one of the rain of fire's burning stones (no blast: fire where it falls). */
    public boolean ember() {
        return size() < 1;
    }

    /** One burning stone of the rain of fire, falling steep and fast somewhere round {@code around}. */
    public static void ember(ServerLevel level, Vec3 around, RandomSource r) {
        IncursionMeteor m = IncursionEntities.METEOR.get().create(level);
        if (m == null) {
            return;
        }
        double ang = r.nextDouble() * Math.PI * 2, dist = 4 + r.nextDouble() * 56;
        double tx = around.x + Math.cos(ang) * dist, tz = around.z + Math.sin(ang) * dist;
        int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(tx), Mth.floor(tz));
        double from = r.nextDouble() * Math.PI * 2, slope = Math.toRadians(68 + r.nextDouble() * 16), up = 110;
        double back = up / Math.tan(slope);
        Vec3 start = new Vec3(tx + Math.cos(from) * back, ty + up, tz + Math.sin(from) * back);
        m.moveTo(start.x, start.y, start.z, r.nextFloat() * 360, 0);
        m.setDeltaMovement(new Vec3(tx, ty, tz).subtract(start).normalize().scale(2 + r.nextDouble() * .9));
        m.entityData.set(SIZE, .35f + r.nextFloat() * .4f);
        m.entityData.set(SEED, r.nextInt());
        level.addFreshEntity(m);
    }

    /** One placed where it is wanted, moving as asked (for the client smoke test's photograph of one). */
    public static IncursionMeteor photo(ServerLevel level, Vec3 at, Vec3 way, float size) {
        IncursionMeteor m = IncursionEntities.METEOR.get().create(level);
        if (m != null) {
            m.moveTo(at.x, at.y, at.z, 30, 0);
            m.setDeltaMovement(way);
            m.entityData.set(SIZE, size);
            m.entityData.set(SEED, 1234);
            level.addFreshEntity(m);
        }
        return m;
    }

    @Override
    public void tick() {
        super.tick();
        Vec3 v = getDeltaMovement(), from = position(), to = from.add(v);
        if (!level().isClientSide) {
            BlockHitResult hit = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
            if (hit.getType() != HitResult.Type.MISS) {
                strike(hit.getLocation());
                return;
            }
            if (this.tickCount > 600 || getY() < level().getMinBuildHeight() - 16) {
                discard();
                return;
            }
        } else {
            trail(from, v);
        }
        setPos(to.x, to.y, to.z);
    }

    private void strike(Vec3 at) {
        ServerLevel level = (ServerLevel) level();
        if (IncursionWorld.spared) {
            discard();
            return;
        }
        if (ember()) {
            IncursionWorld.emberFalls(level, this, at);
            level.sendParticles(ParticleTypes.LAVA, at.x, at.y + .3, at.z, 4, .3, .1, .3, .05);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + .5, at.z, 4, .3, .2, .3, .02);
            discard();
            return;
        }
        float power = power();
        level.explode(this, at.x, at.y, at.z, power, true, Level.ExplosionInteraction.TNT);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersNear(level, null, at.x, at.y, at.z, 320, new Incursion.Impact(at.x, at.y, at.z, power));
        IncursionWorld.molten(level, BlockPos.containing(at), Math.max(2, Math.round(power * .8f)));
        level.playSound(null, at.x, at.y, at.z, IncursionSounds.METEOR_IMPACT.get(), SoundSource.WEATHER, 5 + power, .85f + this.random.nextFloat() * .2f);
        level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, at.x, at.y + 1, at.z, 10 + (int) (power * 3), power * .4, .5, power * .4, .02);
        level.sendParticles(ParticleTypes.LAVA, at.x, at.y + .5, at.z, 24, power * .3, .3, power * .3, .1);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 1, at.z, 1 + (int) (power / 4), power * .3, .5, power * .3, 0);
        discard();
    }

    /** On the players' side: fire and smoke along its path, more for the larger ones. */
    private void trail(Vec3 from, Vec3 v) {
        Level l = level();
        float s = size();
        int n = 3 + (int) (s * 2);
        for (int i = 0; i < n; i++) {
            double t = this.random.nextDouble();
            double x = from.x + v.x * t + (this.random.nextDouble() - .5) * s * .6;
            double y = from.y + v.y * t + (this.random.nextDouble() - .5) * s * .6;
            double z = from.z + v.z * t + (this.random.nextDouble() - .5) * s * .6;
            l.addParticle(ParticleTypes.FLAME, x, y, z, -v.x * .04, -v.y * .04, -v.z * .04);
            l.addParticle(ParticleTypes.LARGE_SMOKE, x, y, z, -v.x * .02, .02, -v.z * .02);
            if (this.random.nextFloat() < .35f) {
                l.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z, 0, .01, 0);
            }
            if (this.random.nextFloat() < .15f) {
                l.addParticle(ParticleTypes.LAVA, x, y, z, 0, 0, 0);
            }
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
        return distance < 512 * 512;
    }
}
