package io.github.loaflover.notyourfriend;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.EntityAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Loaded only by Simple Voice Chat, when that is installed. */
@ForgeVoicechatPlugin
public final class Voices implements VoicechatPlugin {
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Not Your Friend voices");
        t.setDaemon(true);
        return t;
    });

    @Override
    public String getPluginId() {
        return "not_your_friend";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, e -> {
            VoicechatServerApi api = e.getVoicechat();
            VoiceBox.connect((fake, clip) -> play(api, fake, clip));
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, e -> VoiceBox.connect(null));
        registration.registerEvent(MicrophonePacketEvent.class, e -> {
            VoicechatConnection from = e.getSenderConnection();
            // Private conversations stay private.
            if (from == null || from.isInGroup() || e.getPacket().isWhispering()) return;
            VoiceBox.heard(from.getPlayer().getUuid(), e.getPacket().getOpusEncodedData());
        });
    }

    private static Runnable play(VoicechatServerApi api, Fake fake, List<byte[]> clip) {
        EntityAudioChannel channel = api.createEntityAudioChannel(UUID.randomUUID(), api.fromEntity(fake.body));
        if (channel == null) return () -> {
        };
        UUID victim = fake.victim.getUUID();
        channel.setFilter(p -> p.getUuid().equals(victim));
        AtomicInteger next = new AtomicInteger();
        ScheduledFuture<?>[] task = new ScheduledFuture<?>[1];
        Runnable stop = () -> {
            next.set(clip.size());
            channel.flush();
            synchronized (task) {
                if (task[0] != null) task[0].cancel(false);
            }
        };
        synchronized (task) {
            task[0] = CLOCK.scheduleAtFixedRate(() -> {
                int i = next.getAndIncrement();
                if (i < clip.size()) channel.send(clip.get(i));
                else stop.run();
            }, 0, 20, TimeUnit.MILLISECONDS);
        }
        return stop;
    }
}
