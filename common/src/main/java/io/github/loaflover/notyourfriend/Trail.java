package io.github.loaflover.notyourfriend;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The last ten minutes of how one player really moved. Kept in memory only. */
final class Trail {
    /** Ticks between two steps. */
    static final int EVERY = 2;
    private static final int SIZE = 6000;

    record Step(ResourceKey<Level> dimension, double x, double y, double z, float yaw, float pitch, boolean sneaking,
                boolean sprinting, boolean swinging, boolean grounded) {
        Vec3 pos() {
            return new Vec3(x, y, z);
        }
    }

    private final Step[] steps = new Step[SIZE];
    private long next;

    void record(ServerPlayer p) {
        // Flying, riding and swimming would look wrong when walked again, so they leave a gap.
        boolean usable = p.isAlive() && !p.isSpectator() && !p.getAbilities().flying && !p.isPassenger() && !p.isInWater() && !p.isFallFlying();
        steps[(int) (next++ % SIZE)] = !usable ? null : new Step(p.level().dimension(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(),
                p.isShiftKeyDown(), p.isSprinting(), p.swinging && p.swingTime <= EVERY, p.onGround());
    }

    long first() {
        return Math.max(0, next - SIZE);
    }

    long end() {
        return next;
    }

    /** Null for a gap, or when that moment is already forgotten or has not happened yet. */
    Step get(long index) {
        return index < first() || index >= next ? null : steps[(int) (index % SIZE)];
    }
}
