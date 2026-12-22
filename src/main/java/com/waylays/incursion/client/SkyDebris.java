package com.waylays.incursion.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.platform.GlStateManager;
import com.waylays.incursion.IncursionMod;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * What the other world brings with it, in the sky between it and us, as bodies (drawn with the sky, before our storm):
 * <ul>
 * <li>its moon, beside it: whole at first, its crust cracking with light as the worlds near each other, then torn apart
 * by them (its pieces flying out, then strung along its way like a necklace of rocks, a cloud of dust where it broke);</li>
 * <li>a field of rocks torn off its crust, tumbling round it in a broad belt, more and more of them, spreading out and
 * burning (their side turned to it lit by its fires) as it comes nearer.</li>
 * </ul>
 * Everything follows from how far it has come and the game's time, so every player sees the same.
 */
final class SkyDebris {
    private static final ResourceLocation ROCK = tex("meteor_rock"), MOON = tex("moon"), CRACKS = tex("meteor_cracks"), GLOW = tex("glow");
    /** The rocks of the belt, and the moon's pieces once it breaks. */
    private static final int ROCKS = 96, PIECES = 46;
    /** How far it has come when the moon starts cracking, and when it breaks. */
    private static final float CRACKS_AT = .34f, BREAKS_AT = .52f;
    /** How far off the moon and the belt are drawn (in front of the world's face, drawn at 81). */
    private static final float MOON_DIST = 79, NEAR = 52, FAR = 76;

    private static boolean filtered;

    private SkyDebris() {}

    private static ResourceLocation tex(String name) {
        return IncursionMod.id("textures/environment/incursion/" + name + ".png");
    }

    /** A body to draw: where (from us), its size, its turn, its shape, whether it is the moon, how hot it glows. */
    private record Body(Vector3f at, float size, Quaternionf turn, IncursionMeteorRenderer.Mesh mesh, boolean moon, float burn, float alpha) {}

    private static Vector3f[] basis(Vector3f d) {
        Vector3f right = new Vector3f(d).cross(0, 1, 0);
        if (right.lengthSquared() < 1e-4f) {
            right.set(1, 0, 0);
        }
        right.normalize();
        return new Vector3f[]{right, new Vector3f(right).cross(d).normalize()};
    }

    /** The direction {@code beta} radians off {@code d}, turned {@code psi} round it. */
    private static Vector3f around(Vector3f d, Vector3f right, Vector3f up, float beta, float psi) {
        float sb = Mth.sin(beta), cb = Mth.cos(beta), cp = Mth.cos(psi), sp = Mth.sin(psi);
        return new Vector3f(d.x * cb + (right.x * cp + up.x * sp) * sb, d.y * cb + (right.y * cp + up.y * sp) * sb, d.z * cb + (right.z * cp + up.z * sp) * sb)
                .normalize();
    }

    /**
     * The moon and the belt round world {@code dir} ({@code deg} its angular radius), {@code alpha} how much it shows,
     * {@code a} how far it has come, {@code light} the light falling on it, {@code hc} the incursion's heat colour.
     */
    static void render(Vector3f dir, float deg, float alpha, float a, double time, Vector3f light, int hc, int k) {
        if (alpha <= .01f) {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (!filtered) {
            for (ResourceLocation r : new ResourceLocation[]{ROCK, MOON, CRACKS}) {
                mc.getTextureManager().getTexture(r).setFilter(true, false);
            }
            filtered = true;
        }
        Vector3f[] ru = basis(dir);
        float ang = (float) Math.toRadians(Math.min(deg, 80));
        List<Body> bodies = new ArrayList<>();
        // The moon: beside the world, drifting slowly along its way round it, whole, then broken
        float orbit = 2.8f + (float) (time * .0025) + k * 2.6f;
        float moonBeta = Math.min(1.45f, ang * 1.55f + .1f);
        Vector3f moonDir = around(dir, ru[0], ru[1], moonBeta, orbit);
        Vector3f moonAt = new Vector3f(moonDir).mul(MOON_DIST);
        float moonSize = MOON_DIST * Mth.sin(ang) * .24f + 2.2f;
        Quaternionf moonTurn = new Quaternionf().rotateY((float) (time * .01)).rotateX(.4f);
        float broken = IncursionClient.smooth(BREAKS_AT, BREAKS_AT + .2f, a);
        if (a < BREAKS_AT) {
            bodies.add(new Body(moonAt, moonSize, moonTurn, IncursionMeteorRenderer.mesh(4711 + k, 3, .06f), true,
                    IncursionClient.smooth(CRACKS_AT, BREAKS_AT, a), alpha));
        } else {
            // Its pieces: thrown out from where it broke, then strung back along its way (the nearer pieces ahead)
            Random r = new Random(9100 + k);
            float since = a - BREAKS_AT;
            for (int i = 0; i < PIECES; i++) {
                Vector3f out = new Vector3f(r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() - .5f).normalize();
                float speed = .3f + r.nextFloat();
                float spread = moonSize * (.6f + since * 9 * speed);
                float lag = (r.nextFloat() - .3f) * since * 1.6f;
                Vector3f pieceDir = around(dir, ru[0], ru[1], moonBeta * (1 + (r.nextFloat() - .5f) * since * .8f), orbit - lag);
                Vector3f at = new Vector3f(pieceDir).mul(MOON_DIST).add(new Vector3f(out).mul(spread));
                float size = moonSize * (i < 6 ? .32f + .1f * r.nextFloat() : .08f + .16f * r.nextFloat());
                Quaternionf turn = new Quaternionf().rotateAxis((float) (time * (.05f + .1f * r.nextFloat())) + i, out.x, out.y, out.z);
                bodies.add(new Body(at, size, turn, IncursionMeteorRenderer.mesh(800 + i, size > moonSize * .2f ? 2 : 1, 1), false,
                        Math.max(.3f, 1 - since * 2), alpha));
            }
        }
        // The belt: rocks round the world, more of them and farther out as it comes, burning on the side it lights
        float belt = IncursionClient.smooth(.18f, .45f, a);
        int count = (int) (ROCKS * IncursionClient.smooth(.18f, .85f, a));
        if (belt > .01f && count > 0) {
            Random r = new Random(5300 + k);
            for (int i = 0; i < ROCKS; i++) {
                float psi0 = r.nextFloat() * Mth.TWO_PI, rate = (.002f + .004f * r.nextFloat()) * (r.nextBoolean() ? 1 : -1);
                float ring = 1.04f + .7f * r.nextFloat() * r.nextFloat();
                float wobble = .12f * Mth.sin(psi0 * 3 + i);
                float dist = NEAR + (FAR - NEAR) * r.nextFloat();
                float base = .3f + 1.6f * r.nextFloat() * r.nextFloat();
                int seed = 300 + i;
                float spinRate = .03f + .08f * r.nextFloat();
                Vector3f axis = new Vector3f(r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() - .5f).normalize();
                if (i >= count) {
                    continue;
                }
                float psi = psi0 + (float) (time * rate);
                float beta = Math.min(1.5f, ang * (ring + .35f * a) + wobble * ang);
                Vector3f d = around(dir, ru[0], ru[1], beta, psi);
                Vector3f at = new Vector3f(d).mul(dist);
                float size = base * (.7f + .9f * a);
                Quaternionf turn = new Quaternionf().rotateAxis((float) (time * spinRate) + i, axis.x, axis.y, axis.z);
                bodies.add(new Body(at, size, turn, IncursionMeteorRenderer.mesh(seed, size > 1.2f ? 2 : 1, 1), false,
                        IncursionClient.smooth(.55f, .95f, a), alpha * belt));
            }
        }
        // Far to near (nothing is drawn with depth here): the moon behind the rocks in front of it
        bodies.sort(Comparator.comparingDouble(b -> -b.at().lengthSquared()));
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.disableCull();
        RenderSystem.defaultBlendFunc();
        float hr = (hc >> 16 & 255) / 255f, hg = (hc >> 8 & 255) / 255f, hb = (hc & 255) / 255f;
        Vector3f toWorld = new Vector3f(dir);
        for (Body body : bodies) {
            RenderSystem.setShaderTexture(0, body.moon() ? MOON : ROCK);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            solid(b, body, light, toWorld, hr, hg, hb);
            draw(b);
        }
        // Their cracks and burning sides: light added (no order needed)
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.setShaderTexture(0, CRACKS);
        BufferBuilder glow = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        boolean any = false;
        for (Body body : bodies) {
            if (body.burn() > .02f) {
                cracks(glow, body, toWorld, hr, hg, hb, time);
                any = true;
            }
        }
        if (any) {
            draw(glow);
        } else {
            MeshData unused = glow.build();
            if (unused != null) {
                unused.close();
            }
        }
        // Where the moon broke: a cloud of glowing dust fading out
        if (broken > 0 && broken < 1) {
            RenderSystem.setShaderTexture(0, GLOW);
            BufferBuilder dust = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            float s = moonSize * (2 + 6 * broken);
            float f = (1 - broken) * alpha;
            billboard(dust, moonAt, s, hr * .9f + .1f, hg * .6f + .2f, hb * .4f + .2f, f * .8f);
            billboard(dust, moonAt, s * .4f, 1, .95f, .85f, f * (1 - broken) * .9f);
            draw(dust);
        }
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
    }

    private static void draw(BufferBuilder b) {
        MeshData mesh = b.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    /** A body lit: our key light on it, its dark side faintly lit by the world behind it, its face to the world burning. */
    private static void solid(BufferBuilder b, Body body, Vector3f light, Vector3f toWorld, float hr, float hg, float hb) {
        IncursionMeteorRenderer.Mesh m = body.mesh();
        float[] pos = m.pos(), nrm = m.nrm(), uv = m.uv();
        int[] t = m.tris();
        Vector3f p = new Vector3f(), n = new Vector3f();
        float tint = body.moon() ? 1 : .9f;
        for (int i = 0; i < t.length; i += 3) {
            if (!facing(body, pos, nrm, t, i)) {
                continue;
            }
            for (int q = 0; q < 4; q++) {
                int vi = t[i + Math.min(q, 2)];
                body.turn().transform(p.set(pos[vi * 3], pos[vi * 3 + 1], pos[vi * 3 + 2])).mul(body.size()).add(body.at());
                body.turn().transform(n.set(nrm[vi * 3], nrm[vi * 3 + 1], nrm[vi * 3 + 2]));
                float key = Math.max(0, n.dot(light));
                float back = Math.max(0, n.dot(toWorld)) * (.25f + .6f * body.burn());
                float r = tint * (.06f + .95f * key) + hr * back, g = tint * (.055f + .9f * key) + hg * back * .6f, bl = tint * (.05f + .85f * key)
                        + hb * back * .4f;
                b.addVertex(p.x, p.y, p.z).setUv(uv[vi * 2], uv[vi * 2 + 1]).setColor(Math.min(1, r), Math.min(1, g), Math.min(1, bl), body.alpha());
            }
        }
    }

    /** A body's molten cracks, glowing in the heat colour, brightest on its side turned to the world. */
    private static void cracks(BufferBuilder b, Body body, Vector3f toWorld, float hr, float hg, float hb, double time) {
        IncursionMeteorRenderer.Mesh m = body.mesh();
        float[] pos = m.pos(), nrm = m.nrm(), uv = m.uv();
        int[] t = m.tris();
        Vector3f p = new Vector3f(), n = new Vector3f();
        float pulse = (float) (.8 + .2 * Math.sin(time * 3 + body.size()));
        float repeat = body.moon() ? 3 : 1;
        for (int i = 0; i < t.length; i += 3) {
            if (!facing(body, pos, nrm, t, i)) {
                continue;
            }
            for (int q = 0; q < 4; q++) {
                int vi = t[i + Math.min(q, 2)];
                body.turn().transform(p.set(pos[vi * 3], pos[vi * 3 + 1], pos[vi * 3 + 2])).mul(body.size() * 1.01f).add(body.at());
                body.turn().transform(n.set(nrm[vi * 3], nrm[vi * 3 + 1], nrm[vi * 3 + 2]));
                float k = body.burn() * pulse * (.35f + .65f * Math.max(0, n.dot(toWorld)));
                b.addVertex(p.x, p.y, p.z).setUv(uv[vi * 2] * repeat, uv[vi * 2 + 1] * repeat)
                        .setColor(Math.min(1, hr * k + .2f * k), Math.min(1, hg * k + .1f * k), Math.min(1, hb * k), body.alpha());
            }
        }
    }

    /**
     * Whether triangle {@code i} of a body faces us (we are at the origin): only those drawn, the body being drawn with no
     * depth (its far side would show through).
     */
    private static boolean facing(Body body, float[] pos, float[] nrm, int[] t, int i) {
        float nx = 0, ny = 0, nz = 0, cx = 0, cy = 0, cz = 0;
        for (int q = 0; q < 3; q++) {
            int vi = t[i + q];
            nx += nrm[vi * 3];
            ny += nrm[vi * 3 + 1];
            nz += nrm[vi * 3 + 2];
            cx += pos[vi * 3];
            cy += pos[vi * 3 + 1];
            cz += pos[vi * 3 + 2];
        }
        Vector3f n = body.turn().transform(new Vector3f(nx, ny, nz));
        Vector3f c = body.turn().transform(new Vector3f(cx / 3, cy / 3, cz / 3)).mul(body.size()).add(body.at());
        return n.dot(c) < 0;
    }

    private static void billboard(BufferBuilder b, Vector3f at, float size, float r, float g, float bl, float a) {
        Vector3f toUs = new Vector3f(at).negate().normalize();
        Vector3f right = new Vector3f(toUs).cross(0, 1, 0);
        if (right.lengthSquared() < 1e-4f) {
            right.set(1, 0, 0);
        }
        right.normalize().mul(size / 2);
        Vector3f up = new Vector3f(right).cross(toUs).normalize().mul(size / 2);
        b.addVertex(at.x - right.x - up.x, at.y - right.y - up.y, at.z - right.z - up.z).setUv(0, 1).setColor(r, g, bl, a);
        b.addVertex(at.x + right.x - up.x, at.y + right.y - up.y, at.z + right.z - up.z).setUv(1, 1).setColor(r, g, bl, a);
        b.addVertex(at.x + right.x + up.x, at.y + right.y + up.y, at.z + right.z + up.z).setUv(1, 0).setColor(r, g, bl, a);
        b.addVertex(at.x - right.x + up.x, at.y - right.y + up.y, at.z - right.z + up.z).setUv(0, 0).setColor(r, g, bl, a);
    }
}
