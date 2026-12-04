package com.jujutsuenhancement.bfn;

import net.minecraft.world.entity.Entity;

/** The engine's view of an entity's Bedrock properties, for the rest of the mod. */
public final class PropAccess {
    private PropAccess() {}

    public static double property(Entity e, String name) {
        return new McEnt(e, McHost.dimOf(e.level())).property(name);
    }
}
