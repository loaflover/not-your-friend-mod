package io.github.loaflover.notyourfriend.mixin;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerboundInteractPacket.class)
public interface InteractAccessor {
    @Accessor("entityId")
    int notYourFriend$entityId();
}
