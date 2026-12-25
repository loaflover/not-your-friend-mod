package io.github.loaflover.notyourfriend;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.Vec3;

/** What has been learned about one player: how they move and what they write, and in which situation. Memory only. */
final class Habits {
    private static final int CLIPS_EACH = 8;
    private static final int LINES = 80;
    private static final Set<String> GREETINGS = Set.of("hi", "helo", "hey", "yo", "sup", "heya", "hiya", "hai", "oi");

    record Line(String text, Situation when, Set<String> answers) {
    }

    private record Pending(Situation when, float heading, long from, long to) {
    }

    Trail trail = new Trail();
    private final Map<Situation, Deque<Clip>> clips = new EnumMap<>(Situation.class);
    private final Deque<Line> lines = new ArrayDeque<>();
    private Pending pending;
    /** How far they usually stand from others. */
    double comfort = 3.5;
    /** How often they jump while sprinting, per step. */
    double hops;
    private int lastNear = -10000;
    private int lastMeet = -10000;
    private int lastMonster = -10000;
    private int lastWork = -10000;
    private int lastHurt = -10000;
    private int hurtTime;
    /** Also read by the voice chat's thread. */
    volatile Situation now = Situation.ANY;

    /** Called every Trail.EVERY ticks. Without "learn", it only notices what is going on and keeps nothing to imitate. */
    void observe(ServerPlayer p, List<ServerPlayer> players, int tick, boolean learn) {
        trail.record(p);
        long end = trail.end();
        Trail.Step last = trail.get(end - 1);
        Trail.Step before = trail.get(end - 2);
        if (last == null) {
            pending = null;
            hurtTime = 0;
            now = Situation.ANY;
            return;
        }
        if (last.sprinting() && before != null && before.grounded()) {
            hops += ((!last.grounded() && last.y() > before.y() + 0.1 ? 1 : 0) - hops) * 0.02;
        }
        if (p.hurtTime > hurtTime) {
            Entity by = p.getLastDamageSource() == null ? null : p.getLastDamageSource().getEntity();
            lastHurt = tick;
            start(Situation.HURT, by == null || by == p ? p.getYRot() : yaw(p, by.position()), 80);
        }
        hurtTime = p.hurtTime;
        if (tick % 10 < Trail.EVERY) look(p, players, tick);
        if (pending != null && end >= pending.to) {
            if (learn) finish(pending);
            pending = null;
        }
        now = tick - lastHurt < 100 ? Situation.HURT : tick - lastMeet < 200 ? Situation.MEET : tick - lastMonster < 100 ? Situation.MONSTER
                : tick - lastWork < 100 ? Situation.WORK : tick - lastNear < 100 ? Situation.TOGETHER : Situation.ANY;
    }

    private void look(ServerPlayer p, List<ServerPlayer> players, int tick) {
        ServerPlayer near = null;
        for (ServerPlayer o : players) {
            if (o == p || o.level() != p.level() || o.isSpectator() || !o.isAlive() || o.distanceToSqr(p) > 81) continue;
            if ((near == null || o.distanceToSqr(p) < near.distanceToSqr(p)) && p.hasLineOfSight(o)) near = o;
        }
        if (near != null) {
            if (tick - lastNear > 200) {
                lastMeet = tick;
                start(Situation.MEET, yaw(p, near.position()), 120);
            }
            lastNear = tick;
            // Only while standing, or walking past someone would count as well.
            Trail.Step a = trail.get(trail.end() - 6);
            Trail.Step b = trail.get(trail.end() - 1);
            if (a != null && b != null && a.pos().distanceToSqr(b.pos()) < 0.04) comfort = Mth.clamp(comfort + (near.distanceTo(p) - comfort) * 0.04, 2, 5);
        }
        int swings = 0;
        for (long i = trail.end() - 20; i < trail.end(); i++) {
            Trail.Step s = trail.get(i);
            if (s != null && s.swinging()) swings++;
        }
        if (swings >= 6) {
            if (tick - lastWork > 200) start(Situation.WORK, p.getYRot(), 100);
            lastWork = tick;
        }
        if (tick % 20 < Trail.EVERY) {
            for (Monster m : p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(9, 4, 9))) {
                if (!p.hasLineOfSight(m)) continue;
                if (tick - lastMonster > 200) start(Situation.MONSTER, yaw(p, m.position()), 100);
                lastMonster = tick;
                break;
            }
        }
        if (near != null && pending == null && p.getRandom().nextInt(12) == 0) start(Situation.TOGETHER, yaw(p, near.position()), 120);
    }

    /** A reaction starts a moment before it is noticed. Being hurt interrupts anything else. */
    private void start(Situation when, float heading, int ticks) {
        if (pending != null && when != Situation.HURT && pending.when != Situation.TOGETHER) return;
        pending = new Pending(when, heading, Math.max(trail.first(), trail.end() - 2), trail.end() + ticks / Trail.EVERY);
    }

    private void finish(Pending p) {
        List<Trail.Step> steps = new ArrayList<>();
        for (long i = p.from; i < p.to; i++) {
            Trail.Step s = trail.get(i);
            if (s == null) return;
            if (!steps.isEmpty()) {
                Trail.Step b = steps.get(steps.size() - 1);
                // Teleported: only what came after it counts.
                if (b.dimension() != s.dimension() || b.pos().distanceToSqr(s.pos()) > 9) steps.clear();
            }
            steps.add(s);
        }
        if (steps.size() < 15) return;
        Deque<Clip> kept = clips.computeIfAbsent(p.when, k -> new ArrayDeque<>());
        kept.addLast(new Clip(List.copyOf(steps), p.heading));
        if (kept.size() > CLIPS_EACH) kept.removeFirst();
    }

    static float yaw(Entity from, Vec3 to) {
        return (float) (Mth.atan2(to.z - from.getZ(), to.x - from.getX()) * Mth.RAD_TO_DEG) - 90;
    }

    /** Null when nothing was learned for this. */
    Clip clip(Situation when, RandomSource random) {
        Deque<Clip> kept = clips.get(when);
        return kept == null ? null : new ArrayList<>(kept).get(random.nextInt(kept.size()));
    }

    // ---- chat ----

    /** otherText is what somebody else wrote just before, or null. */
    void said(String text, String otherText) {
        String t = text.trim();
        // Links, bot commands and long texts would give it away or could be private.
        if (t.isEmpty() || t.length() > 100 || t.contains("://") || "/!.#?$".indexOf(t.charAt(0)) >= 0 && t.length() > 1 && Character.isLetter(t.charAt(1))) return;
        lines.addLast(new Line(t, otherText == null ? now : Situation.REPLY, otherText == null ? Set.of() : words(otherText)));
        if (lines.size() > LINES) lines.removeFirst();
    }

    /** Lower case, without repeated letters, and with every greeting counted as the same word. */
    static Set<String> words(String text) {
        Set<String> out = new HashSet<>();
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            w = w.replaceAll("(.)\\1+", "$1");
            if (!w.isEmpty()) out.add(GREETINGS.contains(w) ? "hi" : w);
        }
        return out;
    }

    /** What they answered to the most similar message. Null when they never answered anything like it. */
    String answer(String text, RandomSource random) {
        Set<String> asked = words(text);
        List<String> best = new ArrayList<>();
        double most = 0.3;
        for (Line l : lines) {
            if (l.when != Situation.REPLY) continue;
            Set<String> both = new HashSet<>(l.answers);
            both.retainAll(asked);
            double same = (double) both.size() / Math.max(1, l.answers.size() + asked.size() - both.size());
            if (same < most) continue;
            if (same > most) best.clear();
            most = same;
            best.add(l.text);
        }
        return best.isEmpty() ? null : best.get(random.nextInt(best.size()));
    }

    String line(Situation when, Set<String> used, RandomSource random) {
        List<String> fits = new ArrayList<>();
        for (Line l : lines) if (l.when == when && !used.contains(l.text)) fits.add(l.text);
        return fits.isEmpty() ? null : fits.get(random.nextInt(fits.size()));
    }

    void left() {
        trail = new Trail();
        pending = null;
        now = Situation.ANY;
        lastNear = lastMeet = lastMonster = lastWork = lastHurt = -10000;
    }

    String summary() {
        StringBuilder out = new StringBuilder();
        clips.forEach((when, kept) -> out.append(out.isEmpty() ? "" : ", ").append(kept.size()).append(" of ").append(when.label));
        return "movements: " + (out.isEmpty() ? "none" : out) + "; chat lines: " + lines.size();
    }
}
