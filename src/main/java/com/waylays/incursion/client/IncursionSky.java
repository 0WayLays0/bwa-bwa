package com.waylays.incursion.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.waylays.incursion.IncursionMod;
import com.waylays.incursion.Incursion;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * An incursion's sky, drawn after the game's own sky and before the world (hills and houses stand in front of it), in
 * depth order:
 * <ul>
 * <li>before it shows, the omens: stars by day, our sun faltering;</li>
 * <li>our sky gone wrong (dark storm grey above, red or green towards the horizon, burning round the other world);</li>
 * <li>the other world (or two): an Earth seen from space, lit as a film lights it (most of its face in the light, a
 * crescent of night where its cities shine), its clouds turning on their own, its crust splitting into rifts of lava
 * and its cities burning as it comes, its air glowing round its edge and burning where it meets ours, its air and its
 * seas torn off it in long wisps;</li>
 * <li>over it our storm (three layers drifting, lit from inside by the bolts), shafts of its light, bolts between the
 * worlds and down to our horizon, burning debris streaking down, the impact's shock wave;</li>
 * <li>after it, the ashen sky and a pale sun.</li>
 * </ul>
 * The tears are drawn last of all (only where the sky shows), each showing our own world upside down. In the world
 * itself: embers drifting, the meteors' trails (tongues of fire, black smoke left in the sky), the other world's shadow
 * coming over the ground, ashes falling. Also the screen's lens flare towards the other world, with a film lens's streak.
 */
final class IncursionSky {
    private static final ResourceLocation DAY = tex("world_day"), DAY_FAR = tex("world_day_far"), NIGHT = tex("world_night"),
            NIGHT_FAR = tex("world_night_far"), CLOUDS = tex("world_clouds"), CLOUDS_FAR = tex("world_clouds_far"), STORM = tex("storm"),
            STORM_RIM = tex("storm_rim"), HALO = tex("halo"), FLARE = tex("flare"), GLOW = tex("glow"), SHOCK = tex("shock"),
            LAVA = tex("world_lava"), FIRES = tex("world_fires"), OTHER = tex("other_sky"), STREAMER = tex("streamer"), DETAIL = tex("world_detail"),
            FLAME = tex("flame_trail"), SMOKE = tex("smoke_trail"), ASH = tex("ash");
    /** How far off the other worlds are drawn (within the nearest the game ever draws its far plane), and our sky's layers. */
    private static final float DIST = 90, DOME = 60, STORM_R = 46, NEAR = 43;
    /** The largest a world grows (its angular radius, degrees): the whole sky, down to the horizon all round. */
    private static final float BIGGEST = 89;
    /** How far it has come as each tear in our sky opens (the crack heard as it does). */
    static final float[] TEARS_AT = {.74f, .8f, .86f, .91f, .95f, .985f};
    private static final int TEAR_SEG = 28;
    private static final int PASS_DAY = 0, PASS_NIGHT = 1, PASS_CLOUDS = 2, PASS_LAVA = 3, PASS_FIRE = 4, PASS_DETAIL = 5;

    private static boolean filtered;
    private static final List<Tear> TEARS = new ArrayList<>();
    private static long tearsFor = Long.MIN_VALUE;
    /** Bolts and burning debris now in the sky. */
    private static final List<Bolt> BOLTS = new ArrayList<>();
    private static final List<Meteor> METEORS = new ArrayList<>();
    /** Where the nearest other world is on the screen (-1 to 1 each way), and how brightly to flare there. */
    private static float flareX, flareY, flareAmount;
    /** The stars that show by day before it comes: x, y, z, brightness. */
    private static final float[] STARS = stars();

    private IncursionSky() {}

    private static ResourceLocation tex(String name) {
        return IncursionMod.id("textures/environment/incursion/" + name + ".png");
    }

    static void reset(Incursion.State s) {
        BOLTS.clear();
        METEORS.clear();
        tearsFor = Long.MIN_VALUE;
    }

    private static float[] stars() {
        Random r = new Random(4242);
        int n = 760;
        float[] s = new float[n * 4];
        for (int i = 0; i < n; i++) {
            float y = r.nextFloat() * 1.06f - .06f, ph = r.nextFloat() * Mth.TWO_PI, rad = Mth.sqrt(Math.max(0, 1 - y * y));
            float v = r.nextFloat();
            s[i * 4] = rad * Mth.cos(ph);
            s[i * 4 + 1] = y;
            s[i * 4 + 2] = rad * Mth.sin(ph);
            s[i * 4 + 3] = .2f + .8f * v * v * v;
        }
        return s;
    }

    // ---------------------------------------------------------------- where things are

    private static float rgbR(int c) {
        return (c >> 16 & 255) / 255f;
    }

    private static float rgbG(int c) {
        return (c >> 8 & 255) / 255f;
    }

    private static float rgbB(int c) {
        return (c & 255) / 255f;
    }

    static Vector3f dirOf(float yawDeg, float elevationDeg) {
        float yaw = (float) Math.toRadians(yawDeg), el = (float) Math.toRadians(elevationDeg);
        return new Vector3f(-Mth.sin(yaw) * Mth.cos(el), Mth.sin(el), Mth.cos(yaw) * Mth.cos(el));
    }

    /** Two directions square to {@code d} and to each other: across (level) and up. */
    private static Vector3f[] basis(Vector3f d) {
        Vector3f right = new Vector3f(d).cross(0, 1, 0);
        if (right.lengthSquared() < 1e-4f) {
            right.set(1, 0, 0);
        }
        right.normalize();
        Vector3f up = new Vector3f(right).cross(d).normalize();
        return new Vector3f[] {right, up};
    }

    /** The direction {@code beta} radians from {@code d}, turned {@code psi} round it (0 across, half pi up). */
    private static Vector3f around(Vector3f d, Vector3f right, Vector3f up, float beta, float psi) {
        float sb = Mth.sin(beta);
        return new Vector3f(d).mul(Mth.cos(beta)).add(right.x * Mth.cos(psi) * sb + up.x * Mth.sin(psi) * sb,
                right.y * Mth.cos(psi) * sb + up.y * Mth.sin(psi) * sb, right.z * Mth.cos(psi) * sb + up.z * Mth.sin(psi) * sb).normalize();
    }

    /** The other worlds' directions (one, or two side by side), drawing together into one at the impact. */
    static Vector3f[] directions() {
        Incursion.State s = IncursionClient.current();
        if (s.worlds() < 2) {
            return new Vector3f[] {dirOf(s.yaw(), 32)};
        }
        float r = IncursionClient.rush();
        return new Vector3f[] {dirOf(s.yaw() - 30 * (1 - r * .8f), 34 + 10 * r), dirOf(s.yaw() + 28 * (1 - r * .8f), 23 + 18 * r)};
    }

    /**
     * The angular radius (degrees) of world {@code k}, as a planet coming at ours would look from the ground: already
     * enormous as it appears (thirty-six degrees across: a good quarter of what one sees), growing faster and faster
     * (its distance falling) until it fills the whole sky from horizon to horizon well before the end, then rushing in
     * at the impact.
     */
    static float size(int k) {
        Incursion.State s = IncursionClient.current();
        float a = IncursionClient.approach() * (k == 1 ? .97f : 1);
        float deg = (float) Math.toDegrees(Math.atan(Math.tan(Math.toRadians(18)) / (1 - .99 * a)));
        if (s.worlds() > 1) {
            deg *= .62f;
        }
        float r = IncursionClient.rush();
        deg = r > 0 ? Mth.lerp(r * r, deg, s.worlds() > 1 ? 82 : BIGGEST) : deg;
        return Math.min(deg, BIGGEST);
    }

    /** 0 to 1: how much of our sun the other world hides (the day darkening under it). */
    static float eclipse() {
        if (!IncursionClient.here() || IncursionClient.struck()) {
            return 0;
        }
        Vector3f sun = sun();
        Vector3f[] dirs = directions();
        float hidden = 0;
        for (int k = 0; k < dirs.length; k++) {
            float apart = (float) Math.toDegrees(Math.acos(Mth.clamp(sun.dot(dirs[k]), -1, 1)));
            hidden = Math.max(hidden, IncursionClient.smooth(size(k) + 4, size(k) - 4, apart));
        }
        return hidden * IncursionClient.shown() * IncursionClient.smooth(-.1f, .2f, sun.y);
    }

    /** Our sun, exactly where the game draws it. */
    static Vector3f sun() {
        Minecraft mc = Minecraft.getInstance();
        float th = mc.level == null ? 0 : mc.level.getTimeOfDay(mc.getTimer().getGameTimeDeltaPartialTick(false)) * Mth.TWO_PI;
        return new Vector3f(-Mth.sin(th), Mth.cos(th), 0);
    }

    /** 0 at night, 1 in the day. */
    static float day() {
        return IncursionClient.smooth(-.15f, .25f, sun().y);
    }

    /**
     * The light a film would put on world {@code dir}: from beside us and a little above, so that most of the face
     * turned to us is lit, with a crescent of night (its cities shining) down one side; whatever our own hour.
     */
    private static Vector3f keyLight(Vector3f dir) {
        Vector3f right = basis(dir)[0];
        return new Vector3f(dir).mul(-.6f).add(right.mul(.75f)).add(0, .25f, 0).normalize();
    }

    // ---------------------------------------------------------------- the sky

    static void renderSky(RenderLevelStageEvent event) {
        if (!IncursionClient.here()) {
            return;
        }
        float shown = IncursionClient.shown(), red = IncursionClient.red(), storm = IncursionClient.storm(), torn = IncursionClient.torn();
        float omens = IncursionClient.prelude() * IncursionClient.stopping() * (1 - shown), ash = IncursionClient.ash();
        boolean struck = IncursionClient.struck();
        if (shown <= 0 && red <= 0 && storm <= 0 && omens <= 0 && !struck && BOLTS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!filtered) {
            // Smooth, not pixelated: a world's map seen from space
            for (ResourceLocation r : new ResourceLocation[] {DAY, DAY_FAR, NIGHT, NIGHT_FAR, CLOUDS, CLOUDS_FAR, STORM, STORM_RIM, HALO, FLARE, GLOW,
                    SHOCK, LAVA, FIRES, OTHER, STREAMER, DETAIL, FLAME, SMOKE, ASH}) {
                mc.getTextureManager().getTexture(r).setFilter(true, false);
            }
            filtered = true;
        }
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f oldProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            Vector3f[] dirs = directions();
            Vector3f main = dirs[0];
            float day = day();
            Vector3f sun = sun();
            double time = IncursionClient.now() / 20.0;
            if (omens > .005f) {
                omens(omens, day, sun, time);
            }
            if (red > 0) {
                skyDome(main, red, day);
            }
            if (shown > 0) {
                // The farther (smaller) first, each with its moon and the rocks torn off it in front of it
                for (int k = dirs.length - 1; k >= 0; k--) {
                    world(dirs[k], size(k), shown, day, time, k);
                    SkyDebris.render(dirs[k], size(k), shown, IncursionClient.approach(), time, keyLight(dirs[k]), IncursionClient.heatColour(), k);
                }
            }
            if (storm > 0) {
                stormLayer(main, storm, day, time);
            }
            if (shown > 0) {
                rays(main, size(0), shown * IncursionClient.smooth(.15f, .7f, IncursionClient.approach()), day, time);
            }
            bolts();
            meteors();
            if (struck) {
                shockwave(main);
                if (ash > .005f) {
                    ashSky(ash, day, sun);
                }
            }
            projectFlare(event, main, shown);
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting);
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void draw(BufferBuilder b) {
        MeshData mesh = b.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void additive() {
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
    }

    /** A point of the unit sphere: row {@code i} of {@code rows} from the top, column {@code j} of {@code cols}. */
    private static void unit(float i, float j, int rows, int cols, float[] out) {
        float th = Mth.PI * i / rows, ph = Mth.TWO_PI * j / cols;
        out[0] = Mth.sin(th) * Mth.cos(ph);
        out[1] = Mth.cos(th);
        out[2] = Mth.sin(th) * Mth.sin(ph);
    }

    /** A square of {@code tex} facing us, {@code half} wide each way, at {@code at}. */
    private static void billboard(BufferBuilder b, Vector3f at, float half, float r, float g, float bl, float a) {
        Vector3f[] ru = basis(new Vector3f(at).normalize());
        Vector3f right = ru[0].mul(half), up = ru[1].mul(half);
        float[][] corners = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
        for (float[] q : corners) {
            b.addVertex(at.x + right.x * q[0] + up.x * q[1], at.y + right.y * q[0] + up.y * q[1], at.z + right.z * q[0] + up.z * q[1])
                    .setUv(q[2], q[3]).setColor(r, g, bl, a);
        }
    }

    // ---------------------------------------------------------------- the omens

    /** Before it shows: stars coming out by day, our sun faltering (going dim and coming back, a red ring round it). */
    private static void omens(float amount, float day, Vector3f sun, double time) {
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float shown = amount * (.35f + .65f * day);
        for (int i = 0; i < STARS.length / 4; i++) {
            float x = STARS[i * 4], y = STARS[i * 4 + 1], z = STARS[i * 4 + 2], v = STARS[i * 4 + 3];
            float twinkle = (float) (.6 + .4 * Math.sin(time * (2 + v * 3) + i * 1.37));
            float a = shown * v * twinkle * IncursionClient.smooth(-.05f, .1f, y);
            if (a < .01f) {
                continue;
            }
            Vector3f at = new Vector3f(x, y, z).mul(NEAR + 10);
            Vector3f[] ru = basis(new Vector3f(x, y, z));
            float s = .07f + .1f * v;
            Vector3f r = ru[0].mul(s), u = ru[1].mul(s);
            b.addVertex(at.x - r.x - u.x, at.y - r.y - u.y, at.z - r.z - u.z).setColor(.92f, .94f, 1f, a);
            b.addVertex(at.x + r.x - u.x, at.y + r.y - u.y, at.z + r.z - u.z).setColor(.92f, .94f, 1f, a);
            b.addVertex(at.x + r.x + u.x, at.y + r.y + u.y, at.z + r.z + u.z).setColor(.92f, .94f, 1f, a);
            b.addVertex(at.x - r.x + u.x, at.y - r.y + u.y, at.z - r.z + u.z).setColor(.92f, .94f, 1f, a);
        }
        draw(b);
        if (sun.y > -.1f) {
            // The sun faltering: a soft shadow over it now and then, a ring of red light round it
            float n = (float) (.5 + .5 * Math.sin(time * 11.3) * Math.sin(time * 4.1 + 1.3) * Math.sin(time * 1.7 + .4));
            float dim = IncursionClient.smooth(.35f, .8f, n) * amount;
            Vector3f at = new Vector3f(sun).mul(NEAR + 12);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, GLOW);
            RenderSystem.defaultBlendFunc();
            BufferBuilder d = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            billboard(d, at, 9, 0, 0, 0, dim * .9f);
            draw(d);
            additive();
            int hc = IncursionClient.heatColour();
            BufferBuilder g = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            billboard(g, at, 16, rgbR(hc), rgbG(hc), rgbB(hc), amount * (.18f + .2f * (1 - n)));
            draw(g);
        }
        RenderSystem.defaultBlendFunc();
    }

    /** Our sky gone wrong: dark above, red (or green) towards the horizon, burning round the other world. */
    private static void skyDome(Vector3f main, float red, float day) {
        boolean green = IncursionClient.current().style() == Incursion.GREEN;
        float zr = Mth.lerp(day, .02f, .15f), zg = Mth.lerp(day, .025f, .17f), zb = Mth.lerp(day, .04f, .21f);
        float hr = green ? Mth.lerp(day, .04f, .16f) : Mth.lerp(day, .28f, .6f);
        float hg = green ? Mth.lerp(day, .16f, .43f) : Mth.lerp(day, .07f, .23f);
        float hb = green ? Mth.lerp(day, .1f, .27f) : Mth.lerp(day, .05f, .13f);
        int heat = IncursionClient.heatColour();
        float a = IncursionClient.approach();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float[] n = new float[3];
        int rows = 16, cols = 48;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                for (int[] k : new int[][] {{0, 0}, {0, 1}, {1, 1}, {1, 0}}) {
                    unit(i + k[0], j + k[1], rows, cols, n);
                    float up = IncursionClient.smooth(-.05f, .75f, n[1]);
                    float toward = Math.max(0, n[0] * main.x + n[1] * main.y + n[2] * main.z);
                    float burn = (toward * toward * toward * toward * toward * toward * 1.1f + toward * toward * .25f) * (.45f + .55f * a);
                    float r = Mth.lerp(up, hr, zr) + rgbR(heat) * burn, g = Mth.lerp(up, hg, zg) + rgbG(heat) * burn,
                            bl = Mth.lerp(up, hb, zb) + rgbB(heat) * burn;
                    if (n[1] < -.02f) {
                        float below = IncursionClient.smooth(-.02f, -.3f, n[1]);
                        r = Mth.lerp(below, r, .02f);
                        g = Mth.lerp(below, g, .02f);
                        bl = Mth.lerp(below, bl, .025f);
                    }
                    b.addVertex(n[0] * DOME, n[1] * DOME, n[2] * DOME).setColor(Math.min(1, r), Math.min(1, g), Math.min(1, bl), Math.min(.94f, red * .94f));
                }
            }
        }
        draw(b);
    }

    // ---------------------------------------------------------------- the other world

    /** Its disc's grid: rings out from its middle to its edge (closer together at the edge), spokes round it. */
    private static final int RINGS = 44, SPOKES = 112;
    /**
     * The largest (degrees) its surface is shown at: past it, the disc still grows over the sky, but what is on it
     * grows no more (seen from that close, a map would be a few blurred texels across the whole sky).
     */
    private static final float SHOWN_AT_MOST = 70;

    /**
     * An other world: an Earth seen from space, {@code deg} degrees in radius, in the film's light: its cities at
     * night, its clouds turning on their own, the relief of its ground as it fills the sky, its crust splitting and its
     * cities burning as it comes, its air round its edge (blue, burning where it meets ours as it comes near), its air
     * and its seas torn off it. Drawn as a disc of directions (nothing in it is nearer or farther: it is all sky), each
     * point of it given the place on the world a ray from the eye meets.
     */
    private static void world(Vector3f dir, float deg, float alpha, float day, double time, int k) {
        float heat = IncursionClient.heat(), a = IncursionClient.approach(), rush = IncursionClient.rush();
        int hc = IncursionClient.heatColour();
        Vector3f light = keyLight(dir);
        Vector3f[] ru = basis(dir);
        float ang = (float) Math.toRadians(Math.min(deg, 89.5f));
        float shownAng = (float) Math.toRadians(Math.min(deg, SHOWN_AT_MOST));
        float radius = Mth.sin(shownAng);
        float spin = (float) (time * .0035 + k * 2.1), cloudSpin = (float) (time * .0058 + k * 1.3 + .4);
        float tilt = .41f, ct = Mth.cos(tilt), st = Mth.sin(tilt);
        if (deg < 55) {
            // Its halo while its edge is up in the sky
            float r = DIST * Mth.sin(ang);
            float outline = r / Mth.sqrt(Math.max(.02f, 1 - Mth.sin(ang) * Mth.sin(ang)));
            halo(new Vector3f(dir).mul(DIST), Math.min(outline * 1.6f, DIST * 2.2f), alpha * IncursionClient.smooth(55, 35, deg), heat, hc);
        }
        int w = SPOKES + 1, n = (RINGS + 1) * w;
        float[] px = new float[n], py = new float[n], pz = new float[n], lit = new float[n], u = new float[n], uc = new float[n], v = new float[n];
        float far = DIST * .9f;
        for (int i = 0; i <= RINGS; i++) {
            float f = i / (float) RINGS;
            float seen = ang * (1 - (1 - f) * (1 - f)) * .9995f;
            float shown = seen * shownAng / ang;
            float sa = Mth.sin(shown), ca = Mth.cos(shown);
            // Where the ray meets it (a world of that radius, its middle a unit away)
            float t = ca - Mth.sqrt(Math.max(0, radius * radius - sa * sa));
            for (int j = 0; j <= SPOKES; j++) {
                float psi = Mth.TWO_PI * j / SPOKES;
                float cp = Mth.cos(psi), sp = Mth.sin(psi);
                float ox = ru[0].x * cp + ru[1].x * sp, oy = ru[0].y * cp + ru[1].y * sp, oz = ru[0].z * cp + ru[1].z * sp;
                float ss = Mth.sin(seen), cs = Mth.cos(seen);
                int o = i * w + j;
                px[o] = (dir.x * cs + ox * ss) * far;
                py[o] = (dir.y * cs + oy * ss) * far;
                pz[o] = (dir.z * cs + oz * ss) * far;
                float rx = dir.x * ca + ox * sa, ry = dir.y * ca + oy * sa, rz = dir.z * ca + oz * sa;
                float nx = (rx * t - dir.x) / radius, ny = (ry * t - dir.y) / radius, nz = (rz * t - dir.z) / radius;
                float nl = Mth.sqrt(nx * nx + ny * ny + nz * nz);
                nx /= nl;
                ny /= nl;
                nz /= nl;
                lit[o] = nx * light.x + ny * light.y + nz * light.z;
                // Its own frame (untilted), then its map
                float u1 = ny * ct + nz * st, u2 = -ny * st + nz * ct;
                float phi = (float) Math.atan2(u2, nx) / Mth.TWO_PI;
                v[o] = (float) Math.acos(Mth.clamp(u1, -1, 1)) / Mth.PI;
                u[o] = phi - spin;
                uc[o] = phi - cloudSpin;
            }
        }
        float dim = .78f + .22f * day;
        float fires = IncursionClient.smooth(.3f, .75f, a);
        float lava = Math.min(1, IncursionClient.smooth(.5f, .92f, a) + rush);
        float close = IncursionClient.smooth(30, 75, deg);
        boolean small = deg < 6;
        Grid grid = new Grid(px, py, pz, lit, u, uc, v, w);
        RenderSystem.defaultBlendFunc();
        grid.pass(small ? DAY_FAR : DAY, PASS_DAY, alpha, dim, fires, time, 1, false);
        if (close > .01f) {
            // The relief of its ground, as it fills the sky (two scales): shadows laid over its map
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            grid.pass(DETAIL, PASS_DETAIL, alpha * close * .55f, dim, fires, time, 36, false);
            grid.pass(DETAIL, PASS_DETAIL, alpha * close * .4f, dim, fires, time, 150, false);
        }
        additive();
        grid.pass(small ? NIGHT_FAR : NIGHT, PASS_NIGHT, alpha, dim, fires, time, 1, false);
        RenderSystem.defaultBlendFunc();
        grid.pass(small ? CLOUDS_FAR : CLOUDS, PASS_CLOUDS, alpha * (.95f - .35f * heat), dim, fires, time, 1, true);
        additive();
        if (fires > .01f) {
            grid.pass(FIRES, PASS_FIRE, alpha * fires, dim, fires, time, 1, false);
        }
        if (lava > .01f) {
            grid.pass(LAVA, PASS_LAVA, alpha * lava, dim, fires, time, 1, false);
        }
        limb(dir, ru, ang, light, alpha, heat, hc, time);
        streamers(dir, deg, alpha, time, k, hc, heat);
        RenderSystem.defaultBlendFunc();
    }

    /** The disc's points worked out once, drawn in each pass. */
    private record Grid(float[] px, float[] py, float[] pz, float[] lit, float[] u, float[] uc, float[] v, int w) {
        /**
         * One pass over the disc, {@code texture} wrapped on the world ({@code repeat} times round it): its day side, the
         * night lights (only on its dark side), the clouds (their own turning), the burning cities, the rifts of lava,
         * the relief of its ground.
         */
        void pass(ResourceLocation texture, int pass, float alpha, float dim, float fires, double time, float repeat, boolean clouds) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, texture);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            float[] uu = clouds ? uc : u;
            float pulse = (float) time * 2.1f;
            int[] corner = new int[4];
            float[] cu = new float[4];
            for (int i = 0; i < RINGS; i++) {
                for (int j = 0; j < SPOKES; j++) {
                    corner[0] = i * w + j;
                    corner[1] = i * w + j + 1;
                    corner[2] = (i + 1) * w + j + 1;
                    corner[3] = (i + 1) * w + j;
                    // Across the map's seam, the corners kept on the same side
                    float ref = uu[corner[0]];
                    for (int q = 0; q < 4; q++) {
                        float x = uu[corner[q]];
                        while (x - ref > .5f) {
                            x -= 1;
                        }
                        while (x - ref < -.5f) {
                            x += 1;
                        }
                        cu[q] = x;
                    }
                    for (int q = 0; q < 4; q++) {
                        int o = corner[q];
                        float l = lit[o];
                        float dark = IncursionClient.smooth(.12f, -.18f, l);
                        float r, g, bl, a = alpha;
                        switch (pass) {
                            case PASS_NIGHT -> r = g = bl = dark * 1.15f * (1 - .4f * fires);
                            case PASS_LAVA -> {
                                r = g = bl = 1;
                                a = alpha * (.72f + .28f * Mth.sin(pulse + cu[q] * 40 + v[o] * 25)) * (.8f + .2f * dark);
                            }
                            case PASS_FIRE -> {
                                r = g = bl = 1;
                                a = alpha * (.5f + .5f * dark) * (.75f + .25f * Mth.sin(pulse * 3.3f + cu[q] * 300 + v[o] * 211));
                            }
                            case PASS_DETAIL -> {
                                r = g = bl = 0;
                                a = alpha * (.35f + .65f * Math.max(0, l));
                            }
                            default -> {
                                float lv = .03f + .97f * Math.max(0, l);
                                // A warm edge to the day where it turns to night
                                float dusk = IncursionClient.smooth(.25f, 0, Math.abs(l)) * .25f;
                                r = (lv + dusk) * dim;
                                g = (lv + dusk * .45f) * dim;
                                bl = lv * (pass == PASS_CLOUDS ? 1 : .96f) * dim;
                                if (pass == PASS_CLOUDS) {
                                    r = Math.max(r, .05f);
                                }
                            }
                        }
                        b.addVertex(px[o], py[o], pz[o]).setUv(cu[q] * repeat, v[o] * repeat * .5f)
                                .setColor(Math.min(1, r), Math.min(1, g), Math.min(1, bl), Math.min(1, a));
                    }
                }
            }
            draw(b);
        }
    }

    private static void halo(Vector3f c, float size, float alpha, float heat, int hc) {
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, HALO);
        additive();
        float r = Mth.lerp(heat, .45f, rgbR(hc)), g = Mth.lerp(heat, .7f, rgbG(hc)), bl = Mth.lerp(heat, 1f, rgbB(hc));
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        billboard(b, c, size, r, g, bl, alpha * (.55f + .45f * heat));
        draw(b);
    }

    /**
     * Its air round its edge: a band of light inside its edge and a glow beyond it, brightest on its lit side, burning
     * (flickering) as it meets ours.
     */
    private static void limb(Vector3f dir, Vector3f[] ru, float ang, Vector3f light, float alpha, float heat, int hc, double time) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float flick = (float) (.85 + .15 * Math.sin(time * 9.0) * Math.sin(time * 3.3));
        float inner = ang * .955f, edge = ang, outer = Math.min(Mth.PI * .98f, ang + (float) Math.toRadians(2.5 + Math.toDegrees(ang) * .07));
        float[][] bands = {{inner, 0, edge, 1}, {edge, 1, outer, 0}};
        int segs = 128;
        float far = DIST * .9f;
        for (float[] band : bands) {
            for (int j = 0; j < segs; j++) {
                for (int q = 0; q < 4; q++) {
                    float psi = Mth.TWO_PI * (j + (q == 1 || q == 2 ? 1 : 0)) / segs;
                    boolean outside = q >= 2;
                    float beta = outside ? band[2] : band[0], strength = outside ? band[3] : band[1];
                    Vector3f d = around(dir, ru[0], ru[1], beta, psi);
                    float cp = Mth.cos(psi), sp = Mth.sin(psi);
                    float ox = ru[0].x * cp + ru[1].x * sp, oy = ru[0].y * cp + ru[1].y * sp, oz = ru[0].z * cp + ru[1].z * sp;
                    float lit = Math.max(0, ox * light.x + oy * light.y + oz * light.z - .35f * (dir.x * light.x + dir.y * light.y + dir.z * light.z));
                    float blue = strength * (.25f + .75f * Math.min(1, lit * 1.4f)) * (1 - heat * .7f);
                    float burn = strength * heat * flick * 1.3f;
                    float r = .35f * blue + rgbR(hc) * burn, g = .6f * blue + rgbG(hc) * burn, bl = blue + rgbB(hc) * burn;
                    b.addVertex(d.x * far, d.y * far, d.z * far).setColor(Math.min(1, r), Math.min(1, g), Math.min(1, bl), alpha);
                }
            }
        }
        draw(b);
    }

    /** Its air (burning) and its seas (white spray) torn off its edge by our world, streaming out in long wisps. */
    private static void streamers(Vector3f dir, float deg, float alpha, double time, int k, int hc, float heat) {
        float amount = Math.min(1, IncursionClient.smooth(.55f, .9f, IncursionClient.approach()) + IncursionClient.rush() * .5f) * alpha;
        if (amount <= .01f || deg > 80) {
            return;
        }
        Vector3f[] ru = basis(dir);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, STREAMER);
        additive();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float edge = (float) Math.toRadians(deg);
        Random r = new Random(77 + k);
        int n = 30, seg = 10;
        float airR = Mth.lerp(heat, .55f, rgbR(hc)), airG = Mth.lerp(heat, .75f, rgbG(hc) * .8f + .15f), airB = Mth.lerp(heat, 1f, rgbB(hc) * .7f);
        for (int i = 0; i < n; i++) {
            float psi = Mth.TWO_PI * (i + r.nextFloat() * .7f) / n;
            boolean sea = r.nextFloat() < .4f;
            float len = (float) Math.toRadians(deg * (.22f + .5f * r.nextFloat())) * (.35f + .65f * amount);
            float wid = (float) Math.toRadians(deg * (.035f + .05f * r.nextFloat()));
            float bend = (r.nextFloat() - .5f) * .8f;
            float speed = .05f + .09f * r.nextFloat(), phase = r.nextFloat();
            float scroll = (float) (time * speed + phase);
            float cr = sea ? .78f : airR, cg = sea ? .9f : airG, cb = sea ? 1f : airB;
            float strength = amount * (sea ? .45f : .6f) * (.7f + .3f * Mth.sin((float) time * .6f + i));
            for (int s = 0; s < seg; s++) {
                for (int q = 0; q < 4; q++) {
                    float t = (s + (q == 2 || q == 3 ? 1 : 0)) / (float) seg;
                    float side = q == 1 || q == 2 ? 1 : -1;
                    float beta = edge * .985f + len * t;
                    float sb = Math.max(.05f, Mth.sin(beta));
                    float ps = psi + bend * t * t + side * wid * (1 - .55f * t) / sb;
                    Vector3f d = around(dir, ru[0], ru[1], beta, ps).mul(DIST * .9f);
                    float fade = (1 - t) * Math.min(1, t / .08f + .15f);
                    b.addVertex(d.x, d.y, d.z).setUv(side < 0 ? 0 : 1, t * 1.6f - scroll).setColor(cr, cg, cb, strength * fade);
                }
            }
        }
        draw(b);
        RenderSystem.defaultBlendFunc();
    }

    // ---------------------------------------------------------------- our storm, the light through it

    /**
     * Our storm, over the other worlds, in three layers drifting at their own pace (the nearer faster: depth): dark
     * clouds, thinner towards the other world (it shows through) and thinner as it fills the sky, their edges lit from
     * behind by its light, and lit from inside where bolts run.
     */
    private static void stormLayer(Vector3f main, float storm, float day, double time) {
        boolean green = IncursionClient.current().style() == Incursion.GREEN;
        int hc = IncursionClient.heatColour();
        int rows = 14, cols = 48;
        float[] n = new float[3];
        float bodyR = green ? .06f : .1f, bodyG = green ? .09f : .07f, bodyB = green ? .08f : .075f;
        float dim = .45f + .55f * day;
        float thinOut = IncursionClient.smooth(.6f, 1, IncursionClient.approach());
        // The clouds part round the other world (its face seen through the hole, their edges lit by it); less so once it
        // fills the sky
        float disc = (float) Math.toRadians(size(0)), parted = .9f - .55f * IncursionClient.smooth(.75f, .97f, IncursionClient.approach());
        // Where bolts light the clouds from inside: their middles, and how bright
        List<float[]> lit = new ArrayList<>();
        for (Bolt b : BOLTS) {
            float f = STROBE[Math.min(b.life, STROBE.length - 1)];
            Vector3f m = new Vector3f(b.from).add(b.to).normalize();
            lit.add(new float[] {m.x, m.y, m.z, f, b.from.x, b.from.y, b.from.z});
        }
        float[][] layers = {{STORM_R + 1.5f, .45f, .003f, .5f, .75f}, {STORM_R, .7f, .006f, .42f, 1f}, {STORM_R - 1.5f, 1.05f, .011f, .34f, 1.25f}};
        for (int layer = 0; layer < layers.length; layer++) {
            float rad = layers[layer][0], scale = layers[layer][1], speed = layers[layer][2], dens = layers[layer][3], tone = layers[layer][4];
            float scroll = (float) (time * speed) + layer * .37f;
            for (int pass = 0; pass < 2; pass++) {
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, pass == 0 ? STORM : STORM_RIM);
                if (pass == 0) {
                    RenderSystem.defaultBlendFunc();
                } else {
                    additive();
                }
                BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                for (int i = 0; i < rows; i++) {
                    for (int j = 0; j < cols; j++) {
                        for (int[] q : new int[][] {{0, 0}, {0, 1}, {1, 1}, {1, 0}}) {
                            // From the top of the sky (row 0) to a little under the horizon
                            float th = (i + q[0]) / (float) rows * 1.72f;
                            float ph = Mth.TWO_PI * (j + q[1]) / cols;
                            n[0] = Mth.sin(th) * Mth.cos(ph);
                            n[1] = Mth.cos(th);
                            n[2] = Mth.sin(th) * Mth.sin(ph);
                            float lift = n[1] + .32f;
                            float uu = n[0] / lift * scale + scroll, vv = n[2] / lift * scale + scroll * .37f;
                            float toward = Math.max(0, n[0] * main.x + n[1] * main.y + n[2] * main.z);
                            float t2 = toward * toward;
                            float apart = (float) Math.acos(Mth.clamp(toward, -1, 1));
                            float inDisc = IncursionClient.smooth(disc * .98f, disc * .72f, apart) * parted;
                            float edge = (float) Math.exp(-Math.pow((apart - disc * 1.04f) / (.12f + disc * .25f), 2));
                            float thin = (1 - .8f * t2 * t2 * t2) * (1 - .45f * thinOut * Math.min(1, toward * 2)) * (1 - inDisc);
                            float horizon = IncursionClient.smooth(-.12f, .05f, n[1]);
                            // Lit from inside where a bolt runs
                            float inside = 0;
                            for (float[] l : lit) {
                                float near = n[0] * l[0] + n[1] * l[1] + n[2] * l[2];
                                float start = n[0] * l[4] + n[1] * l[5] + n[2] * l[6];
                                inside = Math.max(inside, (IncursionClient.smooth(.9f, .995f, near) + IncursionClient.smooth(.94f, .998f, start)) * l[3]);
                            }
                            float a, r, g, bl;
                            if (pass == 0) {
                                a = storm * dens * 2 * thin * horizon;
                                r = Math.min(1, bodyR * dim * tone + inside * .5f);
                                g = Math.min(1, bodyG * dim * tone + inside * .45f);
                                bl = Math.min(1, bodyB * dim * tone + inside * .55f);
                            } else {
                                float glow = (.12f + .25f * t2 + .9f * edge + IncursionClient.lightning * .6f + inside * 1.5f) * storm * horizon * (.45f + .15f * layer)
                                        * (1 - inDisc);
                                a = Math.min(1, glow);
                                r = Mth.lerp(Math.min(1, inside), rgbR(hc), .85f);
                                g = Mth.lerp(Math.min(1, inside), rgbG(hc) * .9f + .1f, .85f);
                                bl = Mth.lerp(Math.min(1, inside), rgbB(hc) * .85f + .05f, 1);
                            }
                            b.addVertex(n[0] * rad, n[1] * rad, n[2] * rad).setUv(uu, vv).setColor(r, g, bl, a);
                        }
                    }
                }
                draw(b);
            }
        }
        RenderSystem.defaultBlendFunc();
    }

    /**
     * Shafts of light falling from the other world through the storm: a fan of them, each a wide soft beam with a
     * brighter heart, slowly breathing.
     */
    private static void rays(Vector3f main, float deg, float amount, float day, double time) {
        if (amount <= .01f) {
            return;
        }
        int hc = IncursionClient.heatColour();
        Vector3f[] ru = basis(main);
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float start = (float) Math.toRadians(Math.min(deg * .92f, 75));
        float cr = rgbR(hc) * .55f + .45f, cg = rgbG(hc) * .55f + .4f, cb = rgbB(hc) * .55f + .35f;
        for (int k = 0; k < 22; k++) {
            float psi = (float) Math.toRadians(180 + k * 8.6 + 5 * Math.sin(k * 7.1));
            float len = (float) Math.toRadians(45 + 30 * ((k * 37) % 10) / 10f);
            float width = (float) Math.toRadians(1.6 + 3.2 * ((k * 53) % 7) / 7f);
            float flick = (float) (.5 + .5 * Math.sin(time * .3 + k * 1.7) * Math.sin(time * .11 + k));
            float al = amount * flick * (.07f + .06f * day);
            for (int layer = 0; layer < 2; layer++) {
                float wd = layer == 0 ? width * 2.4f : width * .5f, la = layer == 0 ? al * .55f : al * 1.2f;
                float[][] spec = {{start, -wd * .3f}, {start, wd * .3f}, {start + len, wd}, {start + len, -wd}};
                for (int q = 0; q < 4; q++) {
                    float beta = Math.min(Mth.PI * .97f, spec[q][0]), side = spec[q][1];
                    Vector3f d = around(main, ru[0], ru[1], beta, psi + side / Math.max(.05f, Mth.sin(beta))).mul(NEAR);
                    b.addVertex(d.x, d.y, d.z).setColor(cr, cg, cb, q < 2 ? la : 0);
                }
            }
        }
        draw(b);
        RenderSystem.defaultBlendFunc();
    }

    // ---------------------------------------------------------------- the tears in our sky

    /** A tear in our sky: a long rip along a great circle, meandering, its lips white-hot, cracks running off them. */
    private static final class Tear {
        final Vector3f centre, along, side;
        final float length, width;
        final float[] jag = new float[TEAR_SEG + 1], swell = new float[TEAR_SEG + 1];
        final List<float[]> cracks = new ArrayList<>();

        Tear(Vector3f centre, Vector3f along, float length, float width) {
            this.centre = centre;
            this.along = along;
            this.side = new Vector3f(centre).cross(along).normalize();
            this.length = length;
            this.width = width;
        }

        /** The point of its middle line at {@code t} (0 to 1 along it), shifted {@code off} radians to its side. */
        Vector3f at(float t, float off) {
            float o = (t - .5f) * length;
            return new Vector3f(centre).mul(Mth.cos(o)).add(new Vector3f(along).mul(Mth.sin(o))).add(new Vector3f(side).mul(off)).normalize();
        }
    }

    /** The tears, worked out once for an incursion: behind and beside the player looking at it, never across it. */
    private static void buildTears() {
        TEARS.clear();
        Incursion.State s = IncursionClient.current();
        Random r = new Random(s.start() * 131 + 17);
        float[][] place = {{-105, 42}, {118, 30}, {-150, 58}, {160, 26}, {-128, 72}, {140, 50}};
        for (int i = 0; i < TEARS_AT.length; i++) {
            Vector3f centre = dirOf(s.yaw() + place[i][0] + (r.nextFloat() - .5f) * 16, place[i][1] + (r.nextFloat() - .5f) * 8);
            Vector3f[] ru = basis(centre);
            float lean = (r.nextFloat() - .5f) * 2.2f;
            Vector3f along = new Vector3f(ru[0]).mul(Mth.cos(lean)).add(new Vector3f(ru[1]).mul(Mth.sin(lean))).normalize();
            Tear tear = new Tear(centre, along, (float) Math.toRadians(30 + r.nextFloat() * 22), (float) Math.toRadians(5.5f + r.nextFloat() * 4));
            float walk = 0;
            for (int j = 0; j <= TEAR_SEG; j++) {
                walk = walk * .7f + (r.nextFloat() - .5f) * .8f;
                tear.jag[j] = walk;
                tear.swell[j] = .75f + .5f * r.nextFloat();
            }
            // Cracks running off its lips into our sky
            for (int c = 0; c < 9; c++) {
                float t = .1f + .8f * r.nextFloat(), sideSign = r.nextBoolean() ? 1 : -1;
                float heading = (r.nextFloat() - .5f) * 1.4f;
                float step = tear.length * (.025f + .02f * r.nextFloat());
                float[] pts = new float[3 * 7];
                float u = t, v = 0;
                for (int p = 0; p < 7; p++) {
                    pts[p * 3] = u;
                    pts[p * 3 + 1] = v;
                    pts[p * 3 + 2] = sideSign;
                    heading += (r.nextFloat() - .5f) * .7f;
                    u += Mth.sin(heading) * step / tear.length;
                    v += Mth.cos(heading) * step;
                }
                tear.cracks.add(pts);
            }
            TEARS.add(tear);
        }
    }

    /**
     * The tears, drawn after the world (only where the sky shows: hills and houses stand in front of them), each showing
     * our own world upside down, as in a broken mirror onto a twin universe: the picture just drawn, turned over, in
     * shards.
     */
    static void renderTears(RenderLevelStageEvent event) {
        float torn = IncursionClient.torn();
        if (!IncursionClient.here() || torn <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int mirrorTexture = mirror(mc);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f oldProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSorting = RenderSystem.getVertexSorting();
        // Everything at the far plane: drawn only where nothing of the world is (the sky)
        Matrix4f atFar = new Matrix4f(event.getProjectionMatrix());
        atFar.m02(atFar.m03()).m12(atFar.m13()).m22(atFar.m23()).m32(atFar.m33());
        RenderSystem.setProjectionMatrix(atFar, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        try {
            Matrix4f toScreen = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            tears(directions()[0], torn, IncursionClient.now() / 20.0, mirrorTexture, toScreen);
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting);
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static com.mojang.blaze3d.pipeline.TextureTarget mirrorTarget;
    private static boolean mirrorFailed;

    /** The picture just drawn, copied (for the tears to show it turned over); -1 if it cannot be. */
    private static int mirror(Minecraft mc) {
        if (mirrorFailed) {
            return -1;
        }
        try {
            mirrorTarget = copyPicture(mc, mirrorTarget);
            return mirrorTarget.getColorTextureId();
        } catch (RuntimeException e) {
            mirrorFailed = true;
            IncursionMod.LOGGER.warn("The incursion's tears cannot show the world turned over; they show another sky", e);
            return -1;
        }
    }

    /** Copies the game's picture as it is now into {@code into} (made, or remade at the picture's size, as needed). */
    static com.mojang.blaze3d.pipeline.TextureTarget copyPicture(Minecraft mc, com.mojang.blaze3d.pipeline.TextureTarget into) {
        com.mojang.blaze3d.pipeline.RenderTarget main = mc.getMainRenderTarget();
        if (into == null || into.width != main.width || into.height != main.height) {
            if (into != null) {
                into.destroyBuffers();
            }
            into = new com.mojang.blaze3d.pipeline.TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            into.setFilterMode(org.lwjgl.opengl.GL11.GL_LINEAR);
        }
        GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, into.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, into.width, into.height, org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT,
                org.lwjgl.opengl.GL11.GL_NEAREST);
        main.bindWrite(false);
        return into;
    }

    private static void tears(Vector3f main, float torn, double time, int mirrorTexture, Matrix4f toScreen) {
        Incursion.State s = IncursionClient.current();
        if (tearsFor != s.start()) {
            buildTears();
            tearsFor = s.start();
        }
        float a = Math.min(1, IncursionClient.approach() + IncursionClient.rush());
        float shown = IncursionClient.shown();
        float big = size(0);
        int hc = IncursionClient.heatColour();
        for (int i = 0; i < TEARS.size(); i++) {
            Tear tear = TEARS.get(i);
            float open = IncursionClient.smooth(TEARS_AT[i] - .012f, TEARS_AT[i] + .03f, a) * shown;
            // Swallowed by the other world as it fills the sky
            float apart = (float) Math.toDegrees(Math.acos(Mth.clamp(tear.centre.dot(main), -1, 1)));
            open *= IncursionClient.smooth(big + 2, big + 14, apart);
            if (open <= .01f) {
                continue;
            }
            float pulse = (float) (.88 + .12 * Math.sin(time * 2.6 + i * 1.7));
            Vector3f[] left = new Vector3f[TEAR_SEG + 1], right = new Vector3f[TEAR_SEG + 1];
            for (int j = 0; j <= TEAR_SEG; j++) {
                float t = j / (float) TEAR_SEG;
                float shape = (float) Math.pow(Math.max(0, Mth.sin(Mth.PI * t)), .75);
                float half = tear.width * open * pulse * shape * tear.swell[j];
                float mid = tear.jag[j] * tear.width * .6f;
                left[j] = tear.at(t, mid - half);
                right[j] = tear.at(t, mid + half);
            }
            // A glow round it, the other sky in it, its lips white-hot
            additive();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, GLOW);
            BufferBuilder g = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            billboard(g, new Vector3f(tear.centre).mul(NEAR - 1), tear.length * NEAR * .55f, rgbR(hc), rgbG(hc), rgbB(hc), .35f * open * pulse);
            draw(g);
            RenderSystem.defaultBlendFunc();
            float drift = (float) (time * .004);
            float inside = Math.min(1, open * 3);
            BufferBuilder in = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            if (mirrorTexture >= 0) {
                // Our world turned over, in shards each a little out of place, breathing
                RenderSystem.setShaderTexture(0, mirrorTexture);
                Vector4f clip = new Vector4f();
                for (int j = 0; j < TEAR_SEG; j++) {
                    Vector3f[] quad = {left[j], right[j], right[j + 1], left[j + 1]};
                    float du = (frac((i * 7 + j) * .618034f) - .5f) * .06f + (float) Math.sin(time * .7 + j) * .004f;
                    float dv = (frac((i * 5 + j) * .754878f) - .5f) * .05f;
                    for (Vector3f d : quad) {
                        clip.set(d.x * (NEAR - 1.5f), d.y * (NEAR - 1.5f), d.z * (NEAR - 1.5f), 1);
                        toScreen.transform(clip);
                        float w = Math.abs(clip.w) < 1e-4f ? 1e-4f : clip.w;
                        float sx = clip.x / w * .5f + .5f, sy = clip.y / w * .5f + .5f;
                        vertex(in, d, NEAR - 1.5f).setUv(Mth.clamp(sx + du, 0, 1), Mth.clamp(1 - sy + dv, 0, 1)).setColor(.92f, .95f, 1, inside);
                    }
                }
            } else {
                RenderSystem.setShaderTexture(0, OTHER);
                for (int j = 0; j < TEAR_SEG; j++) {
                    Vector3f[] quad = {left[j], right[j], right[j + 1], left[j + 1]};
                    for (Vector3f d : quad) {
                        float u = d.dot(tear.along) * 2.2f + i * .37f + drift, v = d.dot(tear.side) * 2.2f + i * .61f;
                        vertex(in, d, NEAR - 1.5f).setUv(u, v).setColor(1, 1, 1, inside);
                    }
                }
            }
            draw(in);
            // A breath of another sky over it, faint
            additive();
            RenderSystem.setShaderTexture(0, OTHER);
            BufferBuilder veil = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int j = 0; j < TEAR_SEG; j++) {
                Vector3f[] quad = {left[j], right[j], right[j + 1], left[j + 1]};
                for (Vector3f d : quad) {
                    float u = d.dot(tear.along) * 2.2f + i * .37f + drift, v = d.dot(tear.side) * 2.2f + i * .61f;
                    vertex(veil, d, NEAR - 1.55f).setUv(u, v).setColor(1, 1, 1, inside * (mirrorTexture >= 0 ? .22f : 0));
                }
            }
            draw(veil);
            additive();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferBuilder lips = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            float hot = Math.min(1, open * 2) * pulse;
            for (Vector3f[] lip : new Vector3f[][] {left, right}) {
                for (int j = 0; j < TEAR_SEG; j++) {
                    float[] seg = {lip[j].x, lip[j].y, lip[j].z, lip[j + 1].x, lip[j + 1].y, lip[j + 1].z};
                    float flick = (float) (.8 + .2 * Math.sin(time * 13 + j * .9 + i));
                    ribbon(lips, seg, .85f, rgbR(hc), rgbG(hc), rgbB(hc), .5f * hot * flick, NEAR - 1.6f);
                    ribbon(lips, seg, .3f, 1, Mth.lerp(.5f, rgbG(hc), 1), Mth.lerp(.3f, rgbB(hc), 1), .8f * hot * flick, NEAR - 1.65f);
                    ribbon(lips, seg, .09f, 1, .98f, .95f, hot, NEAR - 1.7f);
                }
            }
            for (float[] crack : tear.cracks) {
                for (int p = 0; p < 6; p++) {
                    float sign = crack[2];
                    float t0 = Mth.clamp(crack[p * 3], 0, 1), t1 = Mth.clamp(crack[p * 3 + 3], 0, 1);
                    // From its lip outward: the lip's place at t, then further out
                    float base0 = baseOff(tear, t0, open, pulse, sign), base1 = baseOff(tear, t1, open, pulse, sign);
                    Vector3f p0 = tear.at(t0, base0 + sign * crack[p * 3 + 1] * open), p1 = tear.at(t1, base1 + sign * crack[p * 3 + 4] * open);
                    float[] seg = {p0.x, p0.y, p0.z, p1.x, p1.y, p1.z};
                    float fade = (1 - p / 6f) * hot;
                    ribbon(lips, seg, .32f, rgbR(hc), rgbG(hc), rgbB(hc), .4f * fade, NEAR - 1.6f);
                    ribbon(lips, seg, .07f, 1, .9f, .8f, .85f * fade, NEAR - 1.65f);
                }
            }
            draw(lips);
        }
        RenderSystem.defaultBlendFunc();
    }

    /** How far to the side the lip of {@code tear} is at {@code t}, on the side {@code sign}. */
    private static float baseOff(Tear tear, float t, float open, float pulse, float sign) {
        int j = Math.min(TEAR_SEG, Math.round(t * TEAR_SEG));
        float shape = (float) Math.pow(Math.max(0, Mth.sin(Mth.PI * t)), .75);
        return tear.jag[j] * tear.width * .6f + sign * tear.width * open * pulse * shape * tear.swell[j];
    }

    private static com.mojang.blaze3d.vertex.VertexConsumer vertex(BufferBuilder b, Vector3f d, float at) {
        return b.addVertex(d.x * at, d.y * at, d.z * at);
    }

    /** A ribbon on the sky between the unit vectors s[0..2] and s[3..5], {@code width} wide at {@code at}. */
    private static void ribbon(BufferBuilder b, float[] s, float width, float r, float g, float bl, float a, float at) {
        float ax = s[0] * at, ay = s[1] * at, az = s[2] * at, bx = s[3] * at, by = s[4] * at, bz = s[5] * at;
        float tx = bx - ax, ty = by - ay, tz = bz - az;
        // Side: square to the line and to the way it is seen
        float sx = ty * az - tz * ay, sy = tz * ax - tx * az, sz = tx * ay - ty * ax;
        float sl = Mth.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-5f) {
            return;
        }
        sx *= width / sl;
        sy *= width / sl;
        sz *= width / sl;
        b.addVertex(ax - sx, ay - sy, az - sz).setColor(r, g, bl, a);
        b.addVertex(ax + sx, ay + sy, az + sz).setColor(r, g, bl, a);
        b.addVertex(bx + sx, by + sy, bz + sz).setColor(r, g, bl, a);
        b.addVertex(bx - sx, by - sy, bz - sz).setColor(r, g, bl, a);
    }

    // ---------------------------------------------------------------- bolts, debris, the shock wave

    /** A bolt: its trunk and branches (segments of unit vectors, with their width), its two ends, its flashes. */
    private static final class Bolt {
        final List<float[]> segments = new ArrayList<>();
        final Vector3f from, to;
        int life = 12;

        Bolt(Vector3f from, Vector3f to) {
            this.from = from;
            this.to = to;
        }
    }

    /** How bright a bolt is at each tick of its life (from its last to its first): it flickers as real lightning does. */
    private static final float[] STROBE = {0, .25f, .5f, .15f, .9f, .35f, 1, .55f, .1f, 1, .7f, 1, 1};

    private static final class Meteor {
        final Vector3f at, way;
        int life, age;

        Meteor(Vector3f at, Vector3f way, int life) {
            this.at = at;
            this.way = way;
            this.life = life;
        }
    }

    /**
     * A bolt: from the other world's edge down to our horizon (the arcs between the two worlds), or between the two other
     * worlds when there are two, or across our sky.
     */
    static void bolt(Random r) {
        if (!IncursionClient.here()) {
            return;
        }
        Vector3f[] dirs = directions();
        Vector3f main = dirs[0];
        Vector3f[] ru = basis(main);
        float big = (float) Math.toRadians(size(0) * .97f);
        float kind = r.nextFloat();
        Vector3f from, to;
        if (dirs.length > 1 && kind < .3f) {
            Vector3f toward = new Vector3f(dirs[1]).sub(new Vector3f(main).mul(main.dot(dirs[1]))).normalize();
            float psi = (float) Math.atan2(toward.dot(ru[1]), toward.dot(ru[0])) + (r.nextFloat() - .5f) * .6f;
            from = around(main, ru[0], ru[1], big, psi);
            Vector3f[] ru1 = basis(dirs[1]);
            Vector3f back = new Vector3f(main).sub(new Vector3f(dirs[1]).mul(dirs[1].dot(main))).normalize();
            float psi1 = (float) Math.atan2(back.dot(ru1[1]), back.dot(ru1[0])) + (r.nextFloat() - .5f) * .6f;
            to = around(dirs[1], ru1[0], ru1[1], (float) Math.toRadians(size(1) * .97f), psi1);
        } else if (kind < .8f) {
            // Its lower edge down to our horizon (or, once it fills the sky, from high on its face)
            float psi = -Mth.HALF_PI + (r.nextFloat() - .5f) * 2.4f;
            float beta = big;
            from = around(main, ru[0], ru[1], beta, psi);
            while (from.y < .22f && beta > .05f) {
                beta -= .05f;
                from = around(main, ru[0], ru[1], beta, psi);
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-from.x, from.z)) + (r.nextFloat() - .5f) * 50;
            to = dirOf(yaw, -1 + r.nextFloat() * 6);
        } else {
            float psi = r.nextFloat() * Mth.TWO_PI;
            from = around(main, ru[0], ru[1], big, psi);
            Vector3f out = around(main, ru[0], ru[1], big + .6f + r.nextFloat() * .5f, psi + (r.nextFloat() - .5f) * .8f);
            to = out.y < .05f ? new Vector3f(out.x, .05f + r.nextFloat() * .2f, out.z).normalize() : out;
        }
        Bolt bolt = new Bolt(from, to);
        List<Vector3f> pts = new ArrayList<>();
        pts.add(from);
        pts.add(to);
        float span = from.distance(to);
        float jag = span * .32f;
        for (int pass = 0; pass < 6; pass++) {
            List<Vector3f> next = new ArrayList<>();
            for (int i = 0; i < pts.size() - 1; i++) {
                Vector3f a = pts.get(i), b = pts.get(i + 1);
                next.add(a);
                next.add(new Vector3f(a).add(b).mul(.5f).add((r.nextFloat() - .5f) * jag, (r.nextFloat() - .5f) * jag, (r.nextFloat() - .5f) * jag).normalize());
            }
            next.add(pts.get(pts.size() - 1));
            pts = next;
            jag *= .55f;
        }
        Vector3f way = new Vector3f(to).sub(from).normalize();
        for (int i = 0; i < pts.size() - 1; i++) {
            Vector3f a = pts.get(i), b = pts.get(i + 1);
            bolt.segments.add(new float[] {a.x, a.y, a.z, b.x, b.y, b.z, 1});
            if (i > 2 && i < pts.size() - 6 && r.nextFloat() < .09f) {
                branch(bolt, a, way, span / 22, 5 + r.nextInt(8), .5f, r, 0);
            }
        }
        BOLTS.add(bolt);
    }

    /** A branch of a bolt: a short, crooked walk off the trunk, roughly onwards, now and then branching again. */
    private static void branch(Bolt bolt, Vector3f start, Vector3f way, float step, int steps, float width, Random r, int depth) {
        Vector3f p = new Vector3f(start);
        Vector3f h = new Vector3f(way).add((r.nextFloat() - .5f) * 1.6f, (r.nextFloat() - .5f) * 1.6f, (r.nextFloat() - .5f) * 1.6f).normalize();
        for (int s = 0; s < steps; s++) {
            h.add((r.nextFloat() - .5f) * .8f, (r.nextFloat() - .5f) * .8f, (r.nextFloat() - .5f) * .8f).normalize();
            Vector3f q = new Vector3f(p).add(new Vector3f(h).mul(step)).normalize();
            float w = width * (1 - .6f * s / steps);
            bolt.segments.add(new float[] {p.x, p.y, p.z, q.x, q.y, q.z, w});
            if (depth < 1 && r.nextFloat() < .15f) {
                branch(bolt, q, h, step * .8f, 3 + r.nextInt(4), w * .6f, r, depth + 1);
            }
            p = q;
        }
    }

    static void tick(Random r) {
        for (Iterator<Bolt> it = BOLTS.iterator(); it.hasNext(); ) {
            if (--it.next().life <= 0) {
                it.remove();
            }
        }
        for (Iterator<Meteor> it = METEORS.iterator(); it.hasNext(); ) {
            Meteor m = it.next();
            m.at.add(m.way).normalize();
            if (++m.age >= m.life || m.at.y < -.05f) {
                it.remove();
            }
        }
        float a = IncursionClient.approach(), rain = IncursionClient.fireRain();
        if (IncursionClient.here() && !IncursionClient.struck() && IncursionClient.current().stop() == 0 && a > .3f
                && r.nextFloat() < .02f + .25f * a * a + .7f * rain && METEORS.size() < 40 + (int) (60 * rain)) {
            Vector3f main = directions()[0];
            Vector3f[] ru = basis(main);
            float psi = r.nextFloat() * Mth.TWO_PI;
            float edge = (float) Math.toRadians(Math.min(size(0) * (.8f + .5f * r.nextFloat()), 120));
            Vector3f at = around(main, ru[0], ru[1], edge, psi);
            Vector3f out = new Vector3f(at).sub(new Vector3f(main).mul(at.dot(main))).normalize();
            Vector3f way = out.mul(.6f).add(0, -1, 0).normalize().mul(.006f + .01f * r.nextFloat());
            METEORS.add(new Meteor(at, way, 30 + r.nextInt(40)));
        }
        tickWorld();
    }

    // ---------------------------------------------------------------- what falls on the world: its trails, its light

    /** A meteor's path: where it has been (x, y, z, game time), kept for its smoke after it has gone. */
    private static final class Trail {
        final java.util.ArrayDeque<double[]> points = new java.util.ArrayDeque<>();
        final float size;
        final boolean ember;
        boolean alive = true, seen;

        Trail(float size, boolean ember) {
            this.size = size;
            this.ember = ember;
        }
    }

    private static final java.util.Map<Integer, Trail> TRAILS = new java.util.HashMap<>();
    /** How long a meteor's smoke stays in the sky (ticks), a burning stone's. */
    private static final int SMOKE_LIFE = 160, EMBER_SMOKE = 40, FLAME_LIFE = 14;

    /** Each tick: the meteors' trails followed; the light of what strikes the ground (bolts, meteors) on the whole picture. */
    private static void tickWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            TRAILS.clear();
            return;
        }
        double now = mc.level.getGameTime();
        for (Trail t : TRAILS.values()) {
            t.seen = false;
        }
        if (IncursionClient.here()) {
            for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof com.waylays.incursion.IncursionMeteor m) {
                    Trail t = TRAILS.computeIfAbsent(m.getId(), id -> new Trail(m.size(), m.ember()));
                    t.points.addLast(new double[] {m.getX(), m.getY(), m.getZ(), now});
                    while (t.points.size() > (t.ember ? 12 : 80)) {
                        t.points.removeFirst();
                    }
                    t.seen = true;
                } else if (e instanceof com.waylays.incursion.IncursionBolt b && b.tickCount <= 1) {
                    // A bolt on the ground: the picture flashes, the nearer the brighter
                    float d = (float) b.distanceTo(mc.player);
                    IncursionClient.lightning = Math.max(IncursionClient.lightning, IncursionClient.smooth(220, 20, d));
                }
            }
        }
        for (java.util.Iterator<Trail> it = TRAILS.values().iterator(); it.hasNext(); ) {
            Trail t = it.next();
            if (t.alive && !t.seen) {
                t.alive = false;
                double[] last = t.points.peekLast();
                if (!t.ember && last != null) {
                    // It struck: a flash and a jolt, the nearer the stronger
                    double dx = last[0] - mc.player.getX(), dy = last[1] - mc.player.getY(), dz = last[2] - mc.player.getZ();
                    float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    float k = IncursionClient.smooth(160, 15, d) * Math.min(1, t.size / 3);
                    IncursionClient.lightning = Math.max(IncursionClient.lightning, k);
                    IncursionClient.quake = Math.min(1.4f, IncursionClient.quake + k * .8f);
                }
            }
            double[] newest = t.points.peekLast();
            if (newest == null || !t.alive && now - newest[3] > (t.ember ? EMBER_SMOKE : SMOKE_LIFE)) {
                it.remove();
            }
        }
    }

    private static void bolts() {
        if (BOLTS.isEmpty()) {
            return;
        }
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        int hc = IncursionClient.heatColour();
        float mr = .7f + .3f * rgbR(hc), mg = .7f + .3f * rgbG(hc), mb = .75f + .25f * rgbB(hc);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Bolt bolt : BOLTS) {
            float f = STROBE[Math.min(bolt.life, STROBE.length - 1)];
            if (f <= 0) {
                continue;
            }
            for (float[] s : bolt.segments) {
                float w = s[6];
                ribbon(b, s, 1.3f * w, rgbR(hc), rgbG(hc), rgbB(hc), .2f * f, NEAR - 1);
                ribbon(b, s, .38f * w, mr, mg, mb, .5f * f, NEAR - 1.05f);
                ribbon(b, s, .1f * w + .02f, 1, .98f, 1, f, NEAR - 1.1f);
            }
        }
        draw(b);
        // Where they leave its edge and where they strike
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, GLOW);
        BufferBuilder g = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Bolt bolt : BOLTS) {
            float f = STROBE[Math.min(bolt.life, STROBE.length - 1)];
            if (f <= 0) {
                continue;
            }
            billboard(g, new Vector3f(bolt.from).mul(NEAR - 1.2f), 4, mr, mg, mb, .6f * f);
            billboard(g, new Vector3f(bolt.to).mul(NEAR - 1.2f), 7, mr, mg, mb, .7f * f);
        }
        draw(g);
        RenderSystem.defaultBlendFunc();
    }

    private static void meteors() {
        if (METEORS.isEmpty()) {
            return;
        }
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        int hc = IncursionClient.heatColour();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Meteor m : METEORS) {
            float fade = Math.min(1, m.age / 5f) * Math.min(1, (m.life - m.age) / 8f);
            Vector3f tail = new Vector3f(m.way).mul(-14).add(m.at).normalize();
            Vector3f neck = new Vector3f(m.way).mul(-2).add(m.at).normalize();
            ribbon(b, new float[] {tail.x, tail.y, tail.z, m.at.x, m.at.y, m.at.z}, .22f, rgbR(hc), rgbG(hc) * .8f, rgbB(hc) * .6f, .55f * fade, NEAR - 2);
            ribbon(b, new float[] {neck.x, neck.y, neck.z, m.at.x, m.at.y, m.at.z}, .16f, 1, .95f, .85f, fade, NEAR - 2.1f);
        }
        draw(b);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, GLOW);
        BufferBuilder g = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Meteor m : METEORS) {
            float fade = Math.min(1, m.age / 5f) * Math.min(1, (m.life - m.age) / 8f);
            billboard(g, new Vector3f(m.at).mul(NEAR - 2.2f), .9f, 1, .85f, .6f, .8f * fade);
        }
        draw(g);
        RenderSystem.defaultBlendFunc();
    }

    /** The impact's shock wave: a ring of light racing out from where the worlds met, across the whole sky. */
    private static void shockwave(Vector3f main) {
        double since = IncursionClient.sinceStrike();
        if (since < 0 || since > 60) {
            return;
        }
        float p = (float) (since / 60);
        float ease = 1 - (1 - p) * (1 - p) * (1 - p);
        float rho = (float) Math.toRadians(4 + 170 * ease), width = (float) Math.toRadians(5 + 9 * p);
        int hc = IncursionClient.heatColour();
        Vector3f[] ru = basis(main);
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int segs = 96;
        for (int k = 0; k < segs; k++) {
            float[] ps = {Mth.TWO_PI * k / segs, Mth.TWO_PI * (k + 1) / segs};
            float[][] ring = {{ps[0], rho - width}, {ps[0], rho + width}, {ps[1], rho + width}, {ps[1], rho - width}};
            for (int q = 0; q < 4; q++) {
                float psi = ring[q][0], beta = Math.min(Mth.PI - .01f, ring[q][1]);
                Vector3f d = around(main, ru[0], ru[1], beta, psi).mul(NEAR - 3);
                float edge = q == 0 || q == 3 ? 1 : .15f;
                float a = (1 - p) * edge;
                b.addVertex(d.x, d.y, d.z).setColor(Mth.lerp(p, 1, rgbR(hc)), Mth.lerp(p, 1, rgbG(hc)), Mth.lerp(p, 1, rgbB(hc)), a);
            }
        }
        draw(b);
        RenderSystem.defaultBlendFunc();
    }

    /** After: an ashen sky (grey, lighter low down), our sun a pale disc through it. */
    private static void ashSky(float ash, float day, Vector3f sun) {
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float[] n = new float[3];
        float k = .3f + .7f * day;
        int rows = 12, cols = 32;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                for (int[] q : new int[][] {{0, 0}, {0, 1}, {1, 1}, {1, 0}}) {
                    unit(i + q[0], j + q[1], rows, cols, n);
                    float up = IncursionClient.smooth(-.05f, .8f, n[1]);
                    float g = Mth.lerp(up, .44f, .25f) * k;
                    b.addVertex(n[0] * DOME, n[1] * DOME, n[2] * DOME).setColor(g * 1.04f, g, g * .96f, ash * .97f);
                }
            }
        }
        draw(b);
        if (sun.y > -.05f) {
            additive();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, GLOW);
            BufferBuilder g = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            billboard(g, new Vector3f(sun).mul(NEAR + 10), 6, 1, .92f, .82f, .45f * ash * day);
            billboard(g, new Vector3f(sun).mul(NEAR + 10), 16, 1, .85f, .7f, .12f * ash * day);
            draw(g);
            RenderSystem.defaultBlendFunc();
        }
    }

    // ---------------------------------------------------------------- the lens flare

    private static void projectFlare(RenderLevelStageEvent event, Vector3f main, float amount) {
        flareAmount = 0;
        if (amount <= .01f) {
            return;
        }
        Vector4f v = new Vector4f(main.x * DIST, main.y * DIST, main.z * DIST, 1);
        event.getModelViewMatrix().transform(v);
        event.getProjectionMatrix().transform(v);
        if (v.w <= .01f) {
            return;
        }
        flareX = v.x / v.w;
        flareY = v.y / v.w;
        float off = Mth.sqrt(flareX * flareX + flareY * flareY);
        flareAmount = amount * IncursionClient.smooth(1.6f, .2f, off) * (.35f + .65f * IncursionClient.heat()) * (.6f + .4f * day());
    }

    /** Discs of light along the line from the other world through the middle of the screen. */
    static void flare(GuiGraphics g, int w, int h) {
        if (flareAmount <= .01f) {
            return;
        }
        int hc = IncursionClient.heatColour();
        float sx = (flareX * .5f + .5f) * w, sy = (1 - (flareY * .5f + .5f)) * h;
        float cx = w / 2f, cy = h / 2f;
        float[][] discs = {{.0f, .5f, 1f}, {.35f, .12f, .5f}, {.62f, .07f, .7f}, {.9f, .18f, .35f}, {1.3f, .1f, .55f}, {1.7f, .26f, .25f}};
        RenderSystem.enableBlend();
        additive();
        for (float[] d : discs) {
            float x = sx + (cx - sx) * d[0] * 2, y = sy + (cy - sy) * d[0] * 2;
            int size = (int) (Math.min(w, h) * d[1]);
            float a = flareAmount * d[2] * .35f;
            boolean warm = d[0] < .5f || d[0] > 1.5f;
            float r = warm ? rgbR(hc) : .4f, gg = warm ? rgbG(hc) * .9f + .1f : .75f, bl = warm ? rgbB(hc) : .9f;
            RenderSystem.setShaderColor(r, gg, bl, a);
            g.blit(d[0] == 0 ? GLOW : FLARE, (int) (x - size / 2f), (int) (y - size / 2f), 0, 0, size, size, size, size);
        }
        // A film lens's long streak of light across the screen, through the other world (cold, as anamorphic lenses draw it)
        int len = (int) (w * 1.5f), thick = Math.max(2, (int) (h * .035f));
        RenderSystem.setShaderColor(.55f, .75f, 1f, flareAmount * .45f);
        g.blit(GLOW, (int) (sx - len / 2f), (int) (sy - thick / 2f), 0, 0, len, thick, len, thick);
        RenderSystem.setShaderColor(.9f, .95f, 1f, flareAmount * .5f);
        g.blit(GLOW, (int) (sx - len / 4f), (int) (sy - thick / 6f), 0, 0, len / 2, Math.max(1, thick / 3), len / 2, Math.max(1, thick / 3));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.defaultBlendFunc();
    }

    // ---------------------------------------------------------------- in the world: embers, trails, shadow, ashes

    static void renderNear(RenderLevelStageEvent event) {
        if (!IncursionClient.here()) {
            return;
        }
        float embers = IncursionClient.embers(), ash = IncursionClient.ash(), shadow = IncursionClient.groundShadow();
        if (embers <= .01f && ash <= .01f && shadow <= .01f && TRAILS.isEmpty()) {
            return;
        }
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        double time = IncursionClient.now() / 20.0;
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f oldProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        try {
            if (shadow > .01f) {
                shadow(cam, shadow);
            }
            if (!TRAILS.isEmpty()) {
                trails(cam, IncursionClient.now());
            }
            if (embers > .01f) {
                embers(camera, cam, embers, time);
            }
            if (ash > .01f) {
                ashes(camera, cam, ash, time);
            }
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting);
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** Embers drifting down and sideways, wrapped in a box that follows the camera. */
    private static void embers(Camera camera, Vec3 cam, float amount, double time) {
        Vector3f left = new Vector3f(camera.getLeftVector()), up = new Vector3f(camera.getUpVector());
        int hc = IncursionClient.heatColour();
        additive();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, GLOW);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int n = (int) (220 * amount);
        float box = 28;
        for (int i = 0; i < n; i++) {
            float hx = frac(i * .6180339f), hy = frac(i * .7548776f), hz = frac(i * .5698403f);
            double wx = hx * box + time * (.35 + hx * .3), wy = hy * box - time * (.25 + hz * .35), wz = hz * box + time * (.2 * Math.sin(i));
            double x = wrap(wx - cam.x, box), y = wrap(wy - cam.y, box), z = wrap(wz - cam.z, box);
            float flick = (float) (.5 + .5 * Math.sin(time * (3 + hx * 5) + i));
            float s = .04f + .05f * hy;
            float a = amount * (.35f + .65f * flick) * IncursionClient.smooth(box * .5f, box * .3f, (float) Math.sqrt(x * x + y * y + z * z));
            quad(b, (float) x, (float) y, (float) z, left, up, s, rgbR(hc), rgbG(hc) * .75f + .2f, rgbB(hc) * .5f, a, 0, 0, 1, 1);
        }
        draw(b);
    }

    private static void quad(BufferBuilder b, float x, float y, float z, Vector3f left, Vector3f up, float s, float r, float g, float bl, float a,
                             float u0, float v0, float u1, float v1) {
        float lx = left.x * s, ly = left.y * s, lz = left.z * s, ux = up.x * s, uy = up.y * s, uz = up.z * s;
        b.addVertex(x - lx - ux, y - ly - uy, z - lz - uz).setUv(u0, v1).setColor(r, g, bl, a);
        b.addVertex(x + lx - ux, y + ly - uy, z + lz - uz).setUv(u1, v1).setColor(r, g, bl, a);
        b.addVertex(x + lx + ux, y + ly + uy, z + lz + uz).setUv(u1, v0).setColor(r, g, bl, a);
        b.addVertex(x - lx + ux, y - ly + uy, z - lz + uz).setUv(u0, v0).setColor(r, g, bl, a);
    }

    /**
     * The meteors' trails: a thick column of black smoke left in the sky (spreading, thinning, gone after a while), and
     * behind each meteor still falling, its tongues of fire, white-hot near it, red where they die.
     */
    private static void trails(Vec3 cam, double now) {
        int hc = IncursionClient.heatColour();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderTexture(0, SMOKE);
        BufferBuilder smoke = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Trail t : TRAILS.values()) {
            float life = t.ember ? EMBER_SMOKE : SMOKE_LIFE;
            strip(smoke, t, cam, now, life, (age, i) -> t.size * (t.ember ? 1.4f : 1.1f) * (1 + age * (t.ember ? .06f : .035f)),
                    (age, i) -> .62f * (1 - age / life) * Math.min(1, i / 3f), .16f, .14f, .13f, 9, now * .002);
        }
        draw(smoke);
        additive();
        RenderSystem.setShaderTexture(0, FLAME);
        BufferBuilder fire = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Trail t : TRAILS.values()) {
            if (!t.alive) {
                continue;
            }
            strip(fire, t, cam, now, FLAME_LIFE, (age, i) -> t.size * (1.5f - age / FLAME_LIFE) * 1.1f,
                    (age, i) -> Math.max(0, 1 - age / FLAME_LIFE), Math.min(1, rgbR(hc) + .1f), rgbG(hc) * .7f + .3f, rgbB(hc) * .4f + .15f, 6, now * .05);
        }
        draw(fire);
        RenderSystem.defaultBlendFunc();
    }

    private interface Along {
        float at(float age, int index);
    }

    /** A band along a trail's points (the newest first), facing the camera, {@code width} and {@code alpha} by age. */
    private static void strip(BufferBuilder b, Trail t, Vec3 cam, double now, float life, Along width, Along alpha, float r, float g, float bl,
                              float repeat, double scroll) {
        // Points too close together dropped (a slow one's path would twist the band about)
        double[][] all = t.points.toArray(new double[0][]);
        java.util.ArrayList<double[]> kept = new java.util.ArrayList<>();
        double minStep = Math.max(.35, t.size * .25);
        for (int k = all.length - 1; k >= 0; k--) {
            double[] last = kept.isEmpty() ? null : kept.get(kept.size() - 1);
            if (last == null || k == 0 || Math.abs(all[k][0] - last[0]) + Math.abs(all[k][1] - last[1]) + Math.abs(all[k][2] - last[2]) >= minStep) {
                kept.add(all[k]);
            }
        }
        java.util.Collections.reverse(kept);
        double[][] pts = kept.toArray(new double[0][]);
        int n = pts.length;
        if (n < 2) {
            return;
        }
        double length = 0;
        float[] prevL = null, prevR = null;
        float prevV = 0, prevA = 0;
        for (int k = n - 1; k >= 0; k--) {
            double[] p = pts[k];
            float age = (float) (now - p[3]);
            if (age > life) {
                break;
            }
            double[] q = pts[Math.max(0, Math.min(n - 1, k == n - 1 ? k - 1 : k + 1))];
            float tx = (float) (p[0] - q[0]), ty = (float) (p[1] - q[1]), tz = (float) (p[2] - q[2]);
            if (k == n - 1) {
                tx = -tx;
                ty = -ty;
                tz = -tz;
            }
            float x = (float) (p[0] - cam.x), y = (float) (p[1] - cam.y), z = (float) (p[2] - cam.z);
            float sx = ty * z - tz * y, sy = tz * x - tx * z, sz = tx * y - ty * x;
            float sl = Mth.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1e-5f) {
                continue;
            }
            float wd = width.at(age, n - 1 - k) * .5f / sl;
            sx *= wd;
            sy *= wd;
            sz *= wd;
            float a = Mth.clamp(alpha.at(age, n - 1 - k), 0, 1);
            if (k < n - 1) {
                length += Math.sqrt(tx * tx + ty * ty + tz * tz);
            }
            float vv = (float) (length / repeat - scroll);
            float[] l = {x - sx, y - sy, z - sz}, rr = {x + sx, y + sy, z + sz};
            if (prevL != null) {
                b.addVertex(prevL[0], prevL[1], prevL[2]).setUv(0, prevV).setColor(r, g, bl, prevA);
                b.addVertex(prevR[0], prevR[1], prevR[2]).setUv(1, prevV).setColor(r, g, bl, prevA);
                b.addVertex(rr[0], rr[1], rr[2]).setUv(1, vv).setColor(r, g, bl, a);
                b.addVertex(l[0], l[1], l[2]).setUv(0, vv).setColor(r, g, bl, a);
            }
            prevL = l;
            prevR = rr;
            prevV = vv;
            prevA = a;
        }
    }

    // ---------------------------------------------------------------- the other world's shadow on the ground

    /** The ground's height round the player (every other block), worked out again when the player moves on. */
    private static final int SHADOW_R = 72, SHADOW_STEP = 2;
    private static int[] heights;
    private static int heightsX = Integer.MIN_VALUE, heightsZ, heightsAge;

    /**
     * Its shadow on the land: a night coming over the ground from its side, its edge soft, swallowing the land and the
     * player; drawn over the tops of the blocks round the player.
     */
    private static void shadow(Vec3 cam, float amount) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        int side = SHADOW_R * 2 / SHADOW_STEP + 1;
        if (heights == null || Math.abs(px - heightsX) > 4 || Math.abs(pz - heightsZ) > 4 || ++heightsAge > 40) {
            heights = new int[side * side];
            for (int i = 0; i < side; i++) {
                for (int j = 0; j < side; j++) {
                    int x = px - SHADOW_R + i * SHADOW_STEP, z = pz - SHADOW_R + j * SHADOW_STEP;
                    heights[i * side + j] = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                }
            }
            heightsX = px;
            heightsZ = pz;
            heightsAge = 0;
        }
        Vector3f main = directions()[0];
        float hx = main.x, hz = main.z, hl = Mth.sqrt(hx * hx + hz * hz);
        if (hl < 1e-3f) {
            hx = 1;
            hz = 0;
        } else {
            hx /= hl;
            hz /= hl;
        }
        // Its edge: from far off on its side, over the player, to far off behind
        float front = IncursionClient.shadowFront();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float half = SHADOW_STEP * .5f;
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                int x = heightsX - SHADOW_R + i * SHADOW_STEP, z = heightsZ - SHADOW_R + j * SHADOW_STEP;
                float rx = x + .5f - mc.player.getBlockX(), rz = z + .5f - mc.player.getBlockZ();
                float dist = Mth.sqrt(rx * rx + rz * rz);
                if (dist > SHADOW_R) {
                    continue;
                }
                float along = rx * hx + rz * hz;
                float a = amount * IncursionClient.smooth(front - 14, front + 14, along) * IncursionClient.smooth(SHADOW_R, SHADOW_R * .75f, dist) * .62f;
                if (a < .01f) {
                    continue;
                }
                float y = (float) (heights[i * side + j] + .02 - cam.y);
                float x0 = (float) (x + .5 - half - cam.x), z0 = (float) (z + .5 - half - cam.z);
                b.addVertex(x0, y, z0).setColor(0, 0, .01f, a);
                b.addVertex(x0, y, z0 + SHADOW_STEP).setColor(0, 0, .01f, a);
                b.addVertex(x0 + SHADOW_STEP, y, z0 + SHADOW_STEP).setColor(0, 0, .01f, a);
                b.addVertex(x0 + SHADOW_STEP, y, z0).setColor(0, 0, .01f, a);
            }
        }
        draw(b);
    }

    /** Ashes falling slowly, turning and swaying: torn grey flakes, and a few last embers among them. */
    private static void ashes(Camera camera, Vec3 cam, float amount, double time) {
        Vector3f left = new Vector3f(camera.getLeftVector()), up = new Vector3f(camera.getUpVector());
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, ASH);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int n = (int) (900 * amount);
        float box = 30;
        for (int i = 0; i < n; i++) {
            float hx = frac(i * .6180339f + .5f), hy = frac(i * .7548776f + .2f), hz = frac(i * .5698403f + .9f);
            double sway = Math.sin(time * (.6 + hx) + i) * 1.4;
            double wx = hx * box + time * .3 + sway, wy = hy * box - time * (.4 + hz * .45), wz = hz * box + Math.cos(time * (.5 + hz) + i) * 1.4;
            float x = (float) wrap(wx - cam.x, box), y = (float) wrap(wy - cam.y, box), z = (float) wrap(wz - cam.z, box);
            float d = Mth.sqrt(x * x + y * y + z * z);
            float a = amount * .9f * IncursionClient.smooth(box * .5f, box * .3f, d);
            float s = .05f + .07f * hy;
            boolean ember = i % 29 == 0;
            float tone = .55f + .35f * hz;
            // Turning as it falls
            float turn = (float) (time * (1 + hx * 2) + i);
            Vector3f l = new Vector3f(left).mul(Mth.cos(turn)).add(new Vector3f(up).mul(Mth.sin(turn) * .5f));
            int cell = i & 3;
            float u0 = (cell & 1) * .5f, v0 = (cell >> 1) * .5f;
            quad(b, x, y, z, l, up, s, ember ? 1 : tone, ember ? .45f : tone * .98f, ember ? .15f : tone * .95f, a, u0, v0, u0 + .5f, v0 + .5f);
        }
        draw(b);
    }

    private static float frac(float v) {
        return v - (float) Math.floor(v);
    }

    /** {@code v} brought into -box/2 .. box/2. */
    private static double wrap(double v, float box) {
        double m = v % box;
        if (m < 0) {
            m += box;
        }
        return m - box / 2;
    }
}
