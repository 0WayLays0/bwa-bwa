package com.waylays.incursion.gametest;

import com.waylays.incursion.Incursion;
import com.waylays.incursion.IncursionEntities;
import com.waylays.incursion.IncursionMeteor;
import com.waylays.incursion.IncursionMod;
import com.waylays.incursion.IncursionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Server-side checks run by CI: an incursion starts, is not over while it comes, fades after a stop (and then cannot
 * strike), strikes after its silence, its white stays until it is stopped, its end's words and its music are kept and
 * sent with it; it hurts but never kills; its impact razes what stands down to the land; its meteors and bolts exist.
 */
@GameTestHolder(IncursionMod.MODID)
@PrefixGameTestTemplate(false)
public final class IncursionGameTests {
    private IncursionGameTests() {}

    @GameTest(template = "platform", skyAccess = true)
    public static void incursionComesAndGoes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        long now = server.overworld().getGameTime();
        try {
            Incursion.start(level, 1200, 90, now, 2, Incursion.GREEN);
            var s = Incursion.state(server);
            helper.assertTrue(s.on() && s.duration() == 1200 && s.worlds() == 2 && s.style() == Incursion.GREEN
                    && s.dimension().equals(level.dimension().location().toString()), "the incursion did not start as asked");
            helper.assertTrue(!s.over(now + 100000), "an incursion that is coming is over before its end was called");
            helper.assertTrue(Incursion.stop(server), "it could not be stopped");
            helper.assertTrue(!Incursion.impact(server), "it struck after it was stopped");
            s = Incursion.state(server);
            helper.assertTrue(!s.over(s.stop() + 10) && s.over(s.stop() + Incursion.FADE_OUT + 1), "a stopped incursion does not fade out as it should");
            Incursion.start(level, 1200, 0, now, 1, Incursion.RED);
            helper.assertTrue(Incursion.impact(server), "it could not strike");
            s = Incursion.state(server);
            int strike = Incursion.STRIKE;
            helper.assertTrue(s.reveal() == s.start() + Incursion.PRELUDE && s.approach(s.reveal()) == 0 && s.approach(s.reveal() + s.duration()) == 1,
                    "it does not show after its warning signs, or does not come in its time");
            helper.assertTrue(!s.struck(s.impact() + strike - 1) && s.struck(s.impact() + strike), "it does not strike after its silence");
            helper.assertTrue(!s.over(s.impact() + strike + Incursion.WHITE + 100000), "its white does not stay until it is stopped");
            Incursion.ending(server, "C'est donc comme ça ?|Oui.");
            helper.assertTrue(Incursion.state(server).ending().equals("C'est donc comme ça ?|Oui."), "the end's words did not reach the incursion going on");
            Incursion.ending(server, "x".repeat(Incursion.ENDING_MAX + 50));
            helper.assertTrue(Incursion.state(server).ending().length() == Incursion.ENDING_MAX, "the end's words are not cut to their longest");
            Incursion.ending(server, "");
            Incursion.music(server, "minecraft:music_disc.otherside");
            helper.assertTrue(Incursion.state(server).music().equals("minecraft:music_disc.otherside"), "the music did not reach the incursion going on");
            Incursion.music(server, "");
            helper.assertTrue(Incursion.state(server).music().isEmpty(), "the music could not be taken off");
            helper.assertTrue(Incursion.stop(server), "its white could not be ended");
            s = Incursion.state(server);
            helper.assertTrue(s.impact() > 0 && !s.over(s.stop() + Incursion.FADE_OUT + 1) && s.over(s.stop() + Incursion.WAKE + 1),
                    "the waking up after its white does not last as it should");
        } finally {
            Incursion.ending(server, "");
            Incursion.music(server, "");
            Incursion.clear(server);
        }
        helper.succeed();
    }

    @GameTest(template = "platform", skyAccess = true)
    public static void incursionHurtsButNeverKillsAndRazes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // Hurt, never killed: whatever the blow, half a heart is left
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        pig.setHealth(3);
        IncursionWorld.hurtSafely(pig, level.damageSources().generic(), 100);
        helper.assertTrue(pig.isAlive() && pig.getHealth() >= 1 && pig.getHealth() < 3, "the incursion did not hurt, or killed: " + pig.getHealth());
        pig.setHealth(1);
        IncursionWorld.hurtSafely(pig, level.damageSources().generic(), 100);
        helper.assertTrue(pig.isAlive() && pig.getHealth() >= 1, "the incursion killed what had half a heart left");
        pig.discard();
        // The impact razes what stands on the land, down to the land, and keeps the land (scorched): a grass block on the
        // platform (its floor is at y 1), a little house on it
        BlockPos ground = new BlockPos(5, 2, 5);
        helper.setBlock(ground, Blocks.GRASS_BLOCK);
        for (int y = 1; y <= 4; y++) {
            helper.setBlock(ground.above(y), y == 4 ? Blocks.OAK_SLAB : Blocks.OAK_PLANKS);
        }
        BlockPos at = helper.absolutePos(ground);
        IncursionWorld.razeColumn(level, at.getX(), at.getZ());
        for (int y = 1; y <= 4; y++) {
            BlockState st = level.getBlockState(at.above(y));
            helper.assertTrue(!st.is(Blocks.OAK_PLANKS) && !st.is(Blocks.OAK_SLAB), "the impact left a house standing at " + y + ": " + st);
        }
        helper.assertTrue(!level.getBlockState(at).isAir() && !level.getBlockState(at).is(Blocks.GRASS_BLOCK),
                "the impact took the land away, or did not scorch it: " + level.getBlockState(at));
        helper.assertTrue(level.getBlockState(at.below()).is(Blocks.SMOOTH_STONE), "the impact dug under the land");
        helper.succeed();
    }

    @GameTest(template = "platform", skyAccess = true)
    public static void meteorsAndBoltsExist(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 40, 4.5));
        IncursionMeteor m = IncursionMeteor.photo(level, at, new Vec3(0, -.01, 0), 3);
        helper.assertTrue(m != null && m.isAlive() && Math.abs(m.size() - 3) < .01f && !m.ember(), "a meteor could not be made");
        helper.assertTrue(IncursionEntities.BOLT.get().create(level) != null, "a bolt could not be made");
        m.discard();
        helper.succeed();
    }
}
