package cn.mcai.action;

import cn.mcai.platform.McAiPlatform;
import cn.mcai.network.ControlEffectPayload;
import com.google.gson.JsonElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Server-thread-only game effects with strict, data-driven parameter validation. */
public final class GameActionExecutor {
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai/actions");
    private static final Random RANDOM = new Random();
    private static final int TICKS_PER_SECOND = 20;
    /** 玩家死亡/重连期间找不到在线对象时，还原记录最多保留这么久。 */
    private static final long OFFLINE_GRACE_NANOS = TimeUnit.MINUTES.toNanos(10);

    private static final Set<Block> UNSAFE_BLOCKS = Set.of(
            Blocks.CACTUS, Blocks.MAGMA_BLOCK, Blocks.FIRE, Blocks.SOUL_FIRE,
            Blocks.POWDER_SNOW, Blocks.WITHER_ROSE, Blocks.SWEET_BERRY_BUSH,
            Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.POINTED_DRIPSTONE
    );

    private static final Map<AttributeKey, AttributeRestore> ATTRIBUTE_RESTORES = new HashMap<>();
    private static final Map<PlayerKey, ControlRestore> CONTROL_RESTORES = new HashMap<>();

    private GameActionExecutor() {
    }

    /**
     * Executes immediately on the server thread, or schedules the whole action
     * when called from another thread. No input is ever passed to a command parser.
     */
    public static void execute(MinecraftServer server, ActionDefinition action, List<ServerPlayer> targets) {
        if (server == null) {
            LOGGER.warn("Ignoring action {} because server is null", action == null ? "null" : action.id());
            return;
        }
        List<ServerPlayer> targetCopy = targets == null ? List.of() : new ArrayList<>(targets);
        if (!server.isSameThread()) {
            server.execute(() -> execute(server, action, targetCopy));
            return;
        }
        if (action == null) {
            LOGGER.warn("Ignoring null action");
            return;
        }

        try {
            if (!action.enabled()) {
                throw new IllegalArgumentException("Action is disabled");
            }
            ActionParameterValidator.validate(action);
            executeValidated(server, action, onlinePlayers(targetCopy));
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Rejected action {}: {}", action.id(), exception.getMessage());
        } catch (RuntimeException exception) {
            LOGGER.error("Action {} failed safely", action.id(), exception);
        }
    }

    /**
     * 玩家死亡/退出时调用：把他身上所有未到期的属性改写立刻还原。
     *
     * <p>死亡后服务端会换一个新的 {@code ServerPlayer} 对象，旧记录里握着的那个
     * 已经作废；这里按 UUID 找到当下这个对象来写回，避免“变小跟着进下一命”。
     * 控制效果（反向操作）是客户端状态，重连后本来就失效，顺手也撤掉。</p>
     */
    public static void clearPlayerEffects(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUUID();
        for (Iterator<Map.Entry<AttributeKey, AttributeRestore>> iterator =
                     ATTRIBUTE_RESTORES.entrySet().iterator(); iterator.hasNext(); ) {
            Map.Entry<AttributeKey, AttributeRestore> entry = iterator.next();
            if (!entry.getKey().playerId().equals(id)) {
                continue;
            }
            AttributeRestore restore = entry.getValue();
            restoreAttribute(player, restore.attributeId, restore.originalBaseValue);
            iterator.remove();
        }
        CONTROL_RESTORES.keySet().removeIf(key -> key.playerId().equals(id));
    }

    /** Called by the mod's main/server-tick hook once per server tick. */
    public static void tick(MinecraftServer server) {
        long now = System.nanoTime();
        tickAttributes(now);
        tickControls(now);
        tickMounts(server);
        tickParticles(server);
        tickBossBars(server);
        tickSpawned(server);
    }

    private static void executeValidated(MinecraftServer server, ActionDefinition action, List<ServerPlayer> players) {
        Map<String, JsonElement> parameters = action.parameters();
        switch (action.executor()) {
            case GIVE -> {
                Item item = item(string(parameters, "item"));
                int count = integer(parameters, "count");
                int maximumStackSize = new ItemStack(item).getMaxStackSize();
                if (count > maximumStackSize) {
                    throw new IllegalArgumentException("count exceeds this item's maximum stack size of " + maximumStackSize);
                }
                for (ServerPlayer player : players) {
                    give(player, item, count);
                }
            }
            case EFFECT -> {
                Holder<MobEffect> effect = effect(string(parameters, "effect"));
                int duration = integer(parameters, "durationSeconds") * TICKS_PER_SECOND;
                int amplifier = integer(parameters, "amplifier");
                for (ServerPlayer player : players) {
                    player.addEffect(new MobEffectInstance(effect, duration, amplifier));
                    announceDuration(player, string(parameters, "effect").replace("minecraft:", "")
                            + " 状态", integer(parameters, "durationSeconds"));
                }
            }
            case DROP_EQUIPMENT -> {
                String mode = string(parameters, "mode");
                for (ServerPlayer player : players) {
                    dropEquipment(player, mode);
                }
            }
            case SCATTER_INVENTORY -> {
                int count = integer(parameters, "count");
                for (ServerPlayer player : players) {
                    scatterInventory(player, count);
                }
            }
            case SHUFFLE_INVENTORY -> {
                for (ServerPlayer player : players) {
                    shuffleInventory(player);
                }
            }
            case TELEPORT -> teleport(players, string(parameters, "mode"));
            case SUMMON -> {
                EntityType<?> type = entity(string(parameters, "entity"));
                int count = integer(parameters, "count");
                int radius = integer(parameters, "radius");
                int lifetime = spawnedLifetime(action.alignment(), type);
                for (ServerPlayer player : players) {
                    summon(player, type, count, radius, lifetime);
                }
            }
            case XP -> {
                int levels = integer(parameters, "levels");
                for (ServerPlayer player : players) {
                    player.setExperienceLevels(Math.max(0, player.experienceLevel + levels));
                }
            }
            case HEAL -> {
                float amount = number(parameters, "amount").floatValue();
                for (ServerPlayer player : players) {
                    player.heal(amount);
                }
            }
            case FEED -> {
                int amount = integer(parameters, "amount");
                for (ServerPlayer player : players) {
                    player.getFoodData().setFoodLevel(Math.min(20, player.getFoodData().getFoodLevel() + amount));
                }
            }
            case REPAIR -> {
                int amount = integer(parameters, "amount");
                for (ServerPlayer player : players) {
                    repair(player, amount);
                }
            }
            case SOUND -> {
                SoundEvent sound = sound(string(parameters, "sound"));
                for (ServerPlayer player : players) {
                    player.playNotifySound(sound, SoundSource.PLAYERS, 1.0F, 1.0F);
                }
            }
            case ANNOUNCE -> server.getPlayerList().broadcastSystemMessage(
                    Component.literal(string(parameters, "text")), false);
            case WEATHER -> weather(server, string(parameters, "weather"), integer(parameters, "durationSeconds"));
            case TIME -> time(server, string(parameters, "time"));
            case ATTRIBUTE -> {
                ResourceLocation attribute = location(string(parameters, "attribute"));
                double value = number(parameters, "value").doubleValue();
                int duration = integer(parameters, "durationSeconds");
                for (ServerPlayer player : players) {
                    applyAttribute(server, player, attribute, value, duration);
                    announceDuration(player, "属性临时改写", duration);
                }
            }
            case CONTROLS -> {
                int duration = integer(parameters, "durationSeconds");
                for (ServerPlayer player : players) {
                    applyControls(server, player, duration);
                    announceDuration(player, "反向操作", duration);
                }
            }
            case VELOCITY -> {
                double vertical = number(parameters, "vertical").doubleValue();
                double horizontal = number(parameters, "horizontal").doubleValue();
                for (ServerPlayer player : players) {
                    velocity(player, vertical, horizontal);
                }
            }
            case FIREWORK -> {
                int count = integer(parameters, "count");
                for (ServerPlayer player : players) {
                    fireworks(player, count);
                }
            }
            case TITLE -> {
                String title = string(parameters, "text");
                String subtitle = string(parameters, "subtitle");
                int stay = integer(parameters, "seconds") * TICKS_PER_SECOND;
                for (ServerPlayer player : players) {
                    player.connection.send(new ClientboundSetTitlesAnimationPacket(10, stay, 20));
                    if (!subtitle.isBlank()) {
                        player.connection.send(new ClientboundSetSubtitleTextPacket(
                                Component.literal(subtitle)));
                    }
                    player.connection.send(new ClientboundSetTitleTextPacket(
                            Component.literal(title)));
                }
            }
            case HURT -> {
                double requested = number(parameters, "amount").doubleValue();
                for (ServerPlayer player : players) {
                    // 永远留 2 点血，保证只是疼一下，不会直接致死
                    float safe = (float) Math.min(requested,
                            Math.max(0.0, player.getHealth() - 2.0F));
                    if (safe <= 0.0F) {
                        continue;
                    }
                    player.hurt(server.overworld().damageSources().magic(), safe);
                }
            }
            case KILL -> {
                for (ServerPlayer player : players) {
                    if (player.isAlive()) {
                        player.kill();
                    }
                }
            }
            case TELEPORT_RANDOM -> {
                int radius = integer(parameters, "radius");
                for (ServerPlayer player : players) {
                    teleportNearby(player, radius);
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING,
                            5 * TICKS_PER_SECOND, 0));
                }
            }
            case MOUNT -> {
                EntityType<?> type = entity(string(parameters, "entity"));
                int seconds = integer(parameters, "seconds");
                for (ServerPlayer player : players) {
                    mountFor(server, player, type, seconds);
                    announceDuration(player, "坐骑（潜行下马）", seconds);
                }
            }
            case PARTICLE -> {
                String type = string(parameters, "type");
                int seconds = integer(parameters, "seconds");
                for (ServerPlayer player : players) {
                    startParticles(player, type, seconds);
                    announceDuration(player, type + " 粒子", seconds);
                }
            }
            case DROP_ITEMS -> {
                Item item = item(string(parameters, "item"));
                int count = integer(parameters, "count");
                for (ServerPlayer player : players) {
                    dropItems(player, item, count);
                }
            }
            case SUMMON_PET -> {
                EntityType<?> type = entity(string(parameters, "entity"));
                int count = integer(parameters, "count");
                for (ServerPlayer player : players) {
                    summonPets(player, type, count);
                }
            }
            case TRANSFORM_ITEM -> {
                transformItems(players, item(string(parameters, "from")),
                        item(string(parameters, "to")), integer(parameters, "count"));
            }
            case BOSSBAR -> {
                String text = string(parameters, "text");
                int seconds = integer(parameters, "seconds");
                for (ServerPlayer player : players) {
                    showBossBar(server, player, text, seconds);
                    announceDuration(player, "横幅", seconds);
                }
            }
            case RANDOM_EFFECT -> {
                int seconds = integer(parameters, "seconds");
                for (ServerPlayer player : players) {
                    applyRandomEffect(player, seconds);
                    announceDuration(player, "随机状态", seconds);
                }
            }
        }
    }

    // ------------------------------------------------------------ 坐骑 / 粒子 / 杂项

    /** 一只坐骑的驾驶状态：由玩家 WASD 直接驱动，NoAI 生物不会自己乱跑。 */
    private record MountState(UUID rider, long createdAt, long expiresAt, boolean flying, double baseY) {
    }

    private static final Map<UUID, MountState> MOUNTS = new LinkedHashMap<>();
    /**
     * 需要到点清理的召唤物：只有临时生物进这张表。
     *
     * <p>永久生物（友善召唤物、已驯服宠物）根本不进来——模组不会记它们、不会数它们、
     * 更不会删它们，玩家养多久都行。</p>
     */
    private static final Map<UUID, Long> SPAWNED = new LinkedHashMap<>();
    /** 同时存在的临时召唤物上限，超出时淘汰最早的一只，避免刷屏。 */
    private static final int MAX_SPAWNED = 32;
    private static final Map<UUID, ParticleCloud> CLOUDS = new LinkedHashMap<>();
    private static final Map<UUID, BossEntry> BARS = new LinkedHashMap<>();

    private static final class ParticleCloud {
        private final UUID player;
        private final String type;
        private final long expiresAt;
        private int age;

        private ParticleCloud(UUID player, String type, long expiresAt) {
            this.player = player;
            this.type = type;
            this.expiresAt = expiresAt;
        }
    }

    private record BossEntry(ServerBossEvent event, long expiresAt) {
    }

    private static void mountFor(MinecraftServer server, ServerPlayer player, EntityType<?> type,
                                 int seconds) {
        if (player.getVehicle() != null) {
            // 已经在骑东西了，不叠加第二只坐骑
            return;
        }
        ServerLevel level = player.serverLevel();
        Entity entity = type.create(level);
        if (entity == null) {
            return;
        }
        boolean flying = entity instanceof WitherBoss;
        if (entity instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
            mob.setInvulnerable(true);
            mob.setTarget(null);
        }
        entity.setCustomName(Component.literal("界灵的坐骑"));
        entity.setCustomNameVisible(false);
        if (flying) {
            entity.setNoGravity(true);
        }
        double spawnY = player.getY() + (flying ? 1.4 : 0.0);
        entity.moveTo(player.getX(), spawnY, player.getZ(), player.getYRot(), 0.0F);
        if (!level.addFreshEntity(entity)) {
            entity.discard();
            return;
        }
        player.startRiding(entity, true);
        MOUNTS.put(entity.getUUID(), new MountState(player.getUUID(),
                System.nanoTime(), System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds),
                flying, spawnY));
    }

    /** 每 tick 把玩家的 WASD 翻译成坐骑位移；潜行下马，到时自动消失。 */
    private static void tickMounts(MinecraftServer server) {
        if (MOUNTS.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Map.Entry<UUID, MountState>> iterator = MOUNTS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, MountState> entry = iterator.next();
            MountState state = entry.getValue();
            Entity mount = findEntity(server, entry.getKey());
            ServerPlayer rider = server.getPlayerList().getPlayer(state.rider());
            // 刚召来的 3 秒内如果被传送/其他插件踢下马，自动重新上马一次，
            // 而不是立刻把坐骑删掉（裁决解冻时的位置校正是最常见的原因）。
            if (mount != null && rider != null && mount.isAlive()
                    && rider.getVehicle() != mount && !rider.isShiftKeyDown()
                    && now - state.createdAt() < TimeUnit.SECONDS.toNanos(3)) {
                rider.startRiding(mount, true);
            }
            if (mount == null || !mount.isAlive() || rider == null
                    || rider.getVehicle() != mount || now >= state.expiresAt()) {
                if (mount != null) {
                    if (rider != null && rider.getVehicle() == mount) {
                        rider.stopRiding();
                    }
                    mount.discard();
                }
                iterator.remove();
                continue;
            }
            // 没有 WASD 输入可用（服务端拿不到），所以坐骑朝着玩家视线方向持续漂移：
            // 转头就是转向，潜行就是下马。
            if (rider.isShiftKeyDown()) {
                rider.stopRiding();
                mount.discard();
                iterator.remove();
                continue;
            }
            Vec3 look = rider.getLookAngle();
            Vec3 flat = new Vec3(look.x, 0.0, look.z);
            if (flat.lengthSqr() < 1.0E-4) {
                flat = new Vec3(0.0, 0.0, 1.0);
            }
            flat = flat.normalize();
            double speed = state.flying() ? 0.55 : 0.32;
            double dx = flat.x * speed;
            double dz = flat.z * speed;
            double dy;
            if (state.flying()) {
                double bob = Math.sin((System.nanoTime() / 1_000_000_000.0) * 1.6) * 0.02;
                dy = (state.baseY() - mount.getY()) * 0.12 + bob;
            } else {
                dy = Math.min(0.0, mount.getDeltaMovement().y);
            }
            mount.setPos(mount.getX() + dx, mount.getY() + dy, mount.getZ() + dz);
            mount.setYRot(rider.getYRot());
            mount.setDeltaMovement(dx, dy, dz);
            mount.hurtMarked = true;
            mount.fallDistance = 0.0F;
        }
    }

    private static Entity findEntity(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    private static void startParticles(ServerPlayer player, String type, int seconds) {
        CLOUDS.put(player.getUUID(), new ParticleCloud(player.getUUID(), type,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)));
    }

    private static void tickParticles(MinecraftServer server) {
        if (CLOUDS.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Map.Entry<UUID, ParticleCloud>> iterator = CLOUDS.entrySet().iterator();
        while (iterator.hasNext()) {
            ParticleCloud cloud = iterator.next().getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(cloud.player);
            if (player == null || now >= cloud.expiresAt) {
                iterator.remove();
                continue;
            }
            cloud.age++;
            net.minecraft.core.particles.ParticleOptions options = particle(cloud.type);
            ServerLevel level = player.serverLevel();
            double radius = 1.15;
            for (int i = 0; i < 6; i++) {
                double angle = cloud.age * 0.22 + i * (Math.PI / 3.0);
                double x = player.getX() + Math.cos(angle) * radius;
                double z = player.getZ() + Math.sin(angle) * radius;
                double y = player.getY() + 0.15 + (cloud.age % 40) * 0.05;
                level.sendParticles(options, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }
    }

    private static void tickBossBars(MinecraftServer server) {
        if (BARS.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Map.Entry<UUID, BossEntry>> iterator = BARS.entrySet().iterator();
        while (iterator.hasNext()) {
            BossEntry entry = iterator.next().getValue();
            if (now >= entry.expiresAt()) {
                entry.event().removeAllPlayers();
                iterator.remove();
            }
        }
    }

    private static void showBossBar(MinecraftServer server, ServerPlayer player, String text,
                                    int seconds) {
        BossEntry previous = BARS.remove(player.getUUID());
        if (previous != null) {
            previous.event().removeAllPlayers();
        }
        ServerBossEvent event = new ServerBossEvent(Component.literal(text),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
        event.setProgress(1.0F);
        event.addPlayer(player);
        BARS.put(player.getUUID(), new BossEntry(event,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)));
    }

    private static void dropItems(ServerPlayer player, Item item, int count) {
        ServerLevel level = player.serverLevel();
        for (int index = 0; index < count; index++) {
            ItemEntity drop = new ItemEntity(level, player.getX(), player.getY() + 2.2,
                    player.getZ(), new ItemStack(item, 1));
            drop.setDeltaMovement((RANDOM.nextDouble() - 0.5) * 0.35,
                    0.18 + RANDOM.nextDouble() * 0.22,
                    (RANDOM.nextDouble() - 0.5) * 0.35);
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        }
    }

    private static void summonPets(ServerPlayer player, EntityType<?> type, int count) {
        ServerLevel level = player.serverLevel();
        for (int index = 0; index < count; index++) {
            Entity entity = type.create(level);
            if (entity == null) {
                continue;
            }
            if (entity instanceof TamableAnimal tameable) {
                tameable.setTame(true, true);
                tameable.setOwnerUUID(player.getUUID());
            }
            if (entity instanceof Mob mob) {
                mob.setPersistenceRequired();
            }
            SafePosition position = findSafePosition(level, player.position(), 4.0);
            double x = position == null ? player.getX() : position.x();
            double y = position == null ? player.getY() : position.y();
            double z = position == null ? player.getZ() : position.z();
            entity.moveTo(x, y, z, RANDOM.nextFloat() * 360.0F, 0.0F);
            if (!level.noCollision(entity) || !level.addFreshEntity(entity)) {
                entity.discard();
                continue;
            }
            trackSpawned(player.getServer(), entity, 0);
        }
    }

    /**
     * 登记一只 AI 生成的生物。
     *
     * <p>只登记“会到点消失”的临时召唤物：它们占着 {@link #MAX_SPAWNED} 的名额，
     * 到期或被挤掉都会 {@code discard()}。永久生物（{@code lifetimeSeconds <= 0}）
     * 直接跳过——不进表就不计数、不淘汰，不存在任何路径能把它删掉，
     * 玩家可以一直养着，跨存档重进也还在。</p>
     *
     * @param lifetimeSeconds 0 表示永久保留（友善召唤物），大于 0 则到点消失
     */
    private static void trackSpawned(MinecraftServer server, Entity entity, int lifetimeSeconds) {
        if (server == null || lifetimeSeconds <= 0) {
            return;
        }
        long expiresAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(lifetimeSeconds);
        SPAWNED.put(entity.getUUID(), expiresAt);
        while (SPAWNED.size() > MAX_SPAWNED) {
            // 表里只有临时生物，淘汰最早的一只；永久生物不在表里，永远不会被选中
            Iterator<Map.Entry<UUID, Long>> iterator = SPAWNED.entrySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            UUID victim = iterator.next().getKey();
            iterator.remove();
            Entity stale = findEntity(server, victim);
            if (stale != null) {
                stale.discard();
            }
        }
    }

    private static void tickSpawned(MinecraftServer server) {
        if (SPAWNED.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Map.Entry<UUID, Long>> iterator = SPAWNED.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Long> entry = iterator.next();
            Entity entity = findEntity(server, entry.getKey());
            if (entity == null || !entity.isAlive()) {
                iterator.remove();
                continue;
            }
            if (now >= entry.getValue()) {
                entity.discard();
                iterator.remove();
            }
        }
    }

    /** 只替换背包里已有的物品，最多 count 个；不凭空生成，也不翻倍。 */
    private static void transformItems(List<ServerPlayer> players, Item from, Item to, int count) {
        for (ServerPlayer player : players) {
            int remaining = count;
            for (NonNullList<ItemStack> container : List.of(player.getInventory().items,
                    player.getInventory().offhand)) {
                for (int index = 0; index < container.size() && remaining > 0; index++) {
                    ItemStack stack = container.get(index);
                    if (stack.isEmpty() || stack.getItem() != from) {
                        continue;
                    }
                    int take = Math.min(remaining, stack.getCount());
                    stack.shrink(take);
                    remaining -= take;
                    if (stack.isEmpty()) {
                        container.set(index, new ItemStack(to, take));
                    } else if (!player.getInventory().add(new ItemStack(to, take))) {
                        player.drop(new ItemStack(to, take), false);
                    }
                }
            }
        }
    }

    private static void applyRandomEffect(ServerPlayer player, int seconds) {
        List<String> pool = List.of(
                "minecraft:speed", "minecraft:jump_boost", "minecraft:regeneration",
                "minecraft:luck", "minecraft:glowing", "minecraft:haste",
                "minecraft:slowness", "minecraft:nausea", "minecraft:blindness",
                "minecraft:levitation", "minecraft:unluck");
        String id = pool.get(RANDOM.nextInt(pool.size()));
        player.addEffect(new MobEffectInstance(effect(id), seconds * TICKS_PER_SECOND, 0));
    }


    /** 在动作栏告诉玩家这个效果什么时候结束——有始有终，别让人以为是永久的。 */
    private static void announceDuration(ServerPlayer player, String label, int seconds) {
        player.displayClientMessage(Component.literal("✦ " + label + " · " + seconds + " 秒后结束"), true);
    }

    private static net.minecraft.core.particles.ParticleOptions particle(String type) {
        return switch (type) {
            case "end_rod" -> net.minecraft.core.particles.ParticleTypes.END_ROD;
            case "flame" -> net.minecraft.core.particles.ParticleTypes.FLAME;
            case "soul_fire_flame" -> net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME;
            case "heart" -> net.minecraft.core.particles.ParticleTypes.HEART;
            case "note" -> net.minecraft.core.particles.ParticleTypes.NOTE;
            case "portal" -> net.minecraft.core.particles.ParticleTypes.PORTAL;
            case "electric_spark" -> net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK;
            case "cherry_leaves" -> net.minecraft.core.particles.ParticleTypes.CHERRY_LEAVES;
            case "totem_of_undying" -> net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING;
            case "dragon_breath" -> net.minecraft.core.particles.ParticleTypes.DRAGON_BREATH;
            case "happy_villager" -> net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER;
            case "firework" -> net.minecraft.core.particles.ParticleTypes.FIREWORK;
            case "glow" -> net.minecraft.core.particles.ParticleTypes.GLOW;
            default -> net.minecraft.core.particles.ParticleTypes.WITCH;
        };
    }

    private static void give(ServerPlayer player, Item item, int count) {
        ItemStack remaining = new ItemStack(item, count);
        player.getInventory().add(remaining);
        if (!remaining.isEmpty()) {
            player.drop(remaining, false, false);
        }
        syncInventory(player);
    }

    private static void dropEquipment(ServerPlayer player, String mode) {
        List<InventorySlot> slots = switch (mode) {
            case "HANDS" -> hands(player.getInventory());
            case "ARMOR" -> armor(player.getInventory());
            case "ALL" -> equipment(player.getInventory());
            case "RANDOM" -> {
                List<InventorySlot> nonEmpty = equipment(player.getInventory()).stream()
                        .filter(slot -> !slot.get().isEmpty())
                        .toList();
                yield nonEmpty.isEmpty()
                        ? List.of()
                        : List.of(nonEmpty.get(RANDOM.nextInt(nonEmpty.size())));
            }
            default -> throw new IllegalArgumentException("Unknown DROP_EQUIPMENT mode: " + mode);
        };
        for (InventorySlot slot : slots) {
            dropSlot(player, slot, false);
        }
        syncInventory(player);
    }

    private static void scatterInventory(ServerPlayer player, int count) {
        Inventory inventory = player.getInventory();
        List<Integer> candidates = new ArrayList<>();
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            if (!inventory.items.get(slot).isEmpty()) {
                candidates.add(slot);
            }
        }
        java.util.Collections.shuffle(candidates, RANDOM);
        for (int index = 0; index < Math.min(count, candidates.size()); index++) {
            int slot = candidates.get(index);
            dropSlot(player, new InventorySlot(inventory.items, slot), true);
        }
        syncInventory(player);
    }

    private static void shuffleInventory(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        List<ItemStack> shuffled = new ArrayList<>(inventory.items);
        java.util.Collections.shuffle(shuffled, RANDOM);
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            inventory.items.set(slot, shuffled.get(slot));
        }
        syncInventory(player);
    }

    private static boolean dropSlot(ServerPlayer player, InventorySlot slot, boolean scatter) {
        ItemStack stack = slot.get();
        if (stack.isEmpty()) {
            return false;
        }
        ItemEntity dropped = player.drop(stack.copy(), scatter, false);
        if (dropped == null) {
            LOGGER.warn("Could not spawn recoverable drop for {}; keeping the original inventory slot", player.getScoreboardName());
            return false;
        }
        slot.set(ItemStack.EMPTY);
        return true;
    }

    private static List<InventorySlot> hands(Inventory inventory) {
        return List.of(
                new InventorySlot(inventory.items, inventory.selected),
                new InventorySlot(inventory.offhand, 0)
        );
    }

    private static List<InventorySlot> armor(Inventory inventory) {
        List<InventorySlot> slots = new ArrayList<>(inventory.armor.size());
        for (int slot = 0; slot < inventory.armor.size(); slot++) {
            slots.add(new InventorySlot(inventory.armor, slot));
        }
        return slots;
    }

    private static List<InventorySlot> equipment(Inventory inventory) {
        List<InventorySlot> slots = new ArrayList<>(hands(inventory));
        slots.addAll(armor(inventory));
        return slots;
    }

    private static void teleport(List<ServerPlayer> players, String mode) {
        if ("SWAP_PLAYERS".equals(mode)) {
            if (players.size() == 1) {
                teleportNearby(players.getFirst(), 32.0);
            } else if (players.size() >= 2) {
                List<ServerPlayer> shuffled = new ArrayList<>(players);
                java.util.Collections.shuffle(shuffled, RANDOM);
                swap(shuffled.get(0), shuffled.get(1));
            }
            return;
        }
        for (ServerPlayer player : players) {
            switch (mode) {
                case "HIGH" -> {
                    player.teleportTo(player.getX(), 1000.0, player.getZ());
                    finishVerticalTeleport(player, 60);
                }
                case "SMALL_SKY" -> {
                    player.teleportTo(player.getX(), player.getY() + 12.0, player.getZ());
                    finishVerticalTeleport(player, 30);
                }
                case "RANDOM_NEARBY" -> teleportNearby(player, 32.0);
                default -> throw new IllegalArgumentException("Unknown TELEPORT mode: " + mode);
            }
        }
    }

    private static void finishVerticalTeleport(ServerPlayer player, int slowFallingSeconds) {
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
        player.addEffect(new MobEffectInstance(
                MobEffects.SLOW_FALLING, slowFallingSeconds * TICKS_PER_SECOND, 0));
    }

    private static void teleportNearby(ServerPlayer player, double radius) {
        SafePosition position = findSafePosition(player.serverLevel(), player.position(), radius);
        if (position == null) {
            LOGGER.warn("No safe nearby surface found for {}; teleport cancelled", player.getScoreboardName());
            return;
        }
        player.teleportTo(position.x(), position.y(), position.z());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    private static void swap(ServerPlayer first, ServerPlayer second) {
        PlayerLocation firstLocation = PlayerLocation.of(first);
        PlayerLocation secondLocation = PlayerLocation.of(second);
        teleport(first, secondLocation);
        teleport(second, firstLocation);
    }

    private static void teleport(ServerPlayer player, PlayerLocation location) {
        player.teleportTo(location.level(), location.x(), location.y(), location.z(), player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    private static SafePosition findSafePosition(ServerLevel level, Vec3 origin, double radius) {
        for (int attempt = 0; attempt < 64; attempt++) {
            double angle = RANDOM.nextDouble() * (2.0 * Math.PI);
            double distance = Math.sqrt(RANDOM.nextDouble()) * radius;
            int x = (int) Math.floor(origin.x() + Math.cos(angle) * distance);
            int z = (int) Math.floor(origin.z() + Math.sin(angle) * distance);
            double safeX = x + 0.5;
            double safeZ = z + 0.5;
            if ((safeX - origin.x()) * (safeX - origin.x())
                    + (safeZ - origin.z()) * (safeZ - origin.z()) > radius * radius) {
                continue;
            }
            int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (surfaceY <= level.getMinBuildHeight() || surfaceY + 1 >= level.getMaxBuildHeight()) {
                continue;
            }

            BlockPos ground = new BlockPos(x, surfaceY - 1, z);
            BlockPos feet = ground.above();
            BlockPos head = feet.above();
            if (!level.getWorldBorder().isWithinBounds(feet)) {
                continue;
            }
            BlockState groundState = level.getBlockState(ground);
            if (UNSAFE_BLOCKS.contains(groundState.getBlock())
                    || !groundState.getFluidState().isEmpty()
                    || !groundState.isFaceSturdy(level, ground, Direction.UP)
                    || unsafeOccupancy(level, feet) || unsafeOccupancy(level, head)) {
                continue;
            }
            return new SafePosition(safeX, surfaceY, safeZ);
        }
        return null;
    }

    private static boolean unsafeOccupancy(ServerLevel level, BlockPos position) {
        BlockState state = level.getBlockState(position);
        return UNSAFE_BLOCKS.contains(state.getBlock())
                || !state.getFluidState().isEmpty()
                || !state.getCollisionShape(level, position).isEmpty();
    }

    /**
     * 召唤物的寿命：敌对的必须到点消失，友善的可以一直留着。
     *
     * <p>判定顺序：敌对生物任何倾向都给 60 秒；恶意召唤的非敌对生物给 120 秒
     * （防止以后出现"用无害生物刷屏"的坏指令）；其余善意/中立的无害生物永久保留。</p>
     */
    private static int spawnedLifetime(ActionDefinition.Alignment alignment, EntityType<?> type) {
        boolean hostile = type.getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
        if (hostile) {
            return 60;
        }
        return alignment == ActionDefinition.Alignment.BAD ? 120 : 0;
    }

    private static void summon(ServerPlayer player, EntityType<?> type, int count, int radius,
                               int lifetimeSeconds) {
        ServerLevel level = player.serverLevel();
        for (int index = 0; index < count; index++) {
            SafePosition position = findSafePosition(level, player.position(), radius);
            if (position == null) {
                LOGGER.warn("No safe summon position near {}; remaining entities skipped", player.getScoreboardName());
                return;
            }
            Entity entity = type.create(level);
            if (entity == null) {
                continue;
            }
            entity.moveTo(position.x(), position.y(), position.z(), RANDOM.nextFloat() * 360.0F, 0.0F);
            if (!level.noCollision(entity) || !level.addFreshEntity(entity)) {
                entity.discard();
                continue;
            }
            if (lifetimeSeconds <= 0 && entity instanceof Mob mob) {
                // 永久生物标记为不可清除：不会被原版的距离/玩家离开判定刷掉
                mob.setPersistenceRequired();
            }
            trackSpawned(player.getServer(), entity, lifetimeSeconds);
        }
    }

    private static void repair(ServerPlayer player, int amount) {
        for (InventorySlot slot : equipment(player.getInventory())) {
            ItemStack stack = slot.get();
            if (stack.isDamaged()) {
                stack.setDamageValue(Math.max(0, stack.getDamageValue() - amount));
            }
        }
        syncInventory(player);
    }

    private static void weather(MinecraftServer server, String weather, int durationSeconds) {
        ServerLevel overworld = server.overworld();
        int duration = durationSeconds * TICKS_PER_SECOND;
        switch (weather) {
            case "clear" -> overworld.setWeatherParameters(duration, 0, false, false);
            case "rain" -> overworld.setWeatherParameters(0, duration, true, false);
            case "thunder" -> overworld.setWeatherParameters(0, duration, true, true);
            default -> throw new IllegalArgumentException("Unknown weather: " + weather);
        }
    }

    private static void time(MinecraftServer server, String time) {
        long dayTime = switch (time) {
            case "sunrise" -> 23000L;
            case "noon" -> 6000L;
            case "midnight" -> 18000L;
            case "day" -> 1000L;
            case "dusk" -> 12500L;
            default -> throw new IllegalArgumentException("Unknown time: " + time);
        };
        server.overworld().setDayTime(dayTime);
    }

    private static void applyAttribute(MinecraftServer server, ServerPlayer player, ResourceLocation attributeId,
                                       double value, int durationSeconds) {
        Holder<Attribute> holder = attribute(attributeId);
        AttributeInstance instance = player.getAttribute(holder);
        if (instance == null) {
            LOGGER.warn("Player {} does not have attribute {}; action skipped for this player",
                    player.getScoreboardName(), attributeId);
            return;
        }

        AttributeKey key = new AttributeKey(server, player.getUUID(), attributeId);
        AttributeRestore previous = ATTRIBUTE_RESTORES.get(key);
        double originalBase = previous == null ? instance.getBaseValue() : previous.originalBaseValue;
        instance.setBaseValue(value);
        ATTRIBUTE_RESTORES.put(key, new AttributeRestore(
                server, player, attributeId, originalBase, deadline(durationSeconds)));
    }

    private static void tickAttributes(long now) {
        Iterator<AttributeRestore> iterator = ATTRIBUTE_RESTORES.values().iterator();
        while (iterator.hasNext()) {
            AttributeRestore restore = iterator.next();
            if (!restore.server.isSameThread()) {
                continue;
            }
            ServerPlayer current = restore.server.getPlayerList().getPlayer(restore.player.getUUID());
            if (current == null) {
                // 死亡/重连的瞬间 getPlayer 会返回 null：旧对象已经作废，
                // 往它身上写回没有意义；更关键的是**不能删记录**，否则复活后
                // 新角色带着被改过的体型永远还原不回来。保留到玩家回来再写回。
                if (now - restore.restoreAtNanos > OFFLINE_GRACE_NANOS) {
                    iterator.remove();
                }
                continue;
            }
            restore.player = current;
            if (now >= restore.restoreAtNanos) {
                restoreAttribute(current, restore.attributeId, restore.originalBaseValue);
                iterator.remove();
            }
        }
    }

    private static void restoreAttribute(ServerPlayer player, ResourceLocation attributeId, double originalBase) {
        try {
            AttributeInstance instance = player.getAttribute(attribute(attributeId));
            if (instance != null) {
                instance.setBaseValue(originalBase);
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not restore attribute {} for {}", attributeId, player.getUUID(), exception);
        }
    }

    private static void applyControls(MinecraftServer server, ServerPlayer player, int durationSeconds) {
        if (!sendControl(player, true, durationSeconds)) {
            return;
        }
        CONTROL_RESTORES.put(new PlayerKey(server, player.getUUID()),
                new ControlRestore(server, player, deadline(durationSeconds)));
    }

    private static void tickControls(long now) {
        Iterator<ControlRestore> iterator = CONTROL_RESTORES.values().iterator();
        while (iterator.hasNext()) {
            ControlRestore restore = iterator.next();
            if (!restore.server.isSameThread()) {
                continue;
            }
            ServerPlayer current = restore.server.getPlayerList().getPlayer(restore.player.getUUID());
            if (current == null) {
                iterator.remove();
                continue;
            }
            restore.player = current;
            if (now >= restore.restoreAtNanos) {
                sendControl(current, false, 0);
                iterator.remove();
            }
        }
    }

    private static boolean sendControl(ServerPlayer player, boolean reverse, int durationSeconds) {
        try {
            McAiPlatform.get().sendToPlayer(player, new ControlEffectPayload(reverse, durationSeconds));
            return true;
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not send control effect to {}", player.getScoreboardName(), exception);
            return false;
        }
    }

    private static long deadline(int durationSeconds) {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(durationSeconds);
    }

    private static void velocity(ServerPlayer player, double vertical, double horizontal) {
        double angle = RANDOM.nextDouble() * (2.0 * Math.PI);
        Vec3 velocity = player.getDeltaMovement().add(
                Math.cos(angle) * horizontal, vertical, Math.sin(angle) * horizontal);
        player.setDeltaMovement(velocity);
        player.hurtMarked = true;
        player.fallDistance = 0.0F;
    }

    private static void fireworks(ServerPlayer player, int count) {
        ServerLevel level = player.serverLevel();
        ItemStack rocketStack = new ItemStack(Items.FIREWORK_ROCKET);
        // An empty explosion list gives a vanilla rocket with zero explosion damage.
        rocketStack.set(net.minecraft.core.component.DataComponents.FIREWORKS, new Fireworks(1, List.of()));
        for (int index = 0; index < count; index++) {
            double x = player.getX() + RANDOM.nextDouble(-1.0, 1.0);
            double y = player.getY() + 0.5;
            double z = player.getZ() + RANDOM.nextDouble(-1.0, 1.0);
            FireworkRocketEntity rocket = new FireworkRocketEntity(level, x, y, z, rocketStack.copy());
            level.addFreshEntity(rocket);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FIREWORK,
                    x, y + 0.5, z, 8, 0.25, 0.25, 0.25, 0.02);
        }
    }

    private static List<ServerPlayer> onlinePlayers(List<ServerPlayer> targets) {
        List<ServerPlayer> players = new ArrayList<>(targets.size());
        long now = System.currentTimeMillis();
        for (ServerPlayer player : targets) {
            if (player != null && player.connection != null && !player.isRemoved()
                    && !cn.mcai.item.StealthState.unseenByAi(player, now)) {
                players.add(player);
            }
        }
        return players;
    }

    private static void syncInventory(ServerPlayer player) {
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    private static Item item(String id) {
        Item item = BuiltInRegistries.ITEM.get(location(id));
        if (item == null || item == Items.AIR) {
            throw new IllegalArgumentException("Unknown or empty item: " + id);
        }
        return item;
    }

    private static Holder<MobEffect> effect(String id) {
        return BuiltInRegistries.MOB_EFFECT.getHolder(location(id))
                .orElseThrow(() -> new IllegalArgumentException("Unknown effect: " + id));
    }

    private static EntityType<?> entity(String id) {
        EntityType<?> entity = BuiltInRegistries.ENTITY_TYPE.get(location(id));
        if (entity == null) {
            throw new IllegalArgumentException("Unknown entity: " + id);
        }
        return entity;
    }

    private static SoundEvent sound(String id) {
        SoundEvent sound = BuiltInRegistries.SOUND_EVENT.get(location(id));
        if (sound == null) {
            throw new IllegalArgumentException("Unknown sound: " + id);
        }
        return sound;
    }

    private static Holder<Attribute> attribute(ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE.getHolder(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown attribute: " + id));
    }

    private static ResourceLocation location(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            throw new IllegalArgumentException("Invalid resource identifier: " + id);
        }
        return location;
    }

    private static String string(Map<String, JsonElement> parameters, String key) {
        return parameters.get(key).getAsString();
    }

    private static Integer integer(Map<String, JsonElement> parameters, String key) {
        return parameters.get(key).getAsInt();
    }

    private static Number number(Map<String, JsonElement> parameters, String key) {
        return parameters.get(key).getAsNumber();
    }

    private record InventorySlot(NonNullList<ItemStack> stacks, int index) {
        ItemStack get() {
            return stacks.get(index);
        }

        void set(ItemStack stack) {
            stacks.set(index, stack);
        }
    }

    private record SafePosition(double x, double y, double z) {
    }

    private record PlayerLocation(ServerLevel level, double x, double y, double z) {
        static PlayerLocation of(ServerPlayer player) {
            return new PlayerLocation(player.serverLevel(), player.getX(), player.getY(), player.getZ());
        }
    }

    private record PlayerKey(MinecraftServer server, UUID playerId) {
    }

    private record AttributeKey(MinecraftServer server, UUID playerId, ResourceLocation attributeId) {
    }

    private static final class AttributeRestore {
        private final MinecraftServer server;
        private ServerPlayer player;
        private final ResourceLocation attributeId;
        private final double originalBaseValue;
        private final long restoreAtNanos;

        private AttributeRestore(MinecraftServer server, ServerPlayer player, ResourceLocation attributeId,
                                 double originalBaseValue, long restoreAtNanos) {
            this.server = server;
            this.player = player;
            this.attributeId = attributeId;
            this.originalBaseValue = originalBaseValue;
            this.restoreAtNanos = restoreAtNanos;
        }
    }

    private static final class ControlRestore {
        private final MinecraftServer server;
        private ServerPlayer player;
        private final long restoreAtNanos;

        private ControlRestore(MinecraftServer server, ServerPlayer player, long restoreAtNanos) {
            this.server = server;
            this.player = player;
            this.restoreAtNanos = restoreAtNanos;
        }
    }
}
