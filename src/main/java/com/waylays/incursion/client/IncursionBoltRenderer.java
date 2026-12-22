package com.waylays.incursion.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.waylays.incursion.IncursionMod;
import com.waylays.incursion.client.RenderHelper;
import com.waylays.incursion.client.IncursionRenderTypes;
import com.waylays.incursion.IncursionBolt;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * An incursion's bolt striking the ground: first its leader feeling its way down from the storm (a faint channel, a
 * bright tip), then the stroke: a crooked trunk from the storm high above down to the ground, branching, drawn in four
 * lights (the air glowing round it, a wide glow in the incursion's colour, a pale body, a white-hot core), flickering as
 * real lightning does; where it strikes, the ground lit white, a ball of light standing on it, a ring running out.
 */
public class IncursionBoltRenderer extends EntityRenderer<IncursionBolt> {
    private static final ResourceLocation STRIP = IncursionMod.id("textures/environment/incursion/bolt.png");
    private static final ResourceLocation FLASH = IncursionMod.id("textures/environment/incursion/meteor_glow.png");
    private static final ResourceLocation SHOCK = IncursionMod.id("textures/environment/incursion/shock.png");
    /** How bright it is at each tick of its life: it flickers. */
    private static final float[] STROBE = {1, 1, .35f, 1, .8f, .2f, .9f, .5f, .1f, .7f, .3f, .15f, .08f, .03f, 0};
    private static final float HEIGHT = 150;
    /** Its segments (x, y, z, x, y, z, width), worked out once for each bolt. */
    private static final Map<Integer, List<float[]>> SHAPES = new LinkedHashMap<>(32, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, List<float[]>> eldest) {
            return size() > 48;
        }
    };

    public IncursionBoltRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(IncursionBolt e, Frustum frustum, double x, double y, double z) {
        return true;
    }

    private static List<float[]> shape(int seed) {
        return SHAPES.computeIfAbsent(seed, s -> {
            Random r = new Random(s);
            List<float[]> segs = new ArrayList<>();
            List<Vector3f> pts = new ArrayList<>();
            pts.add(new Vector3f((r.nextFloat() - .5f) * 50, HEIGHT, (r.nextFloat() - .5f) * 50));
            pts.add(new Vector3f(0, 0, 0));
            float jag = 26;
            for (int pass = 0; pass < 6; pass++) {
                List<Vector3f> next = new ArrayList<>();
                for (int i = 0; i < pts.size() - 1; i++) {
                    Vector3f a = pts.get(i), b = pts.get(i + 1);
                    next.add(a);
                    next.add(new Vector3f(a).add(b).mul(.5f).add((r.nextFloat() - .5f) * jag, (r.nextFloat() - .5f) * jag * .3f, (r.nextFloat() - .5f) * jag));
                }
                next.add(pts.get(pts.size() - 1));
                pts = next;
                jag *= .52f;
            }
            for (int i = 0; i < pts.size() - 1; i++) {
                Vector3f a = pts.get(i), b = pts.get(i + 1);
                segs.add(new float[] {a.x, a.y, a.z, b.x, b.y, b.z, 1});
                if (i > 3 && i < pts.size() - 8 && r.nextFloat() < .16f) {
                    branch(segs, a, r, 4 + r.nextInt(9), .55f, 0);
                }
            }
            return segs;
        });
    }

    /** A branch: a crooked walk off the trunk, downwards and outwards, now and then branching again. */
    private static void branch(List<float[]> segs, Vector3f start, Random r, int steps, float width, int depth) {
        Vector3f p = new Vector3f(start);
        Vector3f h = new Vector3f((r.nextFloat() - .5f) * 2, -.6f - r.nextFloat() * .6f, (r.nextFloat() - .5f) * 2).normalize();
        float step = 4 + r.nextFloat() * 3;
        for (int s = 0; s < steps; s++) {
            h.add((r.nextFloat() - .5f) * .7f, (r.nextFloat() - .5f) * .3f, (r.nextFloat() - .5f) * .7f).normalize();
            Vector3f q = new Vector3f(p).add(new Vector3f(h).mul(step));
            if (q.y < 1) {
                return;
            }
            float w = width * (1 - .7f * s / steps);
            segs.add(new float[] {p.x, p.y, p.z, q.x, q.y, q.z, w});
            if (depth < 1 && r.nextFloat() < .18f) {
                branch(segs, q, r, 2 + r.nextInt(4), w * .6f, depth + 1);
            }
            p = q;
        }
    }

    @Override
    public void render(IncursionBolt bolt, float yaw, float partialTicks, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        float age = bolt.tickCount + partialTicks;
        float f = STROBE[Mth.clamp(bolt.tickCount, 0, STROBE.length - 1)];
        // The stepped leader: before the stroke, a faint channel feeling its way down from the storm, a bright tip
        float leader = Mth.clamp(age / 1.6f, 0, 1);
        boolean leading = leader < 1;
        if (leading) {
            f = .45f;
        }
        if (f <= .01f) {
            return;
        }
        float front = HEIGHT * (1 - leader);
        int hc = IncursionClient.heatColour();
        float hr = (hc >> 16 & 255) / 255f, hg = (hc >> 8 & 255) / 255f, hb = (hc & 255) / 255f;
        Vec3 cam = this.entityRenderDispatcher.camera.getPosition().subtract(bolt.getPosition(partialTicks));
        PoseStack.Pose pose = poseStack.last();
        List<float[]> shape = shape(bolt.seed());
        VertexConsumer v = buffer.getBuffer(IncursionRenderTypes.glow(STRIP));
        float lowest = HEIGHT;
        float[] tip = null;
        for (float[] s : shape) {
            if (leading && Math.max(s[1], s[4]) < front) {
                continue;
            }
            float[] seg = s;
            if (leading && Math.min(s[1], s[4]) < front) {
                // Cut at the leader's front
                float t = (s[1] - front) / Math.max(1.0E-4f, s[1] - s[4]);
                seg = new float[]{s[0], s[1], s[2], Mth.lerp(t, s[0], s[3]), front, Mth.lerp(t, s[2], s[5]), s[6]};
            }
            if (seg[4] < lowest) {
                lowest = seg[4];
                tip = seg;
            }
            float w = seg[6];
            ribbon(v, pose, seg, cam, 5.5f * w, hr * .22f * f, hg * .22f * f, hb * .3f * f);
            ribbon(v, pose, seg, cam, 3.2f * w, hr * .45f * f, hg * .45f * f, hb * .5f * f);
            ribbon(v, pose, seg, cam, 1.1f * w, (.65f + .35f * hr) * .8f * f, (.65f + .35f * hg) * .8f * f, (.75f + .25f * hb) * .85f * f);
            ribbon(v, pose, seg, cam, .32f * w + .05f, f, f, f);
        }
        VertexConsumer g = buffer.getBuffer(IncursionRenderTypes.glow(FLASH));
        if (leading) {
            if (tip != null) {
                glowAt(g, poseStack, tip[3], tip[4], tip[5], 6, 0xFF000000 | 0xE0E8FF);
            }
            return;
        }
        // The air glowing round the channel, all the way up
        int air = 0xFF000000 | (int) (255 * Math.min(1, hr * .35f * f + .12f * f)) << 16 | (int) (255 * Math.min(1, hg * .3f * f + .12f * f)) << 8
                | (int) (255 * Math.min(1, hb * .35f * f + .18f * f));
        int n = 0;
        for (float[] s : shape) {
            if (s[6] >= 1 && n++ % 6 == 0) {
                glowAt(g, poseStack, s[0], s[1], s[2], 22, air);
            }
        }
        // Where it strikes: the ground lit white, a ball of light standing on it, a ring of light running out
        int flash = 0xFF000000 | (int) (255 * f) << 16 | (int) (235 * f) << 8 | (int) (220 * f);
        float r = 12;
        RenderHelper.vertex(g, pose, -r, .1f, -r, 0, 0, flash, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(g, pose, -r, .1f, r, 0, 1, flash, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(g, pose, r, .1f, r, 1, 1, flash, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(g, pose, r, .1f, -r, 1, 0, flash, LightTexture.FULL_BRIGHT, 0, 1, 0);
        glowAt(g, poseStack, 0, 2, 0, 18, flash);
        glowAt(g, poseStack, 0, 1, 0, 6, 0xFFFFFFFF);
        float ring = 4 + age * 3.5f, rk = Math.max(0, 1 - age / 10);
        if (rk > 0) {
            VertexConsumer sh = buffer.getBuffer(IncursionRenderTypes.glow(SHOCK));
            int rc = 0xFF000000 | (int) (255 * rk * Math.min(1, .5f + hr * .5f)) << 16 | (int) (255 * rk * (.5f + hg * .4f)) << 8 | (int) (255 * rk * .6f);
            RenderHelper.vertex(sh, pose, -ring, .15f, -ring, 0, 0, rc, LightTexture.FULL_BRIGHT, 0, 1, 0);
            RenderHelper.vertex(sh, pose, -ring, .15f, ring, 0, 1, rc, LightTexture.FULL_BRIGHT, 0, 1, 0);
            RenderHelper.vertex(sh, pose, ring, .15f, ring, 1, 1, rc, LightTexture.FULL_BRIGHT, 0, 1, 0);
            RenderHelper.vertex(sh, pose, ring, .15f, -ring, 1, 0, rc, LightTexture.FULL_BRIGHT, 0, 1, 0);
        }
    }

    /** A soft light facing the camera round (x, y, z), {@code size} across. */
    private void glowAt(VertexConsumer g, PoseStack poseStack, float x, float y, float z, float size, int argb) {
        poseStack.pushPose();
        poseStack.translate(x, y, z);
        poseStack.mulPose(this.entityRenderDispatcher.cameraOrientation());
        PoseStack.Pose up = poseStack.last();
        float h = size / 2;
        RenderHelper.vertex(g, up, -h, -h, 0, 0, 1, argb, LightTexture.FULL_BRIGHT, 0, 0, 1);
        RenderHelper.vertex(g, up, h, -h, 0, 1, 1, argb, LightTexture.FULL_BRIGHT, 0, 0, 1);
        RenderHelper.vertex(g, up, h, h, 0, 1, 0, argb, LightTexture.FULL_BRIGHT, 0, 0, 1);
        RenderHelper.vertex(g, up, -h, h, 0, 0, 0, argb, LightTexture.FULL_BRIGHT, 0, 0, 1);
        poseStack.popPose();
    }

    /** A segment drawn as a band facing the camera, {@code width} wide, its light fading to its edges (the strip). */
    private static void ribbon(VertexConsumer v, PoseStack.Pose pose, float[] s, Vec3 cam, float width, float r, float g, float b) {
        float tx = s[3] - s[0], ty = s[4] - s[1], tz = s[5] - s[2];
        float mx = (s[0] + s[3]) * .5f, my = (s[1] + s[4]) * .5f, mz = (s[2] + s[5]) * .5f;
        float cx = (float) cam.x - mx, cy = (float) cam.y - my, cz = (float) cam.z - mz;
        float sx = ty * cz - tz * cy, sy = tz * cx - tx * cz, sz = tx * cy - ty * cx;
        float sl = Mth.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-5f) {
            return;
        }
        float k = width * .5f / sl;
        sx *= k;
        sy *= k;
        sz *= k;
        int c = 0xFF000000 | (int) (255 * Math.min(1, r)) << 16 | (int) (255 * Math.min(1, g)) << 8 | (int) (255 * Math.min(1, b));
        RenderHelper.vertex(v, pose, s[0] - sx, s[1] - sy, s[2] - sz, 0, 0, c, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(v, pose, s[0] + sx, s[1] + sy, s[2] + sz, 1, 0, c, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(v, pose, s[3] + sx, s[4] + sy, s[5] + sz, 1, 1, c, LightTexture.FULL_BRIGHT, 0, 1, 0);
        RenderHelper.vertex(v, pose, s[3] - sx, s[4] - sy, s[5] - sz, 0, 1, c, LightTexture.FULL_BRIGHT, 0, 1, 0);
    }

    @Override
    public ResourceLocation getTextureLocation(IncursionBolt e) {
        return STRIP;
    }
}
