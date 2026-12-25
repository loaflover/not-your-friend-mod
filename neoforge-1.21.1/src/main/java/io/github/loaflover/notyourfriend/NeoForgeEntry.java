package io.github.loaflover.notyourfriend;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("not_your_friend")
public final class NeoForgeEntry {
    public NeoForgeEntry() {
        NotYourFriend.init(FMLPaths.CONFIGDIR.get());
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> NotYourFriend.started(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> NotYourFriend.stopping(e.getServer()));
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> NotYourFriend.commands(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> NotYourFriend.tick(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerChatEvent e) -> NotYourFriend.said(e.getPlayer(), e.getRawText()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> NotYourFriend.joined((ServerPlayer) e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> NotYourFriend.left((ServerPlayer) e.getEntity()));
    }
}
