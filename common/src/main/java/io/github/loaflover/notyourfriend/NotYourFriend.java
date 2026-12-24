package io.github.loaflover.notyourfriend;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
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
    private static final Map<UUID, Trail> trails = new HashMap<>();
    private static final Map<UUID, Fake> fakes = new HashMap<>();
    /** The server tick from which a player may meet a fake again. */
    private static final Map<UUID, Integer> due = new HashMap<>();

    private NotYourFriend() {
    }

    public static void init(Path configDir) {
        configFile = configDir.resolve("not_your_friend.properties");
    }

    public static Config config() {
        return config;
    }

    public static void started(MinecraftServer server) {
        clear();
        config = Config.load(configFile);
    }

    public static void stopping(MinecraftServer server) {
        fakes.values().forEach(Fake::remove);
        clear();
        VoiceBox.forgetAll();
    }

    private static void clear() {
        fakes.clear();
        trails.clear();
        due.clear();
    }

    public static void joined(ServerPlayer player) {
        if (config.voices && config.tellPlayers && VoiceBox.available()) {
            player.sendSystemMessage(Component.literal("This server uses Not Your Friend. Nothing you say is recorded unless you allow it with "
                    + "/notyourfriend voice true. Recordings are only used to scare friends on this server and are deleted when you leave."));
        }
    }

    public static void left(ServerPlayer player) {
        UUID id = player.getUUID();
        trails.remove(id);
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
        if (now % Trail.EVERY == 0) for (ServerPlayer p : players) trails.computeIfAbsent(p.getUUID(), k -> new Trail()).record(p);
        for (Iterator<Fake> it = fakes.values().iterator(); it.hasNext(); ) {
            Fake f = it.next();
            if (!f.tick()) {
                f.remove();
                it.remove();
            }
        }
        if (!config.enabled || now % 100 != 0 || players.size() < 2) return;
        for (ServerPlayer p : players) {
            Integer when = due.get(p.getUUID());
            if (when == null) {
                wait(p, now);
            } else if (now >= when && !fakes.containsKey(p.getUUID()) && !p.isCreative() && !p.isSpectator() && p.isAlive()) {
                List<ServerPlayer> friends = new ArrayList<>(players);
                friends.removeIf(f -> f == p || f.isSpectator() || !alone(p, f.getUUID()));
                if (!friends.isEmpty() && spawn(p, friends.get(p.getRandom().nextInt(friends.size())))) wait(p, now);
            }
        }
    }

    private static void wait(ServerPlayer p, int now) {
        due.put(p.getUUID(), now + 1200 * (config.minMinutesBetween + p.getRandom().nextInt(config.maxMinutesBetween - config.minMinutesBetween + 1)));
    }

    /** True when nobody is close enough to spoil it, and the real friend is nowhere near. */
    static boolean alone(ServerPlayer victim, UUID friend) {
        boolean online = false;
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
        long step = find(victim, trails.get(friend.getUUID()), true);
        Trail trail = trails.get(friend.getUUID());
        boolean replay = step >= 0;
        if (!replay) {
            trail = trails.get(victim.getUUID());
            step = find(victim, trail, false);
        }
        if (step < 0) return false;
        fakes.put(victim.getUUID(), new Fake(victim, friend, trail, replay ? step : -1, trail.get(step).pos(), config));
        return true;
    }

    /** A random remembered spot at the right distance and out of sight, or -1. */
    private static long find(ServerPlayer victim, Trail trail, boolean approaching) {
        if (trail == null) return -1;
        ServerLevel level = (ServerLevel) victim.level();
        long found = -1;
        int seen = 0;
        for (long i = trail.first(); i < trail.end(); i += 5) {
            Trail.Step s = trail.get(i);
            if (s == null || !s.grounded() || s.dimension() != level.dimension()) continue;
            double d = s.pos().distanceTo(victim.position());
            if (d < NEAREST || d > FARTHEST || canSee(victim, s.pos())) continue;
            // The ground may have been dug away or built over since.
            var pos = net.minecraft.core.BlockPos.containing(s.x(), s.y() + 0.1, s.z());
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && s.y() == Math.floor(s.y())) continue;
            if (level.getBlockState(net.minecraft.core.BlockPos.containing(s.x(), s.y() - 0.2, s.z())).isAir()) continue;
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

    // ---- commands ----

    public static void commands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("notyourfriend")
                .then(Commands.literal("voice").then(Commands.argument("allow", BoolArgumentType.bool()).executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    boolean allow = BoolArgumentType.getBool(c, "allow");
                    VoiceBox.allow(p.getUUID(), allow);
                    c.getSource().sendSuccess(() -> Component.literal(allow
                            ? "Short clips of what you say near others may now be replayed on this server until you leave. Groups and whispers are never recorded."
                            : "You are not recorded, and your clips are deleted."), false);
                    return 1;
                })))
                .then(Commands.literal("spawn").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).then(Commands.argument("friend", EntityArgument.player()).executes(c -> {
                            ServerPlayer victim = EntityArgument.getPlayer(c, "player");
                            ServerPlayer friend = EntityArgument.getPlayer(c, "friend");
                            if (victim == friend || !alone(victim, friend.getUUID())) {
                                c.getSource().sendFailure(Component.literal("They are too close to someone. The friend must be " + (int) config.friendDistance
                                        + " blocks away and everyone else " + (int) config.aloneRadius + "."));
                                return 0;
                            }
                            if (fakes.containsKey(victim.getUUID())) {
                                c.getSource().sendFailure(Component.literal("One is already there."));
                                return 0;
                            }
                            if (!spawn(victim, friend)) {
                                c.getSource().sendFailure(Component.literal("No hidden spot found. Someone must have walked 12 to 30 blocks away in the last ten minutes."));
                                return 0;
                            }
                            c.getSource().sendSuccess(() -> Component.literal("It is on its way."), true);
                            return 1;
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
                            .append(f.body.getCustomName().getString()).append(", ").append(f.state).append(", ").append(Math.round(f.distance())).append(" blocks away"));
                    c.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
                    return fakes.size();
                })));
    }
}
