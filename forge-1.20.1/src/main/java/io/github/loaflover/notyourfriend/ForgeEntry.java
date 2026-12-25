package io.github.loaflover.notyourfriend;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("not_your_friend")
public final class ForgeEntry {
    public ForgeEntry() {
        NotYourFriend.init(FMLPaths.CONFIGDIR.get());
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> NotYourFriend.started(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> NotYourFriend.stopping(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> NotYourFriend.commands(e.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) NotYourFriend.tick(e.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((ServerChatEvent e) -> NotYourFriend.said(e.getPlayer(), e.getRawText()));
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> NotYourFriend.joined((ServerPlayer) e.getEntity()));
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> NotYourFriend.left((ServerPlayer) e.getEntity()));
    }
}
