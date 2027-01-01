package io.wispforest.limelight.impl.builtin.ai;

import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.compat.jei.JeiCompat;
import io.wispforest.limelight.impl.config.LimelightConfigScreen;
import io.wispforest.limelight.impl.config.LimelightTheme;
import io.wispforest.limelight.impl.util.UrlOpener;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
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
    private static final int PANEL_GAP = 8;

    private final @Nullable Screen parent;
    private final String initialQuestion;
    private final @Nullable CompletableFuture<VisionSnapshot> visionSnapshotFuture;

    private final List<Turn> turns = new ArrayList<>();
    private volatile @Nullable CompletableFuture<AiResponse> activeRequest;
    private volatile int requestSeq = 0;
    private boolean requestStarted = false;
    private boolean pendingScrollToBottom = false;

    private double scrollOffset = 0;
    private int contentHeight = 0;
    private int boxX, boxY, boxW, boxH;
    private int bodyTop, bodyBottom;

    // Right-hand recipe preview panel geometry
    private @Nullable JeiCompat.RecipePanelHandle recipePanel;
    private boolean showRecipePanel = false;
    private int recipePanelX, recipePanelY, recipePanelW, recipePanelH;

    private EditBox followUpBox;
    private String followUpDraft = "";
    private Button sendButton;
    private List<Button> sourceButtons = new ArrayList<>();
    private Button jeiButton;
    private Button refreshButton;
    private Button settingsButton;
    private Button backButton;

    // Recipe panel buttons
    private Button recipePrevButton;
    private Button recipeNextButton;
    private Button recipeOpenJeiButton;

    public AiResponseScreen(@Nullable Screen parent, String question) {
        super(Component.translatable("text.limelight.ai.screen_title"));
        this.parent = parent;
        this.initialQuestion = question;
        this.visionSnapshotFuture = VisionCapture.getLastSnapshot();
    }

    private @Nullable Turn latestTurn() {
        return turns.isEmpty() ? null : turns.get(turns.size() - 1);
    }

    private boolean isBusy() {
        Turn last = latestTurn();
        return last != null && last.pending;
    }

    private List<OpenAiClient.ChatMessage> buildHistory(int exclusiveEndIndex) {
        List<OpenAiClient.ChatMessage> history = new ArrayList<>();
        for (int i = 0; i < exclusiveEndIndex && i < turns.size(); i++) {
            Turn t = turns.get(i);
            if (t.response != null) {
                history.add(new OpenAiClient.ChatMessage("user", t.question));
                history.add(new OpenAiClient.ChatMessage("assistant", t.response.answer()));
            }
        }
        return history;
    }

    private void submitFollowUp() {
        if (followUpBox == null || isBusy()) return;
        String text = followUpBox.getValue().trim();
        if (text.isEmpty()) return;

        followUpDraft = "";
        followUpBox.setValue("");
        sendTurn(text, false);
    }

    private void refreshLatestTurn() {
        if (turns.isEmpty()) return;
        Turn last = turns.remove(turns.size() - 1);
        sendTurn(last.question, true);
    }

    private void sendTurn(String question, boolean bypassCache) {
        CompletableFuture<AiResponse> prev = activeRequest;
        if (prev != null) prev.cancel(true);

        int mySeq = ++this.requestSeq;
        List<OpenAiClient.ChatMessage> history = buildHistory(turns.size());
        Turn turn = new Turn(question);
        turns.add(turn);
        pendingScrollToBottom = true;

        updateRecipePanelForLatestTurn();
        rebuildSourceButtons();
        updateControlStates();

        CompletableFuture<VisionSnapshot> snapshotForTurn = history.isEmpty() ? visionSnapshotFuture : null;
        CompletableFuture<AiResponse> future = AiExtension.queryConversation(question, history, bypassCache, snapshotForTurn, s -> {
            if (this.requestSeq == mySeq) {
                turn.statusText = s;
            }
        });
        this.activeRequest = future;
        future.whenComplete((res, ex) -> {
            if (this.requestSeq != mySeq) return;
            Minecraft.getInstance().execute(() -> {
                if (this.requestSeq != mySeq) return;
                turn.pending = false;
                if (ex != null) {
                    Throwable cause = ex;
                    while (cause.getCause() != null) cause = cause.getCause();
                    if (future.isCancelled()) return;
                    LOGGER.warn("AI query failed for '{}'", question, cause);
                    turn.errorMessage = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                } else {
                    turn.response = res;
                }
                pendingScrollToBottom = true;
                updateRecipePanelForLatestTurn();
                rebuildSourceButtons();
                updateControlStates();
                if (followUpBox != null && this.minecraft != null && this.minecraft.gui.screen() == this) {
                    this.setFocused(followUpBox);
                }
            });
        });
    }

    private void updateRecipePanelForLatestTurn() {
        Turn last = latestTurn();
        if (last != null && last.response != null && !last.response.jeiDisabled() && JeiCompat.isRuntimeReady()) {
            this.recipePanel = JeiCompat.createRecipePanel(
                last.question,
                last.response.answer(),
                last.response.visionUsed(),
                last.response.jeiTarget()
            );
        } else {
            this.recipePanel = null;
        }
        updateLayoutGeometry();
    }

    @Override
    protected void init() {
        if (!requestStarted) {
            requestStarted = true;
            sendTurn(initialQuestion, false);
        }

        this.followUpBox = new EditBox(
            this.font,
            0, 0, 100, 20,
            Component.translatable("text.limelight.ai.followup_hint")
        );
        this.followUpBox.setMaxLength(512);
        this.followUpBox.setHint(Component.translatable("text.limelight.ai.followup_hint"));
        this.followUpBox.setValue(followUpDraft);
        this.followUpBox.setResponder(s -> {
            this.followUpDraft = s;
            if (this.sendButton != null) {
                this.sendButton.active = !isBusy() && !s.trim().isEmpty();
            }
        });
        this.addRenderableWidget(this.followUpBox);

        this.sendButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.send"), btn -> submitFollowUp())
                .bounds(0, 0, 54, 20)
                .build()
        );

        this.jeiButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.jei"), btn -> {
                Turn last = latestTurn();
                if (last != null && last.response != null && !last.response.jeiDisabled()) {
                    JeiCompat.openRelevantPage(last.question, last.response.answer(), last.response.visionUsed(), last.response.jeiTarget());
                }
            }).bounds(0, 0, 60, 20).build()
        );

        this.refreshButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.refresh"), btn -> {
                btn.active = false;
                refreshLatestTurn();
            }).bounds(0, 0, 60, 20).build()
        );

        this.settingsButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.settings"), btn -> {
                if (minecraft != null) minecraft.gui.setScreen(new LimelightConfigScreen(this));
            }).bounds(0, 0, 60, 20).build()
        );

        this.backButton = this.addRenderableWidget(
            Button.builder(CommonComponents.GUI_BACK, btn -> this.onClose())
                .bounds(0, 0, 60, 20).build()
        );

        this.recipePrevButton = this.addRenderableWidget(
            Button.builder(Component.literal("<"), btn -> {
                if (recipePanel != null) {
                    recipePanel.prevRecipe();
                    updateLayoutGeometry();
                }
            }).bounds(0, 0, 20, 18).build()
        );

        this.recipeNextButton = this.addRenderableWidget(
            Button.builder(Component.literal(">"), btn -> {
                if (recipePanel != null) {
                    recipePanel.nextRecipe();
                    updateLayoutGeometry();
                }
            }).bounds(0, 0, 20, 18).build()
        );

        this.recipeOpenJeiButton = this.addRenderableWidget(
            Button.builder(Component.translatable("text.limelight.ai.recipe.open_jei"), btn -> {
                Turn last = latestTurn();
                if (last != null && last.response != null && !last.response.jeiDisabled()) {
                    JeiCompat.openRelevantPage(last.question, last.response.answer(), last.response.visionUsed(), last.response.jeiTarget());
                }
            }).bounds(0, 0, 100, 18).build()
        );

        updateLayoutGeometry();
        updateControlStates();
        rebuildSourceButtons();
    }

    private void updateLayoutGeometry() {
        int desiredAiW = Math.max(250, (int) (this.width * Math.max(Limelight.CONFIG.horizontalPercent(), 52) / 100.0));
        desiredAiW = Math.min(desiredAiW, this.width - 24);

        boolean canFitSidePanel = recipePanel != null && this.width >= 430;
        this.showRecipePanel = canFitSidePanel;

        if (canFitSidePanel) {
            int maxPanelW = Math.min(230, Math.max(150, this.width - 24 - 230 - PANEL_GAP));
            recipePanelW = Math.max(146, Math.min(maxPanelW, recipePanel.recipeWidth() + 28));
            boxW = Math.min(desiredAiW, this.width - 24 - recipePanelW - PANEL_GAP);
            boxW = Math.max(220, boxW);
            int totalW = boxW + PANEL_GAP + recipePanelW;
            boxX = (this.width - totalW) / 2;
            recipePanelX = boxX + boxW + PANEL_GAP;
        } else {
            boxW = desiredAiW;
            boxX = (this.width - boxW) / 2;
        }

        boxH = Math.max(200, (int) (this.height * Math.max(Limelight.CONFIG.verticalPercent(), 70) / 100.0));
        boxH = Math.min(boxH, this.height - 24);
        boxY = (this.height - boxH) / 2;

        bodyTop = boxY + 34;
        bodyBottom = boxY + boxH - 60;

        if (followUpBox != null && sendButton != null) {
            int inputY = boxY + boxH - 52;
            int sendW = 54;
            int inputW = Math.max(60, boxW - PADDING * 2 - sendW - 6);
            followUpBox.setPosition(boxX + PADDING, inputY);
            followUpBox.setSize(inputW, 20);
            sendButton.setPosition(boxX + PADDING + inputW + 6, inputY);
            sendButton.setSize(sendW, 20);
        }

        if (jeiButton != null && refreshButton != null && settingsButton != null && backButton != null) {
            int btnY = boxY + boxH - 26;
            int btnW = Math.max(40, Math.min(90, (boxW - PADDING * 2 - 18) / 4));
            int x = boxX + PADDING;
            jeiButton.setPosition(x, btnY);
            jeiButton.setSize(btnW, 20);
            x += btnW + 6;
            refreshButton.setPosition(x, btnY);
            refreshButton.setSize(btnW, 20);
            x += btnW + 6;
            settingsButton.setPosition(x, btnY);
            settingsButton.setSize(btnW, 20);
            backButton.setPosition(boxX + boxW - PADDING - btnW, btnY);
            backButton.setSize(btnW, 20);
        }

        if (showRecipePanel && recipePanel != null) {
            boolean hasMultiple = recipePanel.recipeCount() > 1;
            int navRowH = hasMultiple ? 22 : 0;
            int openBtnH = 22;
            int contentH = recipePanel.recipeHeight() + 18;
            recipePanelH = Math.min(boxH, Math.max(120, 34 + contentH + navRowH + openBtnH + 10));
            recipePanelY = boxY + (boxH - recipePanelH) / 2;

            int bottomY = recipePanelY + recipePanelH - 24;
            if (recipeOpenJeiButton != null) {
                recipeOpenJeiButton.setPosition(recipePanelX + 10, bottomY);
                recipeOpenJeiButton.setSize(recipePanelW - 20, 18);
                recipeOpenJeiButton.setVisible(true);
            }
            if (recipePrevButton != null && recipeNextButton != null) {
                int navY = bottomY - 22;
                recipePrevButton.setPosition(recipePanelX + 10, navY);
                recipeNextButton.setPosition(recipePanelX + recipePanelW - 30, navY);
                recipePrevButton.setVisible(hasMultiple);
                recipeNextButton.setVisible(hasMultiple);
            }
        } else {
            if (recipeOpenJeiButton != null) recipeOpenJeiButton.setVisible(false);
            if (recipePrevButton != null) recipePrevButton.setVisible(false);
            if (recipeNextButton != null) recipeNextButton.setVisible(false);
        }
    }

    private void updateControlStates() {
        boolean busy = isBusy();
        if (followUpBox != null) {
            followUpBox.setEditable(!busy);
        }
        if (sendButton != null) {
            sendButton.active = !busy && followUpBox != null && !followUpBox.getValue().trim().isEmpty();
        }
        if (refreshButton != null) {
            refreshButton.active = !busy && !turns.isEmpty();
        }
        updateJeiButtonState();
    }

    private void updateJeiButtonState() {
        if (jeiButton == null) return;
        Turn last = latestTurn();
        AiResponse latestResp = last != null ? last.response : null;

        if (!JeiCompat.isModLoaded()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.missing")));
        } else if (!JeiCompat.isRuntimeReady()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.not_ready")));
        } else if (latestResp == null) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.tooltip")));
        } else if (latestResp.jeiDisabled()) {
            jeiButton.active = false;
            jeiButton.setTooltip(Tooltip.create(Component.translatable("text.limelight.ai.jei.no_match")));
        } else {
            String target = JeiCompat.previewTargetName(last.question, latestResp.answer(), latestResp.visionUsed(), latestResp.jeiTarget());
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

        Turn last = latestTurn();
        if (last == null || last.response == null || last.response.sources().isEmpty()) return;

        int maxSources = Math.min(last.response.sources().size(), 6);
        for (int i = 0; i < maxSources; i++) {
            var source = last.response.sources().get(i);
            String label = "[" + (i + 1) + "] " + shorten(source.title(), 54);
            Button btn = Button.builder(Component.literal(label), b -> UrlOpener.open(source.url()))
                .bounds(boxX + PADDING, 0, Math.max(80, boxW - PADDING * 2 - 8), 18)
                .build();
            sourceButtons.add(btn);
            this.addRenderableWidget(btn);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (showRecipePanel && recipePanel != null) {
            recipePanel.tick();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        LimelightTheme theme = LimelightTheme.current();

        // Main AI conversation box
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, theme.popupBackground());
        graphics.outline(boxX, boxY, boxW, boxH, theme.borderColor());

        int textWidth = boxW - PADDING * 2 - 8;

        // Header
        String qTitle = turns.size() <= 1
            ? "AI: " + initialQuestion
            : "AI Conversation (" + turns.size() + " turns) · " + initialQuestion;
        String clipped = this.font.plainSubstrByWidth(qTitle, boxW - PADDING * 2);
        graphics.text(this.font, clipped, boxX + PADDING, boxY + 11, theme.resultEntryTextColor(), false);
        graphics.fill(boxX + PADDING, boxY + 26, boxX + boxW - PADDING, boxY + 27, theme.dividerColor());

        // Scrollable conversation body
        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        int y = bodyTop - (int) scrollOffset + 2;

        graphics.enableScissor(boxX + PADDING, bodyTop, boxX + boxW - PADDING, bodyBottom);

        for (int ti = 0; ti < turns.size(); ti++) {
            Turn turn = turns.get(ti);
            boolean isLast = ti == turns.size() - 1;

            if (ti > 0) {
                y += 4;
                graphics.fill(boxX + PADDING, y, boxX + boxW - PADDING - 8, y + 1, theme.dividerColor());
                y += 6;
            }

            var qLines = this.font.split(Component.literal("You: " + turn.question), textWidth);
            for (FormattedCharSequence line : qLines) {
                graphics.text(this.font, line, boxX + PADDING, y, theme.focusOutlineColor(), false);
                y += LINE_HEIGHT;
            }
            y += 2;

            if (turn.errorMessage != null) {
                var lines = this.font.split(Component.literal("Error: " + turn.errorMessage), textWidth);
                for (FormattedCharSequence line : lines) {
                    graphics.text(this.font, line, boxX + PADDING, y, 0xFFFF6666, false);
                    y += LINE_HEIGHT;
                }
                y += 4;
                var hint = this.font.split(Component.translatable("text.limelight.ai.config_hint"), textWidth);
                for (FormattedCharSequence line : hint) {
                    graphics.text(this.font, line, boxX + PADDING, y, theme.sourceExtensionColor(), false);
                    y += LINE_HEIGHT;
                }
            } else if (turn.response == null) {
                int dots = (int) ((System.currentTimeMillis() / 400L) % 4L);
                String base = turn.statusText.replaceAll("\\.+$", "");
                String animated = base + ".".repeat(dots);
                graphics.text(this.font, animated, boxX + PADDING, y, theme.sourceExtensionColor(), false);
                y += LINE_HEIGHT;
            } else {
                AiResponse response = turn.response;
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
                    y += 3;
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

                if (isLast && !sourceButtons.isEmpty()) {
                    y += 8;
                    graphics.text(this.font, Component.translatable("text.limelight.ai.sources"), boxX + PADDING, y, theme.sourceExtensionColor(), false);
                    y += LINE_HEIGHT + 2;

                    for (Button btn : sourceButtons) {
                        btn.setPosition(boxX + PADDING, y);
                        btn.setSize(Math.max(80, boxW - PADDING * 2 - 8), 18);
                        btn.setVisible(y >= bodyTop && (y + btn.getHeight()) <= bodyBottom);
                        y += btn.getHeight() + 3;
                    }
                }
            }
            y += 4;
        }

        contentHeight = (y + (int) scrollOffset) - bodyTop + 2;
        if (pendingScrollToBottom) {
            pendingScrollToBottom = false;
            scrollOffset = Math.max(0, contentHeight - viewHeight);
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

        // Right-hand Recipe Preview Panel
        if (showRecipePanel && recipePanel != null) {
            graphics.fill(recipePanelX, recipePanelY, recipePanelX + recipePanelW, recipePanelY + recipePanelH, theme.popupBackground());
            graphics.outline(recipePanelX, recipePanelY, recipePanelW, recipePanelH, theme.borderColor());

            String itemTitle = this.font.plainSubstrByWidth(recipePanel.itemName(), recipePanelW - 18);
            graphics.text(this.font, itemTitle, recipePanelX + 10, recipePanelY + 9, theme.resultEntryTextColor(), false);
            String catTitle = this.font.plainSubstrByWidth(recipePanel.categoryTitle(), recipePanelW - 18);
            graphics.text(this.font, catTitle, recipePanelX + 10, recipePanelY + 20, theme.sourceExtensionColor(), false);
            graphics.fill(recipePanelX + 10, recipePanelY + 31, recipePanelX + recipePanelW - 10, recipePanelY + 32, theme.dividerColor());

            boolean hasMultiple = recipePanel.recipeCount() > 1;
            int topArea = recipePanelY + 36;
            int bottomArea = recipePanelY + recipePanelH - 28 - (hasMultiple ? 22 : 0);
            int availH = Math.max(1, bottomArea - topArea);

            int recX = recipePanelX + (recipePanelW - recipePanel.recipeWidth()) / 2;
            int recY = topArea + Math.max(0, (availH - recipePanel.recipeHeight()) / 2);

            // Light neutral backing behind JEI recipe sprites so dark-theme text/borders remain crisp
            graphics.fill(recX - 4, recY - 4, recX + recipePanel.recipeWidth() + 4, recY + recipePanel.recipeHeight() + 4, 0xFFC6C6C6);
            graphics.outline(recX - 4, recY - 4, recipePanel.recipeWidth() + 8, recipePanel.recipeHeight() + 8, 0xFF555555);

            recipePanel.render(graphics, recX, recY);

            if (hasMultiple) {
                String counter = (recipePanel.recipeIndex() + 1) + " / " + recipePanel.recipeCount();
                int cw = this.font.width(counter);
                int navY = recipePanelY + recipePanelH - 24 - 22 + 5;
                graphics.text(this.font, counter, recipePanelX + (recipePanelW - cw) / 2, navY, theme.resultEntryTextColor(), false);
            }
        }

        super.extractRenderState(graphics);

        // Render JEI recipe slot hover tooltips on top of everything
        if (showRecipePanel && recipePanel != null) {
            recipePanel.renderOverlays(graphics);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.followUpBox != null && this.followUpBox.isFocused()) {
            int key = event.key();
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                submitFollowUp();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int viewHeight = bodyBottom - bodyTop;
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        if (maxScroll > 0 && mouseX >= boxX && mouseX <= boxX + boxW) {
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

    private static final class Turn {
        final String question;
        volatile String statusText = "Starting...";
        volatile boolean pending = true;
        volatile @Nullable AiResponse response;
        volatile @Nullable String errorMessage;

        Turn(String question) {
            this.question = question;
        }
    }
}
