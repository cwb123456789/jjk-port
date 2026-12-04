package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.JujutsuEnhancement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * scripts/mahoraga.js: the adaptive regeneration of the Mahoraga entities (a hit of 50 / 100 / 300+ damage runs the small / medium / large regen
 * function, with cooldowns; a dismantle / world cutting slash near it counts as a regen chance), and the wheel system of the Ten Shadows
 * sorcerer: stored adaptations (a player's "dynamic properties", here persistent data), the wheel that must be worn on the head, the transfer of
 * the adaptations to the summoned {@code ds:mahoragatamed} and back, its death, the domain break summon, and the scriptevents mahoraga:store /
 * store_enchant / check_adapting / summon / recall / death / list / clear_adaptations.
 */
@Mod.EventBusSubscriber(modid = JujutsuEnhancement.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Mahoraga {
    private static final int COOLDOWN_SMALL = 6, COOLDOWN_MEDIUM = 20, COOLDOWN_LARGE = 100;
    private static final List<String> TARGET_PROJECTILES = List.of("ds:dismantle", "ds:dismantle_horizontal", "ds:dismantle_quick", "ds:dismantle_quick2", "ds:wcs", "ds:wcs2");
    private static final List<String> ADAPTATIONS = List.of("fire", "blunt", "deletion", "explosion", "poison", "pull", "cleave", "slash", "water", "electric",
            "infinity", "infinity_II", "energy", "soul", "domain_barrier", "speech", "sight", "rct", "lies", "light", "darkness", "dummy", "insect", "sky");
    private static final String WHEEL = "mahoragawheel";
    private static final String REGEN = "function shikigami/shikigami/mahoraga/regen/";

    private static final Map<UUID, Double> LAST_HEALTH = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_END = new HashMap<>();
    private static final Map<UUID, Long> PROJECTILE_EXPIRY = new HashMap<>();
    private static final Map<UUID, UUID> TRACKED = new HashMap<>();
    private static final Set<UUID> PROCESSED = new HashSet<>();
    private static final Map<UUID, Boolean> PLAYER_ALIVE = new HashMap<>();
    private static boolean hasMahoraga;
    private static int tick;

    private Mahoraga() {}

    // ---------------------------------------------------------------------------------------------------------------- helpers

    private static long now(MinecraftServer s) {
        return s.getTickCount();
    }

    private static Scores sc() {
        return BfnRuntime.scoresOrNull();
    }

    private static String key(Entity e) {
        return new McEnt(e, McHost.dimOf(e.level())).key();
    }

    private static int score(Entity e, String obj) {
        Scores s = sc();
        Integer v = s == null ? null : s.get(obj, key(e));
        return v == null ? 0 : v;
    }

    private static void setScore(Entity e, String obj, int v) {
        Scores s = sc();
        if (s != null) s.set(obj, key(e), v);
    }

    private static String typeOf(Entity e) {
        return new McEnt(e, McHost.dimOf(e.level())).typeId();
    }

    private static boolean family(Entity e, String f) {
        return new McEnt(e, McHost.dimOf(e.level())).families().contains(f);
    }

    private static List<Entity> entities(MinecraftServer server, String type) {
        List<Entity> out = new ArrayList<>();
        for (ServerLevel lv : server.getAllLevels()) for (Entity e : lv.getAllEntities()) if (!e.isRemoved() && typeOf(e).equals(type)) out.add(e);
        return out;
    }

    private static List<Entity> mahoragas(MinecraftServer server) {
        List<Entity> out = new ArrayList<>();
        for (ServerLevel lv : server.getAllLevels())
            for (Entity e : lv.getAllEntities())
                if (e instanceof BfnEntity && !e.isRemoved() && family(e, "mahoraga")) out.add(e);
        return out;
    }

    // dynamic properties of a player: persistent data
    private static CompoundTag dyn(Player p) {
        CompoundTag pd = p.getPersistentData();
        if (!pd.contains("bfn_dyn")) pd.put("bfn_dyn", new CompoundTag());
        return pd.getCompound("bfn_dyn");
    }

    private static void tell(Entity p, String rawtext) {
        BfnRuntime.runAs(p, "tellraw @s {\"rawtext\":[" + rawtext + "]}");
    }

    private static String t(String key) {
        return "{\"translate\":\"" + key + "\"}";
    }

    private static String txt(String s) {
        return "{\"text\":\"" + s + "\"}";
    }

    private static Item wheelItem() {
        return ForgeRegistries.ITEMS.getValue(new ResourceLocation(JujutsuEnhancement.MODID, WHEEL));
    }

    private static boolean isWheel(ItemStack st) {
        return !st.isEmpty() && st.getItem() == wheelItem();
    }

    private static boolean isWearingWheel(Player p) {
        return isWheel(p.getItemBySlot(EquipmentSlot.HEAD));
    }

    private static boolean hasWheelAnywhere(Player p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (isWheel(p.getInventory().getItem(i))) return true;
        return false;
    }

    /** give @s ds:mahoragawheel 1 0 {keep_on_death, item_lock lock_in_inventory} */
    private static void giveWheel(Player p) {
        Item it = wheelItem();
        if (it == null) return;
        ItemStack st = new ItemStack(it);
        DeathKeep.mark(st, true, true);
        if (!p.getInventory().add(st)) p.drop(st, false);
    }

    // ---------------------------------------------------------------------------------------------------------------- adaptations

    private static void store(Player p, String a) {
        dyn(p).putBoolean("stored_" + a, true);
    }

    private static boolean hasStored(Player p, String a) {
        return dyn(p).getBoolean("stored_" + a);
    }

    private static boolean hasAdapting(Entity p, String a) {
        return p.getTags().contains(a + "_adapting");
    }

    private static boolean hasAnyAdaptations(Player p) {
        for (String a : ADAPTATIONS) if (hasStored(p, a) || hasAdapting(p, a)) return true;
        return false;
    }

    private static void clearAll(Player p) {
        CompoundTag d = dyn(p);
        for (String a : ADAPTATIONS) {
            d.remove("stored_" + a);
            p.removeTag(a + "_adapting");
        }
    }

    /** the timer of the player is kept, but a mahoraga / player never starts below 21 or outside 1..600 */
    private static int fixTimer(int t) {
        if (t < 1 || t > 600) t = 600;
        if (t >= 1 && t <= 20) t = 21;
        return t;
    }

    private static int transferToMahoraga(Player p, Entity m) {
        int count = 0, adapting = 0;
        for (String a : ADAPTATIONS) {
            if (hasStored(p, a)) {
                m.addTag(a + "_adapted");
                count++;
            } else if (hasAdapting(p, a)) {
                m.addTag(a + "_adapting");
                adapting++;
            }
        }
        setScore(m, "adapttimer", fixTimer(score(p, "adapttimer")));
        clearAll(p);
        return count + adapting;
    }

    private static int restoreFromMahoraga(Player p, Entity m) {
        int count = 0;
        for (String a : ADAPTATIONS) {
            if (m.getTags().contains(a + "_adapted")) {
                store(p, a);
                count++;
            } else if (m.getTags().contains(a + "_adapting")) {
                p.addTag(a + "_adapting");
                count++;
                setScore(p, "adapttimer", fixTimer(score(m, "adapttimer")));
            }
        }
        return count;
    }

    // ---------------------------------------------------------------------------------------------------------------- queries

    private static List<Entity> activeMahoragas(Player p) {
        int id = score(p, "uniqueid");
        List<Entity> out = new ArrayList<>();
        if (id == 0 || !(p.level() instanceof ServerLevel lv)) return out;
        for (Entity e : lv.getAllEntities()) if (!e.isRemoved() && typeOf(e).equals("ds:mahoragatamed") && score(e, "familiarID") == id) out.add(e);
        return out;
    }

    private static boolean hasMahoragaActive(Player p) {
        return !activeMahoragas(p).isEmpty();
    }

    private static boolean scoreAtLeast1(Entity e, String obj) {
        return score(e, obj) >= 1;
    }

    private static boolean inOwnDomain(Player p) {
        return p.getTags().contains("domainactive") || scoreAtLeast1(p, "domainstart") || scoreAtLeast1(p, "domainactive") || scoreAtLeast1(p, "domain");
    }

    private static boolean domainBreakConditions(Player p) {
        if (inOwnDomain(p)) return false;
        if (!(p.level() instanceof ServerLevel lv)) return false;
        AABB box = p.getBoundingBox().inflate(60);
        boolean any = false;
        for (Entity e : lv.getEntities((Entity) null, box, x -> !x.isRemoved() && x.distanceToSqr(p) <= 3600)) {
            if (!(e instanceof Player) && e.getTags().contains("DomainExpansion")) any = true;
        }
        if (!any) return false;
        for (Entity e : lv.getEntities((Entity) null, box, x -> !x.isRemoved() && x.distanceToSqr(p) <= 3600)) {
            if (e.getTags().contains("domainclashing")) return false;
            if (scoreAtLeast1(e, "domainstart") || scoreAtLeast1(e, "domain")) return false;
        }
        if (hasMahoragaActive(p)) return false;
        for (Entity e : lv.getEntities((Entity) null, p.getBoundingBox().inflate(50), x -> !x.isRemoved() && x.distanceToSqr(p) <= 2500))
            if (typeOf(e).equals("ds:mahoraga_domain_break")) return false;
        return true;
    }

    private static List<ServerPlayer> shikigamiPlayersWithId(MinecraftServer server, Entity m, int id) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers())
            if (p.level() == m.level() && p.getTags().contains("shikigami") && score(p, "uniqueid") == id) out.add(p);
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------------- regeneration

    private static boolean onCooldown(MinecraftServer s, UUID id) {
        Long end = COOLDOWN_END.get(id);
        if (end == null) return false;
        if (now(s) >= end) {
            COOLDOWN_END.remove(id);
            return false;
        }
        return true;
    }

    private static void setCooldown(MinecraftServer s, UUID id, int ticks) {
        COOLDOWN_END.put(id, now(s) + ticks);
    }

    private static void regen(Entity e, String which) {
        // run after the damage has been applied (the script reacts to the after-hurt event)
        BfnRuntime.afterTicks(1, () -> {
            if (!e.isRemoved()) BfnRuntime.runAs(e, REGEN + which);
        });
    }

    private static void processDamage(MinecraftServer s, Entity e, double dmg) {
        if (onCooldown(s, e.getUUID())) return;
        if (dmg >= 300) {
            regen(e, "large_regen_hit");
            setCooldown(s, e.getUUID(), COOLDOWN_LARGE);
        } else if (dmg >= 100) {
            regen(e, "medium_regen_hit");
            setCooldown(s, e.getUUID(), COOLDOWN_MEDIUM);
        } else if (dmg >= 50) {
            regen(e, "small_regen_hit");
            setCooldown(s, e.getUUID(), COOLDOWN_SMALL);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDamage(LivingDamageEvent ev) {
        if (!BfnRuntime.isEnabled()) return;
        LivingEntity e = ev.getEntity();
        if (e.level().isClientSide || !(e instanceof BfnEntity) || e.getServer() == null || !family(e, "mahoraga")) return;
        MinecraftServer s = e.getServer();
        float dmg = ev.getAmount();
        Long exp = PROJECTILE_EXPIRY.get(e.getUUID());
        if (exp != null && now(s) <= exp) {
            double chance = e.getTags().contains("slash_adapted") ? 0.25 : 0.5;
            if (!onCooldown(s, e.getUUID()) && Math.random() < chance) {
                regen(e, "small_regen_hit");
                setCooldown(s, e.getUUID(), COOLDOWN_SMALL);
            }
            PROJECTILE_EXPIRY.remove(e.getUUID());
            return;
        }
        if (!onCooldown(s, e.getUUID())) processDamage(s, e, dmg);
    }

    private static void healthCheck(MinecraftServer s, List<Entity> all) {
        Set<UUID> seen = new HashSet<>();
        for (Entity e : all) {
            if (!(e instanceof LivingEntity le)) continue;
            seen.add(e.getUUID());
            double cur = le.getHealth();
            Double prev = LAST_HEALTH.get(e.getUUID());
            if (prev != null && cur < prev) processDamage(s, e, prev - cur);
            LAST_HEALTH.put(e.getUUID(), cur);
        }
        LAST_HEALTH.keySet().retainAll(seen);
    }

    private static void projectileCheck(MinecraftServer s, List<Entity> all) {
        long now = now(s);
        for (Entity m : all) {
            Long exp = PROJECTILE_EXPIRY.get(m.getUUID());
            if (exp != null && now <= exp) continue;
            boolean found = false;
            if (m.level() instanceof ServerLevel lv) {
                AABB box = m.getBoundingBox().inflate(10);
                List<Entity> near = lv.getEntities((Entity) null, box, x -> !x.isRemoved() && x.distanceToSqr(m.getX(), m.getY(), m.getZ()) <= 100);
                for (String type : TARGET_PROJECTILES) {
                    Entity first = null;
                    for (Entity x : near) if (typeOf(x).equals(type)) {
                        first = x;
                        break;
                    }
                    if (first == null) continue;
                    if (!type.equals("ds:dismantle") || !first.getTags().contains("gunshot")) {
                        PROJECTILE_EXPIRY.put(m.getUUID(), now + 10);
                        found = true;
                        break;
                    }
                }
            }
            if (!found && exp != null && now > exp) PROJECTILE_EXPIRY.remove(m.getUUID());
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- loops

    public static void tick(MinecraftServer server) {
        tick++;
        if (tick % 20 == 0) {
            boolean now = !mahoragas(server).isEmpty();
            if (!now && hasMahoraga) {
                LAST_HEALTH.clear();
                COOLDOWN_END.clear();
                PROJECTILE_EXPIRY.clear();
            }
            hasMahoraga = now;
        }
        if (hasMahoraga && (tick % 5 == 0 || tick % 2 == 0)) {
            List<Entity> all = mahoragas(server);
            if (tick % 5 == 0) healthCheck(server, all);
            if (tick % 2 == 0) projectileCheck(server, all);
        }
        if (tick % 2 == 0) mainLoop(server);
    }

    private static void mainLoop(MinecraftServer server) {
        long now = now(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean wasAlive = PLAYER_ALIVE.getOrDefault(p.getUUID(), true);
            boolean alive = p.getHealth() > 0;
            if (wasAlive && !alive && hasAnyAdaptations(p)) {
                clearAll(p);
                BfnRuntime.afterTicks(40, () -> {
                    if (!p.isRemoved()) tell(p, t("text.lost_adaptations"));
                });
            }
            PLAYER_ALIVE.put(p.getUUID(), alive);

            boolean wheelOn = isWearingWheel(p);
            CompoundTag d = dyn(p);
            if (wheelOn && (!p.getTags().contains("shikigami") || !p.getTags().contains("mahoraga_tame"))) {
                p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                long last = d.getLong("last_requirement_warn");
                if (now - last > 100) {
                    tell(p, t("text.mahoragauntamed"));
                    d.putLong("last_requirement_warn", now);
                }
                continue;
            }
            boolean active = hasMahoragaActive(p);
            if (active && wheelOn) {
                p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                giveWheel(p);
                wheelOn = false;
                long last = d.getLong("last_wheel_warn");
                if (now - last > 60) {
                    tell(p, t("text.mahoraga1lives_equip"));
                    d.putLong("last_wheel_warn", now);
                }
            }
            if (wheelOn && hasStored(p, "domain_barrier") && !active) {
                long lastBreak = d.getLong("last_domain_break");
                if (scoreAtLeast1(p, "domainactive")) d.putLong("last_domain_break", now);
                if (now - lastBreak >= 600 && domainBreakConditions(p)) {
                    BfnRuntime.runAs(p, "summon ds:mahoraga_domain_break ~ ~ ~ facing ^ ^ ^10");
                    BfnRuntime.runAs(p, "scoreboard players operation @e[type=ds:mahoraga_domain_break,c=1] projectileID = @s uniqueid");
                    d.putLong("last_domain_break", now);
                    tell(p, t("text.adaption_activated"));
                    tell(p, t("text.adaption_activated2"));
                }
            }
        }

        // a tame Mahoraga appears (summoned by the Ten Shadows sorcerer): the stored adaptations move into it
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.getTags().contains("shikigami") || !p.getTags().contains("mahoraga_tame") || p.getTags().contains("mahoraga_active")) continue;
            for (Entity m : activeMahoragas(p)) {
                if (PROCESSED.contains(m.getUUID()) || m.getTags().contains("adaptations_transferred")) continue;
                int count = transferToMahoraga(p, m);
                p.addTag("mahoraga_active");
                p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                PROCESSED.add(m.getUUID());
                m.addTag("adaptations_transferred");
                TRACKED.put(m.getUUID(), p.getUUID());
                tellTransfer(p, count);
                break;
            }
        }

        Set<UUID> current = new HashSet<>();
        for (Entity m : entities(server, "ds:mahoragatamed")) {
            current.add(m.getUUID());
            if (TRACKED.containsKey(m.getUUID())) continue;
            int id = score(m, "familiarID");
            if (id == 0) continue;
            List<ServerPlayer> ps = shikigamiPlayersWithId(server, m, id);
            if (!ps.isEmpty()) TRACKED.put(m.getUUID(), ps.get(0).getUUID());
        }
        for (UUID mid : new ArrayList<>(TRACKED.keySet())) {
            if (current.contains(mid)) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(TRACKED.get(mid));
            if (p != null && p.getTags().contains("mahoraga_active")) {
                handleDeath(p);
                BfnRuntime.runAs(p, "function shikigami/shikigami/mahoraga_owner_death");
            }
            TRACKED.remove(mid);
            PROCESSED.remove(mid);
        }
    }

    private static void tellTransfer(Player p, int count) {
        if (count > 0) tell(p, t("text.transferred_adaptation") + "," + txt(Integer.toString(count)) + "," + t("text.transferred_adaptation2"));
        else tell(p, t("text.0adaptations_summon"));
        tell(p, t("text.equip_tip"));
    }

    private static void handleDeath(Player p) {
        clearAll(p);
        p.removeTag("mahoraga_active");
        if (!hasWheelAnywhere(p)) giveWheel(p);
        tell(p, t("text.mahoraga_death"));
        tell(p, t("text.mahoraga_death2"));
    }

    // ---------------------------------------------------------------------------------------------------------------- scriptevents

    /** @return false when the id is not one of the add-on's mahoraga events */
    static boolean scriptEvent(String id, Entity src, List<String> args) {
        if (!id.startsWith("mahoraga:") || src == null || src.isRemoved()) return id.startsWith("mahoraga:");
        MinecraftServer server = src.getServer();
        if (server == null) return true;
        String message = String.join(" ", args).trim();
        boolean isPlayer = src instanceof Player;
        switch (id) {
            case "mahoraga:store_enchant" -> {
                if (!isPlayer || args.size() < 3) return true;
                Player p = (Player) src;
                String adapt = args.get(0), text = args.get(1);
                if (!ADAPTATIONS.contains(adapt) || !hasStored(p, adapt) || !isWearingWheel(p)) return true;
                for (String ench : args.subList(2, args.size())) {
                    String prop = "stored_" + adapt + "_" + ench;
                    if (dyn(p).getBoolean(prop)) continue;
                    dyn(p).putBoolean(prop, true);
                    tell(p, t(text + "_" + ench + ".adaption"));
                }
            }
            case "mahoraga:store" -> {
                if (isPlayer && ADAPTATIONS.contains(message) && isWearingWheel((Player) src)) store((Player) src, message);
            }
            case "mahoraga:check_adapting" -> {
                if (!isPlayer) return true;
                Player p = (Player) src;
                CompoundTag d = dyn(p);
                Scores s = sc();
                Integer timer = s == null ? null : s.get("adapttimer", key(p));
                if (!isWearingWheel(p)) {
                    if (timer != null && timer <= 1800) setScore(p, "adapttimer", 1801);
                    d.putString("prev_adapting", "");
                    return true;
                }
                List<String> cur = new ArrayList<>();
                for (String a : ADAPTATIONS) if (hasAdapting(p, a)) cur.add(a);
                String[] sorted = cur.toArray(new String[0]);
                Arrays.sort(sorted);
                String curStr = String.join(",", sorted);
                if (!curStr.equals(d.getString("prev_adapting")) && !cur.isEmpty()) {
                    setScore(p, "adapttimer", 1800);
                    d.putString("prev_adapting", curStr);
                }
                if (cur.isEmpty()) {
                    timer = s == null ? null : s.get("adapttimer", key(p));
                    if (timer != null && timer <= 1800) setScore(p, "adapttimer", 1801);
                    d.putString("prev_adapting", "");
                }
            }
            case "mahoraga:summon" -> {
                if (!isPlayer) return true;
                Player p = (Player) src;
                if (!isWearingWheel(p)) {
                    tell(p, t("text.unequipped_wheel"));
                    return true;
                }
                if (hasMahoragaActive(p)) {
                    tell(p, t("text.mahoraga1lives"));
                    return true;
                }
                if (!(p.level() instanceof ServerLevel lv)) return true;
                for (Entity m : lv.getEntities((Entity) null, p.getBoundingBox().inflate(10), x -> !x.isRemoved() && x.distanceToSqr(p) <= 100)) {
                    if (!typeOf(m).equals("ds:mahoragatamed")) continue;
                    int count = transferToMahoraga(p, m);
                    p.addTag("mahoraga_active");
                    p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                    tellTransfer(p, count);
                    break;
                }
            }
            case "mahoraga:recall" -> {
                if (!typeOf(src).equals("ds:mahoragatamed")) return true;
                int fid = score(src, "familiarID");
                if (fid == 0) return true;
                List<ServerPlayer> ps = shikigamiPlayersWithId(server, src, fid);
                if (ps.isEmpty()) return true;
                ServerPlayer p = ps.get(0);
                int count = restoreFromMahoraga(p, src);
                p.removeTag("mahoraga_active");
                if (!hasWheelAnywhere(p)) giveWheel(p);
                if (count > 0) tell(p, t("text.mahoraga_recalled") + "," + txt(Integer.toString(count)) + "," + t("text.mahoraga_recalled2"));
                else tell(p, t("text.mahoraga_recalled3"));
                tell(p, t("text.reequip_tip"));
            }
            case "mahoraga:death" -> {
                if (!typeOf(src).equals("ds:mahoragatamed")) return true;
                int fid = score(src, "familiarID");
                if (fid == 0) return true;
                List<ServerPlayer> ps = shikigamiPlayersWithId(server, src, fid);
                if (!ps.isEmpty()) handleDeath(ps.get(0));
            }
            case "mahoraga:list" -> {
                if (!isPlayer) return true;
                Player p = (Player) src;
                List<String> stored = new ArrayList<>();
                for (String a : ADAPTATIONS) if (hasStored(p, a)) stored.add(a);
                if (stored.isEmpty()) {
                    tell(p, t("text.0adaptations"));
                } else {
                    tell(p, t("text.stored_adaptations") + "," + txt(Integer.toString(stored.size())));
                    for (String a : stored) tell(p, t("text.stored_adaptations2") + "," + txt(a));
                }
            }
            case "mahoraga:clear_adaptations" -> {
                if (isPlayer && hasAnyAdaptations((Player) src)) clearAll((Player) src);
            }
            default -> { }
        }
        return true;
    }
}
