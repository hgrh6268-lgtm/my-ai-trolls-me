package cn.mcai.event;

import cn.mcai.ai.AiMessage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded, server-thread-only memory of recent world events and chat.
 *
 * <p>事件分类型记权重（见 {@link EventKind}），挑给 AI 时按“权重 + 饥饿补偿”排序：
 * 死亡优先于拾取、拾取优先于状态，但低权重事件只要一直没说，分数就会持续上涨，
 * 最终一定会排到前面被说出来——权重只影响顺序和时机，不影响是否送达。</p>
 */
public final class GameEventLog {
    private static final int MAX_EVENTS = 80;
    /** 聊天记录里也有界灵自己的台词，所以上限比纯玩家聊天略宽。 */
    private static final int MAX_CHAT = 40;
    /** 界灵在聊天记录里的名字；它的台词以这个名字记下，提示词里标成“你自己”。 */
    private static volatile String aiName = "界灵";

    /** 改名后调用：聊天记录里用它自己的新名字标注。 */
    public static void setAiName(String name) {
        if (name != null && !name.isBlank()) {
            aiName = name.strip();
        }
    }
    private static final UUID AI_ID = new UUID(0L, 0L);

    /** 同类事件在这个窗口内连续发生就合并成一条，避免刷屏挤掉别的类型。 */
    private static final long COALESCE_MS = 3_000L;
    /** 饥饿补偿：最多按这么多秒计分，避免陈年旧事无限加分。 */
    private static final double STARVE_CAP_SECONDS = 150.0;
    /** 饥饿补偿速率：每秒涨多少分。 */
    private static final double STARVE_RATE = 0.9;
    /** 单次喂给 AI 的事件里同一类型最多几条。 */
    private static final int MAX_PER_KIND = 4;
    /** 开口欲望阈值：攒够这么多就提前开口，不必等定时器。 */
    private static final double PRESSURE_THRESHOLD = 1.0;
    private static final double PRESSURE_CAP = 2.0;
    /** 开口欲望每秒自然衰减，避免陈年事件攒成一次爆发。 */
    private static final double PRESSURE_DECAY_PER_SECOND = 0.02;
    /** 同一玩家的同一类状态，一分钟内只提一次。 */
    private static final long STATUS_REPEAT_MS = 60_000L;
    /**
     * AI 说过的事件，三分钟内不再拿去喂“自主发言”。
     *
     * <p>只影响它主动找话说；玩家直接问起旧事时 {@link #recentEvents(int)} 仍然可见，
     * 所以它不会装失忆——只是不再把同一批事件翻来覆去地播报。</p>
     */
    private static final long SPOKEN_COOLDOWN_MS = 180_000L;

    private final Deque<Entry> events = new ArrayDeque<>();
    private final Deque<Chat> chats = new ArrayDeque<>();
    private final Map<UUID, Map<Item, Integer>> inventories = new HashMap<>();
    private final Map<UUID, Long> lastDamageAt = new HashMap<>();
    private final Map<String, Long> statusMarks = new HashMap<>();
    /** 位置/移动/群系/维度：给“静止”“换群系”“换维度”用。 */
    private final Map<UUID, net.minecraft.world.phys.Vec3> lastPositions = new HashMap<>();
    private final Map<UUID, Long> lastMoveAt = new HashMap<>();
    private final Map<UUID, String> lastBiomes = new HashMap<>();
    private final Map<UUID, String> lastDimensions = new HashMap<>();
    private final Map<String, Long> splitMarks = new HashMap<>();
    private final Map<String, Long> gearMarks = new HashMap<>();
    private boolean weatherKnown;
    private boolean wasRaining;
    private boolean wasThundering;
    private int itemScanTicker;
    private int statusScanTicker;
    private double pressure;
    private long pressureAt = System.currentTimeMillis();

    public void record(String text) {
        record(text, EventKind.OTHER, null, 0L);
    }

    public void record(String text, EventKind kind) {
        record(text, kind, null, 0L);
    }

    /**
     * 记录一条事件。
     *
     * @param subject    事件主体（通常是玩家名），用于合并同类连续事件
     * @param coalesceMs 大于 0 时，与上一条同类型同主体且在这个时间窗内的事件合并
     */
    public void record(String text, EventKind kind, String subject, long coalesceMs) {
        if (text == null || text.isBlank()) {
            return;
        }
        // 隐身玩家不再入库（已有记录保留不动，让 AI 察觉"突然查不到"）
        if (cn.mcai.item.StealthState.isHiddenName(subject)) {
            return;
        }
        long now = System.currentTimeMillis();
        String body = clean(text, 280);
        Entry last = events.peekLast();
        if (coalesceMs > 0 && last != null && last.kind == kind && subject != null
                && subject.equals(last.subject) && now - last.time <= coalesceMs) {
            last.repeat(body, now);
            addPressure(kind.nudge());
            return;
        }
        events.addLast(new Entry(now, body, kind, subject));
        while (events.size() > MAX_EVENTS) {
            events.removeFirst();
        }
        addPressure(kind.nudge());
    }

    public void chat(ServerPlayer sender, String text) {
        if (sender == null || text == null || text.isBlank()) {
            return;
        }
        if (cn.mcai.item.StealthState.isHidden(sender)) {
            return;
        }
        chats.addLast(new Chat(sender.getUUID(), clean(sender.getScoreboardName(), 32),
                clean(text, 400), System.currentTimeMillis()));
        while (chats.size() > MAX_CHAT) {
            chats.removeFirst();
        }
    }

    /**
     * 记下界灵自己刚说出口的话。
     *
     * <p>没有这份记录时，它不知道自己上一句说过什么：被追问“你刚才什么意思”只能装聋，
     * 自主发言还会把刚回答过的内容再说一遍。</p>
     */
    public void aiSaid(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        chats.addLast(new Chat(AI_ID, aiName, clean(text, 400), System.currentTimeMillis()));
        while (chats.size() > MAX_CHAT) {
            chats.removeFirst();
        }
    }

    public void playerJoined(ServerPlayer player) {
        inventories.put(player.getUUID(), itemCounts(player));
        lastPositions.put(player.getUUID(), player.position());
        lastMoveAt.put(player.getUUID(), System.currentTimeMillis());
        lastBiomes.put(player.getUUID(), biomeId(player));
        lastDimensions.put(player.getUUID(), player.level().dimension().location().toString());
        record(player.getScoreboardName() + " 加入了游戏", EventKind.PLAYER_JOIN,
                player.getScoreboardName(), 0L);
    }

    public void playerLeft(ServerPlayer player) {
        inventories.remove(player.getUUID());
        lastDamageAt.remove(player.getUUID());
        lastPositions.remove(player.getUUID());
        lastMoveAt.remove(player.getUUID());
        lastBiomes.remove(player.getUUID());
        lastDimensions.remove(player.getUUID());
        record(player.getScoreboardName() + " 离开了游戏", EventKind.PLAYER_LEAVE,
                player.getScoreboardName(), 0L);
    }

    public void death(LivingEntity entity, net.minecraft.world.damagesource.DamageSource source) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        if (cn.mcai.item.StealthState.isHidden(player)) {
            lastDamageAt.remove(player.getUUID());
            statusMarks.keySet().removeIf(key -> key.startsWith(player.getScoreboardName() + "|"));
            return;
        }
        String cause = source == null ? "未知原因"
                : clean(source.getLocalizedDeathMessage(player).getString(), 140);
        StringBuilder text = new StringBuilder("玩家 ").append(player.getScoreboardName())
                .append(" 死亡：").append(cause);
        if (source != null) {
            text.append("（伤害类型 ").append(source.type().msgId());
            if (source.getEntity() != null) {
                text.append("，凶手 ").append(source.getEntity().getName().getString());
            } else if (source.getDirectEntity() != null) {
                text.append("，来源 ").append(source.getDirectEntity().getName().getString());
            }
            text.append("）");
        }
        record(text.toString(), EventKind.DEATH, null, 0L);
        lastDamageAt.remove(player.getUUID());
        statusMarks.keySet().removeIf(key -> key.startsWith(player.getScoreboardName() + "|"));
    }

    /**
     * 记录玩家受到的伤害。
     *
     * <p>连续掉血会刷屏，同一名玩家 2.5 秒内只记一条，并带上伤害类型、
     * 攻击者与剩余生命，方便 AI 判断“谁在挨打、被什么打”。</p>
     */
    public void damage(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source,
                       float amount) {
        if (player == null || source == null || amount < 0.5F) {
            return;
        }
        if (cn.mcai.item.StealthState.isHidden(player)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastDamageAt.get(player.getUUID());
        if (last != null && now - last < 2_500L) {
            return;
        }
        lastDamageAt.put(player.getUUID(), now);
        StringBuilder text = new StringBuilder("玩家 ").append(player.getScoreboardName())
                .append(" 受到 ").append(String.format(Locale.ROOT, "%.1f", amount))
                .append(" 点伤害，类型 ").append(source.type().msgId());
        if (source.getEntity() != null) {
            text.append("，攻击者 ").append(source.getEntity().getName().getString());
        }
        text.append("，剩余 ").append(String.format(Locale.ROOT, "%.0f/%.0f",
                player.getHealth(), player.getMaxHealth()));
        record(text.toString(), EventKind.DAMAGE, player.getScoreboardName(), 0L);
    }

    /** 玩家当前状态的完整摘要，供提示词使用。 */
    public String status(ServerPlayer player) {
        if (player == null) {
            return "（玩家不在线）";
        }
        StringBuilder text = new StringBuilder();
        text.append("生命 ").append(String.format(Locale.ROOT, "%.0f/%.0f", player.getHealth(),
                player.getMaxHealth()));
        text.append("，饥饿 ").append(player.getFoodData().getFoodLevel()).append("/20");
        text.append("（饱和度 ").append(String.format(Locale.ROOT, "%.1f",
                player.getFoodData().getSaturationLevel())).append("）");
        text.append("，护甲 ").append(player.getArmorValue());
        text.append("，氧气 ").append(player.getAirSupply()).append("/")
                .append(player.getMaxAirSupply());
        text.append("，经验 ").append(player.experienceLevel).append(" 级");
        if (player.isOnFire()) {
            text.append("，正在着火");
        }
        if (player.isInWater()) {
            text.append("，在水中");
        }
        if (player.isShiftKeyDown()) {
            text.append("，正在潜行");
        }
        String effects = describeEffects(player);
        if (!effects.isBlank()) {
            text.append("，效果 ").append(effects);
        }
        text.append("｜群系 ").append(biomeName(biomeId(player)));
        long idleMs = System.currentTimeMillis() - lastMoveAt.getOrDefault(player.getUUID(),
                System.currentTimeMillis());
        text.append(idleMs >= 120_000L
                ? "｜已静止 " + (idleMs / 60_000L) + " 分钟" : "｜正在活动");
        int hostiles = hostileCount(player, 16);
        if (hostiles > 0) {
            text.append("｜附近敌对 ").append(hostiles).append(" 只");
        }
        text.append("｜维度 ").append(player.level().dimension().location());
        text.append("｜坐标 ").append(player.blockPosition().getX()).append(',')
                .append(player.blockPosition().getY()).append(',')
                .append(player.blockPosition().getZ());
        return text.toString();
    }

    private static String describeEffects(ServerPlayer player) {
        if (player.getActiveEffects().isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        player.getActiveEffects().forEach(effect -> {
            String id = BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).getPath();
            int seconds = effect.getDuration() / 20;
            parts.add(id + (effect.getAmplifier() > 0 ? "+" + effect.getAmplifier() : "")
                    + " " + seconds + "s");
        });
        return String.join("、", parts);
    }

    public void blockBroken(ServerPlayer player, ItemStack tool, net.minecraft.core.BlockPos pos,
                            net.minecraft.world.level.block.state.BlockState state) {
        if (cn.mcai.item.StealthState.isHidden(player)) {
            return;
        }
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        record("玩家 " + player.getScoreboardName() + " 在 "
                + pos.getX() + "," + pos.getY() + "," + pos.getZ() + " 破坏了 " + block,
                EventKind.BLOCK_BROKEN, player.getScoreboardName(), 4_000L);
    }

    public void scanItemGains(MinecraftServer server) {
        if (++itemScanTicker < 20) {
            return;
        }
        itemScanTicker = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (cn.mcai.item.StealthState.isHidden(player)) {
                inventories.remove(player.getUUID());
                continue;
            }
            Map<Item, Integer> previous = inventories.get(player.getUUID());
            Map<Item, Integer> current = itemCounts(player);
            if (previous == null) {
                inventories.put(player.getUUID(), current);
                continue;
            }
            List<String> gains = new ArrayList<>();
            for (Map.Entry<Item, Integer> entry : current.entrySet()) {
                int before = previous.getOrDefault(entry.getKey(), 0);
                int delta = entry.getValue() - before;
                if (delta > 0) {
                    String id = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
                    gains.add(id + " x" + delta);
                }
            }
            if (!gains.isEmpty()) {
                record("玩家 " + player.getScoreboardName() + " 获得了 " + String.join("、", gains),
                        EventKind.ITEM_GAIN, player.getScoreboardName(), COALESCE_MS);
            }
            inventories.put(player.getUUID(), current);
        }
    }

    /**
     * 每 10 秒扫一次玩家状态，只在“明显不对劲”时才记一条：低血量、饿、缺氧、着火、负面效果。
     *
     * <p>这是权重最低的一类事件，用来让 AI 偶尔吐槽一句，不抢死亡与拾取的戏。</p>
     */
    public void scanStatus(MinecraftServer server) {
        if (++statusScanTicker < 200) {
            return;
        }
        statusScanTicker = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (cn.mcai.item.StealthState.isHidden(player)) {
                continue;
            }
            String name = player.getScoreboardName();
            if (player.getHealth() <= 6.0F) {
                noteStatus(name, "低血量", "玩家 " + name + " 只剩 "
                        + String.format(Locale.ROOT, "%.0f", player.getHealth()) + " 点生命");
            }
            if (player.getFoodData().getFoodLevel() <= 4) {
                noteStatus(name, "饥饿", "玩家 " + name + " 饥饿值只有 "
                        + player.getFoodData().getFoodLevel() + "/20");
            }
            if (player.getAirSupply() <= 100) {
                noteStatus(name, "缺氧", "玩家 " + name + " 氧气只剩 "
                        + player.getAirSupply() + "/" + player.getMaxAirSupply());
            }
            if (player.isOnFire()) {
                noteStatus(name, "着火", "玩家 " + name + " 正在着火");
            }
            String harmful = harmfulEffect(player);
            if (!harmful.isBlank()) {
                noteStatus(name, "负面效果", "玩家 " + name + " 身上有 " + harmful);
            }
            scanPresence(player, name);
            scanGear(player, name);
        }
        scanWeather(server);
        scanSplits(server);
    }

    /** 移动/静止、群系、维度、附近敌对。每 10 秒一次。 */
    private void scanPresence(ServerPlayer player, String name) {
        long now = System.currentTimeMillis();
        net.minecraft.world.phys.Vec3 nowPos = player.position();
        net.minecraft.world.phys.Vec3 before = lastPositions.put(player.getUUID(), nowPos);
        if (before != null && before.distanceToSqr(nowPos) > 4.0) {
            lastMoveAt.put(player.getUUID(), now);
        } else {
            long idle = now - lastMoveAt.getOrDefault(player.getUUID(), now);
            if (idle >= 120_000L) {
                noteStatus(name, "静止", "玩家 " + name + " 已经一动不动 " + (idle / 60_000L)
                        + " 分钟", 120_000L);
            }
        }

        String biome = biomeId(player);
        String oldBiome = lastBiomes.put(player.getUUID(), biome);
        if (oldBiome != null && !oldBiome.equals(biome)) {
            record("玩家 " + name + " 走进了" + biomeName(biome), EventKind.BIOME, name, 5_000L);
        }

        String dimension = player.level().dimension().location().toString();
        String oldDimension = lastDimensions.put(player.getUUID(), dimension);
        if (oldDimension != null && !oldDimension.equals(dimension)) {
            record("玩家 " + name + " 去了 " + dimensionName(dimension),
                    EventKind.DIMENSION, name, 5_000L);
        }

        int hostiles = hostileCount(player, 16);
        if (hostiles >= 3) {
            noteStatus(name, "威胁", "玩家 " + name + " 附近有 " + hostiles + " 只敌对生物",
                    90_000L);
        }
    }

    /** 主手工具耐久低于 10%。每人每件工具 5 分钟提醒一次。 */
    private void scanGear(ServerPlayer player, String name) {
        ItemStack hand = player.getMainHandItem();
        if (hand == null || hand.isEmpty() || !hand.isDamageableItem()) {
            return;
        }
        int max = hand.getMaxDamage();
        int left = max - hand.getDamageValue();
        if (max <= 0 || left > max / 10) {
            return;
        }
        String item = BuiltInRegistries.ITEM.getKey(hand.getItem()).getPath();
        String key = name + "|" + item;
        long now = System.currentTimeMillis();
        Long last = gearMarks.get(key);
        if (last != null && now - last < 300_000L) {
            return;
        }
        gearMarks.put(key, now);
        record("玩家 " + name + " 手里的 " + item + " 快用坏了（只剩 " + left + "/" + max + "）",
                EventKind.DURABILITY, name, 60_000L);
    }

    /** 天气变化：只在主世界判断，下雨/放晴/雷暴各记一条。 */
    private void scanWeather(MinecraftServer server) {
        if (server == null) {
            return;
        }
        var level = server.overworld();
        boolean raining = level.isRaining();
        boolean thundering = level.isThundering();
        if (!weatherKnown) {
            weatherKnown = true;
            wasRaining = raining;
            wasThundering = thundering;
            return;
        }
        if (thundering && !wasThundering) {
            record("主世界打起了雷暴", EventKind.WEATHER, null, 30_000L);
        } else if (raining && !wasRaining) {
            record("主世界下起了雨", EventKind.WEATHER, null, 30_000L);
        } else if (!raining && wasRaining) {
            record("主世界的雨停了", EventKind.WEATHER, null, 30_000L);
        }
        wasRaining = raining;
        wasThundering = thundering;
    }

    /** 两名玩家相距超过 64 格并持续存在时提醒一次，每对 3 分钟一次。 */
    private void scanSplits(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        long now = System.currentTimeMillis();
        for (int i = 0; i < players.size(); i++) {
            for (int j = i + 1; j < players.size(); j++) {
                ServerPlayer a = players.get(i);
                ServerPlayer b = players.get(j);
                if (cn.mcai.item.StealthState.isHidden(a)
                        || cn.mcai.item.StealthState.isHidden(b)) {
                    continue;
                }
                if (a.level() != b.level() || a.distanceToSqr(b) < 64.0 * 64.0) {
                    continue;
                }
                String key = a.getScoreboardName().compareTo(b.getScoreboardName()) < 0
                        ? a.getScoreboardName() + "|" + b.getScoreboardName()
                        : b.getScoreboardName() + "|" + a.getScoreboardName();
                Long last = splitMarks.get(key);
                if (last != null && now - last < 180_000L) {
                    continue;
                }
                splitMarks.put(key, now);
                record(a.getScoreboardName() + " 和 " + b.getScoreboardName() + " 走散了，相距 "
                                + Math.round(Math.sqrt(a.distanceToSqr(b))) + " 格",
                        EventKind.SPLIT, a.getScoreboardName(), 60_000L);
            }
        }
    }

    private static int hostileCount(ServerPlayer player, int radius) {
        return player.level().getEntitiesOfClass(Mob.class,
                player.getBoundingBox().inflate(radius),
                mob -> mob.isAlive() && mob.getType().getCategory() == MobCategory.MONSTER).size();
    }

    private static String biomeId(ServerPlayer player) {
        return player.level().getBiome(player.blockPosition()).unwrapKey()
                .map(key -> key.location().toString()).orElse("minecraft:unknown");
    }

    /** 常见群系的中文名；没收录的去掉命名空间直接显示。 */
    static String biomeName(String id) {
        String key = id == null ? "" : id.replace("minecraft:", "");
        return switch (key) {
            case "plains" -> "平原";
            case "forest" -> "森林";
            case "birch_forest" -> "白桦林";
            case "dark_forest" -> "黑森林";
            case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga" -> "针叶林";
            case "desert" -> "沙漠";
            case "jungle", "sparse_jungle", "bamboo_jungle" -> "丛林";
            case "savanna", "savanna_plateau", "windswept_savanna" -> "热带草原";
            case "snowy_plains", "snowy_taiga", "ice_spikes", "snowy_beach" -> "雪原";
            case "swamp", "mangrove_swamp" -> "沼泽";
            case "badlands", "eroded_badlands", "wooded_badlands" -> "恶地";
            case "cherry_grove" -> "樱花林";
            case "meadow" -> "草甸";
            case "grove" -> "雪林";
            case "ocean", "deep_ocean", "warm_ocean", "cold_ocean", "frozen_ocean" -> "海洋";
            case "river", "frozen_river" -> "河流";
            case "beach" -> "沙滩";
            case "stony_shore" -> "石岸";
            case "windswept_hills", "windswept_gravelly_hills", "windswept_forest" -> "山地";
            case "lush_caves" -> "繁茂洞穴";
            case "dripstone_caves" -> "溶洞";
            case "deep_dark" -> "深暗之域";
            case "nether_wastes" -> "下界荒地";
            case "soul_sand_valley" -> "灵魂沙峡谷";
            case "crimson_forest" -> "绯红森林";
            case "warped_forest" -> "诡异森林";
            case "basalt_deltas" -> "玄武岩三角洲";
            case "the_end" -> "末地";
            case "end_highlands", "end_midlands", "small_end_islands", "end_barrens" -> "末地岛屿";
            case "the_void" -> "虚空";
            default -> key;
        };
    }

    private static String dimensionName(String id) {
        return switch (id == null ? "" : id) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> id;
        };
    }

    private void noteStatus(String player, String tag, String text) {
        noteStatus(player, tag, text, STATUS_REPEAT_MS);
    }

    private void noteStatus(String player, String tag, String text, long repeatMs) {
        String key = player + "|" + tag;
        long now = System.currentTimeMillis();
        Long last = statusMarks.get(key);
        if (last != null && now - last < repeatMs) {
            return;
        }
        statusMarks.put(key, now);
        record(text, EventKind.STATUS, player, 5_000L);
    }

    private static String harmfulEffect(ServerPlayer player) {
        List<String> parts = new ArrayList<>();
        for (MobEffectInstance effect : player.getActiveEffects()) {
            if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                parts.add(BuiltInRegistries.MOB_EFFECT
                        .getKey(effect.getEffect().value()).getPath()
                        + " " + (effect.getDuration() / 20) + "s");
            }
        }
        return String.join("、", parts);
    }

    // ---------------------------------------------------------------- 权重挑选

    /**
     * 当前“开口欲望”。超过 {@link #PRESSURE_THRESHOLD} 说明攒了值得说的事，
     * 可以让 AI 提前开口，不必等定时器。
     */
    public double speechPressure() {
        decayPressure();
        return pressure;
    }

    /** 说出口之后清空开口欲望。 */
    public void clearPressure() {
        pressure = 0.0;
        pressureAt = System.currentTimeMillis();
    }

    /**
     * 遗忘木棍：清空全部事件与聊天记忆。
     *
     * <p>保留背包快照（{@code inventories}），否则下一次扫描会把玩家身上所有东西
     * 当成“刚获得的物品”重新播报一遍。</p>
     */
    public void forgetAll() {
        events.clear();
        chats.clear();
        statusMarks.clear();
        lastDamageAt.clear();
        clearPressure();
    }

    private void addPressure(double amount) {
        decayPressure();
        pressure = Math.min(PRESSURE_CAP, pressure + amount);
    }

    private void decayPressure() {
        long now = System.currentTimeMillis();
        double elapsed = Math.max(0, now - pressureAt) / 1000.0;
        pressureAt = now;
        pressure = Math.max(0.0, pressure - elapsed * PRESSURE_DECAY_PER_SECOND);
    }

    /** 还没被 AI 提及过的事件条数。 */
    public int unspokenCount() {
        int count = 0;
        for (Entry entry : events) {
            if (entry.quoted == 0) {
                count++;
            }
        }
        return count;
    }

    /**
     * 按权重与饥饿补偿挑出最该被提起的事件，返回时按时间正序排列。
     *
     * @param markQuoted 是否把它们标记为“已经说给 AI 听过”（自主发言时用）
     */
    public List<Entry> ranked(int limit, boolean markQuoted) {
        return ranked(limit, markQuoted, false);
    }

    /**
     * @param skipCooling 自主发言时跳过刚讲过的事件；被动问答传 false
     */
    private List<Entry> ranked(int limit, boolean markQuoted, boolean skipCooling) {
        if (limit <= 0 || events.isEmpty()) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        List<Entry> pool = new ArrayList<>();
        for (Entry entry : events) {
            if (!skipCooling || !cooling(entry, now)) {
                pool.add(entry);
            }
        }
        if (pool.isEmpty()) {
            return List.of();
        }
        pool.sort(Comparator.comparingDouble((Entry entry) -> score(entry, now)).reversed());
        List<Entry> chosen = new ArrayList<>();
        Map<EventKind, Integer> perKind = new EnumMap<>(EventKind.class);
        for (Entry entry : pool) {
            if (chosen.size() >= limit) {
                break;
            }
            int used = perKind.getOrDefault(entry.kind, 0);
            if (used >= MAX_PER_KIND) {
                continue;
            }
            perKind.put(entry.kind, used + 1);
            chosen.add(entry);
        }
        if (markQuoted) {
            for (Entry entry : chosen) {
                entry.quoted++;
            }
        }
        return chosen;
    }

    private static boolean cooling(Entry entry, long now) {
        return entry.lastSpokenAt > 0 && now - entry.lastSpokenAt < SPOKEN_COOLDOWN_MS;
    }

    /**
     * 打分：权重打底，越新鲜越高；已经说过一次的降到三成；没被说过的每秒涨
     * {@link #STARVE_RATE} 分（最多 {@link #STARVE_CAP_SECONDS} 秒）。
     *
     * <p>所以一条 150 秒都没人搭理的拾取事件会涨到 22 + 135 + 10 ≈ 167 分，
     * 已经超过刚说过的死亡事件（100 × 0.3 = 30），永远不会被饿死。</p>
     */
    private static double score(Entry entry, long now) {
        double ageSeconds = Math.max(0, now - entry.time) / 1000.0;
        double freshness = entry.quoted == 0 ? 1.0 : 0.3;
        double starve = Math.min(ageSeconds, STARVE_CAP_SECONDS) * STARVE_RATE;
        double score = entry.kind.weight() * freshness + starve;
        if (entry.quoted == 0) {
            score += 10;
        }
        if (entry.repeats > 1) {
            score += Math.min(entry.repeats - 1, 4) * 2;
        }
        return score;
    }

    public String recentEvents(int limit) {
        return format(ranked(limit, false));
    }

    /** 被动问答用的事件条目：冷却中的也照常可见，否则 AI 会像失忆一样答不上来。 */
    public List<Entry> recentEventsEntries(int limit) {
        return ranked(limit, false);
    }

    /**
     * AI 说出一段台词后，把这次提示词里列出的事件标记为“刚讲过”。
     *
     * <p>不解析台词到底提了哪一条——整批标记即可：自主发言会暂时避开它们，
     * 玩家追问时仍能看到，不会丢记忆。</p>
     */
    public void markSpoken(java.util.Collection<Entry> shown) {
        if (shown == null || shown.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Entry entry : shown) {
            entry.lastSpokenAt = now;
        }
    }

    /** 自主发言专用：冷却中的事件不出现在“最近事件”里，免得没新事硬说。 */
    public List<Entry> feedForSpeechEntries(int limit) {
        return ranked(limit, true, true);
    }

    /** 把挑出的事件排成提示词文本（和 {@link #recentEvents(int)} 同一格式）。 */
    public static String formatEntries(List<Entry> chosen) {
        return format(chosen);
    }

    /** 自主发言用：挑事件并标记为已提及，下次自然排到后面。 */
    public String feedForSpeech(int limit) {
        return format(feedForSpeechEntries(limit));
    }

    private static String format(List<Entry> chosen) {
        if (chosen.isEmpty()) {
            return "（最近没有值得注意的事件）";
        }
        long now = System.currentTimeMillis();
        StringBuilder builder = new StringBuilder();
        for (Entry entry : chosen) {
            builder.append("- 【").append(entry.kind.label()).append("｜")
                    .append(ageText(now - entry.time)).append("】").append(entry.text);
            if (entry.repeats >= 3) {
                builder.append("（连续 ").append(entry.repeats).append(" 次）");
            }
            builder.append('\n');
        }
        return builder.toString().stripTrailing();
    }

    private static String ageText(long millis) {
        long seconds = Math.max(0, millis / 1000L);
        if (seconds < 60) {
            return seconds + " 秒前";
        }
        return (seconds / 60) + " 分钟前";
    }

    /** /mcai events：带类型与权重的调试视图。 */
    public String debugView(int limit) {
        List<Entry> chosen = ranked(limit, false);
        StringBuilder builder = new StringBuilder();
        builder.append("开口欲望 ").append(String.format(Locale.ROOT, "%.2f/%.2f",
                speechPressure(), PRESSURE_THRESHOLD))
                .append("，未提及 ").append(unspokenCount()).append(" 条")
                .append("，共 ").append(events.size()).append(" 条\n");
        if (chosen.isEmpty()) {
            return builder.append("（最近没有值得注意的事件）").toString();
        }
        for (Entry entry : chosen) {
            builder.append("- [").append(entry.kind.name()).append('/')
                    .append(entry.kind.weight()).append(']')
                    .append(entry.text)
                    .append(entry.quoted > 0 ? "（已提及 " + entry.quoted + " 次）" : "")
                    .append('\n');
        }
        return builder.toString().stripTrailing();
    }

    /** 当前保留的事件条数（上限 {@link #MAX_EVENTS}）。 */
    public int eventCount() {
        return events.size();
    }

    /** 当前保留的聊天条数（上限 {@link #MAX_CHAT}）。 */
    public int chatCount() {
        return chats.size();
    }

    public int maxEvents() {
        return MAX_EVENTS;
    }

    public int maxChats() {
        return MAX_CHAT;
    }

    public String recentChat(int limit) {
        if (chats.isEmpty()) {
            return "（最近没有聊天）";
        }
        List<Chat> all = new ArrayList<>(chats);
        int from = Math.max(0, all.size() - limit);
        StringBuilder builder = new StringBuilder();
        for (int i = from; i < all.size(); i++) {
            Chat line = all.get(i);
            builder.append("- ").append(label(line)).append("：").append(line.text).append('\n');
        }
        return builder.toString().stripTrailing();
    }

    private static String label(Chat line) {
        return AI_ID.equals(line.sender) ? aiName + "（你自己）" : line.name;
    }

    /**
     * 多轮对话形式的历史：玩家的话是 user，界灵自己的话是 assistant。
     *
     * <p>相近模型按对话格式训练，让它接着自己上一句往下说，比把聊天摊成一行行文本稳得多。
     * 相邻的同角色消息会合并，保证 user / assistant 严格交替（Qwen 的模板要求如此）。</p>
     *
     * @param maxLines 最多带多少条
     */
    public List<AiMessage> transcript(int maxLines) {
        List<AiMessage> out = new ArrayList<>();
        if (chats.isEmpty() || maxLines <= 0) {
            return out;
        }
        List<Chat> all = new ArrayList<>(chats);
        int from = Math.max(0, all.size() - maxLines);
        for (int i = from; i < all.size(); i++) {
            Chat line = all.get(i);
            boolean mine = AI_ID.equals(line.sender);
            String role = mine ? AiMessage.ASSISTANT : AiMessage.USER;
            String body = mine ? line.text : "[" + line.name + "] " + line.text;
            AiMessage last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.role().equals(role)) {
                out.set(out.size() - 1, new AiMessage(role, last.content() + "\n" + body));
            } else {
                out.add(new AiMessage(role, body));
            }
        }
        return out;
    }

    /** 界灵最近一次说话的时间；从没说过返回 0。 */
    public long lastAiSaidAt() {
        for (Iterator<Chat> it = chats.descendingIterator(); it.hasNext();) {
            Chat line = it.next();
            if (AI_ID.equals(line.sender)) {
                return line.time;
            }
        }
        return 0L;
    }

    private static Map<Item, Integer> itemCounts(ServerPlayer player) {
        Map<Item, Integer> counts = new LinkedHashMap<>();
        for (ItemStack stack : player.getInventory().items) {
            add(counts, stack);
        }
        for (ItemStack stack : player.getInventory().armor) {
            add(counts, stack);
        }
        for (ItemStack stack : player.getInventory().offhand) {
            add(counts, stack);
        }
        return counts;
    }

    private static void add(Map<Item, Integer> counts, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
        }
    }

    private static String clean(String text, int limit) {
        String safe = text.replace('\n', ' ').replace('\r', ' ').replace('\u0000', ' ').strip();
        return safe.length() <= limit ? safe : safe.substring(0, limit);
    }

    /** 一条世界事件：类型决定权重，{@code quoted} 记录被 AI 提过几次。 */
    public static final class Entry {
        final EventKind kind;
        final String subject;
        long time;
        String text;
        int quoted;
        int repeats = 1;
        long lastSpokenAt;

        Entry(long time, String text, EventKind kind, String subject) {
            this.time = time;
            this.text = text;
            this.kind = kind;
            this.subject = subject;
        }

        void repeat(String text, long now) {
            this.text = text;
            this.repeats++;
            this.time = now;
        }

        public long time() {
            return time;
        }

        public EventKind kind() {
            return kind;
        }

        public String text() {
            return text;
        }

        public String subject() {
            return subject;
        }

        public int repeats() {
            return repeats;
        }
    }

    /** 最近 millis 毫秒内的事件（按时间正序），供卷宗库打包。 */
    public java.util.List<Entry> entriesWithin(long millis) {
        long cutoff = System.currentTimeMillis() - millis;
        java.util.List<Entry> out = new java.util.ArrayList<>();
        for (Entry entry : events) {
            if (entry.time >= cutoff) {
                out.add(entry);
            }
        }
        return out;
    }

    private record Chat(UUID sender, String name, String text, long time) {
    }
}
