package com.waylays.incursion;

import com.waylays.incursion.IncursionMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What an incursion does to the world (see {@link Incursion}): no one is ever killed by it (every hurt leaves at least
 * half a heart, and through the white of the impact the players fall slowly and take little), but the land is not spared.
 * <ul>
 * <li>As it comes: burning meteors ({@link IncursionMeteor}) more and more of them round the players, each blasting a
 * crater of molten rock; lightning striking the ground (glass where it strikes sand, fires); gravity going wrong (leaves,
 * sand, gravel, flowers and light blocks torn up and rising to the other world; near the end whole patches of ground;
 * the players lifted off their feet in jolts); animals and villagers fleeing, monsters howling at the sky; in its last
 * minutes a rain of fire.</li>
 * <li>Its impact: the last seconds slowed (the players slowed); at the strike everyone hurt and thrown, and through the
 * white everything round each player for 150 blocks razed (trees, buildings, all that stands on the ground, the ground
 * scorched, rubble and fires left), a ring at a time from the players outwards.</li>
 * </ul>
 */
@EventBusSubscriber(modid = IncursionMod.MODID)
public final class IncursionWorld {
    /** How far round each player the impact razes, and how many columns it razes each tick. */
    public static final int RAZE_RADIUS = 150, RAZE_PER_TICK = 110;
    private static final RandomSource R = RandomSource.create();
    /** The blocks torn up, still rising (they go by themselves after a while). */
    private static final List<FallingBlockEntity> LIFTED = new ArrayList<>();
    /** The columns still to raze, nearest the players first, and the impact they are for. */
    private static final Deque<Long> RAZE = new ArrayDeque<>();
    private static long razeFor = -1, struckFor = -1;
    /** The world left alone (the sky only): for the client smoke test, which films an incursion over a world it goes on using. */
    public static volatile boolean spared;

    private IncursionWorld() {}

    static void tick(ServerLevel level, Incursion.State s, long now) {
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator()) {
                players.add(p);
            }
        }
        // What gravity tore up rises a while, then is gone
        LIFTED.removeIf(e -> {
            if (!e.isRemoved() && e.tickCount > 60 + (e.getId() & 31)) {
                e.discard();
            }
            return e.isRemoved();
        });
        if (spared) {
            return;
        }
        if (s.impact() > 0) {
            impact(level, s, now, players);
            return;
        }
        if (s.stop() > 0 || now < s.reveal() || players.isEmpty()) {
            return;
        }
        float a = s.approach(now);
        for (ServerPlayer p : players) {
            meteors(level, p, a);
            lightning(level, p, a);
            gravity(level, p, a, now);
            fireRain(level, p, a);
        }
        if (a > .25f && now % 30 == 0) {
            panic(level, players, a);
        }
    }

    // ---------------------------------------------------------------- never killed

    /** Hurts {@code e} by up to {@code amount}, never below half a heart (and never a player in creative or watching). */
    public static void hurtSafely(LivingEntity e, DamageSource source, float amount) {
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) {
            return;
        }
        float room = e.getHealth() + e.getAbsorptionAmount() - 1;
        if (room <= 0 || amount <= 0) {
            return;
        }
        e.hurt(source, Math.min(amount, room));
    }

    private static void thrown(LivingEntity e, Vec3 from, double strength) {
        Vec3 d = e.position().subtract(from);
        double len = Math.max(.5, d.length());
        e.push(d.x / len * strength, .35 + strength * .4, d.z / len * strength);
        e.hurtMarked = true;
    }

    private static MobEffectInstance quiet(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, int ticks, int amp) {
        return new MobEffectInstance(effect, ticks, amp, false, false, true);
    }

    // ---------------------------------------------------------------- meteors

    private static void meteors(ServerLevel level, ServerPlayer p, float a) {
        if (a < .12f || R.nextFloat() > .006f + .06f * a * a) {
            return;
        }
        if (level.getEntities(IncursionEntities.METEOR.get(), e -> !e.ember()).size() >= 48) {
            return;
        }
        IncursionMeteor.launch(level, p.position(), R, a);
    }

    /** The meteors' blasts: the game's own explosion breaks the ground and sets the fires; who is in it is hurt here, never killed. */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getExplosion().getDirectSourceEntity() instanceof IncursionMeteor meteor)) {
            return;
        }
        List<Entity> caught = new ArrayList<>(event.getAffectedEntities());
        event.getAffectedEntities().clear();
        Vec3 c = event.getExplosion().center();
        float reach = meteor.power() * 2.2f;
        DamageSource source = event.getLevel().damageSources().explosion(meteor, null);
        for (Entity e : caught) {
            if (e instanceof LivingEntity living) {
                double d = living.position().distanceTo(c);
                if (d > reach) {
                    continue;
                }
                float k = (float) (1 - d / reach);
                hurtSafely(living, source, 4 + meteor.power() * 3.2f * k);
                living.igniteForSeconds(3 + 3 * k);
                thrown(living, c, .4 + 1.4 * k);
            } else if (e instanceof ItemEntity item) {
                item.push(0, .4, 0);
            }
        }
    }

    /** What a meteor leaves round its crater: molten rock, its core, fires. */
    static void molten(ServerLevel level, BlockPos centre, int radius) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -radius; dy <= radius / 2; dy++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) {
                        continue;
                    }
                    p.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
                    BlockState st = level.getBlockState(p);
                    if (st.isAir() || !st.getFluidState().isEmpty() || st.is(Blocks.BEDROCK) || !level.getBlockState(p.above()).isAir()) {
                        continue;
                    }
                    float f = R.nextFloat();
                    double near = Math.sqrt(dx * dx + dy * dy + dz * dz) / radius;
                    if (near < .35 && f < .5f) {
                        level.setBlock(p, f < .2f ? Blocks.CRYING_OBSIDIAN.defaultBlockState() : Blocks.MAGMA_BLOCK.defaultBlockState(), 3);
                    } else if (f < .3f) {
                        Block rock = f < .1f ? Blocks.BLACKSTONE : f < .18f ? Blocks.BASALT : f < .24f ? Blocks.MAGMA_BLOCK : Blocks.OBSIDIAN;
                        level.setBlock(p, rock.defaultBlockState(), 3);
                    }
                    if (f > .82f) {
                        BlockPos up = p.above();
                        level.setBlock(up, BaseFireBlock.getState(level, up), 11);
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- lightning

    private static void lightning(ServerLevel level, ServerPlayer p, float a) {
        if (a < .3f || R.nextFloat() > .002f + .022f * a * a) {
            return;
        }
        double ang = R.nextDouble() * Math.PI * 2, dist = 10 + R.nextDouble() * 70;
        int x = Mth.floor(p.getX() + Math.cos(ang) * dist), z = Mth.floor(p.getZ() + Math.sin(ang) * dist);
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return;
        }
        BlockPos ground = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
        IncursionBolt.strike(level, Vec3.atBottomCenterOf(ground), R);
        // Where it strikes: sand to glass, grass burnt, fires; whoever is near hurt and thrown
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx * dx + dz * dz > 5) {
                    continue;
                }
                q.set(x + dx, ground.getY() - 1, z + dz);
                BlockState st = level.getBlockState(q);
                if (st.is(BlockTags.SAND)) {
                    level.setBlock(q, Blocks.GLASS.defaultBlockState(), 3);
                } else if (st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.PODZOL) || st.is(Blocks.MYCELIUM)) {
                    level.setBlock(q, Blocks.COARSE_DIRT.defaultBlockState(), 3);
                }
                BlockPos up = q.above();
                if (level.getBlockState(up).isAir() && R.nextFloat() < .4f) {
                    level.setBlock(up, BaseFireBlock.getState(level, up), 11);
                }
            }
        }
        Vec3 at = Vec3.atBottomCenterOf(ground);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(ground).inflate(4))) {
            hurtSafely(e, level.damageSources().lightningBolt(), 7);
            e.igniteForSeconds(5);
            thrown(e, at, .9);
        }
    }

    // ---------------------------------------------------------------- gravity going wrong

    private static boolean liftable(ServerLevel level, BlockPos pos, BlockState st, float a) {
        if (st.isAir() || !st.getFluidState().isEmpty() || st.hasBlockEntity() || st.is(Blocks.BEDROCK)) {
            return false;
        }
        float hard = st.getDestroySpeed(level, pos);
        if (hard < 0) {
            return false;
        }
        return st.is(BlockTags.LEAVES) || st.is(BlockTags.SAND) || st.is(Blocks.GRAVEL) || st.is(BlockTags.FLOWERS) || st.canBeReplaced()
                || hard < (a > .85f ? 2.2f : .9f);
    }

    private static void gravity(ServerLevel level, ServerPlayer p, float a, long now) {
        if (a < .45f) {
            return;
        }
        if (now % 8 == 0 && LIFTED.size() < 80) {
            int n = (int) (a * a * 2.2f + R.nextFloat());
            for (int i = 0; i < n; i++) {
                double ang = R.nextDouble() * Math.PI * 2, dist = 10 + R.nextDouble() * 30;
                int x = Mth.floor(p.getX() + Math.cos(ang) * dist), z = Mth.floor(p.getZ() + Math.sin(ang) * dist);
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                int patch = a > .9f && R.nextFloat() < .15f ? 2 : 1;
                for (int px = 0; px < patch; px++) {
                    for (int pz = 0; pz < patch; pz++) {
                        BlockPos pos = new BlockPos(x + px, level.getHeight(Heightmap.Types.WORLD_SURFACE, x + px, z + pz) - 1, z + pz);
                        BlockState st = level.getBlockState(pos);
                        if (!liftable(level, pos, st, a)) {
                            continue;
                        }
                        FallingBlockEntity fb = FallingBlockEntity.fall(level, pos, st);
                        fb.setNoGravity(true);
                        fb.dropItem = false;
                        fb.setDeltaMovement((R.nextDouble() - .5) * .06, .06 + .14 * a + R.nextDouble() * .06, (R.nextDouble() - .5) * .06);
                        LIFTED.add(fb);
                    }
                }
            }
        }
        // The players: lighter on their feet, lifted off them in jolts; what lies on the ground drifting up
        if (now % 40 == 0) {
            p.addEffect(quiet(MobEffects.JUMP, 60, 1));
            if (R.nextFloat() < .25f + .3f * a) {
                p.addEffect(quiet(MobEffects.LEVITATION, 15 + R.nextInt(25), 0));
            }
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(20))) {
                item.push(0, .12 + .2 * a, 0);
            }
        }
    }

    // ---------------------------------------------------------------- panic

    private static void panic(ServerLevel level, List<ServerPlayer> players, float a) {
        Set<Mob> seen = new HashSet<>();
        for (ServerPlayer p : players) {
            for (Mob mob : level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(48))) {
                if (!seen.add(mob)) {
                    continue;
                }
                if (mob instanceof PathfinderMob runner && (mob instanceof Animal || mob instanceof AbstractVillager || mob instanceof AmbientCreature)) {
                    double ang = R.nextDouble() * Math.PI * 2;
                    runner.getNavigation().moveTo(runner.getX() + Math.cos(ang) * 16, runner.getY(), runner.getZ() + Math.sin(ang) * 16,
                            mob instanceof AbstractVillager ? .8 : 1.7);
                } else if (mob instanceof Monster && R.nextFloat() < .15f + .2f * a) {
                    mob.playAmbientSound();
                    mob.setXRot(-55);
                }
            }
        }
    }

    // ---------------------------------------------------------------- the rain of fire

    private static void fireRain(ServerLevel level, ServerPlayer p, float a) {
        if (a < .9f || R.nextFloat() > (a - .9f) * 8) {
            return;
        }
        if (level.getEntities(IncursionEntities.METEOR.get(), IncursionMeteor::ember).size() < 140) {
            IncursionMeteor.ember(level, p.position(), R);
        }
    }

    /** A burning stone of the rain of fire landing: fire where it falls, whoever is right there burnt (never killed). */
    static void emberFalls(ServerLevel level, IncursionMeteor m, Vec3 at) {
        BlockPos hit = BlockPos.containing(at.x, at.y - .2, at.z);
        BlockPos up = level.getBlockState(hit).isAir() ? hit : hit.above();
        if (level.getBlockState(up).isAir() && level.getBlockState(up.below()).isFaceSturdy(level, up.below(), net.minecraft.core.Direction.UP)
                && R.nextFloat() < .7f) {
            level.setBlock(up, BaseFireBlock.getState(level, up), 11);
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(1.6))) {
            hurtSafely(e, level.damageSources().inFire(), 3);
            e.igniteForSeconds(3);
        }
        if (R.nextFloat() < .35f) {
            level.playSound(null, at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.FIRECHARGE_USE, net.minecraft.sounds.SoundSource.WEATHER, 1.4f,
                    .7f + R.nextFloat() * .4f);
        }
    }

    // ---------------------------------------------------------------- the impact

    private static void impact(ServerLevel level, Incursion.State s, long now, List<ServerPlayer> players) {
        long t = now - s.impact();
        if (t >= Incursion.RUSH - 1 && t < Incursion.STRIKE) {
            // Nothing falls in the silence before the strike
            for (IncursionMeteor m : level.getEntities(IncursionEntities.METEOR.get(), e -> true)) {
                m.discard();
            }
        }
        if (t < Incursion.RUSH) {
            // The last seconds, slowed
            if (t % 20 == 0) {
                for (ServerPlayer p : players) {
                    p.addEffect(quiet(MobEffects.MOVEMENT_SLOWDOWN, 40, 3));
                }
            }
            return;
        }
        if (t >= Incursion.STRIKE && struckFor != s.impact()) {
            struckFor = s.impact();
            strike(level, players);
        }
        if (razeFor == s.impact()) {
            for (int i = 0; i < RAZE_PER_TICK && !RAZE.isEmpty(); i++) {
                long c = RAZE.poll();
                razeColumn(level, BlockPos.getX(c), BlockPos.getZ(c));
            }
        }
    }

    /** The strike: everyone hurt and thrown (never killed), the players kept from dying of the fall; the razing begins. */
    private static void strike(ServerLevel level, List<ServerPlayer> players) {
        Set<LivingEntity> hit = new HashSet<>();
        for (ServerPlayer p : players) {
            hit.addAll(level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(RAZE_RADIUS, 96, RAZE_RADIUS)));
            int white = Incursion.WHITE + 200;
            p.addEffect(quiet(MobEffects.SLOW_FALLING, white, 0));
            p.addEffect(quiet(MobEffects.DAMAGE_RESISTANCE, white, 2));
            p.addEffect(quiet(MobEffects.FIRE_RESISTANCE, white, 0));
        }
        DamageSource source = level.damageSources().explosion(null, null);
        for (LivingEntity e : hit) {
            hurtSafely(e, source, 18);
            e.igniteForSeconds(4);
            e.push((R.nextDouble() - .5) * 1.6, .7 + R.nextDouble() * .5, (R.nextDouble() - .5) * 1.6);
            e.hurtMarked = true;
        }
        queueRaze(players);
        razeFor = struckFor;
    }

    /** Every column within RAZE_RADIUS of a player, ring by ring from the players outwards, each once. */
    static void queueRaze(List<? extends Entity> around) {
        RAZE.clear();
        Set<Long> seen = new HashSet<>();
        for (int r = 0; r <= RAZE_RADIUS; r++) {
            for (Entity p : around) {
                int cx = p.getBlockX(), cz = p.getBlockZ();
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r || dx * dx + dz * dz > RAZE_RADIUS * RAZE_RADIUS) {
                            continue;
                        }
                        long key = BlockPos.asLong(cx + dx, 0, cz + dz);
                        if (seen.add(key)) {
                            RAZE.add(key);
                        }
                    }
                }
            }
        }
    }

    /** Whether a block is the land itself (kept, scorched) rather than what stands on it (razed). */
    static boolean ground(BlockState st) {
        return st.is(BlockTags.DIRT) || st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(BlockTags.SAND) || st.is(Blocks.GRAVEL)
                || st.is(BlockTags.TERRACOTTA) || st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE) || st.is(Blocks.CLAY)
                || st.is(Blocks.BEDROCK) || st.is(Blocks.MUD) || st.is(Blocks.OBSIDIAN) || st.is(BlockTags.COAL_ORES) || st.is(BlockTags.IRON_ORES)
                || st.is(BlockTags.COPPER_ORES) || st.is(Blocks.COARSE_DIRT);
    }

    /** Razes one column: everything standing on the land taken away (from the top down), the land's top scorched. */
    public static void razeColumn(ServerLevel level, int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return;
        }
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int floor = Math.max(level.getMinBuildHeight(), top - 96);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = top; y >= floor; y--) {
            p.set(x, y, z);
            BlockState st = level.getBlockState(p);
            if (st.isAir()) {
                continue;
            }
            if (st.getBlock() instanceof LiquidBlock) {
                return;                                          // seas and lakes stay
            }
            if (ground(st)) {
                scorch(level, p.immutable(), st);
                return;
            }
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
    }

    private static void scorch(ServerLevel level, BlockPos p, BlockState st) {
        float f = R.nextFloat();
        if (st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.PODZOL) || st.is(Blocks.MYCELIUM) || st.is(Blocks.DIRT_PATH) || st.is(Blocks.FARMLAND)
                || st.is(Blocks.MOSS_BLOCK) || st.is(Blocks.ROOTED_DIRT)) {
            level.setBlock(p, (f < .75f ? Blocks.COARSE_DIRT : f < .9f ? Blocks.GRAVEL : Blocks.DIRT).defaultBlockState(), 2 | 16);
        } else if (st.is(BlockTags.SAND) && f < .35f) {
            level.setBlock(p, Blocks.GLASS.defaultBlockState(), 2 | 16);
        }
        BlockPos up = p.above();
        float g = R.nextFloat();
        if (g < .015f) {
            // Smouldering: fires that will not go out
            level.setBlock(p, Blocks.NETHERRACK.defaultBlockState(), 2 | 16);
            level.setBlock(up, Blocks.FIRE.defaultBlockState(), 2 | 16);
        } else if (g < .045f) {
            level.setBlock(up, BaseFireBlock.getState(level, up), 2 | 16);
        } else if (g < .065f) {
            level.setBlock(p, Blocks.MAGMA_BLOCK.defaultBlockState(), 2 | 16);
        } else if (g < .095f) {
            Block rubble = g < .075f ? Blocks.BASALT : g < .085f ? Blocks.BLACKSTONE : Blocks.COBBLED_DEEPSLATE;
            level.setBlock(up, rubble.defaultBlockState(), 2 | 16);
        } else if (g < .11f) {
            level.setBlock(up, Blocks.DEAD_BUSH.defaultBlockState(), 2 | 16);
        }
    }

    /** How many columns are still to raze (for the tests). */
    public static int razeLeft() {
        return RAZE.size();
    }
}
