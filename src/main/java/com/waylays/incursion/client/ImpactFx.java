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
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Where a meteor strikes, seen: a flash that lights everything, a fireball swelling and dying, the shock wave running
 * out along the ground, rocks thrown up in arcs and falling back burning, the crater glowing molten, and a column of
 * dust rising and spreading into a mushroom that hangs over the land, lit from below by the fire at first, then grey,
 * then thinning away. Told by the server where each meteor struck (Incursion.Impact); each player's game draws it.
 */
public final class ImpactFx {
    private static final ResourceLocation GLOW = tex("meteor_glow"), SHOCK = tex("shock"), DUST = tex("dust"), CRACKS = tex("meteor_cracks"),
            ROCK = tex("meteor_rock");
    /** How long one is seen (ticks), the most kept at once, how many rocks it throws, how many puffs make its cloud. */
    static final int LIFE = 640, MOST = 20, EJECTA = 16, PUFFS = 34;

    private record Impact(Vec3 at, float power, long start, int seed) {}

    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static boolean filtered;

    private ImpactFx() {}

    private static ResourceLocation tex(String name) {
        return IncursionMod.id("textures/environment/incursion/" + name + ".png");
    }

    /** One struck at {@code at}, {@code power} hard (from the server). */
    public static void add(double x, double y, double z, float power) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        IMPACTS.add(new Impact(new Vec3(x, y, z), power, mc.level.getGameTime(), (int) (x * 73 + z * 31 + y * 7)));
        while (IMPACTS.size() > MOST) {
            IMPACTS.remove(0);
        }
        // The light of it over the whole land
        IncursionClient.lightning = Math.max(IncursionClient.lightning, Math.min(1, .3f + power * .06f));
    }

    public static void clear() {
        IMPACTS.clear();
    }

    /** How many are being drawn (for the smoke test). */
    public static int count() {
        return IMPACTS.size();
    }

    private static void draw(BufferBuilder b) {
        MeshData mesh = b.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (IMPACTS.isEmpty() || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + mc.getTimer().getGameTimeDeltaPartialTick(false);
        for (Iterator<Impact> it = IMPACTS.iterator(); it.hasNext(); ) {
            if (now - it.next().start() > LIFE) {
                it.remove();
            }
        }
        if (IMPACTS.isEmpty()) {
            return;
        }
        if (!filtered) {
            for (ResourceLocation r : new ResourceLocation[]{GLOW, SHOCK, DUST, CRACKS, ROCK}) {
                mc.getTextureManager().getTexture(r).setFilter(true, false);
            }
            filtered = true;
        }
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Vector3f left = new Vector3f(camera.getLeftVector()), up = new Vector3f(camera.getUpVector());
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        Matrix4f oldProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        int hc = IncursionClient.heatColour();
        float hr = (hc >> 16 & 255) / 255f, hg = (hc >> 8 & 255) / 255f, hb = (hc & 255) / 255f;
        try {
            // The rocks thrown out, as bodies (they write depth, the rest does not)
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, ROCK);
            BufferBuilder rocks = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Impact im : IMPACTS) {
                ejecta(rocks, im, cam, now, hr, hg, hb);
            }
            draw(rocks);
            RenderSystem.depthMask(false);
            // The dust cloud (see-through, far puffs first)
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderTexture(0, DUST);
            List<float[]> puffs = new ArrayList<>();
            for (Impact im : IMPACTS) {
                cloud(puffs, im, cam, now, hr, hg, hb);
            }
            puffs.sort(Comparator.comparingDouble(p -> -(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])));
            BufferBuilder dust = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (float[] p : puffs) {
                quad(dust, p[0], p[1], p[2], left, up, p[3], p[4], p[5], p[6], p[7], p[8]);
            }
            draw(dust);
            // Light added: the flash, the fireball, the burning rocks' glow, the molten crater, the shock wave
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.setShaderTexture(0, GLOW);
            BufferBuilder glow = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Impact im : IMPACTS) {
                fire(glow, im, cam, now, left, up, hr, hg, hb);
            }
            draw(glow);
            RenderSystem.setShaderTexture(0, CRACKS);
            BufferBuilder crater = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Impact im : IMPACTS) {
                float t = (float) (now - im.start());
                float k = IncursionClient.smooth(0, 6, t) * (1 - IncursionClient.smooth(120, LIFE, t));
                ground(crater, im, cam, im.power() * 1.6f, 0, hr * k, hg * k * .7f, hb * k * .4f, 1, .06f);
            }
            draw(crater);
            RenderSystem.setShaderTexture(0, SHOCK);
            BufferBuilder shock = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Impact im : IMPACTS) {
                float t = (float) (now - im.start());
                if (t < 36) {
                    float r = im.power() * 16 * IncursionClient.smooth(0, 36, t);
                    float k = 1 - t / 36;
                    ground(shock, im, cam, r, 0, .9f * k, .85f * k, .8f * k, k, .25f);
                }
            }
            draw(shock);
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting);
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void quad(BufferBuilder b, float x, float y, float z, Vector3f left, Vector3f up, float s, float r, float g, float bl, float a, float spin) {
        float c = Mth.cos(spin), sn = Mth.sin(spin);
        float lx = (left.x * c + up.x * sn) * s, ly = (left.y * c + up.y * sn) * s, lz = (left.z * c + up.z * sn) * s;
        float ux = (up.x * c - left.x * sn) * s, uy = (up.y * c - left.y * sn) * s, uz = (up.z * c - left.z * sn) * s;
        b.addVertex(x - lx - ux, y - ly - uy, z - lz - uz).setUv(0, 1).setColor(r, g, bl, a);
        b.addVertex(x + lx - ux, y + ly - uy, z + lz - uz).setUv(1, 1).setColor(r, g, bl, a);
        b.addVertex(x + lx + ux, y + ly + uy, z + lz + uz).setUv(1, 0).setColor(r, g, bl, a);
        b.addVertex(x - lx + ux, y - ly + uy, z - lz + uz).setUv(0, 0).setColor(r, g, bl, a);
    }

    /** A square lying on the ground round the impact, {@code r} across its half, {@code lift} above it. */
    private static void ground(BufferBuilder b, Impact im, Vec3 cam, float r, float lift, float cr, float cg, float cb, float a, float rise) {
        float x = (float) (im.at().x - cam.x), y = (float) (im.at().y - cam.y) + rise + lift, z = (float) (im.at().z - cam.z);
        b.addVertex(x - r, y, z - r).setUv(0, 0).setColor(Math.min(1, cr), Math.min(1, cg), Math.min(1, cb), a);
        b.addVertex(x - r, y, z + r).setUv(0, 1).setColor(Math.min(1, cr), Math.min(1, cg), Math.min(1, cb), a);
        b.addVertex(x + r, y, z + r).setUv(1, 1).setColor(Math.min(1, cr), Math.min(1, cg), Math.min(1, cb), a);
        b.addVertex(x + r, y, z - r).setUv(1, 0).setColor(Math.min(1, cr), Math.min(1, cg), Math.min(1, cb), a);
    }

    /** Where rock {@code i} of an impact is at {@code t} ticks (thrown up and out, falling back), or null once landed. */
    private static Vector3f rock(Impact im, int i, float t) {
        Random r = new Random(im.seed() * 977L + i);
        float a = r.nextFloat() * Mth.TWO_PI, out = (.25f + .45f * r.nextFloat()) * (.35f + im.power() * .06f), upv = (.55f + .65f * r.nextFloat()) * (.4f
                + im.power() * .05f);
        float y = upv * t - .04f * t * t;
        if (t > 0 && y < -1) {
            return null;
        }
        return new Vector3f(Mth.cos(a) * out * t, y, Mth.sin(a) * out * t);
    }

    private static void ejecta(BufferBuilder b, Impact im, Vec3 cam, double now, float hr, float hg, float hb) {
        float t = (float) (now - im.start());
        if (t > 120) {
            return;
        }
        float ox = (float) (im.at().x - cam.x), oy = (float) (im.at().y - cam.y), oz = (float) (im.at().z - cam.z);
        Vector3f p = new Vector3f(), n = new Vector3f();
        for (int i = 0; i < EJECTA; i++) {
            Vector3f at = rock(im, i, t);
            if (at == null) {
                continue;
            }
            Random r = new Random(im.seed() * 31L + i);
            float size = (.25f + .45f * r.nextFloat()) * (.6f + im.power() * .08f);
            Quaternionf turn = new Quaternionf().rotateAxis(t * (.1f + .2f * r.nextFloat()), r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() + .1f);
            IncursionMeteorRenderer.Mesh m = IncursionMeteorRenderer.mesh(im.seed() + i, 1, 1);
            float[] pos = m.pos(), nrm = m.nrm(), uv = m.uv();
            int[] tris = m.tris();
            float hot = 1 - IncursionClient.smooth(20, 110, t);
            for (int k = 0; k < tris.length; k += 3) {
                // Only its faces turned to us (the camera at the origin)
                float fx = 0, fy = 0, fz = 0, cx = 0, cy = 0, cz = 0;
                for (int q = 0; q < 3; q++) {
                    int vi = tris[k + q];
                    fx += nrm[vi * 3];
                    fy += nrm[vi * 3 + 1];
                    fz += nrm[vi * 3 + 2];
                    cx += pos[vi * 3];
                    cy += pos[vi * 3 + 1];
                    cz += pos[vi * 3 + 2];
                }
                turn.transform(n.set(fx, fy, fz));
                turn.transform(p.set(cx / 3, cy / 3, cz / 3)).mul(size).add(at).add(ox, oy, oz);
                if (n.dot(p) >= 0) {
                    continue;
                }
                for (int q = 0; q < 4; q++) {
                    int vi = tris[k + Math.min(q, 2)];
                    turn.transform(p.set(pos[vi * 3], pos[vi * 3 + 1], pos[vi * 3 + 2])).mul(size).add(at).add(ox, oy, oz);
                    turn.transform(n.set(nrm[vi * 3], nrm[vi * 3 + 1], nrm[vi * 3 + 2]));
                    float lit = .25f + .6f * Math.max(0, n.y);
                    float glow = hot * (.6f + .4f * Math.max(0, -n.y));
                    b.addVertex(p.x, p.y, p.z).setUv(uv[vi * 2], uv[vi * 2 + 1])
                            .setColor(Math.min(1, lit + hr * glow), Math.min(1, lit * .95f + hg * glow * .6f), Math.min(1, lit * .9f + hb * glow * .3f), 1);
                }
            }
        }
    }

    /** The flash, the fireball, and each burning rock's glow and its streak. */
    private static void fire(BufferBuilder b, Impact im, Vec3 cam, double now, Vector3f left, Vector3f up, float hr, float hg, float hb) {
        float t = (float) (now - im.start());
        float ox = (float) (im.at().x - cam.x), oy = (float) (im.at().y - cam.y), oz = (float) (im.at().z - cam.z);
        float pw = im.power();
        if (t < 10) {
            float k = 1 - t / 10;
            quad(b, ox, oy + pw * .5f, oz, left, up, pw * 9 * (.6f + .4f * k), k, k, k * .95f, k, 0);
        }
        if (t < 60) {
            // The fireball: white-hot, swelling, going orange, then dark red, then gone
            float grow = 1 - (float) Math.exp(-t / 6f);
            float k = 1 - IncursionClient.smooth(10, 60, t);
            float s = pw * (1.2f + 2.6f * grow);
            quad(b, ox, oy + s * .6f, oz, left, up, s, Math.min(1, hr + .3f * k) * k, (hg * .8f + .4f * k) * k, (hb * .5f + .3f * k * k) * k, k, t * .02f);
            quad(b, ox, oy + s * .5f, oz, left, up, s * .55f, k, k * .9f, k * .7f, k * k, -t * .03f);
        }
        if (t < 120) {
            for (int i = 0; i < EJECTA; i++) {
                Vector3f at = rock(im, i, t);
                if (at == null) {
                    continue;
                }
                float k = 1 - IncursionClient.smooth(30, 120, t);
                quad(b, ox + at.x, oy + at.y, oz + at.z, left, up, .8f + pw * .12f, hr * k, hg * k * .6f, hb * k * .3f, k, 0);
                for (int s = 1; s <= 5; s++) {
                    Vector3f back = rock(im, i, Math.max(0, t - s * 1.5f));
                    if (back != null) {
                        float f = k * (1 - s / 6f);
                        quad(b, ox + back.x, oy + back.y, oz + back.z, left, up, (.6f + pw * .1f) * (1 - s * .1f), hr * f * .7f, hg * f * .35f, hb * f * .15f, f, 0);
                    }
                }
            }
        }
    }

    /**
     * The dust cloud's puffs (x, y, z from the camera, size, r, g, b, alpha, spin): a stem rising from the crater, a cap
     * rolling out over it, lit orange from below at first, then grey; thinning away at the end.
     */
    private static void cloud(List<float[]> out, Impact im, Vec3 cam, double now, float hr, float hg, float hb) {
        float t = (float) (now - im.start());
        float ox = (float) (im.at().x - cam.x), oy = (float) (im.at().y - cam.y), oz = (float) (im.at().z - cam.z);
        float pw = im.power();
        float height = pw * 7 * IncursionClient.smooth(0, 90, t) + pw * 2 * IncursionClient.smooth(90, 400, t);
        float fade = 1 - IncursionClient.smooth(LIFE * .55f, LIFE, t);
        float fire = 1 - IncursionClient.smooth(20, 140, t);
        Random r = new Random(im.seed());
        for (int i = 0; i < PUFFS; i++) {
            boolean cap = i >= PUFFS / 3;
            float a = r.nextFloat() * Mth.TWO_PI, j = r.nextFloat(), spin = r.nextFloat() * 6;
            float x, y, z, s;
            if (!cap) {
                float h = height * (i / (float) (PUFFS / 3));
                x = Mth.cos(a) * pw * .5f * j;
                z = Mth.sin(a) * pw * .5f * j;
                y = h;
                s = pw * (.9f + .5f * j) * (.6f + .4f * IncursionClient.smooth(0, 60, t));
            } else {
                float ring = pw * (1.2f + 2.4f * IncursionClient.smooth(20, 260, t)) * (.5f + .5f * j);
                x = Mth.cos(a) * ring;
                z = Mth.sin(a) * ring;
                y = height + pw * (.3f * Mth.sin(a * 3 + i) + .4f * j);
                s = pw * (1.4f + .9f * j) * IncursionClient.smooth(10, 120, t) * (1 + .4f * IncursionClient.smooth(150, LIFE, t));
            }
            if (s < .05f) {
                continue;
            }
            float glowBelow = fire * (cap ? .5f : 1) * (1 - (y / Math.max(1, height)) * .5f);
            float grey = .42f + .1f * j;
            float cr = grey * (1 - glowBelow) + hr * glowBelow, cg = grey * .95f * (1 - glowBelow) + hg * .55f * glowBelow,
                    cb = grey * .9f * (1 - glowBelow) + hb * .3f * glowBelow;
            out.add(new float[]{ox + x, oy + y, oz + z, s, Math.min(1, cr), Math.min(1, cg), Math.min(1, cb), .85f * fade, spin + t * .004f});
        }
    }
}
