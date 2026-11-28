package cn.mcai.client;

import cn.mcai.network.RevealCard;
import cn.mcai.network.RevealPayload;
import cn.mcai.network.RevealPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏抽卡：候选依次翻面，裁决后高亮被选中的一张并显示 AI 的理由。
 * 所有坐标基于 600×320 的虚拟画布，再按窗口等比缩放。
 */
public class RevealScreen extends Screen {
    private static final int BASE_CARD_W = 100;
    private static final int BASE_CARD_H = 150;
    private static final int BASE_GAP = 14;
    private static final int CARD_TOP = -34;
    /** 本次渲染的卡片尺寸：3–5 张用原尺寸，6–7 张自动缩窄。 */
    private int cardW = BASE_CARD_W;
    private int cardH = BASE_CARD_H;
    private int gap = BASE_GAP;

    private static final int CANVAS_W = 600;
    private static final int CANVAS_H = 320;

    private static final long ROLL_APPEAR = 320L;
    private static final long APPEAR_STEP = 130L;
    private static final long APPEAR_DURATION = 380L;
    private static final long FLIP_START = 1_400L;
    private static final long FLIP_STEP = 440L;
    private static final long FLIP_DURATION = 420L;
    private static final long ROLL_CLOSE_MS = cn.mcai.network.RevealTiming.ROLL_CLOSE_MS;
    private static final long RESULT_CLOSE_MS = 7_000L;

    private final RevealPayload payload;
    private final long openedAt = System.nanoTime();
    private int soundStage;

    public RevealScreen(RevealPayload payload) {
        super(Component.literal(payload.phase() == RevealPhase.ROLL ? "命运抽取" : "裁决"));
        this.payload = payload;
    }

    private long elapsedMs() {
        return (System.nanoTime() - openedAt) / 1_000_000L;
    }

    private boolean roll() {
        return payload.phase() == RevealPhase.ROLL;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long elapsed = elapsedMs();

        // 背景：上方稍亮、下方压暗
        graphics.fill(0, 0, this.width, this.height, 0xF0000000);
        int band = Math.max(1, this.height / 3);
        graphics.fillGradient(0, 0, this.width, band, 0x22000000, 0x00000000);
        graphics.fillGradient(0, this.height - band, this.width, this.height, 0x00000000, 0x66000000);

        float scale = Math.min(this.width / (float) CANVAS_W, this.height / (float) CANVAS_H);
        scale = Math.max(0.45f, Math.min(1.3f, scale));

        graphics.pose().pushPose();
        graphics.pose().translate(this.width / 2f, this.height / 2f, 0f);
        graphics.pose().scale(scale, scale, 1f);

        if (roll()) {
            renderRoll(graphics, elapsed);
        } else {
            renderResult(graphics, elapsed);
        }

        graphics.pose().popPose();

        graphics.drawCenteredString(this.font, "按 空格 或 点击 关闭", this.width / 2,
                this.height - 16, 0x66FFFFFF);
    }

    // ------------------------------------------------------------------ 抽取

    private void renderRoll(GuiGraphics graphics, long elapsed) {
        int count = Math.max(1, payload.cards().size());
        layout(count);
        boolean allFlipped = elapsed >= FLIP_START + FLIP_STEP * (count - 1L) + FLIP_DURATION;
        graphics.drawCenteredString(this.font, "命 运 抽 取", 0, -150, 0xFFE8C978);
        graphics.drawCenteredString(this.font,
                allFlipped ? "牌已翻开，AI 正在抉择" : "从命运之池中，摊开 " + count + " 张",
                0, -134, 0xFF9AA4AE);

        for (int i = 0; i < payload.cards().size(); i++) {
            RevealCard card = payload.cards().get(i);
            int cx = cardCenterX(i, payload.cards().size());

            long appearAt = ROLL_APPEAR + APPEAR_STEP * i;
            if (elapsed < appearAt) {
                continue;
            }
            float appear = clamp01((elapsed - appearAt) / (float) APPEAR_DURATION);
            int offsetY = (int) ((1f - easeOut(appear)) * 46f);

            long flipAt = FLIP_START + FLIP_STEP * i;
            if (elapsed < flipAt) {
                drawCardBack(graphics, cx, cardCenterY() + offsetY);
            } else {
                float flip = clamp01((elapsed - flipAt) / (float) FLIP_DURATION);
                float scaleX = 0.06f + 0.94f * easeOut(flip);
                playFlipSound(i, elapsed, flipAt);
                drawCardFront(graphics, card, cx, cardCenterY() + offsetY, scaleX, false, false,
                        flip >= 0.55f);
            }
        }

        if (allFlipped) {
            // 摊牌这段是否冻结由「表现」页决定，别在没冻的时候骗人说“已冻结”
            graphics.drawCenteredString(this.font,
                    (ClientAiStatus.frozen() ? "世界已冻结 · " : "")
                            + "用聊天求情，或输入 /mcai cards 重看牌面",
                    0, 146, 0xFFB9C2CC);
        }
    }

    // ------------------------------------------------------------------ 结算

    private void renderResult(GuiGraphics graphics, long elapsed) {
        RevealCard chosen = chosenCard();
        layout(Math.max(1, payload.cards().size()));
        String reason = payload.reason() == null ? "" : payload.reason().strip();

        graphics.drawCenteredString(this.font, "裁 决", 0, -150, 0xFFE8C978);
        graphics.drawCenteredString(this.font,
                chosen == null ? "这一轮，AI 什么都没做" : "AI 选择了「" + chosen.title() + "」",
                0, -134, 0xFFD9E2EC);

        long highlightAt = 260L;
        for (int i = 0; i < payload.cards().size(); i++) {
            RevealCard card = payload.cards().get(i);
            int cx = cardCenterX(i, payload.cards().size());
            boolean isChosen = chosen != null && card.id().equals(chosen.id());
            float grow = isChosen ? easeOut(clamp01((elapsed - highlightAt) / 420f)) : 0f;
            float scale = isChosen ? 1f + 0.07f * grow : 1f;
            if (elapsed < highlightAt) {
                drawCardFront(graphics, card, cx, cardCenterY(), 1f, false, true, false);
            } else {
                drawCardFront(graphics, card, cx, cardCenterY(), scale, isChosen, !isChosen, isChosen);
            }
        }

        if (!reason.isBlank() && elapsed >= 700L) {
            int textTop = 148;
            List<String> lines = wrap(reason, 520, 4);
            for (int i = 0; i < lines.size(); i++) {
                graphics.drawCenteredString(this.font, lines.get(i), 0, textTop + i * 12, 0xFFF0D9A0);
            }
        }
    }

    // ------------------------------------------------------------------ 绘制部件

    private void drawCardBack(GuiGraphics graphics, int cx, int cy) {
        int left = cx - cardW / 2;
        int top = cy - cardH / 2;
        int right = left + cardW;
        int bottom = top + cardH;
        graphics.fill(left, top, right, bottom, 0xFF14161C);
        graphics.fill(left, top, right, top + 2, 0xFF3C4356);
        graphics.fill(left, bottom - 2, right, bottom, 0xFF3C4356);
        graphics.fill(left, top, left + 2, bottom, 0xFF3C4356);
        graphics.fill(right - 2, top, right, bottom, 0xFF3C4356);
        graphics.fill(left + 8, top + 8, right - 8, bottom - 8, 0xFF0E1015);

        graphics.pose().pushPose();
        graphics.pose().translate(cx, cy, 0f);
        graphics.pose().scale(3f, 3f, 1f);
        graphics.drawCenteredString(this.font, "?", 0, -4, 0xFF55607A);
        graphics.pose().popPose();
    }

    private void drawCardFront(GuiGraphics graphics, RevealCard card, int cx, int cy,
                               float scaleX, boolean glow, boolean dim, boolean showTitle) {
        int left = cx - cardW / 2;
        int top = cy - cardH / 2;

        graphics.pose().pushPose();
        graphics.pose().translate(cx, cy, 0f);
        graphics.pose().scale(scaleX, 1f, 1f);
        graphics.pose().translate(-cx, -cy, 0f);

        int bg = card.good() ? 0xFF16281E : card.bad() ? 0xFF2C1518 : 0xFF1A2029;
        int border = card.good() ? 0xFF6FD18A : card.bad() ? 0xFFD9605C : 0xFF88ADCC;

        if (glow) {
            for (int ring = 4; ring >= 1; ring--) {
                int alpha = 0x22 + (4 - ring) * 0x14;
                int color = (alpha << 24) | 0xE8C978;
                graphics.fill(left - ring * 2, top - ring * 2,
                        left + cardW + ring * 2, top + cardH + ring * 2, color);
            }
        }

        graphics.fill(left, top, left + cardW, top + cardH, bg);
        graphics.fill(left, top, left + cardW, top + 2, border);
        graphics.fill(left, top + cardH - 2, left + cardW, top + cardH, border);
        graphics.fill(left, top, left + 2, top + cardH, border);
        graphics.fill(left + cardW - 2, top, left + cardW, top + cardH, border);

        String tag = card.good() ? "善意" : card.bad() ? "恶意" : "中性";
        graphics.drawCenteredString(this.font, tag, cx, top + 6,
                card.good() ? 0xFF9AE8B0 : card.bad() ? 0xFFF0A09C : 0xFFB6CBE0);

        if (showTitle) {
            int titleY = top + Math.max(22, (int) (cardH * 0.17));
            int descY = top + Math.max(42, (int) (cardH * 0.30));
            int maxLines = cardH >= 140 ? 5 : 4;
            graphics.drawCenteredString(this.font, trim(card.title(), 8), cx, titleY, 0xFFF5F7FA);
            List<String> lines = wrap(card.description(), cardW - 14, maxLines);
            for (int i = 0; i < lines.size(); i++) {
                graphics.drawString(this.font, lines.get(i), left + 7, descY + i * 11, 0xFFC6CFD9, false);
            }
            graphics.drawCenteredString(this.font, card.targetLabel(), cx, top + cardH - 16, 0xFF8C99A8);
        } else {
            graphics.drawCenteredString(this.font, "···", cx, cy - 4, 0xFF7A8797);
        }

        if (dim) {
            graphics.fill(left, top, left + cardW, top + cardH, 0xB3000000);
        }

        graphics.pose().popPose();
    }

    // ------------------------------------------------------------------ 工具

    private RevealCard chosenCard() {
        String chosenId = payload.chosenId();
        if (chosenId == null || chosenId.isBlank()) {
            return null;
        }
        for (RevealCard card : payload.cards()) {
            if (card.id().equals(chosenId)) {
                return card;
            }
        }
        return null;
    }

    private int cardCenterX(int index, int count) {
        if (count <= 1) {
            return 0;
        }
        int total = count * cardW + (count - 1) * gap;
        int left = -total / 2;
        return left + cardW / 2 + index * (cardW + gap);
    }

    private int cardCenterY() {
        return CARD_TOP + cardH / 2;
    }

    /** 3–5 张用原尺寸；6–7 张缩窄，保证一行放得下。 */
    private void layout(int count) {
        if (count <= 5) {
            cardW = BASE_CARD_W;
            cardH = BASE_CARD_H;
            gap = BASE_GAP;
            return;
        }
        gap = 8;
        cardW = Math.max(64, (CANVAS_W - 60 - gap * (count - 1)) / count);
        cardH = (int) Math.round(cardW * 1.5);
    }

    private void playFlipSound(int index, long elapsed, long flipAt) {
        if (soundStage > index || elapsed < flipAt) {
            return;
        }
        soundStage = index + 1;
        float pitch = 0.85F + index * 0.12F;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, pitch));
    }

    private List<String> wrap(String text, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return lines;
        }
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                lines.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
            if (this.font.width(current.toString()) > maxWidth) {
                current.deleteCharAt(current.length() - 1);
                lines.add(current.toString());
                current.setLength(0);
                current.append(c);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        if (lines.size() > maxLines) {
            lines = new ArrayList<>(lines.subList(0, maxLines));
            String last = lines.get(maxLines - 1);
            lines.set(maxLines - 1, trim(last, Math.max(1, last.length() - 1)) + "…");
        }
        return lines;
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private static float easeOut(float t) {
        float inverted = 1f - clamp01(t);
        return 1f - inverted * inverted * inverted;
    }

    @Override
    public void tick() {
        long elapsed = elapsedMs();
        if (elapsed > (roll() ? ROLL_CLOSE_MS : RESULT_CLOSE_MS)) {
            this.onClose();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER
                || keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        this.onClose();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
