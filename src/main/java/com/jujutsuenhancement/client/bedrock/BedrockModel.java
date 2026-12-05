package com.jujutsuenhancement.client.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.client.anim.BedrockAnim;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A Bedrock geometry (tools/build_models.py: {@code bedrock/models/geometry.x.json}) drawn in the space of the Bedrock model
 * (pixels, y up, -z forward, +x to the entity's left) with the bone animations of {@link BedrockAnim}. The caller has already put the
 * pose stack into the entity's space (1 unit = 1 block, forward = +z) with x mirrored, see {@link #prepare}.
 */
public final class BedrockModel {
    private static final Map<String, BedrockModel> CACHE = new HashMap<>();

    private static final class Cube {
        float[] pivot;
        float[] rot;
        /** per face: 4 corners x (x, y, z, u, v) in pixels / texture fractions, then the normal */
        float[][] quads = new float[6][];
        float[][] normals = new float[6][];
    }

    private static final class Bone {
        String name;
        int parent = -1;
        float[] pivot = new float[3];
        float[] rot = new float[3];
        boolean hide;
        List<Cube> cubes = new ArrayList<>();
        List<Integer> children = new ArrayList<>();
    }

    private final List<Bone> bones = new ArrayList<>();
    private final Map<String, Integer> byName = new HashMap<>();
    public final int texW;
    public final int texH;

    private BedrockModel(JsonObject json) {
        texW = json.get("tw").getAsInt();
        texH = json.get("th").getAsInt();
        JsonArray arr = json.getAsJsonArray("b");
        List<String> parents = new ArrayList<>();
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            Bone b = new Bone();
            b.name = o.get("n").getAsString();
            if (o.has("pv")) b.pivot = floats(o.getAsJsonArray("pv"));
            if (o.has("r")) b.rot = floats(o.getAsJsonArray("r"));
            b.hide = o.has("hide");
            if (o.has("c")) for (JsonElement c : o.getAsJsonArray("c")) b.cubes.add(cube(c.getAsJsonObject(), texW, texH));
            byName.put(b.name, bones.size());
            bones.add(b);
            parents.add(o.has("p") ? o.get("p").getAsString() : null);
        }
        for (int i = 0; i < bones.size(); i++) {
            String p = parents.get(i);
            Integer pi = p == null ? null : byName.get(p);
            if (pi != null && pi != i) {
                bones.get(i).parent = pi;
                bones.get(pi).children.add(i);
            }
        }
    }

    private static float[] floats(JsonArray a) {
        float[] f = new float[a.size()];
        for (int i = 0; i < f.length; i++) f[i] = a.get(i).getAsFloat();
        return f;
    }

    private static Cube cube(JsonObject o, int tw, int th) {
        Cube c = new Cube();
        float[] org = floats(o.getAsJsonArray("o"));
        float[] size = floats(o.getAsJsonArray("s"));
        float inf = o.has("i") ? o.get("i").getAsFloat() : 0;
        boolean mirror = o.has("m");
        if (o.has("pv")) c.pivot = floats(o.getAsJsonArray("pv"));
        if (o.has("r")) c.rot = floats(o.getAsJsonArray("r"));
        float x0 = org[0] - inf, y0 = org[1] - inf, z0 = org[2] - inf;
        float x1 = org[0] + size[0] + inf, y1 = org[1] + size[1] + inf, z1 = org[2] + size[2] + inf;
        // face uv rectangles {u, v, w, h}: north (-z), south (+z), east (+x), west (-x), up, down
        float[][] uv = new float[6][];
        if (o.has("f")) {
            JsonObject f = o.getAsJsonObject("f");
            String[] names = {"north", "south", "east", "west", "up", "down"};
            for (int i = 0; i < 6; i++) if (f.has(names[i])) uv[i] = floats(f.getAsJsonArray(names[i]));
        } else {
            float u = o.getAsJsonArray("uv").get(0).getAsFloat(), v = o.getAsJsonArray("uv").get(1).getAsFloat();
            float w = size[0], h = size[1], d = size[2];
            uv[0] = new float[] {u + d, v + d, w, h};
            uv[1] = new float[] {u + d + w + d, v + d, w, h};
            uv[2] = new float[] {u, v + d, d, h};
            uv[3] = new float[] {u + d + w, v + d, d, h};
            uv[4] = new float[] {u + d, v, w, d};
            uv[5] = new float[] {u + d + w, v + d, w, -d};
            if (mirror) {   // east and west swap, every face turns around
                float[] t = uv[2];
                uv[2] = uv[3];
                uv[3] = t;
                for (int i = 0; i < 6; i++) {
                    uv[i] = new float[] {uv[i][0] + uv[i][2], uv[i][1], -uv[i][2], uv[i][3]};
                }
            }
        }
        // corners per face, counter clockwise seen from outside, as (x, y, z): the uv rectangle runs left-to-right, top-to-bottom
        float[][][] corners = {
            {{x1, y1, z0}, {x0, y1, z0}, {x0, y0, z0}, {x1, y0, z0}},   // north (-z), seen from -z: +x is on the left
            {{x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}, {x0, y0, z1}},   // south
            {{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z0}, {x1, y0, z1}},   // east (+x)
            {{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}, {x0, y0, z0}},   // west (-x)
            {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}},   // up
            {{x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}},   // down
        };
        float[][] normals = {{0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        for (int f = 0; f < 6; f++) {
            if (uv[f] == null) continue;
            float u0 = uv[f][0] / tw, v0 = uv[f][1] / th, u1 = (uv[f][0] + uv[f][2]) / tw, v1 = (uv[f][1] + uv[f][3]) / th;
            float[][] tc = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
            float[] q = new float[20];
            for (int k = 0; k < 4; k++) {
                q[k * 5] = corners[f][k][0];
                q[k * 5 + 1] = corners[f][k][1];
                q[k * 5 + 2] = corners[f][k][2];
                q[k * 5 + 3] = tc[k][0];
                q[k * 5 + 4] = tc[k][1];
            }
            c.quads[f] = q;
            c.normals[f] = normals[f];
        }
        return c;
    }

    /** the names of the bones of the geometry */
    public java.util.Set<String> boneNames() {
        return byName.keySet();
    }

    /** the rest rotation (degrees) of a bone of the geometry, null when it has none */
    public float[] restRot(String bone) {
        Integer i = byName.get(bone);
        return i == null ? null : bones.get(i).rot;
    }

    public static BedrockModel get(String geometry) {
        if (CACHE.containsKey(geometry)) return CACHE.get(geometry);
        BedrockModel m = null;
        try {
            Optional<Resource> res = net.minecraft.client.Minecraft.getInstance().getResourceManager()
                    .getResource(new ResourceLocation(JujutsuEnhancement.MODID, "bedrock/models/" + geometry + ".json"));
            if (res.isPresent()) {
                try (java.io.Reader r = res.get().openAsReader()) {
                    m = new BedrockModel(JsonParser.parseReader(r).getAsJsonObject());
                }
            }
        } catch (Exception ignored) {
            // the entity stays invisible
        }
        CACHE.put(geometry, m);
        return m;
    }

    public static void clear() {
        CACHE.clear();
    }

    /** Puts the stack into the model's space: the entity's feet, turned by {@code yaw}, 1 unit = 1 pixel (the caller scales by 1/16). */
    public static void prepare(PoseStack ps, float yaw) {
        ps.mulPose(Axis.YP.rotationDegrees(180.0F - yaw));
        ps.scale(-1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);
    }

    /** {@code anim} (may be null) sampled at {@code time} seconds; {@code alpha} 0..1; {@code fullBright} ignores the world light. */
    /** overlay of the vertices drawn next (the red of a hit creature); NO_OVERLAY normally */
    public static int overlay = OverlayTexture.NO_OVERLAY;

    public void render(PoseStack ps, VertexConsumer vc, int light, BedrockAnim anim, float time, float r, float g, float b, float alpha) {
        for (int i = 0; i < bones.size(); i++) if (bones.get(i).parent < 0) bone(ps, vc, light, anim, time, i, r, g, b, alpha);
    }

    private void bone(PoseStack ps, VertexConsumer vc, int light, BedrockAnim anim, float time, int idx, float r, float g, float b, float a) {
        Bone bo = bones.get(idx);
        BedrockAnim.Pose pose = anim == null ? null : anim.sample(bo.name, time);
        ps.pushPose();
        float[] rot = bo.rot;
        if (pose != null && pose.pos != null) ps.translate(pose.pos[0], pose.pos[1], pose.pos[2]);
        ps.translate(bo.pivot[0], bo.pivot[1], bo.pivot[2]);
        float rx = rot[0], ry = rot[1], rz = rot[2];
        if (pose != null && pose.rot != null) {
            rx += pose.rot[0];
            ry += pose.rot[1];
            rz += pose.rot[2];
        }
        rotate(ps, rx, ry, rz);
        if (pose != null && pose.scale != null) ps.scale(pose.scale[0], pose.scale[1], pose.scale[2]);
        ps.translate(-bo.pivot[0], -bo.pivot[1], -bo.pivot[2]);
        if (!bo.hide) for (Cube c : bo.cubes) cube(ps, vc, light, c, r, g, b, a);
        for (int ch : bo.children) bone(ps, vc, light, anim, time, ch, r, g, b, a);
        ps.popPose();
    }

    // ------------------------------------------------------------------------------------------------------------ on a player

    /**
     * Draws the geometry in the model space of the vanilla player (pixels / 16, y down, forward = -z): a Bedrock point (x, y, z) is at
     * (x, 24 - y, z), the bone angles are applied there as they are (the numbers of the vanilla parts and of Bedrock's player skeleton are the same).
     * {@code frames} gives, for the bones that belong to the player's skeleton (head, body, arms, legs), the frame {Matrix4f, Matrix3f} of the animated vanilla
     * part in the coordinates of the model at rest; those bones do not sample {@code anim} again (it is in the part already). The stack is the
     * layer's (the model space).
     */
    public void renderPlayer(PoseStack ps, VertexConsumer vc, int light, BedrockAnim anim, float time, java.util.function.Function<String, Object[]> frames,
                             float r, float g, float b, float alpha) {
        renderPlayer(ps, vc, light, anim == null ? null : n -> anim.sample(n, time), frames, r, g, b, alpha);
    }

    /** {@code poser}: the pose of a bone by its name (null = rest), e.g. several animations summed */
    public void renderPlayer(PoseStack ps, VertexConsumer vc, int light, java.util.function.Function<String, BedrockAnim.Pose> poser,
                             java.util.function.Function<String, Object[]> frames, float r, float g, float b, float alpha) {
        for (int i = 0; i < bones.size(); i++) if (bones.get(i).parent < 0) boneP(ps, vc, light, poser, frames, i, r, g, b, alpha);
    }

    private void boneP(PoseStack ps, VertexConsumer vc, int light, java.util.function.Function<String, BedrockAnim.Pose> poser,
                       java.util.function.Function<String, Object[]> frames, int idx, float r, float g, float b, float a) {
        Bone bo = bones.get(idx);
        Object[] fr = frames.apply(bo.name);
        ps.pushPose();
        BedrockAnim.Pose pose = null;
        if (fr != null) {
            ps.last().pose().set((Matrix4f) fr[0]);
            ps.last().normal().set((Matrix3f) fr[1]);
        } else if (poser != null) {
            pose = poser.apply(bo.name);
        }
        float px = bo.pivot[0], py = 24 - bo.pivot[1], pz = bo.pivot[2];
        if (pose != null && pose.pos != null) ps.translate(pose.pos[0] / 16F, -pose.pos[1] / 16F, pose.pos[2] / 16F);
        ps.translate(px / 16F, py / 16F, pz / 16F);
        float rx = bo.rot[0], ry = bo.rot[1], rz = bo.rot[2];
        if (pose != null && pose.rot != null) {
            rx += pose.rot[0];
            ry += pose.rot[1];
            rz += pose.rot[2];
        }
        rotateV(ps, rx, ry, rz);
        if (pose != null && pose.scale != null) ps.scale(pose.scale[0], pose.scale[1], pose.scale[2]);
        ps.translate(-px / 16F, -py / 16F, -pz / 16F);
        if (!bo.hide) for (Cube c : bo.cubes) cubeP(ps, vc, light, c, r, g, b, a);
        for (int ch : bo.children) boneP(ps, vc, light, poser, frames, ch, r, g, b, a);
        ps.popPose();
    }

    /** the vanilla model space: the angles are the same numbers, z then y then x */
    private static void rotateV(PoseStack ps, float rx, float ry, float rz) {
        if (rx == 0 && ry == 0 && rz == 0) return;
        ps.mulPose(new org.joml.Quaternionf().rotationZYX((float) Math.toRadians(rz), (float) Math.toRadians(ry), (float) Math.toRadians(rx)));
    }

    private static void cubeP(PoseStack ps, VertexConsumer vc, int light, Cube c, float r, float g, float b, float a) {
        boolean turned = c.rot != null;
        if (turned) {
            ps.pushPose();
            float[] pv = c.pivot == null ? new float[3] : c.pivot;
            ps.translate(pv[0] / 16F, (24 - pv[1]) / 16F, pv[2] / 16F);
            rotateV(ps, c.rot[0], c.rot[1], c.rot[2]);
            ps.translate(-pv[0] / 16F, -(24 - pv[1]) / 16F, -pv[2] / 16F);
        }
        Matrix4f m = ps.last().pose();
        Matrix3f n = ps.last().normal();
        Vector3f nv = new Vector3f();
        for (int f = 0; f < 6; f++) {
            float[] q = c.quads[f];
            if (q == null) continue;
            n.transform(c.normals[f][0], -c.normals[f][1], c.normals[f][2], nv);
            nv.normalize();
            for (int k = 0; k < 4; k++) {
                vc.vertex(m, q[k * 5] / 16F, (24 - q[k * 5 + 1]) / 16F, q[k * 5 + 2] / 16F).color(r, g, b, a).uv(q[k * 5 + 3], q[k * 5 + 4])
                        .overlayCoords(overlay).uv2(light).normal(nv.x, nv.y, nv.z).endVertex();
            }
        }
        if (turned) ps.popPose();
    }

    /** Bedrock's angles in the y-up space: Z, then Y, then X, the signs of x and z reversed. */
    private static void rotate(PoseStack ps, float rx, float ry, float rz) {
        if (rx == 0 && ry == 0 && rz == 0) return;
        ps.mulPose(new org.joml.Quaternionf().rotationZYX((float) Math.toRadians(-rz), (float) Math.toRadians(ry), (float) Math.toRadians(-rx)));
    }

    private static void cube(PoseStack ps, VertexConsumer vc, int light, Cube c, float r, float g, float b, float a) {
        boolean turned = c.rot != null;
        if (turned) {
            ps.pushPose();
            float[] pv = c.pivot == null ? new float[3] : c.pivot;
            ps.translate(pv[0], pv[1], pv[2]);
            rotate(ps, c.rot[0], c.rot[1], c.rot[2]);
            ps.translate(-pv[0], -pv[1], -pv[2]);
        }
        Matrix4f m = ps.last().pose();
        Matrix3f n = ps.last().normal();
        Vector3f nv = new Vector3f();
        for (int f = 0; f < 6; f++) {
            float[] q = c.quads[f];
            if (q == null) continue;
            n.transform(c.normals[f][0], c.normals[f][1], c.normals[f][2], nv);
            nv.normalize();
            for (int k = 0; k < 4; k++) {
                vc.vertex(m, q[k * 5], q[k * 5 + 1], q[k * 5 + 2]).color(r, g, b, a).uv(q[k * 5 + 3], q[k * 5 + 4])
                        .overlayCoords(overlay).uv2(light).normal(nv.x, nv.y, nv.z).endVertex();
            }
        }
        if (turned) ps.popPose();
    }
}
