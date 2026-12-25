package io.github.loaflover.notyourfriend;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The last ten minutes of how one player really moved. Kept in memory only. */
final class Trail {
    /** Ticks between two steps. */
    static final int EVERY = 2;
    private static final int SIZE = 6000;

    /** using: 0 = nothing, 1 = eating, blocking or aiming with the main hand, 3 = with the other hand. */
    record Step(ResourceKey<Level> dimension, double x, double y, double z, float yaw, float pitch, boolean sneaking,
                boolean sprinting, boolean swinging, boolean grounded, int using, ItemStack held) {
        Vec3 pos() {
            return new Vec3(x, y, z);
        }
    }

    private final Step[] steps = new Step[SIZE];
    private long next;
    private ItemStack held = ItemStack.EMPTY;

    void record(ServerPlayer p) {
        // Flying, riding and swimming would look wrong when walked again, so they leave a gap.
        boolean usable = p.isAlive() && !p.isSpectator() && !p.getAbilities().flying && !p.isPassenger() && !p.isInWater() && !p.isFallFlying();
        if (!ItemStack.matches(held, p.getMainHandItem())) held = p.getMainHandItem().copy();
        int using = !p.isUsingItem() ? 0 : p.getUsedItemHand() == InteractionHand.MAIN_HAND ? 1 : 3;
        steps[(int) (next++ % SIZE)] = !usable ? null : new Step(p.level().dimension(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(),
                p.isShiftKeyDown(), p.isSprinting(), p.swinging && p.swingTime <= EVERY, p.onGround(), using, held);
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
