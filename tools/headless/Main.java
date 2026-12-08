package com.jujutsuenhancement.bfn;

import java.nio.file.*;
import java.util.*;

public final class Main {
    static Mock m; static Engine e; static Mock.P p;
    static final String[] ROOTS = {"_scores", "_missions", "_self_cmds", "remove_scores"};

    static void tick(int n, List<String> itemTags) {
        for (int i = 0; i < n; i++) {
            e.budget = 400_000;
            if (m.scores.objective("abilities") != null) { m.scores.set("abilities", "abilities", 1); if (m.scores.objective("endurance") != null) m.scores.set("endurance", "one", 1); }
            // mod behaviour (CoreLoops): Mode scores
            m.scores.set("Mode", "one", 1); m.scores.set("Mode", "menuoff", 1);
            for (String t : itemTags) { p.tags.add(t); p.tags.add("itemUse"); }
            Ctx root = new Ctx(null, 0, 64, 0, 0, 0, false, 0);
            for (String r : ROOTS) e.runFunction(r, root);
            if (p.tags.contains("menu")) { e.runFunction("menu_end", new Ctx(p, p.x, p.y, p.z, 0, 0, false, 0)); Integer cap = m.scores.get("EnergyCap", p.name); if (cap != null && cap > 0) m.scores.set("Energy", p.name, cap); }
            for (String t : itemTags) { p.tags.remove(t); p.tags.remove("itemUse"); }
            itemTags = List.of();
        }
    }

    static void dump(String title) {
        System.out.println("== " + title);
        System.out.println("tags: " + new TreeSet<>(p.tags));
        System.out.println("hotbar: " + Arrays.toString(p.hotbar) + " inv: " + p.inv);
        TreeMap<String, Integer> nz = new TreeMap<>();
        for (String o : m.scores.objectiveNames()) { Integer v = m.scores.get(o, p.name); if (v != null && v != 0) nz.put(o, v); }
        System.out.println("scores: " + nz);
        System.out.println("budget left: " + e.budget);
    }

    public static void main(String[] a) {
        m = new Mock(Path.of("."));
        e = new Engine(m);
        p = new Mock.P("Steve");
        p.gm = a.length > 0 ? Integer.parseInt(a[0]) : 1;
        m.players.add(p);
        Ctx pc = new Ctx(p, p.x, p.y, p.z, 0, 0, false, 0);
        e.budget = 400_000;
        e.runFunction("joined", pc);
        { Integer cap = m.scores.get("EnergyCap", p.name), en = m.scores.get("Energy", p.name), st = m.scores.get("start", p.name); if (cap == null && (st == null || st == 0)) cap = 100; if (cap != null && cap > 0 && (en == null || en <= 5)) m.scores.set("Energy", p.name, cap); }
        dump("after joined");
        for (int k = 0; k < 8; k++) { tick(50, List.of()); dump("tick " + (k + 1) * 50); }
        p.hotbar[1] = "ds:limitless_technique"; p.sel = 1;
        m.verbose = true; m.log.clear();
        tick(1, List.of("itemUse:ds:limitless_technique"));
        tick(5, List.of());
        for (String l : m.log) System.out.println("  " + l);
        m.verbose = false;
        dump("after technique item");
        tick(300, List.of());
        dump("after cutscene settle");
        for (int skill = 2; skill <= 4; skill++) {
            String it = "ds:limitless" + skill;
            for (int i = 0; i < 9; i++) if (it.equals(p.hotbar[i])) p.sel = i;
            m.verbose = true; m.log.clear();
            tick(1, List.of("itemUse:" + it));
            tick(12, List.of());
            Map<String, Integer> kinds = new TreeMap<>();
            for (String l : m.log) { String c = l.replaceFirst("^[^:]*: ", "").split(" ")[0]; kinds.merge(c, 1, Integer::sum); }
            System.out.println("== use " + it + " -> command kinds " + kinds);
            int shown = 0;
            for (String l : m.log) if (l.matches(".*: (kick|deop|gamemode|op) .*")) System.out.println("   !! " + l);
            for (String l : m.log) if (l.matches(".*: (summon|playanimation|particle|damage|tp|event|camera|scriptevent|playsound) .*") && shown++ < 14) System.out.println("   " + (l.length() > 200 ? l.substring(0, 200) : l));
            m.verbose = false;
            tick(80, List.of());
        }
        dump("final");
    }
}
