package com.jujutsuenhancement.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * The custom materials of the resource pack ({@code entity.material}: impact frames, outlines, darken, exclusion): blend factors, depth
 * function and the stencil test they set, as render types. They need the stencil buffer of the main render target (see
 * {@link #enableStencil}). Everything else is drawn with the vanilla entity render types.
 */
public final class BedrockRenderTypes extends RenderStateShard {
    private static final Map<String, RenderType> CACHE = new HashMap<>();

    /** per material: blend (src, dst; null = none), depth function (GL), depth write, cull (0 off, 1 on, 2 front faces), stencil: test, front, back func, ref, read mask, write */
    private record Spec(boolean translucentBase, int[] blend, int depth, boolean depthWrite, int cull, boolean stencil, int frontFunc, int backFunc, int ref, int mask,
            boolean write, boolean bright) {}

    private static final int A = GL11.GL_ALWAYS;
    private static final int NE = GL11.GL_NOTEQUAL;
    private static final int EQ = GL11.GL_EQUAL;
    private static final int LE = GL11.GL_LEQUAL;
    private static final int GE = GL11.GL_GEQUAL;
    private static final int[] ALPHA = {GlStateManager.SourceFactor.SRC_ALPHA.value, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA.value};

    private static final Map<String, Spec> SPECS = new HashMap<>();

    static {
        SPECS.put("impact_frame1", new Spec(true, ALPHA, GE, false, 0, true, NE, NE, 1, 0xFF, false, true));
        SPECS.put("impact_frame2", new Spec(false, null, A, false, 2, true, A, A, 1, 1, true, false));
        SPECS.put("outline_base", new Spec(false, null, LE, true, 0, true, A, A, 2, 0xFF, true, false));
        SPECS.put("outline_base_additive", new Spec(false, new int[] {GlStateManager.SourceFactor.ONE.value, GlStateManager.DestFactor.ONE.value}, LE, true, 0, true, A, A, 2, 0xFF, true, true));
        SPECS.put("outline", new Spec(false, ALPHA, LE, false, 2, true, NE, EQ, 2, 2, false, false));
        SPECS.put("impact3", new Spec(true, new int[] {GlStateManager.SourceFactor.DST_COLOR.value, GlStateManager.DestFactor.ZERO.value}, A, true, 1, false, A, A, 0, 0xFF, false, false));
        SPECS.put("entity_exclusion", new Spec(true, new int[] {GlStateManager.SourceFactor.ONE_MINUS_DST_COLOR.value, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR.value}, LE, false, 1, false, A, A, 0, 0xFF, false, false));
        SPECS.put("blackout_box", new Spec(false, null, A, false, 2, true, NE, NE, 1, 1, false, false));
        SPECS.put("whiteout", new Spec(false, null, LE, true, 0, true, A, A, 1, 1, true, false));
        SPECS.put("darken", new Spec(true, ALPHA, A, false, 2, true, A, A, 1, 1, true, true));
    }

    private BedrockRenderTypes() {
        super("bedrock_render_types", () -> {}, () -> {});
    }

    public static boolean has(String material) {
        return SPECS.containsKey(material);
    }

    /** true when the main render target has a stencil buffer (the materials above need it) */
    public static void enableStencil() {
        // the stencil buffer of the main target is opt-in (-Djje.stencil=true): on GLES translation layers (MobileGlues, gl4es) re-creating the
        // target with a stencil attachment leaves the 3D view clipped to a small rectangle (black screen)
        if (!Boolean.getBoolean("jje.stencil")) return;
        try {
            net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().enableStencil();
        } catch (Throwable ignored) {
            // the stencil materials then draw without the test
        }
    }

    public static RenderType get(String material, ResourceLocation tex) {
        String key = material + "|" + tex;
        RenderType rt = CACHE.get(key);
        if (rt == null) {
            rt = build(SPECS.get(material), material, tex);
            CACHE.put(key, rt);
        }
        return rt;
    }

    private static RenderType build(Spec s, String name, ResourceLocation tex) {
        RenderType.CompositeState.CompositeStateBuilder b = RenderType.CompositeState.builder()
                .setShaderState(s.translucentBase() ? RENDERTYPE_ENTITY_TRANSLUCENT_SHADER : RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                .setTextureState(new RenderStateShard.TextureStateShard(tex, false, false))
                .setLightmapState(LIGHTMAP)
                .setOverlayState(NO_OVERLAY)
                .setDepthTestState(new RenderStateShard.DepthTestStateShard("bedrock_depth_" + name, s.depth()))
                .setWriteMaskState(s.depthWrite() ? COLOR_DEPTH_WRITE : COLOR_WRITE);
        if (s.blend() != null) {
            int src = s.blend()[0];
            int dst = s.blend()[1];
            b.setTransparencyState(new RenderStateShard.TransparencyStateShard("bedrock_blend_" + name, () -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(src, dst);
            }, () -> {
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            }));
        } else {
            b.setTransparencyState(NO_TRANSPARENCY);
        }
        b.setCullState(new RenderStateShard.CullStateShard(s.cull() != 0) {
            @Override
            public void setupRenderState() {
                if (s.cull() == 0) RenderSystem.disableCull();
                else {
                    RenderSystem.enableCull();
                    GL11.glCullFace(s.cull() == 2 ? GL11.GL_FRONT : GL11.GL_BACK);
                }
            }

            @Override
            public void clearRenderState() {
                GL11.glCullFace(GL11.GL_BACK);
                RenderSystem.enableCull();
            }
        });
        if (s.stencil() && Boolean.getBoolean("jje.stencil")) {
            b.setLayeringState(new RenderStateShard.LayeringStateShard("bedrock_stencil_" + name, () -> {
                GL11.glEnable(GL11.GL_STENCIL_TEST);
                GL20.glStencilFuncSeparate(GL11.GL_FRONT, s.frontFunc(), s.ref(), s.mask());
                GL20.glStencilFuncSeparate(GL11.GL_BACK, s.backFunc(), s.ref(), s.mask());
                int pass = s.write() ? GL11.GL_REPLACE : GL11.GL_KEEP;
                GL20.glStencilOpSeparate(GL11.GL_FRONT_AND_BACK, pass, pass, pass);
                GL11.glStencilMask(s.write() ? 0xFF : 0);
            }, () -> {
                GL11.glStencilMask(0xFF);
                GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
                GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
                GL11.glDisable(GL11.GL_STENCIL_TEST);
            }));
        }
        return RenderType.create("bedrock_" + name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, true, b.createCompositeState(true));
    }

    /** whether the material is drawn at full brightness (emissive bases) */
    public static boolean bright(String material) {
        Spec s = SPECS.get(material);
        return s != null && s.bright();
    }
}
