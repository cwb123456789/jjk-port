package com.jujutsuenhancement.bfn;

import java.nio.file.*;
import java.util.*;

public final class Mock implements Host {
    public static final class P implements Ent {
        public String name; public Set<String> tags = new LinkedHashSet<>(); public double x, y = 64, z; public int gm = 1;
        public String[] hotbar = new String[9]; public int sel = 0; public Map<String, Integer> inv = new LinkedHashMap<>();
        public List<String> effects = new ArrayList<>(); public boolean player = true; public String type = "player";
        P(String n) { name = n; }
        public String key() { return name; }
        public String typeId() { return type; }
        public String nameTag() { return player ? name : ""; }
        public boolean isPlayer() { return player; }
        public boolean isAlive() { return true; }
        public Set<String> tags() { return tags; }
        public double x() { return x; } public double y() { return y; } public double z() { return z; }
        public float yaw() { return 0; } public float pitch() { return 0; } public double eyeHeight() { return 1.62; }
        public int dim() { return 0; }
        public List<String> families() { return player ? List.of("player") : List.of(); }
        public double[] box() { return new double[] {x - .3, y, z - .3, x + .3, y + 1.8, z + .3}; }
        public int gamemode() { return gm; }
        public int level() { return 0; }
        public double property(String n) { return 0; }
        public boolean hasItem(Selector.HasItem q) {
            String want = q.item().replace("minecraft:", "");
            int count = 0;
            for (int i = 0; i < 9; i++) {
                if (hotbar[i] == null || !hotbar[i].replace("minecraft:", "").equals(want)) continue;
                String loc = q.location();
                if (loc != null) {
                    if (loc.equals("slot.weapon.mainhand") && i != sel) continue;
                    if (loc.equals("slot.hotbar") && q.slot() != null && q.slot() != i) continue;
                    if (loc.equals("slot.inventory")) continue;
                }
                count++;
            }
            if (q.location() == null || q.location().equals("slot.inventory") || (q.location().equals("slot.hotbar") && false)) {
                for (var en : inv.entrySet()) if (en.getKey().replace("minecraft:", "").equals(want)) count += en.getValue();
            }
            return q.quantity() == null ? count >= 1 : q.quantity().test(count);
        }
        void give(String item) { for (int i = 0; i < 9; i++) if (hotbar[i] == null) { hotbar[i] = item; return; } inv.merge(item, 1, Integer::sum); }
        public Object handle() { return this; }
        public String toString() { return name; }
    }

    public final Scores scores = new Scores();
    public final List<P> players = new ArrayList<>();
    public final List<P> others = new ArrayList<>();
    public final Path bp;
    public final Map<String, Integer> unknown = new TreeMap<>();
    public final List<String> log = new ArrayList<>();
    public boolean verbose;

    Mock(Path bp) { this.bp = bp; }

    public Iterable<? extends Ent> entities(int dim) { List<Ent> l = new ArrayList<>(players); l.addAll(others); return l; }
    public List<? extends Ent> players(int dim) { return players; }
    public Scores scores() { return scores; }
    public String blockId(int dim, int x, int y, int z) { return y < 60 ? "stone" : "air"; }
    private final Map<String, Map<String, List<String>>> bundles = new HashMap<>();
    public List<String> functionLines(String path) {
        String top = path.contains("/") ? path.substring(0, path.indexOf('/')) : "_root";
        Map<String, List<String>> b = bundles.get(top);
        if (b == null) {
            b = new HashMap<>();
            try {
                String t = Files.readString(Path.of("" + System.getProperty("jje.res", "/home/claude/jjk-port/src/main/resources/assets/jujutsuenhancement/bedrock/functions/") + "" + top + ".txt"));
                String cur = null; List<String> lines = null;
                for (String ln : t.split("\n")) {
                    if (ln.startsWith("@@")) { cur = ln.substring(2); lines = new ArrayList<>(); b.put(cur, lines); }
                    else if (lines != null) lines.add(ln);
                }
            } catch (Exception e) { }
            bundles.put(top, b);
        }
        return b.get(path);
    }
    public void command(Engine engine, Ctx ctx, Line ln) {
        String v = ln.verb;
        P who = ctx.self() instanceof P p ? p : null;
        String raw = ln.raw;
        if (verbose) log.add((who == null ? "-" : who.name) + ": " + raw);
        unknown.merge(v, 1, Integer::sum);
        List<String> a = ln.args;
        try {
            switch (v) {
                case "give" -> { for (Ent e : engine.select(a.get(0), ctx)) ((P) e).give(a.get(1)); }
                case "replaceitem" -> {
                    // replaceitem entity <sel> slot.hotbar N item
                    for (Ent e : engine.select(a.get(1), ctx)) {
                        P p = (P) e; String slot = a.get(2); String item = a.get(3);
                        if (slot.equals("slot.hotbar")) p.hotbar[Integer.parseInt(a.get(3))] = a.get(4);
                    }
                }
                case "clear" -> {
                    for (Ent e : engine.select(a.get(0), ctx)) { P p = (P) e; if (a.size() == 1) { Arrays.fill(p.hotbar, null); p.inv.clear(); } else { String it = a.get(1); for (int i = 0; i < 9; i++) if (it.equals(p.hotbar[i])) p.hotbar[i] = null; p.inv.remove(it); } }
                }
                default -> { }
            }
        } catch (Exception ex) { log.add("!! " + raw + " -> " + ex); }
    }
}
