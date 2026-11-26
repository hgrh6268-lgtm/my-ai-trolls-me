package cn.mcai.item;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 遗忘之刃的失神效果：目标停住、低头、原地转圈，且打不出伤害。
 *
 * <p>对生物：临时打开 {@code NoAI}（既不移动也不攻击），每 tick 手动把朝向转一圈。
 * 对玩家：{@code NoAI} 不存在，所以每 tick 把位置拉回原点并用
 * {@code connection.teleport} 强制视角低头旋转，等于把人钉在原地。</p>
 *
 * <p>“无法攻击”还有一道保险：{@code ServerLivingEntityEvents.ALLOW_DAMAGE} 里
 * 直接取消失神者造成的伤害，所以即使玩家用弩、用弓也打不出伤害。</p>
 */
public final class ForgetStun {
    /** 持续时间：3 秒。 */
    public static final int DURATION_TICKS = 60;
    /** 低头角度。 */
    private static final float PITCH = 55.0F;
    /** 每 tick 转多少度：60 tick 正好 4 圈多一点。 */
    private static final float SPIN_PER_TICK = 26.0F;

    private static final Map<UUID, Stun> ACTIVE = new LinkedHashMap<>();

    private ForgetStun() {
    }

    private record Stun(UUID id, long startTick, long endTick,
                        double x, double y, double z,
                        float yaw, boolean previousNoAi) {
    }

    /** 让目标失神；重复命中会刷新计时。 */
    public static void apply(LivingEntity victim) {
        if (victim == null || victim.level().isClientSide()) {
            return;
        }
        MinecraftServer server = victim.level().getServer();
        if (server == null) {
            return;
        }
        long now = server.getTickCount();
        Stun existing = ACTIVE.get(victim.getUUID());
        float baseYaw = existing == null ? victim.getYRot() : existing.yaw();
        double x = existing == null ? victim.getX() : existing.x();
        double y = existing == null ? victim.getY() : existing.y();
        double z = existing == null ? victim.getZ() : existing.z();
        boolean previousNoAi = existing != null
                ? existing.previousNoAi()
                : victim instanceof Mob mob && mob.isNoAi();

        if (existing == null && victim instanceof Mob mob) {
            mob.setNoAi(true);
        }
        ACTIVE.put(victim.getUUID(), new Stun(victim.getUUID(), now, now + DURATION_TICKS,
                x, y, z, baseYaw, previousNoAi));

        if (victim instanceof ServerPlayer player) {
            player.setDeltaMovement(0.0, 0.0, 0.0);
            player.fallDistance = 0.0F;
        } else {
            victim.setDeltaMovement(0.0, Math.min(0.0, victim.getDeltaMovement().y), 0.0);
        }
        victim.hurtMarked = true;
    }

    public static boolean isStunned(Entity entity) {
        return entity != null && ACTIVE.containsKey(entity.getUUID());
    }

    /** 每个服务端 tick 调用一次：维持姿态，到期恢复。 */
    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        Iterator<Stun> iterator = ACTIVE.values().iterator();
        while (iterator.hasNext()) {
            Stun stun = iterator.next();
            Entity entity = find(server, stun.id());
            if (entity == null || !entity.isAlive()) {
                iterator.remove();
                continue;
            }
            if (now >= stun.endTick()) {
                iterator.remove();
                restore(entity, stun);
                continue;
            }
            float spin = (now - stun.startTick()) * SPIN_PER_TICK;
            float yaw = stun.yaw() + spin;

            if (entity instanceof ServerPlayer player) {
                player.setDeltaMovement(0.0, 0.0, 0.0);
                player.fallDistance = 0.0F;
                player.connection.teleport(stun.x(), stun.y(), stun.z(), yaw, PITCH);
            } else {
                entity.setPos(stun.x(), stun.y(), stun.z());
                entity.setDeltaMovement(0.0, Math.min(0.0, entity.getDeltaMovement().y), 0.0);
                entity.yRotO = entity.getYRot();
                entity.setYRot(yaw);
                entity.xRotO = entity.getXRot();
                entity.setXRot(PITCH);
                entity.hurtMarked = true;
            }
        }
    }

    private static void restore(Entity entity, Stun stun) {
        if (entity instanceof ServerPlayer player) {
            player.setDeltaMovement(0.0, 0.0, 0.0);
            player.connection.teleport(stun.x(), stun.y(), stun.z(), stun.yaw(), 0.0F);
            return;
        }
        entity.setXRot(0.0F);
        entity.setYRot(stun.yaw());
        if (entity instanceof Mob mob && !stun.previousNoAi()) {
            mob.setNoAi(false);
        }
    }

    private static Entity find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    /** 服务端关闭时清空，下次进世界不会带着旧状态。 */
    public static void reset() {
        ACTIVE.clear();
    }
}
