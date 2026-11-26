package cn.mcai.session;

import cn.mcai.event.EventKind;
import cn.mcai.event.GameEventLog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 卷宗库：把最近事件打包成一份份「带标题和钩子」的档案。
 *
 * <p>AI 在提示词里只看到便宜的目录（编号 + 标题 + 钩子），可以自己决定
 * 要不要翻开某几份看全文；高权重的紧急事件照旧直接推送，不依赖 AI 去翻。</p>
 *
 * <p>卷宗完全由系统按模板生成，不额外调用模型。被遗忘木棍抹除时整体清空。</p>
 *
 * <p>省请求的三条规矩：</p>
 * <ul>
 *   <li>只有“某某加入了游戏”这种零碎记录不成卷——正文已经在事件列表里，翻了也白翻；</li>
 *   <li>全文已经列在本次提示词“最近事件”里的卷宗会标出来，AI 不必再翻；</li>
 *   <li>翻过且内容没变的卷宗标“已翻过”。</li>
 * </ul>
 */
public final class DossierLibrary {

    /** 一份卷宗。 */
    public record Dossier(String id, String title, String hook, String body, int weight) {
    }

    /** 每条事件最多活 12 分钟，免得旧账一直在目录里占位置。 */
    private static final long TTL_MS = 12 * 60 * 1000L;
    private static final int MAX_DOSSIERS = 8;
    private static final int MAX_EVENTS_PER_DOSSIER = 14;

    private final GameEventLog events;
    /** 卷宗正文 → 上次翻开的时间；正文没变就不必再翻。 */
    private final Map<String, Long> openedBodies = new LinkedHashMap<>();
    private List<Dossier> current = List.of();

    public DossierLibrary(GameEventLog events) {
        this.events = events;
    }

    /** 依据当前事件重建目录。每轮决策/发言前调用即可。 */
    public void refresh() {
        refresh("");
    }

    /**
     * 同上，并把全文已经出现在 {@code shownEvents} 里的卷宗记下来。
     *
     * @param shownEvents 本次提示词里已经列出的“最近事件”文本（为空则不比对）
     */
    public void refresh(String shownEvents) {
        List<GameEventLog.Entry> recent = events.entriesWithin(TTL_MS);
        Map<String, List<GameEventLog.Entry>> groups = new LinkedHashMap<>();
        for (GameEventLog.Entry entry : recent) {
            String key = entry.subject() != null && !entry.subject().isBlank()
                    ? "玩家：" + entry.subject() : "world";
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
        }
        List<Dossier> built = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        String shown = shownEvents == null ? "" : shownEvents;
        for (Map.Entry<String, List<GameEventLog.Entry>> group : groups.entrySet()) {
            List<GameEventLog.Entry> items = group.getValue();
            // 时间正序，超过上限时丢最早的
            items.sort(Comparator.comparingLong(GameEventLog.Entry::time));
            if (items.size() > MAX_EVENTS_PER_DOSSIER) {
                items = items.subList(items.size() - MAX_EVENTS_PER_DOSSIER, items.size());
            }
            if (!worthFiling(items)) {
                continue;
            }
            boolean world = "world".equals(group.getKey());
            String subject = world ? "世界" : group.getKey().substring("玩家：".length());
            String title = world ? "这段时间世界发生了什么" : "关于 " + subject + " 的记录";
            GameEventLog.Entry top = items.stream()
                    .max(Comparator.comparingInt(e -> e.kind().weight())).orElseThrow();
            String body = buildBody(title, items);
            boolean allShown = !shown.isEmpty() && items.stream().allMatch(e -> shown.contains(e.text()));
            String hook = hookFor(top, subject, items.size(), world)
                    + (allShown ? "｜全文已列在最近事件里" : "");
            String id = nextId(subject, usedIds);
            usedIds.add(id);
            int weight = items.stream().mapToInt(e -> e.kind().weight()).max().orElse(0);
            built.add(new Dossier(id, title, hook, body, weight));
        }
        built.sort(Comparator.comparingInt(Dossier::weight).reversed());
        current = built.stream().limit(MAX_DOSSIERS).toList();
        // 已经不在目录里的旧正文不必一直留着
        Set<String> bodies = new HashSet<>();
        current.forEach(d -> bodies.add(d.body()));
        openedBodies.keySet().retainAll(bodies);
    }

    /**
     * 值不值得单独成卷：除了上线/离线之外至少要有一条别的记录，
     * 或者记录数多到事件列表装不下。
     */
    private static boolean worthFiling(List<GameEventLog.Entry> items) {
        if (items.size() >= 4) {
            return true;
        }
        for (GameEventLog.Entry item : items) {
            if (item.kind() != EventKind.PLAYER_JOIN && item.kind() != EventKind.PLAYER_LEAVE) {
                return true;
            }
        }
        return false;
    }

    private static String buildBody(String title, List<GameEventLog.Entry> items) {
        StringBuilder body = new StringBuilder();
        body.append("【").append(title).append("】\n");
        for (GameEventLog.Entry item : items) {
            body.append("- 【").append(item.kind().label()).append("】").append(item.text()).append('\n');
        }
        return body.toString().stripTrailing();
    }

    /**
     * 稳定的编号：同一主体每轮尽量拿到同一个 id，方便 AI 连续翻看；
     * 哈希撞车（两个玩家落进同一个编号）时顺延到下一个空位，保证目录里编号唯一。
     */
    private String nextId(String subject, Set<String> used) {
        int base = Math.floorMod(subject.hashCode(), 89) + 10;
        for (int step = 0; step < 89; step++) {
            String candidate = "d" + (10 + (base - 10 + step) % 89);
            if (!used.contains(candidate)) {
                return candidate;
            }
        }
        return "d" + base;
    }

    /**
     * 模板钩子：只说“这里有什么”，不复述事件原文。
     *
     * <p>以前把最要紧那条事件的正文塞进钩子，同一句又在“最近事件”里出现一次；
     * 9B 会把两处都当成值得复述的素材。钩子改成概括，想看细节自己翻。</p>
     */
    private static String hookFor(GameEventLog.Entry top, String subject, int count, boolean world) {
        String who = world ? "有人" : subject;
        String tail = count > 1 ? "（共 " + count + " 条）" : "";
        return switch (top.kind()) {
            case DEATH -> who + " 倒下过一次" + tail;
            case DAMAGE -> who + " 最近在挨打" + tail;
            case ITEM_GAIN -> who + " 手里多了东西" + tail;
            case BLOCK_BROKEN -> who + " 动过手" + tail;
            case STATUS -> who + " 的状态不对劲" + tail;
            default -> (world ? "世界里的零散记录" : who + " 的零散记录") + tail;
        };
    }

    /** 给提示词用的紧凑目录：编号 + 标题 + 钩子。 */
    public String catalog() {
        return catalog("openDossiers");
    }

    /**
     * 同上，并可指定“怎么翻”的提示词。
     *
     * @param howToOpen 写给 AI 的翻阅方式说明，例如 {@code "在 openDossiers 填编号"} 或
     *                  {@code "只输出：翻卷宗:d编号"}；为空则不附说明
     */
    public String catalog(String howToOpen) {
        if (current.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("可翻阅的卷宗（没标“全文已列”的，才需要翻开看）：\n");
        for (Dossier dossier : current) {
            builder.append("- ").append(dossier.id()).append("｜").append(dossier.title())
                    .append("｜").append(dossier.hook());
            if (openedBodies.containsKey(dossier.body())) {
                builder.append("｜已翻过");
            }
            builder.append('\n');
        }
        if (howToOpen != null && !howToOpen.isBlank()) {
            builder.append(howToOpen.strip()).append('\n');
        }
        return builder.toString().stripTrailing();
    }

    /** 取指定卷宗的全文；只认当前目录里的编号。 */
    public String open(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("你翻开的卷宗全文：\n");
        boolean any = false;
        for (Dossier dossier : current) {
            if (ids.contains(dossier.id())) {
                builder.append(dossier.body()).append("\n\n");
                openedBodies.put(dossier.body(), System.currentTimeMillis());
                any = true;
            }
        }
        return any ? builder.toString().stripTrailing() : "";
    }

    /** 抹除记忆：卷宗和翻阅记录一起清空。 */
    public void forgetAll() {
        current = List.of();
        openedBodies.clear();
    }

    /** 有没有可翻的东西。 */
    public boolean hasAny() {
        return !current.isEmpty();
    }

    /** 当前目录里的编号，给工具 schema 做枚举。 */
    public List<String> currentIds() {
        return current.stream().map(Dossier::id).toList();
    }
}
