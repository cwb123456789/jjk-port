package com.jujutsuenhancement.bfn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.jujutsuenhancement.registry.ModEntities;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

/**
 * A behaviour-pack entity (anything the add-on defines that the mod does not implement itself): the components of the Bedrock definition are
 * interpreted here - timers, explode, transformation, despawn, damage_sensor, environment_sensor, on_death, spawn_entity, knockback_roar -
 * and its events run through {@link BedrockEntities#fire}; {@code queue_command} lines run as this entity at its next tick.
 */
public final class BfnEntity extends Entity {
    private static final EntityDataAccessor<String> BID = SynchedEntityData.defineId(BfnEntity.class, EntityDataSerializers.STRING);
    /** the entity's properties as {@code name=value;...} for the client (its render controller reads them) */
    private static final EntityDataAccessor<Float> SCALE = SynchedEntityData.defineId(BfnEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> BLIND2 = SynchedEntityData.defineId(BfnEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> PROPS = SynchedEntityData.defineId(BfnEntity.class, EntityDataSerializers.STRING);
    private String propsText = null;
    private final Map<String, Double> propsMap = new HashMap<>();

    private JsonObject def;
    private String loadedFor = "";
    private float hp = 20;
    private float maxHp = 20;
    private boolean hasHealth;
    private float boxW = 0.6F, boxH = 1.8F;
    private final List<String> queue = new ArrayList<>();
    /** per active component: the countdown etc. */
    private final Map<String, double[]> states = new HashMap<>();
    private int age;
    private MobAi ai;
    /** active potion effects by Bedrock name: {ticks left (-1 = endless), amplifier} */
    private final Map<String, int[]> effects = new HashMap<>();
    private Vec3 lastWant = Vec3.ZERO;
    /** set while the damage command hurts entities: no melee knockback then */
    static boolean commandDamage;

    public BfnEntity(EntityType<? extends BfnEntity> type, Level level) {
        super(type, level);
    }

    public void setBid(String id) {
        entityData.set(BID, id);
        reload();
    }

    public String bid() {
        return entityData.get(BID);
    }

    JsonObject def() {
        if (!loadedFor.equals(bid())) reload();
        return def;
    }

    private void reload() {
        String id = bid();
        loadedFor = id;
        def = BedrockEntities.def(id);
        states.clear();
        if (def == null) return;
        JsonObject box = McHost.boxOf(id);
        if (box != null) {
            boxW = box.getAsJsonArray("b").get(0).getAsFloat();
            boxH = box.getAsJsonArray("b").get(1).getAsFloat();
            refreshDimensions();
        }
        JsonElement h = BedrockEntities.component(this, def, "minecraft:health");
        hasHealth = h != null;
        if (h != null) {
            if (h.isJsonObject() && h.getAsJsonObject().has("value")) hp = h.getAsJsonObject().get("value").getAsFloat();
            else if (h.isJsonPrimitive()) hp = h.getAsFloat();
            maxHp = h.isJsonObject() && h.getAsJsonObject().has("max") ? h.getAsJsonObject().get("max").getAsFloat() : hp;
        }
        JsonElement ph = BedrockEntities.component(this, def, "minecraft:physics");
        boolean gravity = !(ph != null && ph.isJsonObject() && ph.getAsJsonObject().has("has_gravity") && !ph.getAsJsonObject().get("has_gravity").getAsBoolean());
        setNoGravity(!gravity);
            syncProps();
    }

    void queue(String cmd) {
        queue.add(cmd);
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        float sc = entityData.get(SCALE);
        return EntityDimensions.scalable(boxW * sc, boxH * sc);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(BID, "");
        entityData.define(PROPS, "");
        entityData.define(BLIND2, false);
        entityData.define(SCALE, 1.0F);
    }

    /** server: publishes the properties to the clients */
    public void syncProps() {
        if (level().isClientSide) return;
        JsonObject d = def();
        if (d == null || !d.has("p")) return;
        StringBuilder sb = new StringBuilder();
        for (String k : d.getAsJsonObject("p").keySet()) {
            String n = k.substring(k.indexOf(':') + 1);
            double v = getPersistentData().contains("bfn_" + n) ? getPersistentData().getDouble("bfn_" + n) : BedrockEntities.propDefault(bid(), k);
            if (Double.isNaN(v)) continue;
            sb.append(n).append('=').append(v).append(';');
        }
        String s = sb.toString();
        if (!s.equals(entityData.get(PROPS))) entityData.set(PROPS, s);
    }

    /** client: carries the tag self_blind2 (hidden from the players who are delusional) */
    public boolean blind2() {
        return entityData.get(BLIND2);
    }

    /** client: a property of the entity (0 when unknown) */
    public double prop(String name) {
        String n = name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
        String t = entityData.get(PROPS);
        if (!t.equals(propsText)) {
            propsText = t;
            propsMap.clear();
            for (String kv : t.split(";")) {
                int i = kv.indexOf('=');
                if (i > 0) {
                    try {
                        propsMap.put(kv.substring(0, i), Double.parseDouble(kv.substring(i + 1)));
                    } catch (NumberFormatException ignored) {
                        // not a number
                    }
                }
            }
        }
        return propsMap.getOrDefault(n, 0.0);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("bid")) setBid(tag.getString("bid"));
        if (tag.contains("hp")) hp = tag.getFloat("hp");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("bid", bid());
        tag.putFloat("hp", hp);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (!level().isClientSide) BfnBoss.clear(this);
        super.remove(reason);
    }

    @Override
    protected net.minecraft.network.chat.Component getTypeName() {
        return net.minecraft.network.chat.Component.translatableWithFallback("entity." + bid() + ".name", bid());
    }

    // ---------------------------------------------------------------------------------------------------------------- tick

    @Override
    public void tick() {
        super.tick();
        if (hurtTicks > 0) hurtTicks--;
        if (deathTicks > 0) {
            // the fall of a dead creature (vanilla death): it topples over for a second, then it is gone in a puff
            if (!level().isClientSide && deathTicks == 1) BfnBoss.clear(this);
            deathTicks++;
            if (!level().isClientSide) {
                if (deathTicks >= 21) {
                    level().broadcastEntityEvent(this, (byte) 60);
                    discard();
                } else {
                    physics();
                }
            }
            return;
        }
        if (level().isClientSide) return;
        JsonObject d = def();
        if (d == null) {
            discard();
            return;
        }
        age++;
        if (age % 2 == 0) BfnBoss.tick(this, d);
        UiDodge.tick(this);
        boolean b2 = getTags().contains("self_blind2");
        if (b2 != entityData.get(BLIND2)) entityData.set(BLIND2, b2);
        if (!queue.isEmpty()) {
            List<String> q = new ArrayList<>(queue);
            queue.clear();
            for (String c : q) {
                if (isRemoved()) return;
                BfnRuntime.runAs(this, c);
            }
        }
        components(d);
        if (isRemoved()) return;
        if (age % 10 == 1) syncScale(d);
        if (shot != null) projectileStep(d);
        else if (hasHealth && (effectsActive() || mobActive(d))) mobPhysics(d);
        else physics();
    }

    // ---------------------------------------------------------------------------------------------------------------- minecraft:projectile

    /** velocity in blocks per tick while the entity flies as a shot projectile (null: not shot) */
    private Vec3 shot;
    private java.util.UUID shotOwner;
    private int flown;

    /** projectileComponent.shoot(velocity) with the owner set: the entity flies by its minecraft:projectile component (gravity, inertia, hits) */
    public void shoot(Vec3 velocity, Entity owner) {
        shot = velocity;
        shotOwner = owner == null ? null : owner.getUUID();
        flown = 0;
        setNoGravity(true);
        double len = velocity.length();
        if (len > 1e-6) {
            setYRot((float) Math.toDegrees(Math.atan2(-velocity.x, velocity.z)));
            setXRot((float) Math.toDegrees(Math.asin(-velocity.y / len)));
        }
    }

    /** true while a shot projectile is still flying */
    public boolean flying() {
        return shot != null;
    }

    public Entity shotOwner() {
        return shotOwner != null && level() instanceof ServerLevel lv ? lv.getEntity(shotOwner) : null;
    }

    private void projectileStep(JsonObject d) {
        JsonElement pe = BedrockEntities.component(this, d, "minecraft:projectile");
        JsonObject pr = pe != null && pe.isJsonObject() ? pe.getAsJsonObject() : new JsonObject();
        double gravity = num(pr, "gravity", 0.05);
        double inertia = num(pr, "inertia", 0.99);
        JsonObject hit = pr.has("on_hit") && pr.get("on_hit").isJsonObject() ? pr.getAsJsonObject("on_hit") : new JsonObject();
        Vec3 from = position();
        Vec3 to = from.add(shot);
        Entity owner = shotOwner();
        net.minecraft.world.phys.HitResult blockHit = level().clip(new net.minecraft.world.level.ClipContext(from, to,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        Vec3 end = blockHit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? to : blockHit.getLocation();
        net.minecraft.world.phys.EntityHitResult eh = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(level(), this, from, end,
                getBoundingBox().expandTowards(shot).inflate(1.0), t -> canHit(t, owner), 0.0F);
        flown++;
        if (eh != null) {
            Entity target = eh.getEntity();
            setPos(eh.getLocation());
            JsonObject imp = hit.has("impact_damage") && hit.get("impact_damage").isJsonObject() ? hit.getAsJsonObject("impact_damage") : null;
            double dmg = imp == null ? 0 : num(imp, "damage", 0);
            if (dmg > 0 && target instanceof LivingEntity le) {
                le.hurt(owner instanceof LivingEntity lo ? damageSources().mobAttack(lo) : damageSources().generic(), (float) dmg);
            }
            fireHitEvent(hit, target);
            boolean destroy = imp == null || !imp.has("destroy_on_hit") || imp.get("destroy_on_hit").getAsBoolean();
            if (destroy && !isRemoved()) {
                discard();
                return;
            }
        } else if (blockHit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            setPos(end);
            shot = null;
            setDeltaMovement(Vec3.ZERO);
            fireHitEvent(hit, null);
            return;
        } else {
            setPos(to);
        }
        if (isRemoved() || shot == null) return;
        double len = shot.length();
        if (len > 1e-6) {
            setYRot((float) Math.toDegrees(Math.atan2(-shot.x, shot.z)));
            setXRot((float) Math.toDegrees(Math.asin(-shot.y / len)));
        }
        shot = new Vec3(shot.x * inertia, shot.y * inertia - gravity, shot.z * inertia);
        setDeltaMovement(Vec3.ZERO);
        if (flown > 600) discard();
    }

    private void fireHitEvent(JsonObject hit, Entity target) {
        if (!hit.has("definition_event") || !hit.get("definition_event").isJsonObject()) return;
        JsonObject de = hit.getAsJsonObject("definition_event");
        if (!de.has("eventTrigger") || !de.get("eventTrigger").isJsonObject()) return;
        JsonObject tr = de.getAsJsonObject("eventTrigger");
        if (tr.has("event")) BedrockEntities.fire(this, tr.get("event").getAsString(), target);
    }

    /** the entities a projectile can hit: not its owner, not other projectiles / helper entities, no items or orbs */
    private boolean canHit(Entity t, Entity owner) {
        if (t == this || t == owner || !t.isAlive() || t.isSpectator() || !t.isPickable() && !(t instanceof LivingEntity)) return false;
        if (t instanceof net.minecraft.world.entity.item.ItemEntity || t instanceof net.minecraft.world.entity.ExperienceOrb) return false;
        if (t instanceof BfnEntity b) {
            JsonObject bd = b.def();
            if (bd == null) return false;
            List<String> fam = BedrockEntities.families(b, bd);
            return !(fam.contains("projectile") || fam.contains("despawncito") || fam.contains("damage") || fam.contains("disappear"));
        }
        return true;
    }

    private void syncScale(JsonObject d) {
        JsonElement sc = BedrockEntities.component(this, d, "minecraft:scale");
        float v = 1;
        if (sc != null && sc.isJsonObject() && sc.getAsJsonObject().has("value")) v = sc.getAsJsonObject().get("value").getAsFloat();
        else if (sc != null && sc.isJsonPrimitive()) v = sc.getAsFloat();
        if (Math.abs(v - entityData.get(SCALE)) > 1.0E-4) {
            entityData.set(SCALE, v);
            refreshDimensions();
        }
    }

    /** client: the entity's size factor (minecraft:scale) */
    public float scale() {
        return entityData.get(SCALE);
    }

    boolean hasHp() {
        return hasHealth;
    }

    private boolean mobActive(JsonObject d) {
        if (ai == null) {
            if (!MobAi.has(this, d)) return false;
            ai = new MobAi(this);
        }
        return MobAi.has(this, d);
    }

    // ---------------------------------------------------------------------------------------------------------------- potion effects

    private boolean effectsActive() {
        return !effects.isEmpty();
    }

    /** the effect command on a Bedrock entity: ticks -1 = endless */
    public void addEffect(String name, int ticks, int amp) {
        if (name.equals("instant_damage")) {
            hurt(damageSources().magic(), 6.0F * (1 << Math.min(amp, 8)));
            return;
        }
        if (name.equals("instant_health")) {
            setHp(hp + 4.0F * (1 << Math.min(amp, 8)));
            return;
        }
        effects.put(name, new int[] {ticks, amp});
    }

    public void clearEffect(String name) {
        if (name == null) effects.clear();
        else effects.remove(name);
    }

    private int amp(String n) {
        int[] v = effects.get(n);
        return v == null ? -1 : v[1];
    }

    /** strength / weakness */
    double attackFactor() {
        double f = 1;
        if (amp("strength") >= 0) f += 1.3 * (amp("strength") + 1);
        if (amp("weakness") >= 0) f = Math.max(0, f - 0.4 * (amp("weakness") + 1));
        return f;
    }

    private void effectTick() {
        for (var it = effects.entrySet().iterator(); it.hasNext();) {
            var en = it.next();
            int[] v = en.getValue();
            String n = en.getKey();
            int a = v[1];
            if (v[0] > 0 && --v[0] == 0) {
                it.remove();
                continue;
            }
            switch (n) {
                case "regeneration" -> {
                    if (age % Math.max(1, 50 >> Math.min(a, 5)) == 0) setHp(hp + 1);
                }
                case "poison", "fatal_poison" -> {
                    if (age % Math.max(1, 25 >> Math.min(a, 5)) == 0 && hp > 1) hp -= 1;
                }
                case "wither" -> {
                    if (age % Math.max(1, 40 >> Math.min(a, 5)) == 0) hurt(damageSources().wither(), 1);
                }
                default -> {}
            }
        }
    }

    /** a creature step: AI wish + external pushes (knockback, impulses from commands) + gravity, with the potion effects */
    private void mobPhysics(JsonObject d) {
        effectTick();
        if (isRemoved()) return;
        double speedMod = 1;
        if (amp("slowness") >= 0) speedMod *= Math.max(0, 1 - 0.15 * (amp("slowness") + 1));
        if (amp("speed") >= 0) speedMod *= 1 + 0.2 * (amp("speed") + 1);
        boolean ai0 = ai != null && mobActive(d);
        boolean stunned = amp("slowness") >= 6;
        Vec3 want = ai0 && !stunned ? ai.step(d, speedMod) : Vec3.ZERO;
        Vec3 m = getDeltaMovement();
        // what was pushed on top of the last wish keeps flying and fades
        double ex = (m.x - lastWant.x), ez = (m.z - lastWant.z);
        double fr = onGround() ? 0.6 : 0.91;
        ex *= fr;
        ez *= fr;
        double vy = m.y;
        boolean noGrav = isNoGravity();
        if (amp("levitation") >= 0) {
            vy += (0.05 * (amp("levitation") + 1) - vy) * 0.2;
        } else if (!noGrav) {
            double g = amp("slow_falling") >= 0 ? 0.01 : 0.08;
            vy = (vy - g) * 0.98;
            if (amp("slow_falling") >= 0 && vy < -0.01) vy = -0.01;
            if (isInWater()) vy = Math.min(vy + 0.06, 0.1);
        }
        if (onGround() && vy < 0) vy = 0;
        if (ai0 && onGround() && horizontalCollision && want.lengthSqr() > 1.0E-6 && amp("levitation") < 0) vy = 0.42;
        if (ai0 && noGrav && !Double.isNaN(ai.wantY())) vy = ai.wantY();   // a flying charge
        setDeltaMovement(want.x + ex, vy, want.z + ez);
        move(MoverType.SELF, getDeltaMovement());
        lastWant = want;
        // a wall stops the push as well
        Vec3 n = getDeltaMovement();
        setDeltaMovement(horizontalCollision ? 0 : n.x, n.y, horizontalCollision ? 0 : n.z);
        if (horizontalCollision) lastWant = Vec3.ZERO;
    }

    /** melee knockback away from a point */
    void knockFrom(Vec3 from, double strength) {
        JsonObject d = def();
        JsonElement kr = d == null ? null : BedrockEntities.component(this, d, "minecraft:knockback_resistance");
        double res = kr != null && kr.isJsonObject() && kr.getAsJsonObject().has("value") ? kr.getAsJsonObject().get("value").getAsDouble() : 0;
        strength *= Math.max(0, 1 - res);
        if (strength <= 0) return;
        Vec3 dir = new Vec3(getX() - from.x, 0, getZ() - from.z);
        if (dir.lengthSqr() < 1.0E-6) dir = new Vec3(Math.random() - 0.5, 0, Math.random() - 0.5);
        dir = dir.normalize();
        Vec3 m = getDeltaMovement();
        setDeltaMovement(m.x / 2 + dir.x * strength, onGround() ? Math.min(0.4, m.y / 2 + strength) : m.y, m.z / 2 + dir.z * strength);
        hasImpulse = true;
    }

    private void physics() {
        Vec3 m = getDeltaMovement();
        if (isNoGravity() && m.lengthSqr() < 1.0E-7) return;
        if (onGround() && m.lengthSqr() < 1.0E-7) return;
        if (!isNoGravity()) m = m.add(0, -0.04, 0);
        setDeltaMovement(m);
        move(MoverType.SELF, m);
        Vec3 n = getDeltaMovement().scale(0.98);
        if (onGround()) n = new Vec3(n.x * 0.6, 0, n.z * 0.6);
        setDeltaMovement(n);
    }

    private static List<JsonObject> asList(JsonElement e) {
        List<JsonObject> out = new ArrayList<>();
        if (e == null) return out;
        if (e.isJsonObject()) out.add(e.getAsJsonObject());
        else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) if (x.isJsonObject()) out.add(x.getAsJsonObject());
        return out;
    }

    private static double num(JsonObject o, String k, double dflt) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : dflt;
    }

    /** seconds of a Bedrock timer value: a number, [min, max] or random_time_choices */
    private static double seconds(JsonObject o) {
        JsonElement t = o.get("time");
        if (t != null && t.isJsonArray()) {
            JsonArray a = t.getAsJsonArray();
            double lo = a.get(0).getAsDouble(), hi = a.size() > 1 ? a.get(1).getAsDouble() : lo;
            return lo + ThreadLocalRandom.current().nextDouble() * (hi - lo);
        }
        if (t != null && t.isJsonPrimitive()) return t.getAsDouble();
        if (o.has("random_time_choices")) {
            JsonArray a = o.getAsJsonArray("random_time_choices");
            double total = 0;
            for (JsonElement x : a) total += x.getAsJsonObject().get("weight").getAsDouble();
            double pick = ThreadLocalRandom.current().nextDouble() * total;
            for (JsonElement x : a) {
                pick -= x.getAsJsonObject().get("weight").getAsDouble();
                if (pick <= 0) return x.getAsJsonObject().get("value").getAsDouble();
            }
        }
        return 0;
    }

    private static int ticks(double sec) {
        return Math.max(1, (int) Math.round(sec * 20.0));
    }

    private void components(JsonObject d) {
        List<String> owners = new ArrayList<>();
        owners.add("");
        owners.addAll(BedrockEntities.groups(this));
        Set<String> seen = new HashSet<>();
        for (String owner : owners) {
            if (isRemoved()) return;
            if (!owner.isEmpty() && !BedrockEntities.groups(this).contains(owner)) continue;
            JsonObject comps = owner.isEmpty() ? (d.has("c") ? d.getAsJsonObject("c") : null)
                    : (d.has("g") && d.getAsJsonObject("g").has(owner) ? d.getAsJsonObject("g").getAsJsonObject(owner) : null);
            if (comps == null) continue;
            for (String name : new ArrayList<>(comps.keySet())) {
                if (isRemoved()) return;
                JsonElement comp = comps.get(name);
                String key = owner + "|" + name;
                switch (name) {
                    case "minecraft:instant_despawn" -> {
                        discard();
                        return;
                    }
                    case "minecraft:timer" -> {
                        if (!comp.isJsonObject()) break;
                        seen.add(key);
                        JsonObject t = comp.getAsJsonObject();
                        double[] s = states.get(key);
                        if (s == null) {
                            s = new double[] {ticks(seconds(t)), 0};
                            states.put(key, s);
                        }
                        if (s[1] != 0) break;
                        if (--s[0] <= 0) {
                            boolean loop = !t.has("looping") || t.get("looping").getAsBoolean();
                            if (loop) s[0] = ticks(seconds(t));
                            else s[1] = 1;
                            if (t.has("time_down_event") && t.get("time_down_event").isJsonObject()) {
                                JsonObject ev = t.getAsJsonObject("time_down_event");
                                if (ev.has("event")) BedrockEntities.fire(this, ev.get("event").getAsString(), null);
                            }
                        }
                    }
                    case "minecraft:explode" -> {
                        if (!comp.isJsonObject()) break;
                        seen.add(key);
                        JsonObject x = comp.getAsJsonObject();
                        double[] s = states.get(key);
                        if (s == null) {
                            boolean lit = x.has("fuse_lit") && x.get("fuse_lit").getAsBoolean();
                            s = new double[] {lit ? ticks(num(x, "fuse_length", 3)) : -1};
                            states.put(key, s);
                        }
                        if (s[0] > 0 && --s[0] <= 0) {
                            explode(x);
                            return;
                        }
                    }
                    case "minecraft:transformation" -> {
                        if (!comp.isJsonObject()) break;
                        seen.add(key);
                        JsonObject x = comp.getAsJsonObject();
                        double[] s = states.get(key);
                        if (s == null) {
                            s = new double[] {ticks(num(x, "delay", 0))};
                            states.put(key, s);
                        }
                        if (--s[0] <= 0) {
                            morph(x.has("into") ? x.get("into").getAsString() : "");
                            return;
                        }
                    }
                    case "minecraft:despawn" -> {
                        if (comp.isJsonObject() && comp.getAsJsonObject().has("filters")
                                && BedrockEntities.Filters.test(comp.getAsJsonObject().get("filters"), this, null, d)) {
                            discard();
                            return;
                        }
                    }
                    case "minecraft:environment_sensor" -> {
                        if (!comp.isJsonObject() || !comp.getAsJsonObject().has("triggers")) break;
                        int i = 0;
                        for (JsonObject t : asList(comp.getAsJsonObject().get("triggers"))) {
                            String k = key + "#" + i++;
                            seen.add(k);
                            boolean now = !t.has("filters") || BedrockEntities.Filters.test(t.get("filters"), this, null, d);
                            double[] s = states.computeIfAbsent(k, z -> new double[] {0});
                            boolean was = s[0] != 0;
                            s[0] = now ? 1 : 0;
                            if (now && !was && t.has("event")) BedrockEntities.fire(this, t.get("event").getAsString(), null);
                        }
                    }
                    case "minecraft:spawn_entity" -> {
                        int i = 0;
                        for (JsonObject sp : asList(comp.isJsonObject() && comp.getAsJsonObject().has("entities") ? comp.getAsJsonObject().get("entities") : comp)) {
                            String k = key + "#" + i++;
                            seen.add(k);
                            double[] s = states.get(k);
                            if (s == null) {
                                double lo = num(sp, "min_wait_time", 10), hi = num(sp, "max_wait_time", 60);
                                s = new double[] {ticks(lo + ThreadLocalRandom.current().nextDouble() * Math.max(0, hi - lo)), 0};
                                states.put(k, s);
                            }
                            if (s[1] != 0) continue;
                            if (--s[0] <= 0) {
                                spawn(sp);
                                if (!sp.has("single_use") || sp.get("single_use").getAsBoolean()) s[1] = 1;
                                else s[0] = ticks(num(sp, "min_wait_time", 10));
                            }
                        }
                    }
                    case "minecraft:behavior.knockback_roar" -> {
                        if (!comp.isJsonObject()) break;
                        seen.add(key);
                        JsonObject x = comp.getAsJsonObject();
                        double[] s = states.computeIfAbsent(key, z -> new double[] {0});
                        s[0]++;
                        if (s[0] == Math.max(1, Math.round(num(x, "attack_time", 0.5) * 20.0))) roar(x);
                        if (s[0] >= Math.max(1, Math.round(num(x, "duration", 1) * 20.0))) {
                            s[0] = -1_000_000;
                            if (x.has("on_roar_end") && x.get("on_roar_end").isJsonObject() && x.getAsJsonObject("on_roar_end").has("event")) {
                                BedrockEntities.fire(this, x.getAsJsonObject("on_roar_end").get("event").getAsString(), null);
                            }
                        }
                    }
                    default -> {}
                }
            }
        }
        states.keySet().removeIf(k -> !seen.contains(k));
    }

    // ---------------------------------------------------------------------------------------------------------------- actions

    private void explode(JsonObject x) {
        if (!(level() instanceof ServerLevel lv)) return;
        double power = num(x, "power", 3);
        boolean fire = x.has("causes_fire") && x.get("causes_fire").getAsBoolean();
        // blocks break only where a player with the tag "griefable" is in the dimension (same rule as the add-on's destruction scripts)
        boolean grief = false;
        for (var p : lv.players()) if (p.getTags().contains("griefable")) grief = true;
        double px = getX(), py = getY(), pz = getZ();
        discard();
        lv.explode(null, px, py, pz, (float) power, fire && grief, grief ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
    }

    private void morph(String into) {
        if (into.isEmpty() || into.startsWith("minecraft:") || !BedrockEntities.has(into) || into.equals(bid())) {
            discard();
            return;
        }
        states.clear();
        BedrockEntities.setGroups(this, new java.util.LinkedHashSet<>());
        setBid(into);
        BedrockEntities.start(this, null);
    }

    private void spawn(JsonObject sp) {
        if (!(level() instanceof ServerLevel lv) || !sp.has("spawn_entity")) return;
        int n = (int) num(sp, "num_to_spawn", 1);
        String id = sp.get("spawn_entity").getAsString();
        String ev = sp.has("spawn_event") ? sp.get("spawn_event").getAsString() : "minecraft:entity_born";
        for (int i = 0; i < n; i++) {
            Entity e = BedrockEntities.create(lv, id);
            if (e == null) continue;
            e.moveTo(getX(), getY(), getZ(), getYRot(), 0);
            lv.addFreshEntity(e);
            BedrockEntities.start(e, ev);
        }
    }

    /**
     * knockback_roar: after attack_time every living entity within knockback_range is thrown away from here. The Bedrock strength unit is not
     * documented; 0.4 blocks per tick per point plus a small lift is used (not verified in game).
     */
    private void roar(JsonObject x) {
        double range = num(x, "knockback_range", 4), strength = num(x, "knockback_strength", 3);
        AABB box = new AABB(getX() - range, getY() - range, getZ() - range, getX() + range, getY() + range, getZ() + range);
        for (Entity t : level().getEntities(this, box, e -> e instanceof LivingEntity && e.isAlive())) {
            Vec3 dir = new Vec3(t.getX() - getX(), 0, t.getZ() - getZ());
            if (dir.lengthSqr() > range * range) continue;
            ScriptEvents.knock(t, dir, strength * 0.4, 0.4);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------- damage / death

    @Override
    public boolean hurt(DamageSource src, float amount) {
        if (level().isClientSide || isRemoved() || deathTicks > 0) return false;
        JsonObject d = def();
        if (d == null) return false;
        if (UiDodge.beforeHurt(this, amount)) return false;
        JsonElement ds = BedrockEntities.component(this, d, "minecraft:damage_sensor");
        if (ds != null) {
            JsonElement tr = ds.isJsonObject() && ds.getAsJsonObject().has("triggers") ? ds.getAsJsonObject().get("triggers") : ds;
            for (JsonObject t : asList(tr)) {
                String cause = t.has("cause") ? t.get("cause").getAsString() : "all";
                if (!cause.equals("all") && !cause.equals(src.getMsgId())) continue;
                JsonObject on = t.has("on_damage") && t.get("on_damage").isJsonObject() ? t.getAsJsonObject("on_damage") : null;
                JsonElement filters = t.has("filters") ? t.get("filters") : on != null ? on.get("filters") : null;
                if (filters != null && !BedrockEntities.Filters.test(filters, this, src.getEntity(), d)) continue;
                if (on != null && on.has("event")) BedrockEntities.fire(this, on.get("event").getAsString(), src.getEntity());
                if (t.has("deals_damage") && t.get("deals_damage").isJsonPrimitive() && !t.get("deals_damage").getAsBoolean()) return false;
                break;
            }
        }
        if (!hasHealth) return false;
        if (amp("resistance") >= 0) amount *= (float) Math.max(0, 1 - 0.2 * (amp("resistance") + 1));
        if (amount <= 0) return false;
        hp -= amount;
        if (!commandDamage && src.getDirectEntity() instanceof LivingEntity) knockFrom(src.getDirectEntity().position(), 0.4);
        if (ai != null && src.getEntity() != null) ai.onHurt(d, src.getEntity());
        UiDodge.afterHurt(this, amount);
        Mahoraga.afterHurt(this, amount);
        if (hp > 0 && isCreature()) level().broadcastEntityEvent(this, (byte) 2);
        if (hp <= 0) die();
        return true;
    }

    float hp() {
        return hasHealth ? hp : 0;
    }

    float maxHp() {
        return Math.max(maxHp, hp);
    }

    void setHp(float v) {
        hp = Math.min(v, maxHp());
    }

    private void die() {
        JsonObject d = def();
        JsonElement od = d == null ? null : BedrockEntities.component(this, d, "minecraft:on_death");
        if (od != null && od.isJsonObject() && od.getAsJsonObject().has("event")) BedrockEntities.fire(this, od.getAsJsonObject().get("event").getAsString(), null);
        // the on_death event may have started a transformation or a despawn; the entity is gone unless an event kept it
        if (isRemoved()) return;
        if (level().isClientSide || deathTicks > 0) return;
        // an event that makes the creature vanish or turn into something else leaves no body to lay down
        boolean vanishes = d == null || BedrockEntities.component(this, d, "minecraft:instant_despawn") != null
                || BedrockEntities.component(this, d, "minecraft:transformation") != null;
        if (isCreature() && !isNoGravity() && !vanishes) {
            deathTicks = 1;
            setDeltaMovement(getDeltaMovement().multiply(0.3, 1, 0.3));
            level().broadcastEntityEvent(this, (byte) 3);
        } else {
            discard();
        }
    }

    private int hurtTicks;

    /** ticks left of the red flash of a hit (client) */
    public int hurtTicks() {
        return hurtTicks;
    }

    /** the ticks since the creature died (0 while it lives), on both sides: the renderer lays it down */
    private int deathTicks;

    public int deathTicks() {
        return deathTicks;
    }

    @Override
    public boolean isAlive() {
        return !isRemoved() && deathTicks == 0;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 2) {
            hurtTicks = 10;
        } else if (id == 3) {
            deathTicks = 1;
        } else if (id == 60) {
            for (int i = 0; i < 20; i++) {
                level().addParticle(net.minecraft.core.particles.ParticleTypes.POOF, getRandomX(1.0), getRandomY(), getRandomZ(1.0),
                        random.nextGaussian() * 0.02, random.nextGaussian() * 0.02, random.nextGaussian() * 0.02);
            }
        } else {
            super.handleEntityEvent(id);
        }
    }

    @Override
    public void kill() {
        if (!level().isClientSide && !isRemoved()) {
            die();
            return;
        }
        super.kill();
    }

    /** a creature: has health and is no projectile / helper entity (decided by the base type_family, the same on both sides) */
    public boolean isCreature() {
        JsonObject d = def();
        if (d == null || !hasHealth) return false;
        JsonElement tf = d.has("c") && d.getAsJsonObject("c").has("minecraft:type_family") ? d.getAsJsonObject("c").get("minecraft:type_family") : null;
        if (tf != null && tf.isJsonObject() && tf.getAsJsonObject().has("family")) {
            for (JsonElement f : tf.getAsJsonObject().getAsJsonArray("family")) {
                String n = f.getAsString();
                if (n.equals("projectile") || n.equals("despawncito") || n.equals("damage") || n.equals("disappear") || n.equals("motionless")
                        || n.equals("inanimate")) return false;
            }
        }
        return true;
    }

    @Override
    public boolean isPickable() {
        return isCreature() && isAlive();
    }

    @Override
    public boolean isPushable() {
        return isCreature();
    }

    /** the type registered for this entity */
    public static EntityType<BfnEntity> type() {
        return ModEntities.BFN_ENTITY.get();
    }
}
