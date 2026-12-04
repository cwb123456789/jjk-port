package com.jujutsuenhancement.client.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jujutsuenhancement.JujutsuEnhancement;
import com.jujutsuenhancement.bfn.BfnEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

/**
 * The render controllers of the Bedrock client entities ({@code bedrock/render_controllers.json}): which geometry, texture and material an
 * entity shows, chosen by the entity's properties ({@code query.property('property:x') >= 1 ? Geometry.a : Geometry.b},
 * {@code Array.variants[query.property('property:x')]}).
 */
public final class RenderControllers {
    /** One layer to draw: geometry id, texture path ("textures/..."), material name, ignore_lighting. */
    public record Layer(String geometry, String texture, String material, boolean fullBright) {}

    private static JsonObject all;

    private RenderControllers() {}

    private static JsonObject all() {
        if (all == null) {
            all = new JsonObject();
            try {
                Optional<Resource> res = Minecraft.getInstance().getResourceManager()
                        .getResource(new ResourceLocation(JujutsuEnhancement.MODID, "bedrock/render_controllers.json"));
                if (res.isPresent()) {
                    try (java.io.Reader r = res.get().openAsReader()) {
                        all = JsonParser.parseReader(r).getAsJsonObject();
                    }
                }
            } catch (Exception ignored) {
                // default layer only
            }
        }
        return all;
    }

    /** The layers the entity shows now: one per render controller of its client entity. */
    public static List<Layer> layers(BfnEntity e, EntityDefs.Def d, List<String> controllers) {
        return layers(e::prop, d, controllers);
    }

    /** the same for any bearer of properties (a player: see PlayerExtras); a controller the pack does not define is skipped when {@code skipUnknown} */
    public static List<Layer> layers(java.util.function.ToDoubleFunction<String> props, EntityDefs.Def d, List<String> controllers) {
        return layers(props, d, controllers, false);
    }

    public static List<Layer> layers(java.util.function.ToDoubleFunction<String> props, EntityDefs.Def d, List<String> controllers, boolean skipUnknown) {
        List<Layer> out = new ArrayList<>();
        if (controllers.isEmpty()) controllers = List.of("controller.render.default");
        for (String name : controllers) {
            // the Sukuna markings layers are left out on purpose (the user does not want them)
            if (name.equals("controller.render.sukuna_markings") || name.equals("controller.render.sukuna_markings2")) continue;
            JsonObject rc = all().has(name) ? all().getAsJsonObject(name) : null;
            if (rc == null) {
                if (skipUnknown) continue;
                String geo = d.geomap().getOrDefault("default", d.geos().isEmpty() ? null : d.geos().get(0));
                out.add(new Layer(geo, d.tex().get("default"), d.mat().getOrDefault("default", "entity"), false));
                continue;
            }
            Eval ev = new Eval(props, rc.has("arrays") ? rc.getAsJsonObject("arrays") : new JsonObject());
            String geoRef = rc.has("geometry") ? ev.ref(rc.get("geometry").getAsString()) : "geometry.default";
            String texRef = null;
            if (rc.has("textures") && rc.get("textures").isJsonArray() && rc.getAsJsonArray("textures").size() > 0) texRef = ev.ref(rc.getAsJsonArray("textures").get(0).getAsString());
            String matRef = "material.default";
            if (rc.has("materials") && rc.get("materials").isJsonArray() && rc.getAsJsonArray("materials").size() > 0) {
                JsonObject m = rc.getAsJsonArray("materials").get(0).getAsJsonObject();
                if (!m.entrySet().isEmpty()) matRef = ev.ref(m.entrySet().iterator().next().getValue().getAsString());
            }
            String geo = lookup(d.geomap(), geoRef, "geometry.");
            String tex = lookup(d.tex(), texRef, "texture.");
            String mat = lookup(d.mat(), matRef, "material.");
            boolean bright = rc.has("ignore_lighting") && rc.get("ignore_lighting").isJsonPrimitive() && rc.get("ignore_lighting").getAsString().equals("true");
            out.add(new Layer(geo, tex, mat == null ? "entity" : mat, bright));
        }
        return out;
    }

    private static String lookup(java.util.Map<String, String> map, String ref, String prefix) {
        if (ref == null || !ref.startsWith(prefix)) return null;
        String key = ref.substring(prefix.length());
        for (var en : map.entrySet()) if (en.getKey().toLowerCase(Locale.ROOT).equals(key)) return en.getValue();
        return null;
    }

    /** a small interpreter for the expressions of render controllers: numbers, query.property, arrays, ternaries, comparisons */
    private static final class Eval {
        private final java.util.function.ToDoubleFunction<String> props;
        private final JsonObject arrays;
        private String s;
        private int p;

        Eval(java.util.function.ToDoubleFunction<String> props, JsonObject arrays) {
            this.props = props;
            this.arrays = arrays;
        }

        String ref(String expr) {
            s = expr.trim();
            p = 0;
            try {
                Object v = ternary();
                return v instanceof String str ? str : null;
            } catch (RuntimeException ex) {
                return null;
            }
        }

        private void ws() {
            while (p < s.length() && s.charAt(p) == ' ') p++;
        }

        private boolean eat(String t) {
            ws();
            if (s.startsWith(t, p)) {
                p += t.length();
                return true;
            }
            return false;
        }

        private Object ternary() {
            Object c = or();
            if (eat("?")) {
                Object a = ternary();
                if (!eat(":")) throw new IllegalStateException();
                Object b = ternary();
                return truthy(c) ? a : b;
            }
            return c;
        }

        private static boolean truthy(Object o) {
            return o instanceof Double d ? d != 0 : o != null;
        }

        private Object or() {
            Object l = and();
            while (true) {
                if (eat("||")) {
                    Object r = and();
                    l = truthy(l) || truthy(r) ? 1.0 : 0.0;
                } else return l;
            }
        }

        private Object and() {
            Object l = cmp();
            while (true) {
                if (eat("&&")) {
                    Object r = cmp();
                    l = truthy(l) && truthy(r) ? 1.0 : 0.0;
                } else return l;
            }
        }

        private Object cmp() {
            Object l = add();
            while (true) {
                String op = null;
                for (String o : new String[] {">=", "<=", "==", "!=", ">", "<"}) {
                    if (eat(o)) {
                        op = o;
                        break;
                    }
                }
                if (op == null) return l;
                double a = num(l), b = num(add());
                boolean r = switch (op) {
                    case ">=" -> a >= b;
                    case "<=" -> a <= b;
                    case "==" -> a == b;
                    case "!=" -> a != b;
                    case ">" -> a > b;
                    default -> a < b;
                };
                l = r ? 1.0 : 0.0;
            }
        }

        private Object add() {
            Object l = unary();
            while (true) {
                if (eat("+")) l = num(l) + num(unary());
                else {
                    ws();
                    if (p < s.length() && s.charAt(p) == '-') {
                        p++;
                        l = num(l) - num(unary());
                    } else return l;
                }
            }
        }

        private Object unary() {
            if (eat("!")) return truthy(unary()) ? 0.0 : 1.0;
            ws();
            if (p < s.length() && s.charAt(p) == '-') {
                p++;
                return -num(unary());
            }
            return primary();
        }

        private static double num(Object o) {
            return o instanceof Double d ? d : 0.0;
        }

        private Object primary() {
            ws();
            if (eat("(")) {
                Object v = ternary();
                eat(")");
                return v;
            }
            int st = p;
            if (p < s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.')) {
                while (p < s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.')) p++;
                return Double.parseDouble(s.substring(st, p));
            }
            while (p < s.length() && (Character.isLetterOrDigit(s.charAt(p)) || s.charAt(p) == '_' || s.charAt(p) == '.')) p++;
            String id = s.substring(st, p).toLowerCase(Locale.ROOT);
            if (id.equals("true")) return 1.0;
            if (id.equals("false")) return 0.0;
            if (id.equals("query.property") || id.equals("q.property")) {
                eat("(");
                ws();
                char q = s.charAt(p++);
                int e = s.indexOf(q, p);
                String name = s.substring(p, e);
                p = e + 1;
                eat(")");
                return props.applyAsDouble(name);
            }
            if (id.startsWith("array.")) {
                eat("[");
                int idx = (int) Math.floor(num(ternary()));
                eat("]");
                for (String kind : new String[] {"geometries", "textures", "materials"}) {
                    if (!arrays.has(kind)) continue;
                    JsonObject k = arrays.getAsJsonObject(kind);
                    for (var en : k.entrySet()) {
                        if (en.getKey().toLowerCase(Locale.ROOT).equals(id)) {
                            JsonArray a = en.getValue().getAsJsonArray();
                            if (a.size() == 0) return null;
                            JsonElement el = a.get(Math.max(0, Math.min(idx, a.size() - 1)));
                            return el.getAsString().toLowerCase(Locale.ROOT);
                        }
                    }
                }
                return null;
            }
            if (id.startsWith("geometry.") || id.startsWith("texture.") || id.startsWith("material.")) return id;
            throw new IllegalStateException(id);
        }
    }
}
