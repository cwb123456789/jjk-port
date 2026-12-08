package com.jujutsuenhancement.bfn;

import java.nio.file.*;
import java.util.*;

public final class Sweep {
    static final Set<String> REAL = Set.of("camera","camerashake","clear","clone","damage","effect","event","fill","gamemode","give","inputpermission","kill","loot","particle","playanimation","playsound","recipe","replaceitem","ride","scriptevent","setblock","spreadplayers","stopsound","structure","summon","teleport","tellraw","title","titleraw","tp","xp",
        "gamerule","tickingarea","hud","fog","setmaxplayers","kick","deop","op","dialogue","w","msg","say","mobevent","me","difficulty","weather","time","setworldspawn","ability");
    static Mock m; static Engine e; static Mock.P p;
    static final String[] ROOTS = {"_scores", "_missions", "_self_cmds", "remove_scores"};

    static void tick(int n, List<String> itemTags) {
        for (int i = 0; i < n; i++) {
            e.budget = 400_000;
            if (m.scores.objective("abilities") != null) { m.scores.set("abilities", "abilities", 1); if (m.scores.objective("endurance") != null) m.scores.set("endurance", "one", 1); }
            m.scores.set("Mode", "one", 1); m.scores.set("Mode", "menuoff", 1);
            for (String t : itemTags) { p.tags.add(t); p.tags.add("itemUse"); }
            Ctx root = new Ctx(null, 0, 64, 0, 0, 0, false, 0);
            for (String r : ROOTS) e.runFunction(r, root);
            if (p.tags.contains("menu")) e.runFunction("menu_end", new Ctx(p, p.x, p.y, p.z, 0, 0, false, 0));
            for (String t : itemTags) { p.tags.remove(t); p.tags.remove("itemUse"); }
            itemTags = List.of();
        }
    }

    static Mock fresh(int gm) {
        m = new Mock(Path.of(".")); e = new Engine(m); p = new Mock.P("Steve"); p.gm = gm; m.players.add(p);
        e.budget = 400_000;
        e.runFunction("joined", new Ctx(p, 0, 64, 0, 0, 0, false, 0));
        { Integer cap = m.scores.get("EnergyCap", p.name), en = m.scores.get("Energy", p.name), st = m.scores.get("start", p.name); if (cap == null && (st == null || st == 0)) cap = 100; if (cap != null && cap > 0 && (en == null || en <= 5)) m.scores.set("Energy", p.name, cap); }
        tick(300, List.of());
        return m;
    }

    static Map<String, Integer> run(String item, int ticks) {
        for (int i = 0; i < 9; i++) if (item.equals(p.hotbar[i])) p.sel = i;
        boolean inInv = p.inv.containsKey(item);
        if (inInv) { for (int i = 0; i < 9; i++) if (p.hotbar[i] == null) { p.hotbar[i] = item; p.inv.remove(item); p.sel = i; break; } }
        m.unknown.clear(); m.log.clear(); m.verbose = true;
        tick(1, List.of("itemUse:" + item));
        tick(ticks, List.of());
        m.verbose = false;
        return new TreeMap<>(m.unknown);
    }

    public static void main(String[] a) throws Exception {
        int gm = a.length > 0 ? Integer.parseInt(a[0]) : 1;
        String[] techs = {"10shadows","absorption","boogie_woogie","cockroach","discharge","explosive","flames","idle_transfiguration","inversion","judgeman","light","lightning","limitless","lovetrain","lumen_cascade","miracles","painkiller","sight","sky","speech","sukuna","windup","yuji"};
        // baseline: idle
        fresh(gm); m.unknown.clear(); tick(30, List.of());
        Map<String, Integer> idle = new TreeMap<>(m.unknown);
        for (String t : techs) {
            fresh(gm);
            // prerequisites: positive tags that most selector lines of the technique function ask for (race / vessel tags of the menu)
            String path = null;
            for (String l : m.functionLines("_self_cmds")) if (l.contains("tag=itemUse:ds:" + t + "_technique,")) { String[] w = l.split(" run function "); if (w.length > 1) path = w[1].trim(); }
            Set<String> need = new TreeSet<>();
            if (path != null && m.functionLines(path) != null) {
                Map<String, Integer> freq = new HashMap<>(); int lines = 0;
                for (String l : m.functionLines(path)) {
                    if (!l.contains("r=0.2")) continue; lines++;
                    var mt = java.util.regex.Pattern.compile("[,\\[]tag=([A-Za-z0-9_]+)").matcher(l);
                    Set<String> seen = new HashSet<>();
                    while (mt.find()) if (seen.add(mt.group(1))) freq.merge(mt.group(1), 1, Integer::sum);
                }
                for (var en : freq.entrySet()) if (lines > 0 && en.getValue() * 2 >= lines) need.add(en.getKey());
            }
            p.tags.addAll(need);
            Map<String, Integer> sel = run("ds:" + t + "_technique", 40);
            Set<String> bad = new TreeSet<>(); for (String k : sel.keySet()) if (!REAL.contains(k)) bad.add(k);
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("%-22s need=%s select: tags=%s ", t, need, p.tags.stream().filter(x -> !Set.of("creative","griefable","unselect","uplook","joined").contains(x)).sorted().limit(6).toList()));
            if (!bad.isEmpty()) sb.append(" UNSUPPORTED=" + bad);
            System.out.println(sb);
            tick(400, List.of());
            List<String> items = new ArrayList<>();
            for (String s : p.hotbar) if (s != null && s.startsWith("ds:") && !Set.of("ds:settings","ds:dash","ds:basic_combat","ds:stats_book","ds:cursedenergy").contains(s)) items.add(s);
            items.addAll(p.inv.keySet());
            for (String it : items) {
                Map<String, Integer> k = run(it, 30);
                int extra = 0; for (var en : k.entrySet()) extra += Math.max(0, en.getValue() - idle.getOrDefault(en.getKey(), 0) * 31 / 30);
                Set<String> bad2 = new TreeSet<>(); for (String x : k.keySet()) if (!REAL.contains(x)) bad2.add(x);
                String flag = extra < 30 ? "  <-- (almost) nothing happened" : "";
                System.out.println(String.format("   %-34s extra-cmds=%-6d%s%s", it, extra, bad2.isEmpty() ? "" : " UNSUPPORTED=" + bad2, flag));
                for (String l : m.log) if (l.startsWith("!!")) { System.out.println("      " + l); break; }
                tick(120, List.of());
            }
        }
    }
}
