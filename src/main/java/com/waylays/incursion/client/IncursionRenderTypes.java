package com.waylays.incursion.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.waylays.incursion.IncursionMod;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * The incursion's render types: light added onto what lies behind it (glows, flames, bolts: drawn as they come, as light
 * added shows the same in any order), and a see-through veil that hides nothing behind it (smoke, dust, glass).
 */
public abstract class IncursionRenderTypes extends RenderType {
    private static final Map<ResourceLocation, RenderType> GLOWS = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> VEILS = new HashMap<>();

    private IncursionRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort, Runnable setup,
                                 Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    public static RenderType glow(ResourceLocation texture) {
        return GLOWS.computeIfAbsent(texture, t -> create(IncursionMod.MODID + "_glow", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false,
                false, CompositeState.builder()
                        .setShaderState(RENDERTYPE_EYES_SHADER)
                        .setTextureState(new TextureStateShard(t, false, false))
                        .setTransparencyState(ADDITIVE_TRANSPARENCY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }

    /** See-through, from both sides, lit by the world, hiding nothing behind it (sorted far to near). */
    public static RenderType veil(ResourceLocation texture) {
        return VEILS.computeIfAbsent(texture, t -> create(IncursionMod.MODID + "_veil", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true,
                true, CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new TextureStateShard(t, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(true)));
    }
}
