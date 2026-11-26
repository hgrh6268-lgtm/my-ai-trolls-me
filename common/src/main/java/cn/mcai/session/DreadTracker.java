package cn.mcai.session;

import cn.mcai.McAiMod;
import net.minecraft.server.level.ServerPlayer;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 界灵对每个人的「忌惮值」：0–100，越高越怕。
 *
 * <p>来源：房主 +25、随身带遗忘木棍 +45（两者叠加）、每次被木棍轻点剧痛 +35。
 * 随时间缓慢衰减（约 5 分钟减半），被抹除记忆后清零。
 * 只用来影响提示词里的态度与选牌倾向，不是硬性规则，模型仍可自行决定。</p>
 */
public final class DreadTracker {

    private static final long HALF_LIFE_NANOS = 300L * 1_000_000_000L; // 5 分钟
    private static final Map<String, Entry> LEVELS = new LinkedHashMap<>();

    private DreadTracker() {
    }

    private record Entry(double value, long updatedAt) {
    }

    /** 当前忌惮值（已按时间衰减）。 */
    public static int level(String name) {
        Entry entry = LEVELS.get(name);
        if (entry == null) {
            return 0;
        }
        double decayed = decay(entry, System.nanoTime());
        if (decayed <= 0.5) {
            LEVELS.remove(name);
            return 0;
        }
        return (int) Math.round(decayed);
    }

    /** 加上一份忌惮，返回新的值。 */
    public static int add(String name, double amount) {
        long now = System.nanoTime();
        Entry old = LEVELS.get(name);
        double current = old == null ? 0 : decay(old, now);
        double next = Math.min(100, current + amount);
        LEVELS.put(name, new Entry(next, now));
        return (int) Math.round(next);
    }

    /**
     * 依当前身份保底：房主至少 25、带遗忘木棍至少 45（叠加 70+）。
     * 只把当前值抬到不低于该底线，不去扣旧值——剧痛加成的部分自然保留，
     * 物品丢掉后则靠时间衰减慢慢回落。
     */
    public static int ensureBaseline(ServerPlayer player) {
        double floor = 0;
        if (McAiMod.isHost(player)) {
            floor += 25;
        }
        floor += 45.0 * Math.min(1, PlayerTags.countForgetSticks(player));
        if (floor <= 0) {
            return level(player.getScoreboardName());
        }
        long now = System.nanoTime();
        Entry old = LEVELS.get(player.getScoreboardName());
        double current = old == null ? 0 : decay(old, now);
        if (current >= floor) {
            return (int) Math.round(current);
        }
        LEVELS.put(player.getScoreboardName(), new Entry(floor, now));
        return (int) Math.round(floor);
    }

    /** 被遗忘木棍轻点一下：剧痛让忌惮大涨。 */
    public static int pain(String name) {
        return add(name, 35);
    }

    /** 抹除记忆后，对谁的忌惮都归零（它连怕什么都忘了）。 */
    public static void clear() {
        LEVELS.clear();
    }

    /** 语义档位，给提示词用。 */
    public static String word(int level) {
        if (level >= 70) {
            return "极高";
        }
        if (level >= 40) {
            return "高";
        }
        if (level >= 15) {
            return "有些";
        }
        return "几乎没有";
    }

    private static double decay(Entry entry, long now) {
        double elapsed = Math.max(0, now - entry.updatedAt);
        return entry.value * Math.pow(0.5, elapsed / (double) HALF_LIFE_NANOS);
    }

    /** 防止长时间在线时残留条目堆积。 */
    public static void prune() {
        long now = System.nanoTime();
        Iterator<Map.Entry<String, Entry>> it = LEVELS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Entry> e = it.next();
            if (decay(e.getValue(), now) <= 0.5) {
                it.remove();
            }
        }
    }
}
