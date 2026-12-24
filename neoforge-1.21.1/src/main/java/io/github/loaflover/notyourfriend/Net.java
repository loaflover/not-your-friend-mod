package io.github.loaflover.notyourfriend;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/** The two packets that differ between game versions. */
final class Net {
    private Net() {
    }

    /** Tells the client the name and skin, without listing it in the player list. */
    static Packet<?> info(ServerLevel level, GameProfile profile) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            buf.writeEnumSet(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER), ClientboundPlayerInfoUpdatePacket.Action.class);
            buf.writeCollection(List.of(profile), (b, p) -> {
                b.writeUUID(p.getId());
                b.writeUtf(p.getName(), 16);
                ByteBufCodecs.GAME_PROFILE_PROPERTIES.encode(b, p.getProperties());
            });
            return ClientboundPlayerInfoUpdatePacket.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    static Packet<?> add(Entity e) {
        return new ClientboundAddEntityPacket(e.getId(), e.getUUID(), e.getX(), e.getY(), e.getZ(), e.getXRot(), e.getYRot(), EntityType.PLAYER, 0,
                Vec3.ZERO, e.getYHeadRot());
    }
}
