package io.github.loaflover.notyourfriend;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricEntry implements ModInitializer {
    @Override
    public void onInitialize() {
        NotYourFriend.init(FabricLoader.getInstance().getConfigDir());
        ServerLifecycleEvents.SERVER_STARTED.register(NotYourFriend::started);
        ServerLifecycleEvents.SERVER_STOPPING.register(NotYourFriend::stopping);
        ServerTickEvents.END_SERVER_TICK.register(NotYourFriend::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> NotYourFriend.joined(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> NotYourFriend.left(handler.player));
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, type) -> NotYourFriend.said(sender, message.signedContent()));
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> NotYourFriend.commands(dispatcher));
    }
}
