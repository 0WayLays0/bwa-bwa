package com.waylays.incursion.debug;

import com.mojang.blaze3d.platform.NativeImage;
import com.waylays.incursion.Incursion;
import com.waylays.incursion.IncursionBolt;
import com.waylays.incursion.IncursionMeteor;
import com.waylays.incursion.IncursionMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;

/**
 * The client test CI runs (only with -Dincursion.autotest=true): a world is made, then an incursion is played through
 * its moments (set straight to each, as if it had been going on that long): the warning signs, its reveal, its coming
 * (from far to the whole sky, the storm, the tears), a meteor and a bolt close by, the slowed last seconds, the screen
 * in shards, the white and its words, the waking up in the ashes. Each moment is photographed into the log as base64
 * JPEG lines ([SmokeShot]); a crash, or a moment that throws, fails it; PASS at the end.
 */
@EventBusSubscriber(modid = IncursionMod.MODID, value = Dist.CLIENT)
public final class ClientSmokeTest {
    private static final boolean ENABLED = Boolean.getBoolean("incursion.autotest");
    private static final int SHOT_WIDTH = 640, SHOT_CHUNK = 3000;

    private enum Stage { WAIT_TITLE, CREATING, SETTLING, PLAYING, DONE }

    private static Stage stage = Stage.WAIT_TITLE;
    private static int ticks, step, failures;

    /** A moment: what is set on the server, how long to wait for it to show, its photograph's name ("" none). */
    private record Moment(String name, int delay, Consumer<ServerPlayer> set) {}

    private static final List<Moment> MOMENTS = new ArrayList<>();

    private ClientSmokeTest() {}

    private static void log(String msg, Object... args) {
        IncursionMod.LOGGER.info("[SmokeTest] " + msg, args);
    }

    /** The incursion as if started {@code ago} ticks ago, coming in 10 minutes, where the player looks. */
    private static void startedAgo(ServerPlayer p, long ago, int worlds) {
        ServerLevel level = p.serverLevel();
        Incursion.clear(level.getServer());
        Incursion.start(level, 12000, p.getYRot(), level.getGameTime() - ago, worlds, Incursion.RED);
    }

    static {
        long pre = Incursion.PRELUDE;
        MOMENTS.add(new Moment("", 40, p -> {
            p.serverLevel().setDayTime(6000);
            p.serverLevel().setWeatherParameters(6000, 0, false, false);
            p.setYRot(0);
            p.setXRot(-28);
        }));
        MOMENTS.add(new Moment("omens", 80, p -> startedAgo(p, pre / 2, 1)));
        MOMENTS.add(new Moment("reveal", 80, p -> startedAgo(p, pre + 120, 1)));
        MOMENTS.add(new Moment("approach_30", 60, p -> startedAgo(p, pre + 3600, 1)));
        MOMENTS.add(new Moment("approach_45", 60, p -> startedAgo(p, pre + 5400, 1)));
        MOMENTS.add(new Moment("approach_60", 60, p -> startedAgo(p, pre + 7200, 1)));
        MOMENTS.add(new Moment("approach_85", 60, p -> startedAgo(p, pre + 10200, 1)));
        MOMENTS.add(new Moment("approach_97", 60, p -> startedAgo(p, pre + 11640, 1)));
        MOMENTS.add(new Moment("two_worlds", 60, p -> startedAgo(p, pre + 7800, 2)));
        MOMENTS.add(new Moment("", 10, p -> startedAgo(p, pre + 6000, 1)));
        // A meteor striking 70 blocks ahead: its fireball and its rocks, then its cloud
        MOMENTS.add(new Moment("impact_fire", 8, p -> {
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            Vec3 at = p.position().add(look.scale(70));
            int y = p.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x), (int) Math.floor(at.z));
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new Incursion.Impact(at.x, y, at.z, 9));
        }));
        MOMENTS.add(new Moment("impact_cloud", 110, p -> {
        }));
        // A meteor falling slowly in front of the camera, a little to the side, then a bolt striking near
        MOMENTS.add(new Moment("", 10, p -> startedAgo(p, pre + 6000, 1)));
        MOMENTS.add(new Moment("meteor", 12, p -> {
            Vec3 look = Vec3.directionFromRotation(-6, p.getYRot());
            Vec3 side = Vec3.directionFromRotation(0, p.getYRot() + 90);
            IncursionMeteor.photo(p.serverLevel(), p.getEyePosition().add(look.scale(26)).add(side.scale(5)).add(0, 4, 0), new Vec3(-.04, -.03, .02), 6);
        }));
        MOMENTS.add(new Moment("meteor_close", 20, p -> {
        }));
        MOMENTS.add(new Moment("bolt", 3, p -> {
            p.serverLevel().getEntities(com.waylays.incursion.IncursionEntities.METEOR.get(), e -> true).forEach(net.minecraft.world.entity.Entity::discard);
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            Vec3 at = p.position().add(look.scale(26));
            IncursionBolt.strike(p.serverLevel(), new Vec3(at.x, p.getY(), at.z), p.getRandom());
        }));
        MOMENTS.add(new Moment("", 10, p -> startedAgo(p, pre + 11800, 1)));
        // The impact: the slowed last seconds, the shards, the white and its words, the waking up
        MOMENTS.add(new Moment("rush", 30, p -> Incursion.impact(p.server, p.serverLevel().getGameTime() - Incursion.RUSH / 2)));
        MOMENTS.add(new Moment("shards", 6, p -> Incursion.impact(p.server, p.serverLevel().getGameTime() - Incursion.STRIKE - 4)));
        MOMENTS.add(new Moment("white_words", 30, p -> {
            Incursion.ending(p.server, "C'est donc comme ça que tout va se finir ?");
            Incursion.impact(p.server, p.serverLevel().getGameTime() - Incursion.STRIKE - 400);
        }));
        MOMENTS.add(new Moment("waking", 120, p -> Incursion.stop(p.server)));
        MOMENTS.add(new Moment("ashes", 160, p -> {
        }));
        MOMENTS.add(new Moment("", 20, p -> {
            Incursion.ending(p.server, "");
            Incursion.clear(p.server);
        }));
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!ENABLED || stage != Stage.WAIT_TITLE || !(event.getNewScreen() instanceof TitleScreen)) {
            return;
        }
        stage = Stage.CREATING;
        log("title screen reached");
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> {
            try {
                GameRules rules = new GameRules();
                rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
                rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                LevelSettings settings = new LevelSettings("incursion_smoketest", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules,
                        WorldDataConfiguration.DEFAULT);
                WorldOptions options = new WorldOptions(20261222L, false, false);
                mc.createWorldOpenFlows().createFreshLevel("incursion_smoketest_" + System.currentTimeMillis(), settings, options,
                        WorldPresets::createNormalWorldDimensions, mc.screen);
            } catch (Throwable t) {
                IncursionMod.LOGGER.error("[SmokeTest] FAIL creating the world", t);
                failures++;
                finish(mc);
            }
        });
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        switch (stage) {
            case CREATING -> {
                if (mc.level != null && mc.player != null) {
                    log("joined the world");
                    stage = Stage.SETTLING;
                    ticks = 0;
                }
            }
            case SETTLING -> {
                if (ticks >= 200) {
                    stage = Stage.PLAYING;
                    ticks = 0;
                    step = -1;
                }
            }
            case PLAYING -> play(mc);
            default -> {
            }
        }
    }

    private static void play(Minecraft mc) {
        if (step >= 0 && ticks < MOMENTS.get(step).delay()) {
            return;
        }
        if (step >= 0 && !MOMENTS.get(step).name().isEmpty()) {
            screenshot(mc, MOMENTS.get(step).name());
            log("moment {} shown", MOMENTS.get(step).name());
        }
        step++;
        ticks = 0;
        if (step >= MOMENTS.size()) {
            finish(mc);
            return;
        }
        Moment m = MOMENTS.get(step);
        IntegratedServer server = mc.getSingleplayerServer();
        java.util.UUID id = mc.player.getUUID();
        if (server != null) {
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p == null) {
                    return;
                }
                try {
                    m.set().accept(p);
                } catch (Throwable t) {
                    failures++;
                    IncursionMod.LOGGER.error("[SmokeTest] FAIL setting the moment {}", m.name(), t);
                }
            });
        }
        // The head turned on the client (a player's own game decides where it looks): up at the sky, a little less for
        // the meteor and the bolt seen from behind
        boolean low = m.name().startsWith("meteor") || m.name().startsWith("impact") || m.name().equals("bolt") || step == MOMENTS.indexOf(MOMENTS.stream()
                .filter(x -> x.name().equals("meteor")).findFirst().orElse(m)) - 1;
        mc.player.setYRot(0);
        mc.player.setXRot(m.name().startsWith("impact") ? -15 : low ? -12 : -28);
    }

    /** The last frame drawn logged as base64 JPEG lines, halved. */
    private static void screenshot(Minecraft mc, String name) {
        try (NativeImage shot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int f = Math.max(1, shot.getWidth() / SHOT_WIDTH);
            int w = shot.getWidth() / f, h = shot.getHeight() / f;
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = 0, g = 0, b = 0;
                    for (int dy = 0; dy < f; dy++) {
                        for (int dx = 0; dx < f; dx++) {
                            int p = shot.getPixelRGBA(x * f + dx, y * f + dy);
                            r += p & 0xFF;
                            g += p >> 8 & 0xFF;
                            b += p >> 16 & 0xFF;
                        }
                    }
                    int n = f * f;
                    out.setRGB(x, y, r / n << 16 | g / n << 8 | b / n);
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "jpg", bytes);
            String data = Base64.getEncoder().encodeToString(bytes.toByteArray());
            int parts = (data.length() + SHOT_CHUNK - 1) / SHOT_CHUNK;
            for (int i = 0; i < parts; i++) {
                IncursionMod.LOGGER.info("[SmokeShot] {} {}/{} {}", name, i + 1, parts, data.substring(i * SHOT_CHUNK, Math.min(data.length(), (i + 1) * SHOT_CHUNK)));
            }
        } catch (Throwable t) {
            IncursionMod.LOGGER.warn("[SmokeTest] could not photograph {}", name, t);
        }
    }

    private static void finish(Minecraft mc) {
        stage = Stage.DONE;
        if (failures == 0) {
            log("PASS: every moment of the incursion was shown without a crash");
        } else {
            IncursionMod.LOGGER.error("[SmokeTest] FAIL {} problem(s), see above", failures);
        }
        mc.stop();
    }
}
