package io.github.loaflover.notyourfriend;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** The two packets that differ between game versions. */
final class Net {
    private Net() {
    }

    /** Tells the client the name and skin, without listing it in the player list. */
    static Packet<?> info(ServerLevel level, GameProfile profile) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeEnumSet(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER), ClientboundPlayerInfoUpdatePacket.Action.class);
            buf.writeCollection(List.of(profile), (b, p) -> {
                b.writeUUID(p.getId());
                b.writeUtf(p.getName(), 16);
                b.writeGameProfileProperties(p.getProperties());
            });
            return new ClientboundPlayerInfoUpdatePacket(buf);
        } finally {
            buf.release();
        }
    }

    static Packet<?> add(Entity e) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(e.getId());
            buf.writeUUID(e.getUUID());
            buf.writeDouble(e.getX());
            buf.writeDouble(e.getY());
            buf.writeDouble(e.getZ());
            buf.writeByte((byte) (e.getYRot() * 256 / 360));
            buf.writeByte((byte) (e.getXRot() * 256 / 360));
            return new ClientboundAddPlayerPacket(buf);
        } finally {
            buf.release();
        }
    }
}
