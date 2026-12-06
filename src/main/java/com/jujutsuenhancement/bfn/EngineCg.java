package com.jujutsuenhancement.bfn;

import com.jujutsuenhancement.combat.CgSessions;
import com.jujutsuenhancement.net.ModNet;
import com.jujutsuenhancement.net.PlayAnimPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * The cutscenes the command engine runs (camera shots, fades, shakes, impact frames, sounds, particles and the players' animations
 * its functions send) as the skin add-on's {@link CgSessions}: a session starts with the first camera shot or animation, records what
 * the engine sends to the player with the tick it was sent at, and ends with {@code camera clear}.
 * <p>
 * 咒术替换 pauses the session: the client's camera and animation stop, the engine's live shots to that player are held back (the engine's own
 * functions keep counting, they are scores and tags). 咒术替换 again (after the skin was swapped) replays the recording from its first tick,
 * unchanged except for the skin; the people the CG showed (the targets of its {@code playanimation}) are the session's participants and can be
 * re-skinned too.
 */
public final class EngineCg {
    private static final int IDLE_CAMERA = 200, IDLE_ANIM = 100;
    private static final Map<UUID, Rec> RECS = new ConcurrentHashMap<>();

    private enum State { LIVE, PAUSED, REPLAY, HOLD }

    private record Item(int t, int kind, int entity, String op, double[] d, String s) {}

    private static final class Rec {
        final List<Item> items = new ArrayList<>();
        long start;
        long lastOp;
        long holdSince;
        boolean camera;
        boolean liveOver;
        State state = State.LIVE;
        CgSessions.Session session;
    }

    private EngineCg() {}

    private static boolean active(ServerPlayer p, Rec r) {
        long now = p.level().getGameTime();
        if (r.state == State.HOLD) return now - r.holdSince < 400;
        return r.state != State.LIVE || now - r.lastOp < (r.camera ? IDLE_CAMERA : IDLE_ANIM);
    }

    private static Rec rec(ServerPlayer p, boolean start) {
        Rec r = RECS.get(p.getUUID());
        if (r != null && !active(p, r)) {
            RECS.remove(p.getUUID());
            r = null;
        }
        if (r == null && start) {
            r = new Rec();
            r.start = p.level().getGameTime();
            r.lastOp = r.start;
            RECS.put(p.getUUID(), r);
            Rec fr = r;
            fr.session = CgSessions.begin(p, "engine:cg", IDLE_ANIM, () -> replay(p, fr), () -> pause(p, fr));
        }
        return r;
    }

    private static void touch(ServerPlayer p, Rec r) {
        long now = p.level().getGameTime();
        r.lastOp = now;
        if (r.session != null && r.state == State.LIVE) r.session.endTick = now + (r.camera ? IDLE_CAMERA : IDLE_ANIM);
    }

    private static boolean cutsceneOp(String op) {
        return op.equals("C") || op.equals("CV") || op.equals("F") || op.equals("X") || op.equals("K") || op.equals("I");
    }

    /**
     * An effect the engine sends to a player. Returns true to drop it (the player is out of the CG after 咒术替换: the live camera
     * shots, fades, shakes and impact frames are held back).
     */
    public static boolean onSend(ServerPlayer p, String op, double[] d, String s) {
        boolean cam = op.equals("C") || op.equals("CV");
        Rec r = rec(p, false);
        if (r != null && r.liveOver && cam) {
            // the held-back CG is over and a new one begins
            RECS.remove(p.getUUID());
            r = null;
        }
        if (r == null) r = rec(p, cam);
        if (r == null) return false;
        long now = p.level().getGameTime();
        if (r.state != State.LIVE) {
            if (op.equals("X")) {
                r.liveOver = true;
                if (r.state == State.HOLD) RECS.remove(p.getUUID());
            }
            return cutsceneOp(op);
        }
        if (cam) r.camera = true;
        if (r.items.size() < 20000) r.items.add(new Item((int) (now - r.start), 0, 0, op, d, s));
        if (op.equals("X")) {
            if (r.session != null) r.session.endTick = now + 1;
            r.lastOp = now - IDLE_CAMERA - 1;   // over
        } else {
            touch(p, r);
        }
        return false;
    }

    /** a particle / sound the engine sends to everyone near: kept for the sessions of the players near it */
    public static void onNear(ServerLevel lv, double x, double y, double z, double r, String op, double[] d, String s) {
        if (RECS.isEmpty()) return;
        for (var en : RECS.entrySet()) {
            var pl = lv.getServer().getPlayerList().getPlayer(en.getKey());
            Rec rc = en.getValue();
            if (pl == null || pl.level() != lv || rc.state != State.LIVE || !active(pl, rc)) continue;
            if (pl.distanceToSqr(x, y, z) > r * r) continue;
            rc.items.add(new Item((int) (lv.getGameTime() - rc.start), 0, 0, op, d, s));
        }
    }

    /**
     * {@code playanimation} of the engine on a player. Returns true to drop it. When the target is not the player of a running CG but stands
     * near one, it is a person of that CG: it becomes a participant (re-skinnable after 咒术替换) and its animation is part of the recording.
     */
    public static boolean onAnim(ServerPlayer target, String anim) {
        Rec own = rec(target, true);
        long now = target.level().getGameTime();
        if (own.state != State.LIVE) return true;
        record(own, target.getId(), anim, now);
        touch(target, own);
        // the others whose CG shows this player
        for (var en : RECS.entrySet()) {
            if (en.getKey().equals(target.getUUID())) continue;
            var owner = target.getServer().getPlayerList().getPlayer(en.getKey());
            Rec rc = en.getValue();
            if (owner == null || owner.level() != target.level() || rc.state != State.LIVE || !active(owner, rc)) continue;
            if (owner.distanceToSqr(target) > 64 * 64) continue;
            CgSessions.addParticipant(owner, target);
            record(rc, target.getId(), anim, now);
            touch(owner, rc);
        }
        return false;
    }

    /** an animation of a person of the CG; a looping animation that the functions send every few ticks is kept once */
    private static void record(Rec r, int entity, String anim, long now) {
        if (r.items.size() >= 20000) return;
        for (int i = r.items.size() - 1; i >= 0 && i >= r.items.size() - 40; i--) {
            Item it = r.items.get(i);
            if (it.kind == 1 && it.entity == entity) {
                if (it.s.equals(anim) && now - r.start - it.t < 40) return;
                break;
            }
        }
        r.items.add(new Item((int) (now - r.start), 1, entity, "", null, anim));
    }

    private static void pause(ServerPlayer p, Rec r) {
        r.state = State.PAUSED;
        ModNet.stopCg(p);
        BfnRuntime.rawFx(p, "X", new double[0], "");
        // the player leaves the technique: its freezing (input permissions, slowness, levitation, blindness, invisibility) is lifted and, while the
        // CG is out of the player's hands, the engine's functions are not allowed to put it back (the functions keep counting for the other people)
        for (String perm : new String[] {"movement", "camera", "lateral_movement", "mount_dismount"}) Perms.set(p, perm, true);
        for (String eff : LOCKS) {
            var me = net.minecraftforge.registries.ForgeRegistries.MOB_EFFECTS.getValue(new net.minecraft.resources.ResourceLocation("minecraft", eff));
            if (me != null) p.removeEffect(me);
        }
    }

    /** the effects the functions use to hold a player in place or hide it during a cutscene */
    private static final java.util.Set<String> LOCKS = java.util.Set.of("slowness", "levitation", "blindness", "invisibility", "nausea", "darkness");

    /** true while the player is out of its CG (咒术替换): movement locks the engine's functions try to apply to it are ignored */
    public static boolean freed(net.minecraft.world.entity.Entity e) {
        if (!(e instanceof ServerPlayer p)) return false;
        Rec r = RECS.get(p.getUUID());
        return r != null && r.state != State.LIVE && active(p, r);
    }

    /** {@code effect} of the engine on a freed player: the holding effects are not applied */
    public static boolean blocksEffect(net.minecraft.world.entity.Entity e, String effect) {
        return freed(e) && LOCKS.contains(effect);
    }

    /** replays the recording from its first tick */
    private static void replay(ServerPlayer p, Rec r) {
        r.state = State.REPLAY;
        int total = 0;
        for (Item it : r.items) total = Math.max(total, it.t);
        int len = total;
        CgSessions.Session old = r.session;
        Rec fr = r;
        r.session = CgSessions.begin(p, "engine:cg", len + 20, () -> replay(p, fr), () -> pause(p, fr));
        if (old != null) {
            r.session.participants.addAll(old.participants);
            r.session.anim = old.anim;
        }
        int[] tick = {0};
        int[] idx = {0};
        BfnRuntime.afterEachTick(() -> {
            if (p.isRemoved() || r.state != State.REPLAY) return true;
            while (idx[0] < r.items.size() && r.items.get(idx[0]).t <= tick[0]) {
                Item it = r.items.get(idx[0]++);
                if (it.kind == 0) BfnRuntime.rawFx(p, it.op, it.d, it.s);
                else ModNet.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p), new PlayAnimPacket(it.entity, it.s, 0));
            }
            if (tick[0]++ < len) return false;
            // over: the live CG's remaining shots stay held back until its own camera clear
            r.state = State.HOLD;
            r.holdSince = p.level().getGameTime();
            return true;
        });
    }

    public static void forget(UUID id) {
        RECS.remove(id);
    }
}
