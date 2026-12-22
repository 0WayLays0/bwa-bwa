package com.waylays.incursion.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.waylays.incursion.IncursionMeteor;
import com.waylays.incursion.IncursionMod;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * A meteor of the incursion, as a real body: a boulder of scorched basalt (its own shape for each meteor: a sphere
 * pushed in and out by noise, flattened, lumpy), tumbling; its face turned into the fall white-hot, molten cracks glowing
 * all over it; in front of it, the bow shock (a cone of plasma torn back along its sides); round it the glow of its
 * heat, a white-hot streak just behind it and splinters of rock torn off it, burning. Its long trail of fire and its
 * smoke left in the sky are the sky's (IncursionSky). The rain of fire's small stones: the rock, its cracks, its glow.
 */
public class IncursionMeteorRenderer extends EntityRenderer<IncursionMeteor> {
    private static final ResourceLocation ROCK = tex("meteor_rock"), CRACKS = tex("meteor_cracks"), PLASMA = tex("plasma"), GLOW = tex("meteor_glow"),
            FLAME = tex("flame_trail");
    private static final int FULL = LightTexture.FULL_BRIGHT;

    /** A rock's shape: its points (x, y, z), their normals, their texture coordinates, its triangles. */
    record Mesh(float[] pos, float[] nrm, float[] uv, int[] tris) {}

    private static final Map<Integer, Mesh> MESHES = new LinkedHashMap<>(32, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Mesh> eldest) {
            return size() > 64;
        }
    };

    public IncursionMeteorRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    private static ResourceLocation tex(String name) {
        return IncursionMod.id("textures/environment/incursion/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(IncursionMeteor meteor) {
        return ROCK;
    }

    @Override
    public boolean shouldRender(IncursionMeteor meteor, Frustum frustum, double x, double y, double z) {
        return true;
    }

    // ---------------------------------------------------------------- the rock's shape

    private static float hash(int x, int y, int z, int seed) {
        int h = x * 374761393 + y * 668265263 + z * 1274126177 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Smooth noise in space, 0 to 1. */
    static float noise(float x, float y, float z, int seed) {
        int ix = Mth.floor(x), iy = Mth.floor(y), iz = Mth.floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        float v000 = hash(ix, iy, iz, seed), v100 = hash(ix + 1, iy, iz, seed), v010 = hash(ix, iy + 1, iz, seed), v110 = hash(ix + 1, iy + 1, iz, seed);
        float v001 = hash(ix, iy, iz + 1, seed), v101 = hash(ix + 1, iy, iz + 1, seed), v011 = hash(ix, iy + 1, iz + 1, seed);
        float v111 = hash(ix + 1, iy + 1, iz + 1, seed);
        float a = Mth.lerp(fx, v000, v100), b = Mth.lerp(fx, v010, v110), c = Mth.lerp(fx, v001, v101), d = Mth.lerp(fx, v011, v111);
        return Mth.lerp(fz, Mth.lerp(fy, a, b), Mth.lerp(fy, c, d));
    }

    /**
     * A rock for {@code seed}: an icosahedron split twice (162 points), each point pushed in or out by noise (large lumps,
     * then smaller ones, a few flat facets where it split), the whole squashed into an uneven boulder; radius about 1.
     */
    static Mesh mesh(int seed) {
        return mesh(seed, 2, 1);
    }

    /**
     * A rock for {@code seed}, split {@code detail} times (1: 80 faces, for small ones seen from far; 2: 320), as rough as
     * {@code rough} (1: a broken boulder; near 0: almost round, a moon).
     */
    static Mesh mesh(int seed, int detail, float rough) {
        int key = seed * 31 + detail * 7 + Float.floatToIntBits(rough);
        synchronized (MESHES) {
            return MESHES.computeIfAbsent(key, k -> build(seed, detail, rough));
        }
    }

    private static Mesh build(int seed, int detail, float rough) {
        float t = (1 + Mth.sqrt(5)) / 2;
        java.util.List<float[]> v = new java.util.ArrayList<>();
        float[][] base = {{-1, t, 0}, {1, t, 0}, {-1, -t, 0}, {1, -t, 0}, {0, -1, t}, {0, 1, t}, {0, -1, -t}, {0, 1, -t}, {t, 0, -1}, {t, 0, 1}, {-t, 0, -1},
                {-t, 0, 1}};
        for (float[] p : base) {
            float l = Mth.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
            v.add(new float[]{p[0] / l, p[1] / l, p[2] / l});
        }
        int[][] faces = {{0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11}, {1, 5, 9}, {5, 11, 4}, {11, 10, 2}, {10, 7, 6}, {7, 1, 8}, {3, 9, 4},
                {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9}, {4, 9, 5}, {2, 4, 11}, {6, 2, 10}, {8, 6, 7}, {9, 8, 1}};
        java.util.List<int[]> f = new java.util.ArrayList<>(java.util.Arrays.asList(faces));
        for (int pass = 0; pass < detail; pass++) {
            Map<Long, Integer> mids = new java.util.HashMap<>();
            java.util.List<int[]> next = new java.util.ArrayList<>();
            for (int[] tri : f) {
                int a = mid(v, mids, tri[0], tri[1]), b = mid(v, mids, tri[1], tri[2]), c = mid(v, mids, tri[2], tri[0]);
                next.add(new int[]{tri[0], a, c});
                next.add(new int[]{tri[1], b, a});
                next.add(new int[]{tri[2], c, b});
                next.add(new int[]{a, b, c});
            }
            f = next;
        }
        Random r = new Random(seed);
        float sx = 1, sy = 1 - rough * (.28f - .25f * r.nextFloat()), sz = 1 - rough * (.2f - .2f * r.nextFloat());
        // Flat facets: where the rock split off a bigger one
        float[][] cuts = new float[3][];
        for (int k = 0; k < 3; k++) {
            float a = r.nextFloat() * Mth.TWO_PI, b = (r.nextFloat() - .5f) * Mth.PI;
            cuts[k] = new float[]{Mth.cos(a) * Mth.cos(b), Mth.sin(b), Mth.sin(a) * Mth.cos(b), rough < .5f ? 9 : .72f + .15f * r.nextFloat()};
        }
        int n = v.size();
        float[] pos = new float[n * 3], nrm = new float[n * 3], uv = new float[n * 2];
        for (int i = 0; i < n; i++) {
            float[] p = v.get(i);
            float d = 1 + rough * (.32f * (noise(p[0] * 1.6f + 7, p[1] * 1.6f, p[2] * 1.6f, seed) - .5f) * 2
                    + .12f * (noise(p[0] * 4.2f, p[1] * 4.2f + 3, p[2] * 4.2f, seed + 1) - .5f) * 2);
            float x = p[0] * d * sx, y = p[1] * d * sy, z = p[2] * d * sz;
            for (float[] c : cuts) {
                float along = x * c[0] + y * c[1] + z * c[2];
                if (along > c[3]) {
                    float back = along - c[3];
                    x -= c[0] * back;
                    y -= c[1] * back;
                    z -= c[2] * back;
                }
            }
            pos[i * 3] = x;
            pos[i * 3 + 1] = y;
            pos[i * 3 + 2] = z;
            uv[i * 2] = (float) (Math.atan2(p[2], p[0]) / (2 * Math.PI) + .5) * 2;
            uv[i * 2 + 1] = (float) (Math.acos(Mth.clamp(p[1], -1, 1)) / Math.PI) * 1.5f;
        }
        int[] tris = new int[f.size() * 3];
        for (int i = 0; i < f.size(); i++) {
            int[] tri = f.get(i);
            tris[i * 3] = tri[0];
            tris[i * 3 + 1] = tri[1];
            tris[i * 3 + 2] = tri[2];
            // Face normal added to each of its points' normals
            float ax = pos[tri[1] * 3] - pos[tri[0] * 3], ay = pos[tri[1] * 3 + 1] - pos[tri[0] * 3 + 1], az = pos[tri[1] * 3 + 2] - pos[tri[0] * 3 + 2];
            float bx = pos[tri[2] * 3] - pos[tri[0] * 3], by = pos[tri[2] * 3 + 1] - pos[tri[0] * 3 + 1], bz = pos[tri[2] * 3 + 2] - pos[tri[0] * 3 + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            // Turned outward (its points in the order that faces out), so that a drawing that culls back faces keeps it
            float cx = pos[tri[0] * 3] + pos[tri[1] * 3] + pos[tri[2] * 3], cy = pos[tri[0] * 3 + 1] + pos[tri[1] * 3 + 1] + pos[tri[2] * 3 + 1];
            float cz = pos[tri[0] * 3 + 2] + pos[tri[1] * 3 + 2] + pos[tri[2] * 3 + 2];
            if (nx * cx + ny * cy + nz * cz < 0) {
                tris[i * 3 + 1] = tri[2];
                tris[i * 3 + 2] = tri[1];
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            for (int k : tri) {
                nrm[k * 3] += nx;
                nrm[k * 3 + 1] += ny;
                nrm[k * 3 + 2] += nz;
            }
        }
        for (int i = 0; i < n; i++) {
            float l = Mth.sqrt(nrm[i * 3] * nrm[i * 3] + nrm[i * 3 + 1] * nrm[i * 3 + 1] + nrm[i * 3 + 2] * nrm[i * 3 + 2]);
            if (l > 1.0E-6f) {
                nrm[i * 3] /= l;
                nrm[i * 3 + 1] /= l;
                nrm[i * 3 + 2] /= l;
            }
        }
        return new Mesh(pos, nrm, uv, tris);
    }

    private static int mid(java.util.List<float[]> v, Map<Long, Integer> mids, int a, int b) {
        long key = a < b ? (long) a << 32 | b : (long) b << 32 | a;
        Integer known = mids.get(key);
        if (known != null) {
            return known;
        }
        float[] p = v.get(a), q = v.get(b);
        float x = p[0] + q[0], y = p[1] + q[1], z = p[2] + q[2], l = Mth.sqrt(x * x + y * y + z * z);
        v.add(new float[]{x / l, y / l, z / l});
        mids.put(key, v.size() - 1);
        return v.size() - 1;
    }

    // ---------------------------------------------------------------- drawing

    private static int argb(float a, float r, float g, float b) {
        return (int) (Mth.clamp(a, 0, 1) * 255) << 24 | (int) (Mth.clamp(r, 0, 1) * 255) << 16 | (int) (Mth.clamp(g, 0, 1) * 255) << 8
                | (int) (Mth.clamp(b, 0, 1) * 255);
    }

    /**
     * The rock drawn: each point coloured by how squarely it faces into the fall ({@code fall}, in the rock's own frame):
     * that face white-hot, its sides glowing, its back dark; {@code glowOnly}: its cracks (light added, the heat colour).
     */
    static void drawMesh(VertexConsumer c, PoseStack.Pose p, Mesh m, float scale, Vector3f fall, int heat, boolean glowOnly, float intensity) {
        float hr = (heat >> 16 & 255) / 255f, hg = (heat >> 8 & 255) / 255f, hb = (heat & 255) / 255f;
        int[] t = m.tris();
        float[] pos = m.pos(), nrm = m.nrm(), uv = m.uv();
        for (int i = 0; i < t.length; i += 3) {
            for (int k = 0; k < 4; k++) {
                int vi = t[i + Math.min(k, 2)];
                float nx = nrm[vi * 3], ny = nrm[vi * 3 + 1], nz = nrm[vi * 3 + 2];
                float face = Math.max(0, nx * fall.x + ny * fall.y + nz * fall.z);
                int col;
                if (glowOnly) {
                    float k2 = intensity * (.35f + .65f * face);
                    col = argb(1, hr * k2 + face * face * .5f * intensity, hg * k2 + face * face * .45f * intensity, hb * k2 + face * face * .3f * intensity);
                } else {
                    float hot = face * face * face;
                    float r = Mth.lerp(hot, .42f, 1), g = Mth.lerp(hot, .38f, .78f), b = Mth.lerp(hot, .37f, .5f);
                    col = argb(1, r, g, b);
                }
                RenderHelper.vertex(c, p, pos[vi * 3] * scale, pos[vi * 3 + 1] * scale, pos[vi * 3 + 2] * scale, uv[vi * 2], uv[vi * 2 + 1], col, FULL, nx, ny,
                        nz);
            }
        }
    }

    /** A square facing the camera round {@code at} (in the pose's frame), {@code size} across. */
    private void billboard(VertexConsumer c, PoseStack.Pose p, Vector3f at, float size, int argb) {
        Quaternionf q = this.entityRenderDispatcher.cameraOrientation();
        Vector3f r = q.transform(new Vector3f(size / 2, 0, 0)), u = q.transform(new Vector3f(0, size / 2, 0));
        RenderHelper.vertex(c, p, at.x - r.x - u.x, at.y - r.y - u.y, at.z - r.z - u.z, 0, 1, argb, FULL, 0, 0, 1);
        RenderHelper.vertex(c, p, at.x + r.x - u.x, at.y + r.y - u.y, at.z + r.z - u.z, 1, 1, argb, FULL, 0, 0, 1);
        RenderHelper.vertex(c, p, at.x + r.x + u.x, at.y + r.y + u.y, at.z + r.z + u.z, 1, 0, argb, FULL, 0, 0, 1);
        RenderHelper.vertex(c, p, at.x - r.x + u.x, at.y - r.y + u.y, at.z - r.z + u.z, 0, 0, argb, FULL, 0, 0, 1);
    }

    /**
     * The bow shock: a cone of plasma round the rock's front ({@code dir}, unit, the way it falls), opening back along
     * its sides, its streaks flowing back ({@code flow}); {@code reach} its length, {@code r0} its width at the nose and
     * {@code r1} at its end.
     */
    private static void cone(VertexConsumer c, PoseStack.Pose p, Vector3f dir, float nose, float reach, float r0, float r1, float flow, int argbFront,
                             int argbBack) {
        Vector3f side = Math.abs(dir.y) > .9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        Vector3f e1 = new Vector3f(dir).cross(side).normalize(), e2 = new Vector3f(dir).cross(e1).normalize();
        int rings = 8, segs = 16;
        for (int i = 0; i < rings; i++) {
            float t0 = (float) i / rings, t1 = (float) (i + 1) / rings;
            float z0 = nose - reach * t0, z1 = nose - reach * t1;
            float w0 = r0 + (r1 - r0) * Mth.sqrt(t0), w1 = r0 + (r1 - r0) * Mth.sqrt(t1);
            int c0 = lerpColour(argbFront, argbBack, t0), c1 = lerpColour(argbFront, argbBack, t1);
            for (int s = 0; s < segs; s++) {
                float a0 = s * Mth.TWO_PI / segs, a1 = (s + 1) * Mth.TWO_PI / segs;
                corner(c, p, dir, e1, e2, z0, w0, a0, (float) s / segs, t0 - flow, c0);
                corner(c, p, dir, e1, e2, z1, w1, a0, (float) s / segs, t1 - flow, c1);
                corner(c, p, dir, e1, e2, z1, w1, a1, (float) (s + 1) / segs, t1 - flow, c1);
                corner(c, p, dir, e1, e2, z0, w0, a1, (float) (s + 1) / segs, t0 - flow, c0);
            }
        }
    }

    private static void corner(VertexConsumer c, PoseStack.Pose p, Vector3f dir, Vector3f e1, Vector3f e2, float z, float w, float a, float u, float v,
                               int argb) {
        float ca = Mth.cos(a), sa = Mth.sin(a);
        float x = dir.x * z + (e1.x * ca + e2.x * sa) * w, y = dir.y * z + (e1.y * ca + e2.y * sa) * w, zz = dir.z * z + (e1.z * ca + e2.z * sa) * w;
        RenderHelper.vertex(c, p, x, y, zz, u, v, argb, FULL, e1.x * ca + e2.x * sa, e1.y * ca + e2.y * sa, e1.z * ca + e2.z * sa);
    }

    private static int lerpColour(int a, int b, float t) {
        int r = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int x = a >> sh & 255, y = b >> sh & 255;
            r |= (int) (x + (y - x) * t) << sh;
        }
        return r;
    }

    /** A streak from {@code a} to {@code b} (in the pose's frame), {@code width} across, always turned to the camera. */
    private static void streak(VertexConsumer c, PoseStack.Pose p, Vector3f a, Vector3f b, Vector3f cam, float wa, float wb, int ca, int cb, float v0,
                               float v1) {
        Vector3f along = new Vector3f(b).sub(a);
        Vector3f toCam = new Vector3f(cam).sub(a);
        Vector3f side = along.cross(toCam, new Vector3f());
        if (side.lengthSquared() < 1.0E-8f) {
            return;
        }
        side.normalize();
        RenderHelper.vertex(c, p, a.x - side.x * wa, a.y - side.y * wa, a.z - side.z * wa, 0, v0, ca, FULL, 0, 1, 0);
        RenderHelper.vertex(c, p, a.x + side.x * wa, a.y + side.y * wa, a.z + side.z * wa, 1, v0, ca, FULL, 0, 1, 0);
        RenderHelper.vertex(c, p, b.x + side.x * wb, b.y + side.y * wb, b.z + side.z * wb, 1, v1, cb, FULL, 0, 1, 0);
        RenderHelper.vertex(c, p, b.x - side.x * wb, b.y - side.y * wb, b.z - side.z * wb, 0, v1, cb, FULL, 0, 1, 0);
    }

    @Override
    public void render(IncursionMeteor meteor, float yaw, float partialTicks, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        float s = meteor.size();
        boolean ember = meteor.ember();
        float age = meteor.tickCount + partialTicks;
        int seed = meteor.seed();
        Random r = new Random(seed);
        Vec3 v = meteor.getDeltaMovement();
        Vector3f fall = new Vector3f((float) v.x, (float) v.y, (float) v.z);
        if (fall.lengthSquared() < 1.0E-6f) {
            fall.set(0, -1, 0);
        }
        fall.normalize();
        int heat = IncursionClient.heatColour();
        float flicker = .85f + .15f * Mth.sin(age * 1.7f + seed) * Mth.sin(age * 2.9f);
        Vec3 camAt = this.entityRenderDispatcher.camera.getPosition().subtract(meteor.getPosition(partialTicks));
        Vector3f cam = new Vector3f((float) camAt.x, (float) camAt.y, (float) camAt.z);

        // The rock, tumbling, and its cracks glowing
        Mesh mesh = mesh(seed);
        float scale = s * .55f;
        Vector3f axis = new Vector3f(r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() - .5f).normalize();
        float spin = age * (.05f + .06f * r.nextFloat()) / Math.max(.6f, s * .5f);
        Quaternionf turn = new Quaternionf().rotateAxis(spin, axis.x, axis.y, axis.z);
        poseStack.pushPose();
        poseStack.mulPose(turn);
        PoseStack.Pose rock = poseStack.last();
        // The fall seen from the rock's own turned frame (so its front stays the hot one as it tumbles)
        Vector3f localFall = new Quaternionf(turn).conjugate().transform(new Vector3f(fall));
        drawMesh(buffer.getBuffer(RenderType.entityCutoutNoCull(ROCK)), rock, mesh, scale, localFall, heat, false, 1);
        drawMesh(buffer.getBuffer(IncursionRenderTypes.glow(CRACKS)), rock, mesh, scale * 1.01f, localFall, heat, true, flicker);
        poseStack.popPose();
        PoseStack.Pose p = poseStack.last();
        // (Each buffer asked for again before it is drawn into: asking the world's buffers for another type ends the last one's batch)
        VertexConsumer glow = buffer.getBuffer(IncursionRenderTypes.glow(GLOW));
        float hr = (heat >> 16 & 255) / 255f, hg = (heat >> 8 & 255) / 255f, hb = (heat & 255) / 255f;
        // Its heat round it
        billboard(glow, p, new Vector3f(), s * (ember ? 3 : 5.5f), argb(1, hr * .8f * flicker, hg * .6f * flicker, hb * .5f * flicker));
        billboard(glow, p, new Vector3f(fall).mul(scale * .7f), s * (ember ? 1.4f : 2.4f), argb(1, flicker, .92f * flicker, .75f * flicker));
        if (ember) {
            // A short tail of flame
            VertexConsumer flame = buffer.getBuffer(IncursionRenderTypes.glow(FLAME));
            streak(flame, p, new Vector3f(), new Vector3f(fall).mul(-s * 9), cam, s * .7f, s * .2f, argb(1, hr, hg * .8f + .1f, hb * .5f),
                    argb(1, hr * .3f, hg * .15f, 0), -age * .2f, 1 - age * .2f);
            return;
        }
        // The bow shock: plasma piled up in front of it, torn back along its sides
        VertexConsumer plasma = buffer.getBuffer(IncursionRenderTypes.glow(PLASMA));
        float flow = age * .09f;
        cone(plasma, p, fall, scale * 1.3f, s * 3.2f, scale * .3f, s * 1.1f, flow, argb(1, .8f * flicker, .75f * flicker, .65f * flicker),
                argb(1, hr * .2f, hg * .1f, hb * .05f));
        cone(plasma, p, fall, scale * 1.45f, s * 4.6f, scale * .5f, s * 1.6f, flow * .7f + .3f, argb(1, hr * .7f, hg * .45f, hb * .3f), argb(1, 0, 0, 0));
        // A white-hot streak just behind it
        VertexConsumer flame = buffer.getBuffer(IncursionRenderTypes.glow(FLAME));
        streak(flame, p, new Vector3f(fall).mul(scale * .3f), new Vector3f(fall).mul(-s * 4.5f), cam, s * .38f, s * .55f, argb(1, .85f, .8f, .65f),
                argb(1, hr * .5f, hg * .3f, hb * .15f), -age * .25f, 1.5f - age * .25f);
        // Splinters torn off it, burning, falling behind
        for (int k = 0; k < 4; k++) {
            float back = s * (2.5f + 3.5f * ((age * (.06f + .02f * k) + k * .27f) % 1));
            Vector3f off = new Vector3f(r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() - .5f).mul(s * 1.6f);
            Vector3f at = new Vector3f(fall).mul(-back).add(off);
            float size = s * (.1f + .08f * r.nextFloat());
            poseStack.pushPose();
            poseStack.translate(at.x, at.y, at.z);
            poseStack.mulPose(new Quaternionf().rotateAxis(age * .3f + k, axis.y, axis.z, axis.x));
            drawMesh(buffer.getBuffer(RenderType.entityCutoutNoCull(ROCK)), poseStack.last(), mesh(seed + k + 1), size, localFall, heat, false, 1);
            drawMesh(buffer.getBuffer(IncursionRenderTypes.glow(CRACKS)), poseStack.last(), mesh(seed + k + 1), size * 1.02f, localFall, heat, true, 1);
            poseStack.popPose();
            billboard(buffer.getBuffer(IncursionRenderTypes.glow(GLOW)), p, at, size * 6, argb(1, hr * .7f, hg * .45f, hb * .3f));
        }
    }
}
