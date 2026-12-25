package io.github.loaflover.notyourfriend;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Short clips of players who allowed it. Memory only: gone when they leave, change their mind, or the server stops.
 * Knows nothing about Simple Voice Chat itself, so the mod runs without it.
 */
final class VoiceBox {
    interface Speaker {
        /** Returns something that stops the clip early. */
        Runnable play(Fake fake, List<byte[]> clip);
    }

    /** Frames last 20 ms. */
    private static final int SHORTEST = 30;
    private static final int LONGEST = 400;
    private static final int KEEP = 30;
    private static final long PAUSE_NANOS = 400_000_000L;

    private record Take(List<byte[]> frames, Situation when) {
    }

    private static final class Recording {
        List<byte[]> frames = new ArrayList<>();
        Situation when = Situation.ANY;
        long last;
        final Deque<Take> clips = new ArrayDeque<>();

        void finish() {
            if (frames.size() >= SHORTEST) {
                clips.addLast(new Take(List.copyOf(frames), when));
                if (clips.size() > KEEP) clips.removeFirst();
            }
            frames = new ArrayList<>();
        }
    }

    private static final Set<UUID> allowed = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Recording> recordings = new ConcurrentHashMap<>();
    private static final Map<Fake, Runnable> speaking = new ConcurrentHashMap<>();
    private static volatile Speaker speaker;
    /** When each player last talked. Only the time, whether they allowed recording or not. */
    private static final Map<UUID, Long> talked = new ConcurrentHashMap<>();
    private static final long REPLY_NANOS = 5_000_000_000L;

    private VoiceBox() {
    }

    static void connect(Speaker s) {
        speaker = s;
    }

    static boolean available() {
        return speaker != null;
    }

    static void allow(UUID player, boolean yes) {
        if (yes) allowed.add(player);
        else forget(player);
    }

    static void forget(UUID player) {
        allowed.remove(player);
        recordings.remove(player);
        talked.remove(player);
    }

    static void forgetAll() {
        allowed.clear();
        talked.clear();
        recordings.clear();
        speaking.values().forEach(Runnable::run);
        speaking.clear();
    }

    /** Called from the voice chat's own thread. An empty frame means the player stopped talking. */
    static void heard(UUID player, byte[] frame) {
        if (!NotYourFriend.config().voices) return;
        boolean reply = false;
        long time = System.nanoTime();
        for (Map.Entry<UUID, Long> e : talked.entrySet()) reply |= !e.getKey().equals(player) && time - e.getValue() < REPLY_NANOS;
        if (frame.length > 0) talked.put(player, time);
        if (!allowed.contains(player)) return;
        Recording r = recordings.computeIfAbsent(player, k -> new Recording());
        synchronized (r) {
            long now = System.nanoTime();
            if (frame.length == 0 || now - r.last > PAUSE_NANOS || r.frames.size() >= LONGEST) r.finish();
            r.last = now;
            if (frame.length > 0) {
                if (r.frames.isEmpty()) r.when = reply ? Situation.REPLY : NotYourFriend.situation(player);
                r.frames.add(frame.clone());
            }
        }
        // Permission may have been taken back while this frame was being stored.
        if (!allowed.contains(player)) recordings.remove(player);
    }

    static int count() {
        int n = 0;
        for (Recording r : recordings.values()) {
            synchronized (r) {
                n += r.clips.size();
            }
        }
        return n;
    }

    /** True once, a moment after this player stopped talking. */
    static boolean justStoppedTalking(UUID player) {
        Long last = talked.get(player);
        return last != null && System.nanoTime() - last > 700_000_000L && talked.remove(player, last);
    }

    /** Plays something the friend said in the same situation, or else anything. Returns false if there is nothing. */
    static boolean speak(Fake fake, Situation when) {
        Speaker s = speaker;
        Recording r = recordings.get(fake.friend);
        if (s == null || r == null || !NotYourFriend.config().voices) return false;
        List<byte[]> clip;
        synchronized (r) {
            if (r.clips.isEmpty()) return false;
            List<Take> fits = new ArrayList<>(r.clips);
            fits.removeIf(t -> t.when != when);
            if (fits.isEmpty()) fits.addAll(r.clips);
            clip = fits.get(ThreadLocalRandom.current().nextInt(fits.size())).frames;
        }
        stop(fake);
        speaking.put(fake, s.play(fake, clip));
        return true;
    }

    static void stop(Fake fake) {
        Runnable r = speaking.remove(fake);
        if (r != null) r.run();
    }
}
