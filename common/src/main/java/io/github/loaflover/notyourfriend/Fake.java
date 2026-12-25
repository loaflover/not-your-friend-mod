package io.github.loaflover.notyourfriend;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Something that looks and acts like a friend, shown to one player only. It is made of packets: nothing is ever added
 * to the world, so it cannot open, break, pick up or drop anything, and nothing is left behind if the server stops.
 */
final class Fake {
    enum State { ARRIVE, COMPANY, TURN, ATTACK, LEAVE, DYING }

    /** What it is busy with while it keeps the player company. The last four are the ones a friend would not do. */
    enum Act { STAND, WALK, CLIP, AGAIN, MIRROR, STARE, CREEP }

    private static final double WALK = 0.216;
    private static final double SPRINT = 0.28;
    private static final int MIRROR_DELAY = 12;

    final ServerPlayer victim;
    final UUID friend;
    final String name;
    final UUID uuid;
    /** Never added to the world. Holds the position, finds paths, and is named in the death message. */
    final Zombie body;
    private final ServerLevel level;
    private final Habits habits;
    private final Habits victimHabits;
    private final Trail trail;
    private final Config config;
    private final RandomSource random = RandomSource.create();
    State state = State.ARRIVE;
    Act act = Act.STAND;
    private int age;
    private int stateTicks;
    private int actTicks;
    private int rest;
    /** Ticks of company until it is completely wrong. */
    private final int visit;
    private double health;
    private int hits;
    private int cooldown;
    private int stuck;

    private long step;
    private int replayLeft;
    private Clip clip;
    private Clip lastClip;
    private Situation clipFor = Situation.ANY;
    private int frame;
    private float turn;
    private Vec3 wish = Vec3.ZERO;
    private boolean jump;
    private double fall;
    private Path path;
    private int node;
    private Vec3 away;
    private double walked;
    private boolean sneaking;
    private boolean sprinting;
    private int using;
    private ItemStack held;
    private Vec3 lookAt;
    private BlockPos digging;
    private int dug;

    private final Set<String> used = new HashSet<>();
    private String typing;
    private int typingLeft;
    private String lastSaid;
    private String lastHeard;
    private int quiet = 60;
    private int told;
    private boolean met;

    Fake(ServerPlayer victim, ServerPlayer friend, Habits habits, Habits victimHabits, Trail trail, long step, Vec3 at, Config config) {
        this.victim = victim;
        this.friend = friend.getUUID();
        this.name = friend.getGameProfile().getName();
        this.habits = habits;
        this.victimHabits = victimHabits;
        this.trail = trail;
        this.step = step;
        this.config = config;
        this.level = (ServerLevel) victim.level();
        this.health = config.health;
        this.visit = 20 * (config.shortestVisit + random.nextInt(config.longestVisit - config.shortestVisit + 1));
        this.replayLeft = step < 0 ? 0 : 20 * 25 / Trail.EVERY;
        this.uuid = lookalike(this.friend);
        body = new Zombie(level);
        body.setUUID(uuid);
        body.setCustomName(Component.literal(name));
        body.getNavigation().setCanFloat(true);
        body.setPos(at);
        body.setOnGround(true);
        face(victim.getEyePosition(), true);

        GameProfile profile = new GameProfile(uuid, name);
        profile.getProperties().putAll(friend.getGameProfile().getProperties());
        send(Net.info(level, profile));
        send(Net.add(body));
        // Copies skin layers, main hand and so on from the friend.
        List<SynchedEntityData.DataValue<?>> data = new ArrayList<>();
        List<SynchedEntityData.DataValue<?>> real = friend.getEntityData().getNonDefaultValues();
        if (real != null) for (SynchedEntityData.DataValue<?> v : real) if (v.id() >= 15 && v.id() <= 18) data.add(v);
        if (!data.isEmpty()) send(new ClientboundSetEntityDataPacket(body.getId(), data));
        List<Pair<EquipmentSlot, ItemStack>> gear = new ArrayList<>();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.FEET, EquipmentSlot.LEGS,
                EquipmentSlot.CHEST, EquipmentSlot.HEAD}) {
            gear.add(Pair.of(slot, friend.getItemBySlot(slot).copy()));
        }
        held = gear.get(0).getSecond();
        send(new ClientboundSetEquipmentPacket(body.getId(), gear));
        sync();
    }

    /**
     * Not the friend's own id, which the client may already be using. Players without a skin of their own get one of 18
     * standard skins, chosen by their id, so this has to be an id that gives the same one.
     */
    private static UUID lookalike(UUID friend) {
        for (int i = 0; ; i++) {
            UUID id = UUID.nameUUIDFromBytes(("not_your_friend:" + friend + ":" + i).getBytes(StandardCharsets.UTF_8));
            if (Math.floorMod(id.hashCode(), 18) == Math.floorMod(friend.hashCode(), 18)) return id;
        }
    }

    /** From 0, just like the friend, to 1, not like them at all. */
    double wrong() {
        return state == State.ARRIVE ? 0 : state == State.COMPANY ? Math.min(1, (double) stateTicks / visit) : 1;
    }

    /** Returns false when it is over. */
    boolean tick() {
        age++;
        stateTicks++;
        actTicks++;
        if (state == State.DYING) return stateTicks < 20;
        if (!victim.isAlive() || victim.level() != level || victim.hasDisconnected() || distance() > 80 || body.getY() < level.getMinBuildHeight()) return false;
        if (age > visit + 20 * 240) return false;
        NotYourFriend.Company company = NotYourFriend.company(victim, friend);
        if (company == NotYourFriend.Company.TOO_CLOSE) return false;
        if (company == NotYourFriend.Company.COMING && state != State.LEAVE) enter(State.LEAVE);
        if (cooldown > 0) cooldown--;
        wish = Vec3.ZERO;
        jump = false;
        switch (state) {
            case ARRIVE -> arrive();
            case COMPANY -> company();
            case TURN -> turn();
            case ATTACK -> attack();
            case LEAVE -> leave();
            default -> {
            }
        }
        if (state == State.DYING) return true;
        move();
        talk();
        if (age % 2 == 0) sync();
        if (state == State.LEAVE) return stateTicks < 20 || stateTicks < 200 && seen();
        // Nowhere to go: give up, but never while being watched.
        if (stuck > 200 && !seen()) return false;
        return true;
    }

    // ---- what it does ----

    /** Walks exactly as the friend did when they were really here, then comes over. */
    private void arrive() {
        double distance = distance();
        if (replayLeft > 0) {
            if (age % Trail.EVERY == 0) {
                Trail.Step s = trail.get(step++);
                replayLeft--;
                if (s == null || s.dimension() != level.dimension() || s.pos().distanceTo(body.position()) > 3 || distance < 9) {
                    replayLeft = 0;
                    return;
                }
                walkedTo(s.pos(), s.grounded());
                body.setYRot(s.yaw());
                body.setYHeadRot(s.yaw());
                body.setXRot(s.pitch());
                pose(s.sneaking(), s.sprinting(), s.using());
                hold(s.held());
                if (s.swinging()) swing();
            }
            return;
        }
        if (distance < habits.comfort + 1 && clear()) {
            enter(State.COMPANY);
            met = false;
            rest = 5 + random.nextInt(15);
            return;
        }
        follow(victim.position(), distance > 12);
    }

    /** Behaves as the friend does with others, but less and less so. */
    private void company() {
        double distance = distance();
        double wrong = wrong();
        if (wrong >= 1 && act != Act.CLIP) {
            enter(config.damage > 0 && random.nextDouble() < config.attackChance ? State.TURN : State.LEAVE);
            return;
        }
        boolean busy = act == Act.CLIP || act == Act.CREEP || act == Act.MIRROR;
        if (typing == null && act != Act.WALK && (!busy && distance > habits.comfort + 3 || distance > 12)) begin(Act.WALK);
        switch (act) {
            case WALK -> {
                if (distance <= habits.comfort + 0.5 && clear()) {
                    begin(Act.STAND);
                    rest = 5 + random.nextInt(20);
                } else {
                    follow(victim.position(), distance > 9);
                }
            }
            case CLIP, AGAIN -> {
                if (!play()) begin(Act.STAND);
            }
            case MIRROR -> mirror();
            case STARE -> {
                pose(false, false, 0);
                face(victim.getEyePosition(), false);
                if (actTicks > 160) begin(Act.STAND);
            }
            case CREEP -> {
                // Only while nobody looks.
                if (seen()) {
                    pose(false, false, 0);
                } else if (distance > 1.6) {
                    follow(victim.position(), false);
                } else {
                    face(victim.getEyePosition(), false);
                }
                if (actTicks > 240 || actTicks > 100 && seen()) begin(Act.STAND);
            }
            default -> {
                pose(false, false, 0);
                if (lookAt == null || random.nextInt(30) == 0) {
                    lookAt = random.nextInt(3) > 0 ? null : body.getEyePosition().add(random.nextGaussian() * 6, random.nextGaussian() * 1.5, random.nextGaussian() * 6);
                }
                if (lookAt == null) face(victim.getEyePosition(), false);
                else head(lookAt);
                if (--rest <= 0 && typing == null) choose(wrong);
            }
        }
    }

    private void choose(double wrong) {
        if (!met) {
            met = true;
            react(Situation.MEET);
            return;
        }
        if (wrong > 0.35 && random.nextDouble() < wrong * 0.75) {
            Act[] odd = wrong > 0.6 ? new Act[]{Act.MIRROR, Act.STARE, Act.CREEP, Act.CREEP, Act.AGAIN} : new Act[]{Act.MIRROR, Act.STARE, Act.AGAIN};
            Act next = odd[random.nextInt(odd.length)];
            if (next == Act.AGAIN && lastClip != null) {
                start(lastClip, clipFor);
                act = Act.AGAIN;
                if (lastSaid != null && random.nextInt(3) == 0) type(lastSaid);
            } else {
                begin(next == Act.AGAIN ? Act.STARE : next);
                if (next == Act.MIRROR) turn = Habits.yaw(body, victim.position()) - Habits.yaw(victim, body.position());
            }
            return;
        }
        Situation around = victimHabits.now == Situation.MONSTER || victimHabits.now == Situation.WORK ? victimHabits.now : Situation.TOGETHER;
        react(around);
    }

    /** Does what the friend did in this situation, and says what they said. */
    private void react(Situation when) {
        Clip c = habits.clip(when, random);
        start(c != null ? c : Clip.invented(when, random::nextInt), when);
        if (when == Situation.MEET || when == Situation.HURT || random.nextInt(3) == 0) say(when);
    }

    private void start(Clip c, Situation when) {
        begin(Act.CLIP);
        clip = c;
        lastClip = c;
        clipFor = when;
        frame = 0;
        turn = Habits.yaw(body, victim.position()) - c.heading();
        if (when == Situation.WORK) {
            // Turn towards something to dig.
            Trail.Step first = c.steps().get(c.steps().size() / 2);
            for (int i = 0; i < 8; i++) {
                if (inFront(first.yaw() + turn + i * 45, first.pitch()) != null) {
                    turn += i * 45;
                    break;
                }
            }
        }
    }

    /** One tick of the clip. Returns false at its end. */
    private boolean play() {
        int i = frame++ / Trail.EVERY;
        if (clip == null || i + 1 >= clip.steps().size()) {
            stopDigging();
            rest = 10 + random.nextInt(70);
            return false;
        }
        copy(clip.steps().get(i), clip.steps().get(i + 1), frame % Trail.EVERY == 1);
        return true;
    }

    /** Does what the player themselves did a moment ago. */
    private void mirror() {
        Trail own = victimHabits.trail;
        Trail.Step a = own.get(own.end() - MIRROR_DELAY - 1);
        Trail.Step b = own.get(own.end() - MIRROR_DELAY);
        if (actTicks > 200 || a == null || b == null || a.pos().distanceToSqr(b.pos()) > 9) {
            begin(Act.STAND);
            rest = 20;
            return;
        }
        copy(a, b, age % Trail.EVERY == 0);
    }

    private void copy(Trail.Step a, Trail.Step b, boolean fresh) {
        Vec3 by = b.pos().subtract(a.pos()).multiply(1.0 / Trail.EVERY, 0, 1.0 / Trail.EVERY).yRot(-turn * Mth.DEG_TO_RAD);
        if (by.lengthSqr() > 0.0001 && safe(by)) wish = by;
        if (!fresh) return;
        jump = a.grounded() && !b.grounded() && b.y() > a.y();
        body.setYRot(b.yaw() + turn);
        body.setYHeadRot(b.yaw() + turn);
        body.setXRot(b.pitch());
        pose(b.sneaking(), b.sprinting(), b.using());
        if (b.held() != null) hold(b.held());
        if (b.swinging()) {
            swing();
            dig();
        }
    }

    /** Completely still. Then it runs. */
    private void turn() {
        pose(false, false, 0);
        face(victim.getEyePosition(), stateTicks == 1);
        if (stateTicks == 1) VoiceBox.speak(this, Situation.ANY);
        if (stateTicks % 22 == 10) heartbeat();
        if (stateTicks > 90) enter(State.ATTACK);
    }

    private void attack() {
        double distance = distance();
        if (distance > 2.2) follow(victim.position(), true);
        else face(victim.getEyePosition(), false);
        if (distance < 2.8 && cooldown == 0 && clear()) {
            cooldown = 14;
            swing();
            float amount = (float) config.damage;
            if (!config.canKill && victim.getHealth() - amount < 2) {
                enter(State.LEAVE);
                stateTicks = 1000;
                return;
            }
            victim.hurt(level.damageSources().mobAttack(body), amount);
        }
        if (stateTicks > 20 * 40) enter(State.LEAVE);
    }

    private void leave() {
        if (away == null || path == null && stateTicks % 20 == 0) away = DefaultRandomPos.getPosAway(body, 24, 7, victim.position());
        if (away != null) follow(away, true);
        else face(victim.getEyePosition(), false);
    }

    // ---- when the player does something to it ----

    void hit() {
        if (state == State.DYING || distance() > 6) return;
        health -= victim.getAttributeValue(Attributes.ATTACK_DAMAGE) * Math.max(0.2, victim.getAttackStrengthScale(0.5F));
        victim.resetAttackStrengthTicker();
        send(new ClientboundHurtAnimationPacket(body.getId(), body.getYRot()));
        sound(health > 0 ? SoundEvents.PLAYER_HURT : SoundEvents.PLAYER_DEATH, 1, 0.8F);
        if (health <= 0) {
            enter(State.DYING);
            send(new ClientboundEntityEventPacket(body, (byte) 3));
            return;
        }
        Vec3 back = body.position().subtract(victim.position()).multiply(1, 0, 1).normalize().scale(0.5);
        if (level.noCollision(body, body.getBoundingBox().move(back)) && safe(back)) body.setPos(body.position().add(back));
        hits++;
        if (state == State.ATTACK || state == State.TURN) return;
        // The first hits could be an accident between friends.
        if (config.damage > 0 && (hits > 2 || hits > 1 && random.nextBoolean() || wrong() > 0.5)) {
            enter(State.ATTACK);
        } else {
            if (state != State.COMPANY) enter(State.COMPANY);
            met = true;
            quiet = 0;
            react(Situation.HURT);
        }
    }

    /** Right-clicked. */
    void poke() {
        if (state == State.COMPANY && act != Act.CLIP && typing == null && distance() < 6) react(met ? Situation.TOGETHER : Situation.MEET);
    }

    /** The player wrote something in chat. */
    void heard(String text) {
        lastHeard = text;
        if (state != State.COMPANY && state != State.ARRIVE || !config.chat || told > 12) return;
        String answer = habits.answer(text, random);
        if ((answer == null || wrong() > 0.5) && random.nextDouble() < 0.2 + wrong() * 0.6) answer = text;
        if (answer != null) type(answer);
    }

    // ---- talking ----

    private void talk() {
        if (quiet > 0) quiet--;
        if (typing != null && --typingLeft <= 0) {
            String text = typing;
            typing = null;
            lastSaid = text;
            used.add(text);
            told++;
            quiet = 20 * (20 + random.nextInt(30));
            victim.sendChatMessage(OutgoingChatMessage.create(PlayerChatMessage.system(text)), false,
                    ChatType.bind(ChatType.CHAT, level.registryAccess(), Component.literal(name)));
            // So that admins can tell it from what the real player wrote.
            NotYourFriend.LOG.info("The fake {} wrote to {}: {}", name, victim.getGameProfile().getName(), text);
        }
        if (state == State.COMPANY && VoiceBox.justStoppedTalking(victim.getUUID())) {
            VoiceBox.speak(this, Situation.REPLY);
        } else if (quiet == 0 && (state == State.COMPANY || state == State.ARRIVE) && random.nextInt(400) == 0) {
            say(state == State.ARRIVE ? Situation.ANY : Situation.TOGETHER);
        }
    }

    private void say(Situation when) {
        if (quiet > 0 && when != Situation.MEET && when != Situation.HURT) return;
        if (VoiceBox.speak(this, when)) {
            quiet = 20 * (8 + random.nextInt(15));
            return;
        }
        if (!config.chat || told > 12 || typing != null) return;
        String text = wrong() > 0.5 && random.nextInt(3) == 0 ? (lastHeard != null && random.nextBoolean() ? lastHeard : lastSaid) : null;
        if (text == null) text = habits.line(when, used, random);
        if (text == null && when == Situation.TOGETHER) text = habits.line(Situation.ANY, used, random);
        if (text != null) type(text);
    }

    /** People stand still while they type, and longer texts take longer. */
    private void type(String text) {
        typing = text;
        typingLeft = 15 + random.nextInt(20) + Math.min(100, text.length() * 3);
        if (act == Act.WALK || act == Act.CREEP) begin(Act.STAND);
    }

    void remove() {
        VoiceBox.stop(this);
        if (victim.hasDisconnected()) return;
        stopDigging();
        send(new ClientboundRemoveEntitiesPacket(body.getId()));
        send(new ClientboundPlayerInfoRemovePacket(List.of(uuid)));
    }

    // ---- moving ----

    private void enter(State next) {
        state = next;
        stateTicks = 0;
        stuck = 0;
        typing = null;
        begin(Act.STAND);
    }

    private void begin(Act next) {
        stopDigging();
        act = next;
        actTicks = 0;
        path = null;
        away = null;
        lookAt = null;
    }

    /** Finds a way there and sets the direction for this tick. */
    private void follow(Vec3 to, boolean sprint) {
        if (path == null || node >= path.getNodeCount() || age % 20 == 0 && body.onGround()) {
            body.setOnGround(true);
            path = body.getNavigation().createPath(BlockPos.containing(to), 1);
            node = path != null && path.getNodeCount() > 1 ? 1 : 0;
        }
        if (path == null || node >= path.getNodeCount()) {
            stuck++;
            face(victim.getEyePosition(), false);
            pose(false, false, 0);
            return;
        }
        BlockPos next = path.getNode(node).asBlockPos();
        Vec3 flat = new Vec3(next.getX() + 0.5 - body.getX(), 0, next.getZ() + 0.5 - body.getZ());
        double left = flat.length();
        if (left < 0.35 && Math.abs(next.getY() - body.getY()) < 1.2) {
            node++;
            stuck = 0;
        } else {
            stuck++;
        }
        double speed = sprint ? SPRINT : WALK;
        wish = left <= speed ? flat : flat.scale(speed / left);
        jump = next.getY() > body.getY() + 0.6 && left < 1.3 || sprint && random.nextDouble() < habits.hops / 2;
        if (left > 0.1) face(body.getEyePosition().add(flat.x, 0, flat.z), false);
        if (state != State.LEAVE && distance() < 9) head(victim.getEyePosition());
        pose(false, sprint, 0);
    }

    /** False when that step would end in lava or a deep fall. */
    private boolean safe(Vec3 by) {
        if (!body.onGround()) return true;
        BlockPos.MutableBlockPos p = BlockPos.containing(body.position().add(by.normalize().scale(0.5))).mutable();
        for (int i = 0; i < 4; i++, p.move(0, -1, 0)) {
            if (level.getFluidState(p).is(FluidTags.LAVA)) return false;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getFluidState(p).isEmpty()) return true;
        }
        return false;
    }

    /** Gravity, jumping, steps and walls, as for a player, but without touching anything in the world. */
    private void move() {
        if (state == State.ARRIVE && replayLeft > 0) return;
        boolean ground = body.onGround();
        boolean swimming = level.getFluidState(body.blockPosition()).is(FluidTags.WATER);
        if (swimming) fall = 0.08;
        else if (ground && jump) fall = 0.42;
        else fall = ground ? -0.08 : (fall - 0.08) * 0.98;
        AABB box = body.getBoundingBox();
        Vec3 want = new Vec3(wish.x, fall, wish.z);
        Vec3 got = Entity.collideBoundingBox(body, want, box, level, List.of());
        boolean wall = Math.abs(got.x - want.x) > 1e-5 || Math.abs(got.z - want.z) > 1e-5;
        if (wall && ground && fall < 0) {
            // Slabs, stairs and paths are walked up; a full block is jumped.
            Vec3 up = Entity.collideBoundingBox(body, new Vec3(0, 0.6, 0), box, level, List.of());
            Vec3 over = Entity.collideBoundingBox(body, new Vec3(wish.x, 0, wish.z), box.move(up), level, List.of());
            if (over.horizontalDistanceSqr() > got.horizontalDistanceSqr() + 1e-6) {
                Vec3 down = Entity.collideBoundingBox(body, new Vec3(0, -up.y - 0.08, 0), box.move(up.add(over)), level, List.of());
                got = up.add(over).add(down);
            }
        }
        body.setOnGround(fall < 0 && got.y > fall + 1e-6);
        if (got.y != fall && fall > 0) fall = 0;
        walkedTo(body.position().add(got), body.onGround());
    }

    private void walkedTo(Vec3 to, boolean grounded) {
        walked += to.subtract(body.position()).horizontalDistance();
        body.setPos(to);
        body.setOnGround(grounded);
        if (!grounded || walked < (sprinting ? 2.2 : 1.7)) return;
        walked = 0;
        // Later on, its steps make no sound.
        if (sneaking || state != State.ATTACK && wrong() > 0.6) return;
        BlockState under = level.getBlockState(BlockPos.containing(to.x, to.y - 0.2, to.z));
        if (!under.isAir()) sound(under.getSoundType().getStepSound(), under.getSoundType().getVolume() * 0.15F, under.getSoundType().getPitch());
    }

    private void face(Vec3 at, boolean instantly) {
        Vec3 to = at.subtract(body.getEyePosition());
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90;
        body.setYRot(instantly ? yaw : Mth.approachDegrees(body.getYRot(), yaw, 18));
        head(at);
    }

    private void head(Vec3 at) {
        Vec3 to = at.subtract(body.getEyePosition());
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90;
        body.setYHeadRot(Mth.approachDegrees(body.getYHeadRot(), yaw, 25));
        body.setXRot(Mth.approachDegrees(body.getXRot(), (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG), 25));
    }

    private void pose(boolean sneak, boolean sprint, int use) {
        if (sneak == sneaking && sprint == sprinting && use == using) return;
        sneaking = sneak;
        sprinting = sprint;
        using = use;
        byte flags = (byte) ((sneak ? 2 : 0) | (sprint ? 8 : 0));
        send(new ClientboundSetEntityDataPacket(body.getId(), List.of(
                new SynchedEntityData.DataValue<>(0, EntityDataSerializers.BYTE, flags),
                new SynchedEntityData.DataValue<>(6, EntityDataSerializers.POSE, sneak ? Pose.CROUCHING : Pose.STANDING),
                new SynchedEntityData.DataValue<>(8, EntityDataSerializers.BYTE, (byte) use))));
    }

    private void hold(ItemStack stack) {
        if (stack == held || ItemStack.matches(stack, held)) return;
        held = stack;
        send(new ClientboundSetEquipmentPacket(body.getId(), List.of(Pair.of(EquipmentSlot.MAINHAND, stack.copy()))));
    }

    private void swing() {
        send(new ClientboundAnimatePacket(body, 0));
    }

    private void sync() {
        send(new ClientboundTeleportEntityPacket(body));
        send(new ClientboundRotateHeadPacket(body, (byte) Mth.floor(body.getYHeadRot() * 256 / 360)));
    }

    // ---- digging: cracks and sounds for this player only. The block never breaks. ----

    private BlockPos inFront(float yaw, float pitch) {
        Vec3 eye = body.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(Vec3.directionFromRotation(pitch, yaw).scale(4)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, victim));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getBlockPos();
    }

    private void dig() {
        BlockPos at = inFront(body.getYHeadRot(), body.getXRot());
        if (at == null) return;
        if (!at.equals(digging)) {
            stopDigging();
            digging = at;
        }
        dug++;
        send(new ClientboundBlockDestructionPacket(body.getId(), at, Math.min(9, dug / 2)));
        SoundType s = level.getBlockState(at).getSoundType();
        sound(s.getHitSound(), (s.getVolume() + 1) / 8, s.getPitch() * 0.5F);
    }

    private void stopDigging() {
        if (digging != null) send(new ClientboundBlockDestructionPacket(body.getId(), digging, -1));
        digging = null;
        dug = 0;
    }

    // ---- helpers ----

    double distance() {
        return body.position().distanceTo(victim.position());
    }

    private boolean seen() {
        return NotYourFriend.canSee(victim, body.position());
    }

    private boolean clear() {
        return level.clip(new ClipContext(body.getEyePosition(), victim.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, victim))
                .getType() == HitResult.Type.MISS;
    }

    private void heartbeat() {
        send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.WARDEN_HEARTBEAT), SoundSource.PLAYERS, victim.getX(),
                victim.getY(), victim.getZ(), 1, 1, random.nextLong()));
    }

    private void sound(SoundEvent sound, float volume, float pitch) {
        send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.PLAYERS, body.getX(), body.getY(), body.getZ(),
                volume, pitch, random.nextLong()));
    }

    private void send(Packet<?> packet) {
        victim.connection.send(packet);
    }
}
