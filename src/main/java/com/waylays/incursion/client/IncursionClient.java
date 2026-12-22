package com.waylays.incursion.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.waylays.incursion.IncursionMod;
import com.waylays.incursion.IncursionSounds;
import com.waylays.incursion.client.Cinema;
import com.waylays.incursion.Incursion;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * An incursion as each player lives it, told like a film (see {@link Incursion}), worked out frame by frame from the
 * game's time so that everyone sees the same:
 * <ol>
 * <li>the warning signs (a minute): the sun flickering, stars by day, a rumble rising;</li>
 * <li>its reveal: the other world in the sky, the camera turned up to it, the film's bands, its title, a deep hit;</li>
 * <li>its coming: drone, deep hits at each step, quakes, thunder, the sky tearing open; countdowns; its shadow coming
 * over the ground; the picture graded like a film, the haze closing in;</li>
 * <li>its impact: the last seconds slowed (the world itself slowed, one's own heart), filmed from in front of the
 * player with the other world filling the sky behind; then silence, the screen breaking and falling away in shards,
 * and the white: the ringing in the ears, then silence, the end's words typed in it, for as long as the game master
 * leaves it;</li>
 * <li>after the game master's stop, waking up: the white clearing, the picture blurred, the sounds muffled, one's
 * heart, the razed world under falling ashes; then everything as it was.</li>
 * </ol>
 * The sky itself is drawn by {@link IncursionSky}.
 */
@EventBusSubscriber(modid = IncursionMod.MODID, value = Dist.CLIENT)
public final class IncursionClient {
    private static final ResourceLocation CRACK = IncursionMod.id("textures/environment/incursion/glass_crack.png");
    /** Where the screen breaks from (as on the crack's picture), across and down. */
    private static final float BREAK_X = .58f, BREAK_Y = .44f;
    /** When the end's words start being written (ticks into the white), how fast (ticks a letter), the pause after each sentence. */
    private static final int TYPE_FROM = 100, TYPE_PAUSE = 26;
    private static final float TYPE_RATE = 1.7f;
    private static Incursion.State state = Incursion.NONE;
    private static final Random RANDOM = new Random();
    /** The ground heaving (a quake's jolt, dying away), a flash of light over everything (dying away fast). */
    static float quake, lightning;
    private static int braams, tears, typed;
    private static boolean heartPlayed, hushed, glassPlayed, struckSounded, wokeSounded;
    private static int ringIn = -1;
    private static Loop drone, wind;
    private static Music music;
    private static PostChain grade;
    private static boolean gradeFailed;
    private static int gradeW = -1, gradeH = -1;
    /** Whether the sounds are muffled (the listener's loudness turned down while waking up). */
    private static boolean muffled;
    /** The picture the screen broke into, and for which impact. */
    private static com.mojang.blaze3d.pipeline.TextureTarget broken;
    private static long brokenFor = -1;
    private static List<float[]> shards;

    private IncursionClient() {}

    public static void state(Incursion.State s) {
        if (s.start() != state.start() || s.impact() != state.impact() || s.stop() != state.stop() || !s.on()) {
            if (s.start() != state.start() || !s.on()) {
                braams = tears = 0;
            }
            if (s.impact() != state.impact() || !s.on()) {
                heartPlayed = hushed = glassPlayed = struckSounded = false;
                typed = 0;
                ringIn = -1;
            }
            wokeSounded = false;
            IncursionSky.reset(s);
        }
        state = s;
        if (!s.on()) {
            release();
        }
    }

    public static Incursion.State current() {
        return state;
    }

    @SubscribeEvent
    public static void onLeave(ClientPlayerNetworkEvent.LoggingOut event) {
        ImpactFx.clear();
        state(Incursion.NONE);
        quake = lightning = 0;
    }

    /** Gives back what the film took: the sounds' loudness. */
    private static void release() {
        unmuffle();
    }

    private static void unmuffle() {
        if (muffled) {
            muffled = false;
            Minecraft mc = Minecraft.getInstance();
            mc.getSoundManager().updateSourceVolume(SoundSource.MASTER, mc.options.getSoundSourceVolume(SoundSource.MASTER));
        }
    }

    // ---------------------------------------------------------------- where it is at

    /** The game's time now, with the part of a tick. */
    static double now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime() + mc.getTimer().getGameTimeDeltaPartialTick(false);
    }

    /** Whether there is one, in the dimension this player is in. */
    public static boolean here() {
        Minecraft mc = Minecraft.getInstance();
        return state.on() && mc.level != null && mc.level.dimension().location().toString().equals(state.dimension());
    }

    static float smooth(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** 0 to 1 over the warning signs (1 once the other world shows). */
    static float prelude() {
        return here() ? (float) Mth.clamp((now() - state.start()) / Incursion.PRELUDE, 0, 1) : 0;
    }

    /** 0 to 1: how far it has come. */
    public static float approach() {
        return here() ? state.approach(now()) : 0;
    }

    /** The fade after a stop before the impact: 1 before it, to 0. */
    static float stopping() {
        return state.stop() > 0 && state.impact() == 0 ? 1 - (float) Mth.clamp((now() - state.stop()) / Incursion.FADE_OUT, 0, 1) : 1;
    }

    /** 0 to 1: how much of the other world shows (faded in at its reveal, out after a stop; gone at the strike). */
    static float shown() {
        if (!here() || struck()) {
            return 0;
        }
        float in = (float) Mth.clamp((now() - state.reveal()) / Incursion.FADE_IN, 0, 1);
        return in * stopping();
    }

    /** 0 to 1 over the slowed last seconds; 0 without an impact. */
    public static float rush() {
        return here() && state.impact() > 0 ? (float) Mth.clamp((now() - state.impact()) / Incursion.RUSH, 0, 1) : 0;
    }

    /** Whether the silence before the strike has fallen. */
    static boolean hushNow() {
        return here() && state.impact() > 0 && now() >= state.impact() + Incursion.RUSH && !struck();
    }

    /** Whether the impact has struck (the other worlds are gone). */
    public static boolean struck() {
        return here() && state.struck(now());
    }

    /** Ticks since the impact struck (-1 before it). */
    static double sinceStrike() {
        return struck() ? now() - state.impact() - Incursion.STRIKE : -1;
    }

    /** Ticks since the players started waking up (the game master's stop after the impact; -1 before it). */
    static double sinceWaking() {
        return struck() && state.stop() > 0 ? Math.max(0, now() - state.stop()) : -1;
    }

    /** The white of the impact: total from the strike until the game master's stop, then clearing as one wakes up. */
    static float white() {
        if (!struck()) {
            return 0;
        }
        double w = sinceWaking();
        return w < 0 ? 1 : 1 - smooth(0, 160, (float) w);
    }

    /** 0 to 1: waking up blurred. */
    static float blur() {
        double w = sinceWaking();
        return w < 0 ? 0 : 1 - smooth(30, 300, (float) w);
    }

    /** 0 to 1: the world after, as one wakes up: ashes falling, a grey sky; then gone, everything as it was. */
    static float ash() {
        double w = sinceWaking();
        return w < 0 ? 0 : smooth(0, 60, (float) w) * (1 - smooth(Incursion.WAKE - 120, Incursion.WAKE, (float) w));
    }

    /** 0 to 1: how wrong the sky has gone (red or green, dark). */
    public static float red() {
        if (!here() || struck()) {
            return 0;
        }
        float pre = prelude() * .22f;
        float r = (.18f + .82f * smooth(0, .85f, approach())) * shown();
        return Math.max(pre * stopping(), Mth.lerp(rush(), r, 1));
    }

    /** 0 to 1: how much the other worlds' air burns where it meets ours. */
    static float heat() {
        return Math.min(1, smooth(.7f, 1, approach()) + rush());
    }

    /** 0 to 1: how thick the storm over our sky. */
    static float storm() {
        if (struck()) {
            return 0;
        }
        return Math.max(smooth(.04f, .45f, approach()) * shown(), Math.max(rush(), prelude() * .25f * stopping()));
    }

    /** 0 to 1: how far the tears in our sky have opened. */
    static float torn() {
        if (struck()) {
            return 0;
        }
        return Math.min(1, smooth(.7f, 1, approach()) + rush() * .3f) * shown();
    }

    /** 0 to 1: how thick the haze over the land. */
    static float haze() {
        if (struck()) {
            return Math.max(white() * .9f, ash() * .75f);
        }
        return (.08f + .55f * smooth(.1f, 1, approach())) * shown() + rush() * .3f + prelude() * .1f * stopping();
    }

    /** 0 to 1: how many embers drift down. */
    static float embers() {
        return struck() ? 0 : smooth(.45f, 1, approach()) * shown();
    }

    /** 0 to 1: the rain of fire of its last minutes. */
    static float fireRain() {
        return struck() ? 0 : smooth(.92f, .99f, approach()) * shown();
    }

    /** 0 to 1: how dark its shadow on the ground. */
    static float groundShadow() {
        return struck() ? 0 : smooth(.84f, .9f, approach()) * shown();
    }

    /** Where its shadow's edge is (blocks from the player towards it): far off on its side, then over everyone. */
    static float shadowFront() {
        return 200 - 420 * smooth(.86f, .975f, approach());
    }

    /** Whether the game's own blocky clouds are hidden (the incursion's storm, its white or the ash take the sky). */
    public static boolean hideClouds() {
        return here() && (storm() > .05f || prelude() > .3f || ash() > .05f || white() > 0);
    }

    /** How much of the film's grade is on the picture. */
    static float grading() {
        if (!here()) {
            return 0;
        }
        if (struck()) {
            return Math.max(white(), Math.max(ash(), blur()));
        }
        return Math.max(Math.max((.45f + .55f * smooth(0, .6f, approach())) * shown(), rush()), prelude() * .4f * stopping());
    }

    /** The film's bands: its reveal, its climax, its impact, the white, until one is awake. */
    static float bars() {
        if (!here()) {
            return 0;
        }
        double sinceReveal = now() - state.reveal();
        float reveal = sinceReveal > -40 && sinceReveal < 260 ? smooth(-40, 0, (float) sinceReveal) * (1 - smooth(200, 260, (float) sinceReveal)) : 0;
        float climax = smooth(.93f, .97f, approach()) * shown();
        double w = sinceWaking();
        float end = state.impact() > 0 ? (w < 0 ? 1 : 1 - smooth(140, 260, (float) w)) : 0;
        return Math.max(reveal, Math.max(climax, end)) * (state.stop() > 0 && state.impact() == 0 ? stopping() : 1);
    }

    /** The colours of its style: the burning (or the sorcerer's) light. */
    static int heatColour() {
        return state.style() == Incursion.GREEN ? 0x5AFF8C : 0xFF5F28;
    }

    /** Ticks since the impact was called (-1 without one). */
    private static double sinceImpact() {
        return here() && state.impact() > 0 ? now() - state.impact() : -1;
    }

    // ---------------------------------------------------------------- sound

    /** A looped sound (the drone of the worlds grinding; the wind over the ashes), its loudness followed each tick. */
    private static final class Loop extends AbstractTickableSoundInstance {
        private final boolean ashes;

        Loop(SoundEvent sound, boolean ashes) {
            super(sound, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.ashes = ashes;
            this.looping = true;
            this.delay = 0;
            this.volume = .01f;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public void tick() {
            if (!here() || (ashes ? sinceWaking() < 0 || sinceWaking() > Incursion.WAKE : hushNow() || struck())) {
                stop();
                return;
            }
            if (ashes) {
                this.volume = Math.max(.01f, .7f * ash());
            } else {
                float a = approach();
                float pre = prelude() * .35f;
                this.volume = Math.max(.01f, Math.max(pre, (.3f + .7f * a) * shown()) * stopping());
                this.pitch = 1 - .06f * a;
            }
        }
    }

    /**
     * The incursion's music (/incursion musique: a sound's id), looped on this player's game: faded in as it shows, faded
     * out if it is stopped before its impact, cut dead with everything else when the silence falls before the strike.
     */
    private static final class Music extends AbstractTickableSoundInstance {
        final String id;

        Music(String id, SoundEvent sound) {
            super(sound, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.id = id;
            this.looping = true;
            this.delay = 0;
            this.volume = .01f;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public void tick() {
            if (!here() || !id.equals(state.music()) || hushNow() || struck() || state.impact() > 0 && sinceImpact() > Incursion.RUSH) {
                stop();
                return;
            }
            this.volume = Math.max(.01f, Math.max(prelude(), shown()) * stopping());
        }
    }

    /** The music started if one is chosen and it is not playing, and none playing that is no longer wanted. */
    private static void music(Minecraft mc) {
        String id = state.music();
        boolean wanted = !id.isEmpty() && state.impact() == 0 && state.stop() == 0 && (prelude() > .02f || shown() > .01f);
        if (!wanted || music != null && !music.id.equals(id)) {
            if (music != null) {
                mc.getSoundManager().stop(music);
                music = null;
            }
        }
        if (wanted && (music == null || !mc.getSoundManager().isActive(music))) {
            net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (rl != null) {
                SoundEvent sound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getOptional(rl).orElseGet(() -> SoundEvent.createVariableRangeEvent(rl));
                music = new Music(id, sound);
                mc.getSoundManager().play(music);
            }
        }
    }

    private static void play(SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        quake *= .955f;
        lightning *= .72f;
        if (!here()) {
            release();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        float a = approach(), shown = shown();
        boolean coming = state.impact() == 0 && state.stop() == 0;
        if (!struck() && !hushNow() && (prelude() > .02f || shown > .01f) && (drone == null || !mc.getSoundManager().isActive(drone))) {
            drone = new Loop(IncursionSounds.DRONE.get(), false);
            mc.getSoundManager().play(drone);
        }
        // A deep hit as it is revealed, half way, and as it comes near
        float[] steps = {0, .5f, .86f};
        if (coming && braams < steps.length && now() >= state.reveal() && a >= steps[braams]) {
            play(IncursionSounds.BRAAM.get(), braams == 2 ? .9f : 1, .95f);
            braams++;
        }
        if (coming && now() >= state.reveal()) {
            if (a > .3f && RANDOM.nextFloat() < .0012f + .012f * a * a) {
                quake = Math.min(1.3f, quake + .8f + .4f * a);
                play(IncursionSounds.QUAKE.get(), .85f + RANDOM.nextFloat() * .2f, .4f + .6f * a);
            }
            if (a > .2f && RANDOM.nextFloat() < .003f + .035f * a * a) {
                IncursionSky.bolt(RANDOM);
                lightning = 1;
                play(IncursionSounds.THUNDER.get(), .8f + RANDOM.nextFloat() * .35f, .35f + .55f * a);
            }
            float[] at = IncursionSky.TEARS_AT;
            if (tears < at.length && a >= at[tears]) {
                play(IncursionSounds.CRACK.get(), .85f + tears * .04f, 1);
                lightning = Math.max(lightning, .7f);
                tears++;
            }
        }
        music(mc);
        impactTick(mc);
        IncursionSky.tick(RANDOM);
    }

    /**
     * The impact: one's own heart in the slowed last seconds; silence; the screen breaking; the strike; the ringing,
     * then silence in the white, the end's words typed; waking up.
     */
    private static void impactTick(Minecraft mc) {
        double since = sinceImpact();
        if (since < 0) {
            return;
        }
        if (!heartPlayed && since < Incursion.RUSH) {
            heartPlayed = true;
            play(IncursionSounds.RUSH.get(), .7f, .8f);
            play(IncursionSounds.HEARTBEAT.get(), 1, 1);
        }
        if (hushNow() && !hushed) {
            hushed = true;
            mc.getSoundManager().stop();                        // silence: everything, the music too
        }
        if (!glassPlayed && since >= Incursion.STRIKE - 8 && since < Incursion.STRIKE + 20) {
            glassPlayed = true;
            play(IncursionSounds.GLASS.get(), 1, 1);
        }
        if (struck() && !struckSounded) {
            struckSounded = true;
            if (sinceStrike() < 40) {
                play(IncursionSounds.IMPACT.get(), 1, 1);
                ringIn = 30;
                quake = 1.6f;
            }
        }
        if (ringIn > 0 && --ringIn == 0) {
            play(IncursionSounds.RING.get(), 1, .9f);
        }
        double s = sinceStrike();
        if (s >= 0 && state.stop() == 0) {
            // In the white: nothing of the world is heard, only the ringing and the words being typed
            if (s > 20) {
                for (SoundSource src : SoundSource.values()) {
                    if (src != SoundSource.MASTER) {
                        mc.getSoundManager().stop(null, src);
                    }
                }
            }
            int letters = lettersAt(s);
            if (letters > typed) {
                String text = ending();
                for (int i = typed; i < letters && i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c != ' ' && c != '|') {
                        play(IncursionSounds.TYPE.get(), .9f + RANDOM.nextFloat() * .25f, .55f);
                        break;
                    }
                }
                typed = letters;
            }
        }
        double w = sinceWaking();
        if (w >= 0) {
            // Waking up: one's heart, the sounds muffled coming back, the wind over the ashes
            if (!wokeSounded) {
                wokeSounded = true;
                play(IncursionSounds.HEARTBEAT.get(), .85f, .9f);
            }
            float back = .15f + .85f * smooth(40, 320, (float) w);
            if (back < .995f) {
                muffled = true;
                mc.getSoundManager().updateSourceVolume(SoundSource.MASTER, mc.options.getSoundSourceVolume(SoundSource.MASTER) * back);
            } else {
                unmuffle();
            }
            if (ash() > .01f && (wind == null || !mc.getSoundManager().isActive(wind))) {
                wind = new Loop(IncursionSounds.WIND.get(), true);
                mc.getSoundManager().play(wind);
            }
        } else {
            unmuffle();
        }
    }

    // ---------------------------------------------------------------- the end's words

    /** The end's words: the game master's, or the default ones. */
    private static String ending() {
        String e = state.ending();
        return e == null || e.isBlank() ? Component.translatable("incursion.ending_default").getString() : e;
    }

    /** How many letters of the end's words are written {@code s} ticks into the white. */
    private static int lettersAt(double s) {
        double t = s - TYPE_FROM;
        if (t < 0) {
            return 0;
        }
        String text = ending();
        int n = 0;
        while (n < text.length()) {
            double cost = text.charAt(n) == '|' ? TYPE_PAUSE : TYPE_RATE;
            if (t < cost) {
                break;
            }
            t -= cost;
            n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- the camera, the haze

    /**
     * How much the look is guided to the other world (the player's own eyes all through, never a camera outside them): as
     * it is revealed, and in the slowed last seconds before the strike.
     */
    private static float directed() {
        if (!here() || state.stop() > 0) {
            return 0;
        }
        double sinceReveal = now() - state.reveal();
        float reveal = sinceReveal >= 0 && sinceReveal < 100 ? smooth(0, 25, (float) sinceReveal) * (1 - smooth(70, 100, (float) sinceReveal)) : 0;
        float last = 0;
        if (state.impact() > 0 && !struck()) {
            last = smooth(0, 20, (float) (now() - state.impact()));
        }
        return Math.max(reveal, last);
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        if (!here()) {
            return;
        }
        float d = directed();
        if (d > 0) {
            Vector3f dir = IncursionSky.directions()[0];
            float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), pitch = (float) -Math.toDegrees(Math.asin(Mth.clamp(dir.y, -1, 1))) + 8;
            event.setYaw(event.getYaw() + Mth.wrapDegrees(yaw - event.getYaw()) * d);
            event.setPitch(Mth.lerp(d, event.getPitch(), pitch));
        }
        float a = approach();
        float strength = struck() ? quake * 1.5f + 2.5f * (1 - smooth(0, 200, (float) sinceStrike()))
                : (a * a * a * .5f + quake * 1.5f + rush() * rush() * 2.2f) * shown();
        double t = System.currentTimeMillis() / 1000.0;
        float lean = a * a * shown() * .6f;
        event.setRoll(event.getRoll() + (float) Math.sin(t * .37) * lean);
        if (strength <= .01f || hushNow()) {
            return;
        }
        event.setYaw(event.getYaw() + (float) (Math.sin(t * 31) + Math.sin(t * 17.3)) * .35f * strength);
        event.setPitch(event.getPitch() + (float) (Math.sin(t * 37) + Math.sin(t * 13.7)) * .35f * strength);
        event.setRoll(event.getRoll() + (float) Math.sin(t * 23) * .45f * strength);
    }

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        float h = haze();
        if (h <= .005f || event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        event.setFarPlaneDistance(Mth.lerp(h * .82f, event.getFarPlaneDistance(), 34));
        event.setNearPlaneDistance(Mth.lerp(h * .8f, event.getNearPlaneDistance(), 0));
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float ashes = Math.max(ash(), white() * .5f);
        float r = Math.min(.8f, red() * .85f + haze() * .2f);
        if (r <= .005f && ashes <= .005f) {
            return;
        }
        boolean green = state.style() == Incursion.GREEN;
        float day = IncursionSky.day();
        float k = (.35f + .65f * day) * (1 - .4f * groundShadow() * smooth(.9f, .98f, approach()));
        if (ashes > r) {
            float g = (.38f + .12f * day);
            event.setRed(Mth.lerp(ashes, event.getRed(), g * 1.05f));
            event.setGreen(Mth.lerp(ashes, event.getGreen(), g));
            event.setBlue(Mth.lerp(ashes, event.getBlue(), g * .95f));
            return;
        }
        event.setRed(Mth.lerp(r, event.getRed(), (green ? .12f : .46f) * k));
        event.setGreen(Mth.lerp(r, event.getGreen(), (green ? .3f : .2f) * k));
        event.setBlue(Mth.lerp(r, event.getBlue(), (green ? .18f : .15f) * k));
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            IncursionSky.renderSky(event);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            IncursionSky.renderNear(event);
            ImpactFx.render(event);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            IncursionSky.renderTears(event);
        }
    }

    // ---------------------------------------------------------------- the picture

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerBelowAll(IncursionMod.id("incursion_grade"), IncursionClient::gradeLayer);
        event.registerAboveAll(IncursionMod.id("incursion_frame"), IncursionClient::frameLayer);
    }

    private static void gradeLayer(GuiGraphics g, DeltaTracker delta) {
        float amount = grading();
        if (amount < .005f || gradeFailed) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        try {
            if (grade == null) {
                grade = new PostChain(mc.getTextureManager(), mc.getResourceManager(), mc.getMainRenderTarget(),
                        IncursionMod.id("shaders/post/incursion_grade.json"));
                gradeW = gradeH = -1;
            }
            if (w != gradeW || h != gradeH) {
                grade.resize(w, h);
                gradeW = w;
                gradeH = h;
            }
            g.flush();
            float a = approach(), r = rush(), ashes = ash(), wt = white();
            boolean green = state.style() == Incursion.GREEN;
            float slow = r * (hushNow() ? 1 : r);
            // The other world's warm light over everything as it fills the sky
            float glow = smooth(.4f, 1, a) * shown();
            grade.setUniform("Amount", amount);
            grade.setUniform("Time", (float) (now() / 20.0 % 1000));
            grade.setUniform("Contrast", Mth.lerp(ashes, 1.04f + .14f * a + .1f * r, .94f));
            grade.setUniform("Saturation", Mth.lerp(ashes, .86f - .2f * a - .35f * slow, .42f));
            grade.setUniform("Teal", Mth.lerp(ashes, .45f + .25f * a, .3f));
            grade.setUniform("Warm", Mth.lerp(ashes, .45f + .45f * a + .3f * r, .1f));
            grade.setUniform("TintR", ashes > .5f ? .95f : green ? .82f : 1.0f);
            grade.setUniform("TintG", ashes > .5f ? .96f : green ? 1.0f : Mth.lerp(glow, .82f, .74f));
            grade.setUniform("TintB", ashes > .5f ? 1.0f : green ? .84f : Mth.lerp(glow, .72f, .6f));
            grade.setUniform("Glow", .5f + .7f * a + r + wt);
            grade.setUniform("Aberration", quake * 1.4f + r * 2.2f + wt * 2 + a * a * a * a * .8f + blur() * 1.5f);
            grade.setUniform("Vignette", .3f + .3f * a + .45f * slow + .2f * ashes + .3f * blur());
            grade.setUniform("Grain", .028f + .02f * a + .03f * ashes);
            float eclipse = IncursionSky.eclipse();
            float under = groundShadow() * smooth(.9f, .98f, a);
            grade.setUniform("Exposure", hushNow() ? .55f
                    : (1 - .14f * a * (1 - r)) * (1 - .4f * eclipse) * (1 - .25f * under) + lightning * .55f - .1f * ashes);
            // The white is laid over by the frame (the picture under it must stay whole while it breaks into shards)
            grade.setUniform("Flash", 0f);
            grade.setUniform("Blur", blur());
            grade.process(delta.getGameTimeDeltaPartialTick(false));
        } catch (Exception e) {
            gradeFailed = true;
            IncursionMod.LOGGER.warn("The incursion's film grade could not be used; the game goes on without it", e);
            if (grade != null) {
                grade.close();
                grade = null;
            }
        }
        mc.getMainRenderTarget().bindWrite(false);
    }

    /** Whether the film's grade has worked (for the smoke test). */
    public static boolean gradeWorking() {
        return grade != null && !gradeFailed;
    }

    /** Whether the film has given back everything it took (the sounds' loudness), for the smoke test. */
    public static boolean released() {
        return !muffled;
    }

    private static void frameLayer(GuiGraphics g, DeltaTracker delta) {
        if (!here()) {
            return;
        }
        int w = g.guiWidth(), h = g.guiHeight();
        if (!struck()) {
            IncursionSky.flare(g, w, h);
            titles(g, w, h);
        }
        // The screen cracking, the instant before the strike
        double toStrike = state.impact() > 0 ? state.impact() + Incursion.STRIKE - now() : -1;
        if (toStrike > 0 && toStrike <= 10) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, smooth(10, 7, (float) toStrike));
            g.blit(CRACK, 0, 0, 0, 0, w, h, w, h);
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
        double s = sinceStrike();
        // The picture the screen breaks into: the last one before the strike (or, joined late, the first after it)
        if (toStrike > 0 && toStrike <= 2 || s >= 0 && s < 50 && brokenFor != state.impact()) {
            g.flush();
            try {
                broken = IncursionSky.copyPicture(Minecraft.getInstance(), broken);
                shards = shards(w, h);
            } catch (RuntimeException e) {
                IncursionMod.LOGGER.warn("The incursion's screen could not break into shards", e);
                broken = null;
            }
            brokenFor = state.impact();
        }
        float wt = white();
        if (wt > .002f) {
            g.fill(0, 0, w, h, (int) (255 * wt) << 24 | 0xFFF8F2);
        }
        if (s >= 0 && s < 50 && broken != null && brokenFor == state.impact()) {
            fallingShards(g, w, h, (float) s / 20f);
        }
        if (s >= 0) {
            words(g, w, h);
        }
        Cinema.bars(g, w, h, bars());
    }

    // ---------------------------------------------------------------- the screen in shards

    /**
     * The screen's shards: rings round the point it breaks from, cut into wedges, each cell split in two, their corners
     * shared and jittered so they fit: (x, y) three times, then the shard's middle, its push, its turn.
     */
    private static List<float[]> shards(int w, int h) {
        Random r = new Random(state.impact());
        float cx = w * BREAK_X, cy = h * BREAK_Y;
        float diag = Mth.sqrt(w * w + h * h);
        float[] rings = {0, .04f, .1f, .19f, .31f, .47f, .68f, 1f};
        int spokes = 18;
        float[][] px = new float[rings.length][spokes], py = new float[rings.length][spokes];
        for (int k = 0; k < rings.length; k++) {
            for (int j = 0; j < spokes; j++) {
                float ang = Mth.TWO_PI * (j + (k == 0 ? 0 : (r.nextFloat() - .5f) * .5f)) / spokes;
                float rad = rings[k] * diag * (k == 0 ? 0 : .85f + r.nextFloat() * .3f);
                px[k][j] = cx + Mth.cos(ang) * rad;
                py[k][j] = cy + Mth.sin(ang) * rad;
            }
        }
        List<float[]> out = new ArrayList<>();
        for (int k = 0; k < rings.length - 1; k++) {
            for (int j = 0; j < spokes; j++) {
                int j2 = (j + 1) % spokes;
                float[][] tris = k == 0
                        ? new float[][] {{px[0][0], py[0][0], px[1][j], py[1][j], px[1][j2], py[1][j2]}}
                        : r.nextBoolean()
                        ? new float[][] {{px[k][j], py[k][j], px[k + 1][j], py[k + 1][j], px[k + 1][j2], py[k + 1][j2]},
                                {px[k][j], py[k][j], px[k + 1][j2], py[k + 1][j2], px[k][j2], py[k][j2]}}
                        : new float[][] {{px[k][j], py[k][j], px[k + 1][j], py[k + 1][j], px[k][j2], py[k][j2]},
                                {px[k + 1][j], py[k + 1][j], px[k + 1][j2], py[k + 1][j2], px[k][j2], py[k][j2]}};
                for (float[] t : tris) {
                    float mx = (t[0] + t[2] + t[4]) / 3, my = (t[1] + t[3] + t[5]) / 3;
                    float ox = mx - cx, oy = my - cy, ol = Math.max(1, Mth.sqrt(ox * ox + oy * oy));
                    float push = 30 + r.nextFloat() * 90;
                    out.add(new float[] {t[0], t[1], t[2], t[3], t[4], t[5], mx, my, ox / ol * push, oy / ol * push - 40 - r.nextFloat() * 60,
                            (r.nextFloat() - .5f) * 7, .82f + r.nextFloat() * .18f, r.nextFloat() * .12f});
                }
            }
        }
        return out;
    }

    /** The shards of the broken picture falling away into the white, {@code t} seconds after the strike. */
    private static void fallingShards(GuiGraphics g, int w, int h, float t) {
        if (shards == null) {
            return;
        }
        g.flush();
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, broken.getColorTextureId());
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
        float gravity = h * 2.4f;
        List<float[]> edges = new ArrayList<>();
        for (float[] s : shards) {
            float tt = Math.max(0, t - s[12]);
            float dx = s[8] * tt, dy = s[9] * tt + .5f * gravity * tt * tt;
            float turn = s[10] * tt, c = Mth.cos(turn), sn = Mth.sin(turn);
            float alpha = 1 - smooth(1.4f, 2.4f, t);
            if (alpha <= .01f || s[7] + dy > h * 1.6f) {
                continue;
            }
            float[] pts = new float[6];
            for (int q = 0; q < 3; q++) {
                float x = s[q * 2] - s[6], y = s[q * 2 + 1] - s[7];
                float rx = x * c - y * sn + s[6] + dx, ry = x * sn + y * c + s[7] + dy;
                pts[q * 2] = rx;
                pts[q * 2 + 1] = ry;
                b.addVertex(m, rx, ry, 0).setUv(s[q * 2] / w, 1 - s[q * 2 + 1] / h).setColor(s[11], s[11], s[11] * 1.02f, alpha);
            }
            edges.add(new float[] {pts[0], pts[1], pts[2], pts[3], pts[4], pts[5], alpha});
        }
        MeshData mesh = b.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
        // Their edges catching the light
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder e = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (float[] p : edges) {
            for (int q = 0; q < 3; q++) {
                float x0 = p[q * 2], y0 = p[q * 2 + 1], x1 = p[(q + 1) % 3 * 2], y1 = p[(q + 1) % 3 * 2 + 1];
                float nx = y1 - y0, ny = x0 - x1, nl = Math.max(.001f, Mth.sqrt(nx * nx + ny * ny));
                nx = nx / nl * .5f;
                ny = ny / nl * .5f;
                int a = (int) (200 * p[6]);
                e.addVertex(m, x0 - nx, y0 - ny, 0).setColor(255, 255, 255, a);
                e.addVertex(m, x0 + nx, y0 + ny, 0).setColor(255, 255, 255, a);
                e.addVertex(m, x1 + nx, y1 + ny, 0).setColor(255, 255, 255, a);
                e.addVertex(m, x1 - nx, y1 - ny, 0).setColor(255, 255, 255, a);
            }
        }
        MeshData em = e.build();
        if (em != null) {
            BufferUploader.drawWithShader(em);
        }
        RenderSystem.enableCull();
    }

    // ---------------------------------------------------------------- the film's words

    private static void titles(GuiGraphics g, int w, int h) {
        if (state.impact() > 0 || state.stop() > 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        double t = now();
        // Its title as it is revealed
        double sinceReveal = t - state.reveal();
        if (sinceReveal > 30 && sinceReveal < 190) {
            float f = smooth(30, 60, (float) sinceReveal) * (1 - smooth(150, 190, (float) sinceReveal));
            big(g, font, Component.translatable("incursion.title").getString(), w / 2, h / 2 - 10, 4f, f, 0xF4EEE6);
        }
        // Countdowns at a few moments, then the worlds touching
        double remaining = state.reveal() + state.duration() - t;
        int[] marks = {state.duration() / 2, 6000, 2400, 1200, 600, 200};
        for (int m : marks) {
            if (m <= 0 || m >= state.duration()) {
                continue;
            }
            if (remaining <= m && remaining > m - 110) {
                float f = smooth(0, 15, (float) (m - remaining)) * (1 - smooth(90, 110, (float) (m - remaining)));
                int secs = (int) Math.ceil(Math.max(0, remaining) / 20);
                String clock = String.format("%02d:%02d", secs / 60, secs % 60);
                big(g, font, Component.translatable("incursion.contact", clock).getString(), w / 2, h / 2 + 30, 2.2f, f, 0xFFDDCC);
                break;
            }
        }
        if (remaining <= 0 && remaining > -140) {
            float f = smooth(0, 20, (float) -remaining) * (1 - smooth(110, 140, (float) -remaining));
            big(g, font, Component.translatable("incursion.touch").getString(), w / 2, h / 2 + 30, 2.6f, f, 0xFFE6D6);
        }
    }

    /** The end's words, typed in the white a letter at a time, each sentence on its own line, fading as one wakes up. */
    private static void words(GuiGraphics g, int w, int h) {
        double s = sinceStrike();
        int letters = lettersAt(s);
        float fade = white();
        if (letters <= 0 || fade <= .02f) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        String text = ending();
        String shown = text.substring(0, Math.min(letters, text.length()));
        String[] lines = shown.split("\\|", -1);
        String[] all = text.split("\\|", -1);
        int widest = 1;
        for (String l : all) {
            widest = Math.max(widest, font.width(l.trim()));
        }
        float scale = Math.min(2.2f, w * .82f / widest);
        int a = (int) (255 * Mth.clamp(fade, 0, 1));
        float lineH = 13 * scale;
        float top = h / 2f - all.length * lineH / 2f;
        boolean writing = letters < text.length();
        boolean cursorOn = (System.currentTimeMillis() / 450) % 2 == 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            float full = font.width(all[i].trim()) * scale;
            g.pose().pushPose();
            g.pose().translate(w / 2f - full / 2f, top + i * lineH, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, line, 0, 0, a << 24 | 0x2A2622, false);
            if (i == lines.length - 1 && (writing || cursorOn)) {
                g.drawString(font, "_", font.width(line), 0, a << 24 | 0x2A2622, false);
            }
            g.pose().popPose();
        }
    }

    /** Words drawn large and spaced like a film's title, centred at x, y. */
    private static void big(GuiGraphics g, Font font, String text, int x, int y, float scale, float fade, int rgb) {
        int a = (int) (255 * Mth.clamp(fade, 0, 1));
        if (a <= 4) {
            return;
        }
        StringBuilder spaced = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            spaced.append(text.charAt(i));
            if (i < text.length() - 1 && text.charAt(i) != ' ') {
                spaced.append(' ');
            }
        }
        String s = spaced.toString();
        int tw = font.width(s);
        // Never wider than the screen
        scale = Math.min(scale, g.guiWidth() * .9f / Math.max(1, tw));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, -tw / 2 + 1, 1, (int) (a * .6f) << 24, false);
        g.drawString(font, s, -tw / 2, 0, a << 24 | rgb, false);
        g.pose().popPose();
    }
}
