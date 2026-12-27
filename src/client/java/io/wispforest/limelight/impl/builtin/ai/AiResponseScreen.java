package io.wispforest.limelight.impl.builtin.ai;

import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.compat.jei.JeiCompat;
import io.wispforest.limelight.impl.config.LimelightConfigScreen;
import io.wispforest.limelight.impl.config.LimelightTheme;
import io.wispforest.limelight.impl.util.UrlOpener;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class AiResponseScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/AiResponseScreen");
    private static final int PADDING = 12;
    private static final int LINE_HEIGHT = 11;

    private final @Nullable Screen parent;
    private final String question;
    private final @Nullable CompletableFuture<VisionSnapshot> visionSnapshotFuture;

    private volatile String statusText = "Thinking...";
    private volatile @Nullable AiResponse response;
    private volatile @Nullable String errorMessage;
    private volatile @Nullable CompletableFuture<AiResponse> activeRequest;
    private volatile int requestSeq = 0;
    private boolean requestStarted = false;

    private double scrollOffset = 0;
    private int contentHeight = 0;
    private int boxX, boxY, boxW, boxH;
    private int bodyTop, bodyBottom;

    private List<Button> sourceButtons = new ArrayList<>();
    private Button jeiButton;
    private Button refreshButton;

    public AiResponseScreen(@Nullable Screen parent, String question) {
        super(Component.translatable("text.limelight.ai.screen_title"));
        this.parent = parent;
        this.question = question;
        this.visionSnapshotFuture = VisionCapture.getLastSnapshot();
    }

    private void startRequest(boolean bypassCache) {
        CompletableFuture<AiResponse> prev = activeRequest;
        if (prev != null) prev.cancel(true);

        int mySeq = ++this.requestSeq;
        this.response = null;
        this.errorMessage = null;
        this.statusText = "Starting...";
        this.scrollOffset = 0;
        rebuildSourceButtons();

        CompletableFuture<AiResponse> future = AiExtension.query(question, bypassCache, visionSnapshotFuture, s -> {
            if (this.requestSeq == mySeq) {
                this.statusText = s;
            }
        });
        this.activeRequest = future;
        future.whenComplete((res, ex) -> {
            if (this.requestSeq != mySeq) return;
            Minecraft.getInstance().execute(() -> {
                if (this.requestSeq != mySeq) return;
                if (ex != null) {
                    Throwable cause = ex;
                    while (cause.getCause() != null) cause = cause.getCause();
                    if (future.isCancelled()) return;
                    LOGGER.warn("AI query failed for '{}'", question, cause);
                    this.errorMessage = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                } else {
                    this.response = res;
                }
                rebuildSourceButtons();
                updateJeiButtonState();
                if (refreshButton != null) {
                    refreshButton.active = true;
                }
            });
        });
    }

    @Override
    protected void init() {
        if (!requestStarted) {
            requestStarted = true;
            startRequest(false);
        }
        boxW = Math.max(260, (int) (this.width * Math.max(Limelight.CONFIG.horizontalPercent(), 55) / 100.0));
        boxW = Math.min(boxW, this.width - 24);
        boxH = Math.max(180, (int) (this.height * Math.max(Limelight.CONFIG.verticalPercent(), 65) / 100.0));
        boxH = Math.min(boxH, this.height - 24);
        boxX = (this.width - boxW) / 2;
        boxY = (this.height - boxH) / 2;

        bodyTop = boxY + 34;
        bodyBottom = boxY + boxH - 34;

        int btnY = boxY + boxH - 26;
        int btnW = Math.min(90, (boxW - PADDING * 2 - 18) / 4);
        int x = boxX + PADDING;

        this.jeiButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.jei"), btn -> {
                if (response != null && !response.jeiDisabled()) {
                    JeiCompat.openRelevantPage(question, response.answer(), response.visionUsed(), response.jeiTarget());
                }
            }).bounds(x, btnY, btnW, 20).build()
        );
        updateJeiButtonState();
        x += btnW + 6;

        this.refreshButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.refresh"), btn -> {
                btn.active = false;
                startRequest(true);
            }).bounds(x, btnY, btnW, 20).build()
        );
        this.refreshButton.active = this.response != null || this.errorMessage != null;
        x += btnW + 6;

        this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.settings"), btn -> {
                if (minecraft != null) minecraft.gui.setScreen(new LimelightConfigScreen(this));
            }).bounds(x, btnY, btnW, 20).build()
        );

        this.addRenderableWidget(
            Button.builder(CommonComponents.GUI_BACK, btn -> this.onClose())
                .bounds(boxX + boxW - PADDING - btnW, btnY, btnW, 20).build()
        );

        rebuildSourceButtons();
    }

    private void updateJeiButtonState() {
        if (jeiButton == null) return;
        if (!JeiCompat.isModLoaded()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.missing")));
        } else if (!JeiCompat.isRuntimeReady()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.not_ready")));
        } else if (this.response == null) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.tooltip")));
        } else if (this.response.jeiDisabled()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.no_match")));
        } else {
            String target = JeiCompat.previewTargetName(question, this.response.answer(), this.response.visionUsed(), this.response.jeiTarget());
            if (target != null) {
                jeiButton.active = true;
                jeiButton.setTooltip(Tooltip.create(Component.literal("Open \"" + target + "\" in JEI.")));
            } else {
                jeiButton.active = false;
                jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.no_match")));
            }
        }
    }

    private void rebuildSourceButtons() {
        for (Button b : sourceButtons) {
            b.setVisible(false);
            this.removeWidget(b);
        }
        sourceButtons.clear();

        if (response == null || response.sources().isEmpty()) return;

        int maxSources = Math.min(response.sources().size(), 6);
        for (int i = 0; i < maxSources; i++) {
            var source = response.sources().get(i);
            String label = "[" + (i + 1) + "] " + shorten(source.title(), 54);
            Button btn = Button.builder(Component.literal(label), b -> UrlOpener.open(source.url()))
                .bounds(boxX + PADDING, 0, boxW - PADDING * 2 - 8, 18)
                .build();
            sourceButtons.add(btn);
            this.addRenderableWidget(btn);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        LimelightTheme theme = LimelightTheme.current();

        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, theme.popupBackground());
        graphics.outline(boxX, boxY, boxW, boxH, theme.borderColor());

        int textWidth = boxW - PADDING * 2 - 8;

        // Header: Question
        String qTitle = "AI: " + question;
        String clipped = this.font.plainSubstrByWidth(qTitle, boxW - PADDING * 2);
        graphics.text(this.font, clipped, boxX + PADDING, boxY + 11, theme.resultEntryTextColor(), false);
        graphics.fill(boxX + PADDING, boxY + 26, boxX + boxW - PADDING, boxY + 27, theme.dividerColor());

        // Scrollable body
        int viewHeight = bodyBottom - bodyTop;
        int y = bodyTop - (int) scrollOffset + 2;

        graphics.enableScissor(boxX + PADDING, bodyTop, boxX + boxW - PADDING, bodyBottom);

        if (errorMessage != null) {
            var lines = this.font.split(Component.literal("Error: " + errorMessage), textWidth);
            for (FormattedCharSequence line : lines) {
                graphics.text(this.font, line, boxX + PADDING, y, 0xFFFF6666, false);
                y += LINE_HEIGHT;
            }
            y += 6;
            var hint = this.font.split(Component.translatable("text.limelight.ai.config_hint"), textWidth);
            for (FormattedCharSequence line : hint) {
                graphics.text(this.font, line, boxX + PADDING, y, theme.sourceExtensionColor(), false);
                y += LINE_HEIGHT;
            }
            contentHeight = (y + (int) scrollOffset) - bodyTop;
        } else if (response == null) {
            int dots = (int) ((System.currentTimeMillis() / 400L) % 4L);
            String base = statusText.replaceAll("\\.+$", "");
            String animated = base + ".".repeat(dots);
            graphics.text(this.font, animated, boxX + PADDING, y, theme.sourceExtensionColor(), false);
            contentHeight = LINE_HEIGHT;
        } else {
            if (response.visionUsed() || response.searchUsed() || response.searchWarning() != null) {
                String badge;
                int badgeColor = theme.sourceExtensionColor();
                if (response.visionUsed() && response.searchUsed()) {
                    badge = "Vision + Web search (" + response.sources().size() + " sources) · " + Limelight.CONFIG.aiModel();
                } else if (response.visionUsed()) {
                    badge = "Vision (screenshot + look context) · " + Limelight.CONFIG.aiModel();
                } else if (response.searchUsed()) {
                    badge = "Web search results included (" + response.sources().size() + " sources) · " + Limelight.CONFIG.aiModel();
                } else {
                    badge = response.searchWarning();
                    badgeColor = 0xFFE6A23C;
                }
                var badgeLines = this.font.split(Component.literal(badge), textWidth);
                for (FormattedCharSequence line : badgeLines) {
                    graphics.text(this.font, line, boxX + PADDING, y, badgeColor, false);
                    y += LINE_HEIGHT;
                }
                y += 4;
            }

            for (String paragraph : response.answer().split("\n")) {
                if (paragraph.isBlank()) {
                    y += LINE_HEIGHT / 2;
                    continue;
                }
                var lines = this.font.split(Component.literal(paragraph), textWidth);
                for (FormattedCharSequence line : lines) {
                    graphics.text(this.font, line, boxX + PADDING, y, theme.resultEntryTextColor(), false);
                    y += LINE_HEIGHT;
                }
            }

            if (!sourceButtons.isEmpty()) {
                y += 8;
                graphics.text(this.font, Component.translatable("text.limelight.ai.sources"), boxX + PADDING, y, theme.sourceExtensionColor(), false);
                y += LINE_HEIGHT + 2;

                for (Button btn : sourceButtons) {
                    btn.setPosition(boxX + PADDING, y);
                    btn.setVisible(y >= bodyTop && (y + btn.getHeight()) <= bodyBottom);
                    y += btn.getHeight() + 3;
                }
            }

            contentHeight = (y + (int) scrollOffset) - bodyTop + 4;
        }

        graphics.disableScissor();

        // Scrollbar
        if (contentHeight > viewHeight && viewHeight > 0) {
            int maxScroll = contentHeight - viewHeight;
            scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));
            int sbX = boxX + boxW - PADDING - 3;
            int thumbH = Math.max(16, (int) ((double) viewHeight / contentHeight * viewHeight));
            int thumbY = bodyTop + (int) (scrollOffset / maxScroll * (viewHeight - thumbH));
            graphics.fill(sbX, bodyTop, sbX + 3, bodyBottom, 0x22888888);
            graphics.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, theme.sourceExtensionColor());
        } else {
            scrollOffset = 0;
        }

        graphics.fill(boxX + PADDING, bodyBottom + 2, boxX + boxW - PADDING, bodyBottom + 3, theme.dividerColor());

        super.extractRenderState(graphics);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int viewHeight = bodyBottom - bodyTop;
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        if (maxScroll > 0) {
            scrollOffset = Math.max(0, Math.min(scrollOffset - verticalAmount * 22.0, maxScroll));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void onClose() {
        requestSeq++;
        CompletableFuture<AiResponse> req = activeRequest;
        if (req != null) req.cancel(true);
        if (Limelight.CONFIG.clearJeiSearchOnClose()) {
            JeiCompat.clearSearchFilter();
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return Limelight.CONFIG.pauseGameWhileInScreen();
    }

    private static String shorten(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return s.substring(0, max - 3) + "...";
    }
}
