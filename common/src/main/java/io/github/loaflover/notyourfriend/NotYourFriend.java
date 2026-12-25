package io.github.loaflover.notyourfriend;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class NotYourFriend {
    public static final Logger LOG = LoggerFactory.getLogger("Not Your Friend");
    private static final double NEAREST = 12;
    private static final double FARTHEST = 30;

    private static Path configFile;
    private static Config config = new Config();
    private static final Map<UUID, Habits> habits = new ConcurrentHashMap<>();
    /** Players who do not want to be copied. Kept in a file, because it must survive a restart. */
    private static final Set<UUID> refused = new TreeSet<>();
    private static Path refusedFile;
    private static UUID lastWriter;
    private static String lastText;
    private static int lastTextTick;
    private static final Map<UUID, Fake> fakes = new HashMap<>();
    /** The server tick from which a player may meet a fake again. */
    private static final Map<UUID, Integer> due = new HashMap<>();

    private NotYourFriend() {
    }

    public static void init(Path configDir) {
        configFile = configDir.resolve("not_your_friend.properties");
        refusedFile = configDir.resolve("not_your_friend_refused.txt");
    }

    public static Config config() {
        return config;
    }

    public static void started(MinecraftServer server) {
        clear();
        config = Config.load(configFile);
        refused.clear();
        if (Files.exists(refusedFile)) {
            try {
                for (String line : Files.readAllLines(refusedFile)) if (!line.isBlank()) refused.add(UUID.fromString(line.trim()));
            } catch (IOException | IllegalArgumentException e) {
                LOG.warn("Could not read all of {}", refusedFile, e);
            }
        }
    }

    public static void stopping(MinecraftServer server) {
        fakes.values().forEach(Fake::remove);
        clear();
        VoiceBox.forgetAll();
    }

    private static void clear() {
        fakes.clear();
        habits.clear();
        due.clear();
        lastText = null;
    }

    public static void joined(ServerPlayer player) {
        // Alone in your own world there is nobody else to tell.
        if (!config.tellPlayers || player.server.isSingleplayer() && !player.server.isPublished()) return;
        player.sendSystemMessage(Component.literal(refused.contains(player.getUUID()) ? "Not Your Friend is on this server. It does not copy you."
                : "Not Your Friend is on this server. It copies how you move and what you write in public chat, to scare your friends. It forgets when the server "
                + "restarts. To refuse, type /notyourfriend copy false."
                + (config.voices && VoiceBox.available() ? " Your voice is not recorded unless you type /notyourfriend voice true." : "")));
    }

    public static void left(ServerPlayer player) {
        UUID id = player.getUUID();
        Habits h = habits.get(id);
        if (h != null) h.left();
        due.remove(id);
        VoiceBox.forget(id);
        fakes.remove(id);
        fakes.values().removeIf(f -> {
            if (!f.friend.equals(id)) return false;
            f.remove();
            return true;
        });
    }

    public static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (now % Trail.EVERY == 0) for (ServerPlayer p : players) habits(p).observe(p, players, now, !refused.contains(p.getUUID()));
        for (Iterator<Fake> it = fakes.values().iterator(); it.hasNext(); ) {
            Fake f = it.next();
            if (!f.tick()) {
                f.remove();
                it.remove();
            }
        }
        if (!config.enabled || now % 100 != 0 || players.size() < 2 && !config.solo) return;
        for (ServerPlayer p : players) {
            Integer when = due.get(p.getUUID());
            if (when == null) {
                wait(p, now);
            } else if (now >= when && !fakes.containsKey(p.getUUID()) && !p.isCreative() && !p.isSpectator() && p.isAlive()) {
                List<ServerPlayer> friends = new ArrayList<>(players);
                friends.removeIf(f -> f == p && players.size() > 1 || f.isSpectator() || refused.contains(f.getUUID()) || !alone(p, f.getUUID()));
                if (!friends.isEmpty() && spawn(p, friends.get(p.getRandom().nextInt(friends.size())))) wait(p, now);
            }
        }
    }

    private static void wait(ServerPlayer p, int now) {
        due.put(p.getUUID(), now + 1200 * (config.minMinutesBetween + p.getRandom().nextInt(config.maxMinutesBetween - config.minMinutesBetween + 1)));
    }

    private static Habits habits(ServerPlayer p) {
        return habits.computeIfAbsent(p.getUUID(), k -> new Habits());
    }

    static Situation situation(UUID player) {
        Habits h = habits.get(player);
        return h == null ? Situation.ANY : h.now;
    }

    /** Someone wrote in public chat. */
    public static void said(ServerPlayer player, String text) {
        if (!player.server.isSameThread()) {
            player.server.execute(() -> said(player, text));
            return;
        }
        int now = player.server.getTickCount();
        UUID id = player.getUUID();
        if (!refused.contains(id)) habits(player).said(text, lastText != null && !id.equals(lastWriter) && now - lastTextTick < 400 ? lastText : null);
        lastWriter = id;
        lastText = text;
        lastTextTick = now;
        Fake f = fakes.get(id);
        if (f != null) f.heard(text);
    }

    enum Company { NONE, COMING, TOO_CLOSE }

    /** COMING: someone may soon spoil it. TOO_CLOSE: they already do. */
    static Company company(ServerPlayer victim, UUID friend) {
        if (alone(victim, friend)) return Company.NONE;
        boolean online = friend.equals(victim.getUUID());
        for (ServerPlayer p : victim.server.getPlayerList().getPlayers()) {
            online |= p.getUUID().equals(friend);
            if (p != victim && p.level() == victim.level() && !p.isSpectator() && p.distanceToSqr(victim) < 24 * 24) return Company.TOO_CLOSE;
        }
        return online ? Company.COMING : Company.TOO_CLOSE;
    }

    /** True when nobody is close enough to spoil it, and the real friend is nowhere near. */
    static boolean alone(ServerPlayer victim, UUID friend) {
        boolean online = friend.equals(victim.getUUID());
        for (ServerPlayer p : victim.server.getPlayerList().getPlayers()) {
            if (p == victim) continue;
            double limit = p.getUUID().equals(friend) ? config.friendDistance : config.aloneRadius;
            online |= p.getUUID().equals(friend);
            if (p.level() == victim.level() && !p.isSpectator() && p.distanceToSqr(victim) < limit * limit) return false;
        }
        return online;
    }

    static boolean canSee(ServerPlayer player, Vec3 feet) {
        Vec3 eye = player.getEyePosition();
        for (double h : new double[]{0.2, 1.6}) {
            Vec3 at = feet.add(0, h, 0);
            if (player.getLookAngle().dot(at.subtract(eye).normalize()) < 0.3) continue;
            if (player.level().clip(new ClipContext(eye, at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    /** Starts where the friend really walked if possible, otherwise where the player walked, because people can stand there. */
    private static boolean spawn(ServerPlayer victim, ServerPlayer friend) {
        Trail trail = habits(friend).trail;
        long step = find(victim, trail);
        boolean replay = step >= 0;
        if (!replay) step = find(victim, trail = habits(victim).trail);
        Vec3 at = step >= 0 ? trail.get(step).pos() : anywhere(victim);
        if (at == null) return false;
        fakes.put(victim.getUUID(), new Fake(victim, friend, habits(friend), habits(victim), trail, replay ? step : -1, at, config));
        return true;
    }

    /** Any place nearby where someone could stand unseen, or null. */
    private static Vec3 anywhere(ServerPlayer victim) {
        ServerLevel level = (ServerLevel) victim.level();
        for (int i = 0; i < 60; i++) {
            double angle = victim.getRandom().nextDouble() * Math.PI * 2;
            double far = NEAREST + victim.getRandom().nextDouble() * (FARTHEST - 6 - NEAREST);
            BlockPos.MutableBlockPos p = BlockPos.containing(victim.getX() + Math.cos(angle) * far, victim.getY() + 7, victim.getZ() + Math.sin(angle) * far).mutable();
            for (int down = 0; down < 14; down++, p.move(0, -1, 0)) {
                if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) continue;
                Vec3 at = Vec3.atBottomCenterOf(p);
                if (level.noCollision(new AABB(p).inflate(-0.1).expandTowards(0, 0.9, 0)) && level.getFluidState(p).isEmpty() && !canSee(victim, at)) return at;
            }
        }
        return null;
    }

    /** A random remembered spot at the right distance and out of sight, or -1. */
    private static long find(ServerPlayer victim, Trail trail) {
        ServerLevel level = (ServerLevel) victim.level();
        long found = -1;
        int seen = 0;
        for (long i = trail.first(); i < trail.end(); i += 5) {
            Trail.Step s = trail.get(i);
            if (s == null || !s.grounded() || s.dimension() != level.dimension()) continue;
            double d = s.pos().distanceTo(victim.position());
            if (d < NEAREST || d > FARTHEST || canSee(victim, s.pos())) continue;
            // The ground may have been dug away or built over since.
            var pos = BlockPos.containing(s.x(), s.y() + 0.1, s.z());
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && s.y() == Math.floor(s.y())) continue;
            if (level.getBlockState(BlockPos.containing(s.x(), s.y() - 0.2, s.z())).isAir()) continue;
            if (victim.getRandom().nextInt(++seen) == 0) found = i;
        }
        return found;
    }

    public static boolean isFake(ServerPlayer player, int entityId) {
        Fake f = fakes.get(player.getUUID());
        return f != null && f.body.getId() == entityId;
    }

    public static void hit(ServerPlayer player) {
        Fake f = fakes.get(player.getUUID());
        if (f != null) f.hit();
    }

    public static void poke(ServerPlayer player) {
        Fake f = fakes.get(player.getUUID());
        if (f != null) f.poke();
    }

    private static void copy(ServerPlayer p, boolean allow) {
        UUID id = p.getUUID();
        if (allow) refused.remove(id);
        else refused.add(id);
        if (!allow) {
            habits.remove(id);
            VoiceBox.allow(id, false);
            fakes.values().removeIf(f -> {
                if (!f.friend.equals(id)) return false;
                f.remove();
                return true;
            });
        }
        try {
            Files.write(refusedFile, refused.stream().map(UUID::toString).toList());
        } catch (IOException e) {
            LOG.warn("Could not write {}", refusedFile, e);
        }
    }

    private static int start(CommandSourceStack source, ServerPlayer victim, ServerPlayer friend) {
        String problem = refused.contains(friend.getUUID()) ? friend.getGameProfile().getName() + " refused to be copied."
                : !alone(victim, friend.getUUID()) ? "They are too close to someone. The friend must be " + (int) config.friendDistance
                + " blocks away and everyone else " + (int) config.aloneRadius + "."
                : fakes.containsKey(victim.getUUID()) ? "One is already there."
                : !spawn(victim, friend) ? "No hidden spot found within 30 blocks." : null;
        if (problem != null) {
            source.sendFailure(Component.literal(problem));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("It is on its way."), true);
        return 1;
    }

    // ---- commands ----

    public static void commands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("notyourfriend")
                .then(Commands.literal("copy").then(Commands.argument("allow", BoolArgumentType.bool()).executes(c -> {
                    boolean allow = BoolArgumentType.getBool(c, "allow");
                    copy(c.getSource().getPlayerOrException(), allow);
                    c.getSource().sendSuccess(() -> Component.literal(allow ? "You may be copied." : "You will not be copied, and what was learned from you is deleted."), false);
                    return 1;
                })))
                .then(Commands.literal("test").requires(s -> s.hasPermission(2)).executes(c ->
                        start(c.getSource(), c.getSource().getPlayerOrException(), c.getSource().getPlayerOrException())))
                .then(Commands.literal("voice").then(Commands.argument("allow", BoolArgumentType.bool()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    boolean allow = BoolArgumentType.getBool(c, "allow");
                    if (allow && refused.contains(p.getUUID())) {
                        c.getSource().sendFailure(Component.literal("You refused to be copied. Type /notyourfriend copy true first."));
                        return 0;
                    }
                    VoiceBox.allow(p.getUUID(), allow);
                    c.getSource().sendSuccess(() -> Component.literal(allow
                            ? "Short clips of what you say near others may now be replayed on this server until you leave. Groups and whispers are never recorded."
                            : "You are not recorded, and your clips are deleted."), false);
                    return 1;
                })))
                .then(Commands.literal("spawn").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).then(Commands.argument("friend", EntityArgument.player()).executes(c -> {
                            return start(c.getSource(), EntityArgument.getPlayer(c, "player"), EntityArgument.getPlayer(c, "friend"));
                        }))))
                .then(Commands.literal("remove").requires(s -> s.hasPermission(2)).executes(c -> {
                    int n = fakes.size();
                    fakes.values().forEach(Fake::remove);
                    fakes.clear();
                    c.getSource().sendSuccess(() -> Component.literal("Removed " + n + "."), true);
                    return n;
                }))
                .then(Commands.literal("status").requires(s -> s.hasPermission(2)).executes(c -> {
                    StringBuilder text = new StringBuilder("Fakes: " + fakes.size() + ". Voice chat: " + (VoiceBox.available() ? "yes" : "no")
                            + ", clips: " + VoiceBox.count());
                    fakes.values().forEach(f -> text.append("\n").append(f.victim.getGameProfile().getName()).append(" is being followed by a fake ")
                            .append(f.name).append(", ").append(f.state).append("/").append(f.act).append(", ").append(Math.round(f.distance()))
                            .append(" blocks away, ").append(Math.round(f.wrong() * 100)).append("% wrong"));
                    for (ServerPlayer p : c.getSource().getServer().getPlayerList().getPlayers()) {
                        text.append("\n").append(p.getGameProfile().getName()).append(": ").append(refused.contains(p.getUUID()) ? "refused" : habits(p).summary());
                    }
                    c.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
                    return fakes.size();
                })));
    }
}
