package com.waylays.incursion.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** A vertex in the entity format (position, colour, uv, overlay, light, normal), carried through a pose. */
public final class RenderHelper {
    private RenderHelper() {}

    public static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z, float u, float v,
                              int argb, int light, float nx, float ny, float nz) {
        // The position and normal Minecraft's addVertex(pose, ...) and setNormal(pose, ...) work out, handed over as one
        // whole vertex: the game's buffers write that in one go instead of element by element (the same bytes). Worked
        // out as plain numbers, JOML's sums in JOML's order (the same bits): the vector the game makes for each vertex
        // was, in game, a good quarter of the garbage made while spells are drawn (what makes the collector pause it)
        Matrix4f m = pose.pose();
        float px = fma(m.m00(), x, fma(m.m10(), y, fma(m.m20(), z, m.m30())));
        float py = fma(m.m01(), x, fma(m.m11(), y, fma(m.m21(), z, m.m31())));
        float pz = fma(m.m02(), x, fma(m.m12(), y, fma(m.m22(), z, m.m32())));
        Matrix3f n = pose.normal();
        float tx = fma(n.m00(), nx, fma(n.m10(), ny, n.m20() * nz));
        float ty = fma(n.m01(), nx, fma(n.m11(), ny, n.m21() * nz));
        float tz = fma(n.m02(), nx, fma(n.m12(), ny, n.m22() * nz));
        // Always made unit (whether the pose was scaled or not)
        float s = org.joml.Math.invsqrt(Math.max(1.0E-12f, fma(tx, tx, fma(ty, ty, tz * tz))));
        tx *= s;
        ty *= s;
        tz *= s;
        consumer.addVertex(px, py, pz, argb, u, v, OverlayTexture.NO_OVERLAY, light, tx, ty, tz);
    }

    private static float fma(float a, float b, float c) {
        return org.joml.Math.fma(a, b, c);
    }
}
