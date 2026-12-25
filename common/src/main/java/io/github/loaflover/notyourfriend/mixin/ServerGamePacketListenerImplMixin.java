package io.github.loaflover.notyourfriend.mixin;

import io.github.loaflover.notyourfriend.NotYourFriend;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The fake is not in the world, so the game would ignore hits on it. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleInteract", at = @At("HEAD"))
    private void notYourFriend$hit(ServerboundInteractPacket packet, CallbackInfo ci) {
        // Called first on the network thread and then again on the server thread; only the second one counts.
        if (!player.server.isSameThread()) return;
        int id = ((InteractAccessor) packet).notYourFriend$entityId();
        if (!NotYourFriend.isFake(player, id)) return;
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override
            public void onInteraction(InteractionHand hand) {
                if (hand == InteractionHand.MAIN_HAND) NotYourFriend.poke(player);
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 at) {
            }

            @Override
            public void onAttack() {
                NotYourFriend.hit(player);
            }
        });
    }
}
