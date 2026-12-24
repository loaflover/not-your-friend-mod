package io.github.loaflover.notyourfriend;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Something that looks like a friend, shown to one player only. It is made of packets: nothing is ever added to the
 * world, so it cannot open, break, pick up or drop anything, and nothing is left behind if the server stops.
 */
final class Fake {
    enum State { REPLAY, STALK, ATTACK, DYING }

    private static final double WALK = 0.216;
    private static final double SPRINT = 0.28;
    private static final int LONGEST = 20 * 180;

    final ServerPlayer victim;
    final UUID friend;
    final UUID uuid;
    /** Never added to the world. Holds the position, finds paths, and is named in the death message. */
    final Zombie body;
    private final ServerLevel level;
    private final Trail trail;
    private final Config config;
    private final RandomSource random;
    private long step;
    private int replayLeft;
    State state = State.REPLAY;
    private double health;
    private int age;
    private int stateTicks;
    private int patience;
    private int cooldown;
    private int stuck;
    private Path path;
    private int node;
    private double walked;
    private boolean sneaking;
    private boolean sprinting;
    private int greeting;
    private int nextVoice;

    Fake(ServerPlayer victim, ServerPlayer friend, Trail trail, long step, Vec3 at, Config config) {
        this.victim = victim;
        this.friend = friend.getUUID();
        this.trail = trail;
        this.step = step;
        this.config = config;
        this.level = (ServerLevel) victim.level();
        this.random = RandomSource.create();
        this.health = config.health;
        this.patience = 20 * (12 + random.nextInt(30));
        this.replayLeft = step < 0 ? 0 : 20 * 25 / Trail.EVERY;
        this.nextVoice = 40 + random.nextInt(100);
        // Not the friend's own id, which the client may already be using, but always the same one for the same friend.
        this.uuid = UUID.nameUUIDFromBytes(("not_your_friend:" + friend.getUUID()).getBytes(StandardCharsets.UTF_8));
        body = new Zombie(level);
        body.setUUID(uuid);
        body.setCustomName(Component.literal(friend.getGameProfile().getName()));
        body.setPos(at);
        body.setOnGround(true);
        face(victim.getEyePosition(), true);

        GameProfile profile = new GameProfile(uuid, friend.getGameProfile().getName());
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
        send(new ClientboundSetEquipmentPacket(body.getId(), gear));
        sync();
    }

    /** Returns false when it is over. */
    boolean tick() {
        age++;
        stateTicks++;
        if (state == State.DYING) return stateTicks < 20;
        if (age > LONGEST || !victim.isAlive() || victim.level() != level || victim.hasDisconnected()) return false;
        double distance = distance();
        if (distance > 64 || !NotYourFriend.alone(victim, friend)) return false;
        if (cooldown > 0) cooldown--;
        switch (state) {
            case REPLAY -> replay(distance);
            case STALK -> stalk(distance);
            case ATTACK -> attack(distance);
            default -> {
            }
        }
        if (--nextVoice <= 0) {
            nextVoice = 200 + random.nextInt(300);
            if (state != State.ATTACK) VoiceBox.speak(this);
        }
        if (age % 2 == 0) sync();
        // Nowhere to go: give up, but never while being watched.
        return stuck < 200 || seen();
    }

    /** Walks exactly as the friend did when they were really here. */
    private void replay(double distance) {
        if (age % Trail.EVERY != 0) return;
        Trail.Step s = replayLeft-- > 0 ? trail.get(step++) : null;
        if (s == null || s.dimension() != level.dimension() || s.pos().distanceTo(body.position()) > 3 || distance < 7) {
            enter(State.STALK);
            return;
        }
        moveTo(s.pos(), s.grounded());
        body.setYRot(s.yaw());
        body.setYHeadRot(s.yaw());
        body.setXRot(s.pitch());
        pose(s.sneaking(), s.sprinting());
        if (s.swinging()) send(new ClientboundAnimatePacket(body, 0));
    }

    /** Comes closer, stops a few blocks away and behaves almost normally. */
    private void stalk(double distance) {
        if (distance > 5) {
            follow(distance > 14 ? SPRINT : WALK);
        } else {
            stuck = 0;
            path = null;
            face(victim.getEyePosition(), false);
            // The usual crouching hello.
            if (greeting == 0 && random.nextInt(80) == 0) greeting = 24;
        }
        if (greeting > 0) {
            greeting--;
            pose(greeting / 4 % 2 == 1, false);
        }
        if (stateTicks > patience && config.damage > 0 && distance < 12) enter(State.ATTACK);
        else if (stateTicks > patience * 2 && !seen()) stuck = 200;
    }

    private void attack(double distance) {
        if (stateTicks < 15) {
            // A moment to notice that something is wrong.
            face(victim.getEyePosition(), false);
            pose(false, false);
            return;
        }
        if (distance > 2.2) follow(SPRINT);
        else face(victim.getEyePosition(), false);
        if (distance < 2.8 && cooldown == 0 && clear(body.getEyePosition(), victim.getEyePosition())) {
            cooldown = 14;
            send(new ClientboundAnimatePacket(body, 0));
            float amount = (float) config.damage;
            if (!config.canKill && victim.getHealth() - amount < 2) {
                stuck = 200;
                health = 0;
                enter(State.DYING);
                stateTicks = 20;
                return;
            }
            victim.hurt(level.damageSources().mobAttack(body), amount);
        }
        if (stateTicks > 20 * 40 && !seen()) stuck = 200;
    }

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
        Vec3 away = body.position().subtract(victim.position()).multiply(1, 0, 1).normalize().scale(0.6);
        Vec3 to = body.position().add(away);
        if (level.noCollision(body, body.getBoundingBox().move(away))) moveTo(to, true);
        if (state != State.ATTACK && config.damage > 0) {
            enter(State.ATTACK);
            stateTicks = 10;
        }
    }

    void remove() {
        VoiceBox.stop(this);
        if (victim.hasDisconnected()) return;
        send(new ClientboundRemoveEntitiesPacket(body.getId()));
        send(new ClientboundPlayerInfoRemovePacket(List.of(uuid)));
    }

    // ---- moving ----

    private void enter(State next) {
        state = next;
        stateTicks = 0;
        path = null;
    }

    private void follow(double speed) {
        if (path == null || path.isDone() || node >= path.getNodeCount() || age % 20 == 0) {
            body.setOnGround(true);
            path = body.getNavigation().createPath(victim.blockPosition(), 1);
            node = 1;
        }
        if (path == null || node >= path.getNodeCount()) {
            stuck++;
            face(victim.getEyePosition(), false);
            pose(sneaking, false);
            return;
        }
        BlockPos next = path.getNode(node).asBlockPos();
        Vec3 target = new Vec3(next.getX() + 0.5, WalkNodeEvaluator.getFloorLevel(level, next), next.getZ() + 0.5);
        Vec3 flat = target.subtract(body.position()).multiply(1, 0, 1);
        double left = flat.length();
        double rise = target.y - body.getY();
        double y = body.getY() + Mth.clamp(rise, -0.5, 0.34);
        if (left <= speed) {
            moveTo(new Vec3(target.x, y, target.z), Math.abs(rise) < 0.4);
            if (Math.abs(rise) < 0.5) node++;
        } else {
            Vec3 move = flat.scale(speed / left);
            // Rise before moving on, as a jump would, so it does not cut through the edge of the block.
            double slow = rise > 0.6 ? 0.3 : 1;
            moveTo(new Vec3(body.getX() + move.x * slow, y, body.getZ() + move.z * slow), Math.abs(rise) < 0.4);
        }
        face(body.getEyePosition().add(flat.x, 0, flat.z), false);
        if (distance() < 9) head(victim.getEyePosition());
        pose(false, speed > WALK);
        stuck = 0;
    }

    private void moveTo(Vec3 to, boolean grounded) {
        walked += to.subtract(body.position()).horizontalDistance();
        body.setPos(to);
        body.setOnGround(grounded);
        if (grounded && walked > (sprinting ? 2.2 : 1.7)) {
            walked = 0;
            if (sneaking) return;
            BlockState ground = level.getBlockState(BlockPos.containing(to.x, to.y - 0.2, to.z));
            if (!ground.isAir()) sound(ground.getSoundType().getStepSound(), ground.getSoundType().getVolume() * 0.15F, ground.getSoundType().getPitch());
        }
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
        body.setXRot((float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG));
    }

    private void pose(boolean sneak, boolean sprint) {
        if (sneak == sneaking && sprint == sprinting) return;
        sneaking = sneak;
        sprinting = sprint;
        byte flags = (byte) ((sneak ? 2 : 0) | (sprint ? 8 : 0));
        send(new ClientboundSetEntityDataPacket(body.getId(), List.of(
                new SynchedEntityData.DataValue<>(0, EntityDataSerializers.BYTE, flags),
                new SynchedEntityData.DataValue<>(6, EntityDataSerializers.POSE, sneak ? Pose.CROUCHING : Pose.STANDING))));
    }

    private void sync() {
        send(new ClientboundTeleportEntityPacket(body));
        send(new ClientboundRotateHeadPacket(body, (byte) Mth.floor(body.getYHeadRot() * 256 / 360)));
    }

    // ---- helpers ----

    double distance() {
        return body.position().distanceTo(victim.position());
    }

    private boolean seen() {
        return NotYourFriend.canSee(victim, body.position());
    }

    private boolean clear(Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, victim)).getType() == HitResult.Type.MISS;
    }

    private void sound(SoundEvent sound, float volume, float pitch) {
        send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), SoundSource.PLAYERS, body.getX(), body.getY(), body.getZ(),
                volume, pitch, random.nextLong()));
    }

    private void send(Packet<?> packet) {
        victim.connection.send(packet);
    }
}
