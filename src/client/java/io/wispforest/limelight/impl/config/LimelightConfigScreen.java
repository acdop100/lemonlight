package io.wispforest.limelight.impl.config;

import io.wispforest.limelight.api.extension.LimelightExtension;
import io.wispforest.limelight.api.extension.LimelightExtensions;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.builtin.ai.AiExtension;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LimelightConfigScreen extends Screen {
    private static final int CONTENT_WIDTH = 340;
    private static final int ROW_HEIGHT = 24;
    private static final int HEADER_HEIGHT = 32;
    private static final int FOOTER_HEIGHT = 36;

    private final @Nullable Screen parent;

    private boolean pauseGame;
    private boolean implicitWikiSearch;
    private boolean showResultCounter;
    private LimelightConfig.Theme theme;
    private int horizontalPercent;
    private int verticalPercent;
    private boolean clearJeiSearchOnClose;

    private boolean aiShowFallbackEntry;
    private String aiBaseUrl;
    private String aiApiKey;
    private String aiModel;
    private int aiMaxTokens;
    private double aiTemperature;
    private LimelightConfig.ReasoningEffort aiReasoningEffort;
    private LimelightConfig.VisionMode aiVisionMode;
    private boolean aiEnableWebSearch;
    private LimelightConfig.SearchProvider aiSearchProvider;
    private String aiSearchBaseUrl;
    private String aiSearchApiKey;
    private int aiSearchMaxResults;

    private final Map<Identifier, Boolean> enabledExtensions = new HashMap<>();

    private final List<EntryRow> rows = new ArrayList<>();
    private final List<AbstractWidget> bodyWidgets = new ArrayList<>();
    private double scrollOffset = 0;
    private int contentHeight = 0;
    private boolean revealAiKey = false;
    private boolean revealSearchKey = false;
    private @Nullable String aiStatusText = null;
    private int aiStatusColor = 0xFFAAAAAA;
    private boolean aiBusy = false;

    public LimelightConfigScreen(@Nullable Screen parent) {
        super(Component.translatable("text.config.limelight.title"));
        this.parent = parent;

        LimelightConfig c = Limelight.CONFIG;
        pauseGame = c.pauseGameWhileInScreen();
        implicitWikiSearch = c.implicitWikiSearch();
        showResultCounter = c.showResultCounter();
        theme = c.theme();
        horizontalPercent = c.horizontalPercent();
        verticalPercent = c.verticalPercent();
        clearJeiSearchOnClose = c.clearJeiSearchOnClose();

        aiShowFallbackEntry = c.aiShowFallbackEntry();
        aiBaseUrl = c.aiBaseUrl();
        aiApiKey = c.aiApiKey();
        aiModel = c.aiModel();
        aiMaxTokens = c.aiMaxTokens();
        aiTemperature = c.aiTemperature();
        aiReasoningEffort = c.aiReasoningEffort();
        aiVisionMode = c.aiVisionMode();
        aiEnableWebSearch = c.aiEnableWebSearch();
        aiSearchProvider = c.aiSearchProvider();
        aiSearchBaseUrl = c.aiSearchBaseUrl();
        aiSearchApiKey = c.aiSearchApiKey();
        aiSearchMaxResults = c.aiSearchMaxResults();

        enabledExtensions.putAll(c.enabledExtensions());
    }

    @Override
    protected void init() {
        this.clearWidgets();
        rows.clear();
        bodyWidgets.clear();

        int colW = Math.min(CONTENT_WIDTH, this.width - 32);
        int leftX = (this.width - colW) / 2;
        int controlW = Math.min(180, colW / 2 + 10);
        int controlX = leftX + colW - controlW;

        addSection("General");

        addRow("text.config.limelight.option.pauseGameWhileInScreen", "text.config.limelight.option.pauseGameWhileInScreen.tooltip",
            CycleButton.onOffBuilder(pauseGame)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> pauseGame = v));

        addRow("text.config.limelight.option.implicitWikiSearch", "text.config.limelight.option.implicitWikiSearch.tooltip",
            CycleButton.onOffBuilder(implicitWikiSearch)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> implicitWikiSearch = v));

        addRow("text.config.limelight.option.showResultCounter", "text.config.limelight.option.showResultCounter.tooltip",
            CycleButton.onOffBuilder(showResultCounter)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> showResultCounter = v));

        addRow("text.config.limelight.option.theme", "text.config.limelight.option.theme.tooltip",
            CycleButton.<LimelightConfig.Theme>builder(t -> Component.translatable("text.config.limelight.enum.theme." + t.name().toLowerCase()), theme)
                .withValues(LimelightConfig.Theme.values())
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> theme = v));

        addRow("text.config.limelight.option.horizontalPercent", "text.config.limelight.option.horizontalPercent.tooltip",
            intBox(controlX, controlW, horizontalPercent, v -> horizontalPercent = clamp(v, 20, 100)));

        addRow("text.config.limelight.option.verticalPercent", "text.config.limelight.option.verticalPercent.tooltip",
            intBox(controlX, controlW, verticalPercent, v -> verticalPercent = clamp(v, 20, 100)));

        addRow("text.config.limelight.option.clearJeiSearchOnClose", "text.config.limelight.option.clearJeiSearchOnClose.tooltip",
            CycleButton.onOffBuilder(clearJeiSearchOnClose)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> clearJeiSearchOnClose = v));

        addSection("AI & Web Search (OpenAI-Compatible)");

        addRow("text.config.limelight.option.aiShowFallbackEntry", "text.config.limelight.option.aiShowFallbackEntry.tooltip",
            CycleButton.onOffBuilder(aiShowFallbackEntry)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> aiShowFallbackEntry = v));

        addRow("text.config.limelight.option.aiBaseUrl", "text.config.limelight.option.aiBaseUrl.tooltip",
            textBox(controlX, controlW, aiBaseUrl, v -> aiBaseUrl = v, false));

        EditBox aiKeyBox = textBox(controlX, controlW - 46, aiApiKey, v -> aiApiKey = v, !revealAiKey);
        Button aiRevealBtn = Button.builder(Component.literal(revealAiKey ? "Hide" : "Show"), b -> {
            revealAiKey = !revealAiKey;
            this.init();
        }).bounds(controlX + controlW - 42, 0, 42, 20).build();
        addDualRow("text.config.limelight.option.aiApiKey", "text.config.limelight.option.aiApiKey.tooltip", aiKeyBox, aiRevealBtn);

        EditBox aiModelBox = textBox(controlX, controlW - 50, aiModel, v -> aiModel = v, false);
        Button fetchModelsBtn = Button.builder(Component.translatable("text.config.limelight.option.aiFetchModels"), b -> queryModels())
            .bounds(controlX + controlW - 46, 0, 46, 20).build();
        fetchModelsBtn.active = !aiBusy;
        fetchModelsBtn.setTooltip(Tooltip.create(Component.translatable("text.config.limelight.option.aiFetchModels.tooltip")));
        addDualRow("text.config.limelight.option.aiModel", "text.config.limelight.option.aiModel.tooltip", aiModelBox, fetchModelsBtn);

        Button testConnBtn = Button.builder(Component.translatable("text.config.limelight.option.aiTestConnection"), b -> testAiConnection())
            .bounds(controlX, 0, controlW, 20).build();
        testConnBtn.active = !aiBusy;
        addRow("text.config.limelight.option.aiTestConnection.label", "text.config.limelight.option.aiTestConnection.tooltip", testConnBtn);

        if (aiStatusText != null && !aiStatusText.isEmpty()) {
            rows.add(new EntryRow(Component.literal(aiStatusText), null, null, 18, false, aiStatusColor));
        }

        addRow("text.config.limelight.option.aiMaxTokens", "text.config.limelight.option.aiMaxTokens.tooltip",
            intBox(controlX, controlW, aiMaxTokens, v -> aiMaxTokens = clamp(v, 64, 4096)));

        addRow("text.config.limelight.option.aiTemperature", "text.config.limelight.option.aiTemperature.tooltip",
            doubleBox(controlX, controlW, aiTemperature, v -> aiTemperature = Math.max(0.0, Math.min(2.0, v))));

        addRow("text.config.limelight.option.aiReasoningEffort", "text.config.limelight.option.aiReasoningEffort.tooltip",
            CycleButton.<LimelightConfig.ReasoningEffort>builder(e -> Component.literal(e.displayName()), aiReasoningEffort)
                .withValues(LimelightConfig.ReasoningEffort.values())
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> aiReasoningEffort = v));

        addRow("text.config.limelight.option.aiVisionMode", "text.config.limelight.option.aiVisionMode.tooltip",
            CycleButton.<LimelightConfig.VisionMode>builder(m -> Component.literal(m.displayName()), aiVisionMode)
                .withValues(LimelightConfig.VisionMode.values())
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> aiVisionMode = v));

        addRow("text.config.limelight.option.aiEnableWebSearch", "text.config.limelight.option.aiEnableWebSearch.tooltip",
            CycleButton.onOffBuilder(aiEnableWebSearch)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> aiEnableWebSearch = v));

        addRow("text.config.limelight.option.aiSearchProvider", "text.config.limelight.option.aiSearchProvider.tooltip",
            CycleButton.<LimelightConfig.SearchProvider>builder(p -> Component.literal(p.displayName()), aiSearchProvider)
                .withValues(LimelightConfig.SearchProvider.values())
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> aiSearchProvider = v));

        addRow("text.config.limelight.option.aiSearchBaseUrl", "text.config.limelight.option.aiSearchBaseUrl.tooltip",
            textBox(controlX, controlW, aiSearchBaseUrl, v -> aiSearchBaseUrl = v, false));

        EditBox searchKeyBox = textBox(controlX, controlW - 46, aiSearchApiKey, v -> aiSearchApiKey = v, !revealSearchKey);
        Button searchRevealBtn = Button.builder(Component.literal(revealSearchKey ? "Hide" : "Show"), b -> {
            revealSearchKey = !revealSearchKey;
            this.init();
        }).bounds(controlX + controlW - 42, 0, 42, 20).build();
        addDualRow("text.config.limelight.option.aiSearchApiKey", "text.config.limelight.option.aiSearchApiKey.tooltip", searchKeyBox, searchRevealBtn);

        addRow("text.config.limelight.option.aiSearchMaxResults", "text.config.limelight.option.aiSearchMaxResults.tooltip",
            intBox(controlX, controlW, aiSearchMaxResults, v -> aiSearchMaxResults = clamp(v, 1, 10)));

        addSection("Extensions");

        for (LimelightExtension ext : LimelightExtensions.allExtensions()) {
            boolean enabled = enabledExtensions.getOrDefault(ext.id(), true);
            CycleButton<Boolean> toggle = CycleButton.onOffBuilder(enabled)
                .displayOnlyValue()
                .create(controlX, 0, controlW, 20, Component.empty(), (b, v) -> enabledExtensions.put(ext.id(), v));
            Component desc = ext.description();
            if (desc != null) {
                toggle.setTooltip(Tooltip.create(desc));
            }
            addCustomRow(ext.name(), toggle);
        }

        // Compute total content height
        contentHeight = 0;
        for (EntryRow row : rows) {
            row.yOffset = contentHeight;
            contentHeight += row.height;
        }

        // Footer buttons
        int footerY = this.height - 28;
        this.addRenderableWidget(
            Button.builder(CommonComponents.GUI_CANCEL, b -> this.onClose())
                .bounds(this.width / 2 - 155, footerY, 150, 20).build()
        );
        this.addRenderableWidget(
            Button.builder(Component.translatable("text.config.limelight.save"), b -> saveAndClose())
                .bounds(this.width / 2 + 5, footerY, 150, 20).build()
        );

        layoutRows();
    }

    private void addSection(String title) {
        rows.add(new EntryRow(Component.literal(title).withStyle(ChatFormatting.BOLD, ChatFormatting.YELLOW), null, null, 22, true, 0xFFFFD166));
    }

    private void addRow(String labelKey, String tooltipKey, AbstractWidget widget) {
        widget.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        bodyWidgets.add(widget);
        this.addRenderableWidget(widget);
        rows.add(new EntryRow(Component.translatable(labelKey), widget, null, ROW_HEIGHT, false, 0xFFEAEAEA));
    }

    private void addDualRow(String labelKey, String tooltipKey, AbstractWidget primary, AbstractWidget secondary) {
        primary.setTooltip(Tooltip.create(Component.translatable(tooltipKey)));
        bodyWidgets.add(primary);
        bodyWidgets.add(secondary);
        this.addRenderableWidget(primary);
        this.addRenderableWidget(secondary);
        rows.add(new EntryRow(Component.translatable(labelKey), primary, secondary, ROW_HEIGHT, false, 0xFFEAEAEA));
    }

    private void addCustomRow(Component label, AbstractWidget widget) {
        bodyWidgets.add(widget);
        this.addRenderableWidget(widget);
        rows.add(new EntryRow(label, widget, null, ROW_HEIGHT, false, 0xFFEAEAEA));
    }

    private void queryModels() {
        if (aiBusy) return;
        aiBusy = true;
        aiStatusText = "Querying models from " + aiBaseUrl.trim() + "...";
        aiStatusColor = 0xFFFFD166;
        this.init();

        AiExtension.fetchModels(aiBaseUrl, aiApiKey).whenComplete((models, ex) -> {
            if (this.minecraft == null) return;
            this.minecraft.execute(() -> {
                aiBusy = false;
                if (ex != null) {
                    Throwable cause = ex;
                    while (cause.getCause() != null) cause = cause.getCause();
                    String msg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                    aiStatusText = "Model query failed: " + msg;
                    aiStatusColor = 0xFFFF6666;
                    this.init();
                } else {
                    aiStatusText = "Found " + models.size() + " model(s).";
                    aiStatusColor = 0xFF68D391;
                    this.minecraft.gui.setScreen(new ModelSelectScreen(this, models, aiModel, selected -> {
                        this.aiModel = selected;
                        this.aiStatusText = "Selected model: " + selected;
                        this.aiStatusColor = 0xFF68D391;
                    }));
                }
            });
        });
    }

    private void testAiConnection() {
        if (aiBusy) return;
        aiBusy = true;
        aiStatusText = "Testing connection to " + aiBaseUrl.trim() + "...";
        aiStatusColor = 0xFFFFD166;
        this.init();

        AiExtension.testConnection(aiBaseUrl, aiApiKey, aiModel, aiReasoningEffort).whenComplete((result, ex) -> {
            if (this.minecraft == null) return;
            this.minecraft.execute(() -> {
                aiBusy = false;
                if (ex != null) {
                    Throwable cause = ex;
                    while (cause.getCause() != null) cause = cause.getCause();
                    String msg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                    aiStatusText = "Test failed: " + msg;
                    aiStatusColor = 0xFFFF6666;
                } else if (result.ok()) {
                    aiStatusText = result.message();
                    aiStatusColor = 0xFF68D391;
                } else {
                    aiStatusText = "Test failed: " + result.message();
                    aiStatusColor = 0xFFFF6666;
                }
                this.init();
            });
        });
    }

    private EditBox textBox(int x, int w, String value, java.util.function.Consumer<String> setter, boolean masked) {
        EditBox box = new EditBox(this.font, x, 0, w, 20, Component.empty());
        box.setMaxLength(512);
        box.setValue(value);
        if (masked) {
            box.addFormatter((text, offset) -> net.minecraft.util.FormattedCharSequence.forward("*".repeat(text.length()), net.minecraft.network.chat.Style.EMPTY));
        }
        box.setResponder(setter);
        return box;
    }

    private EditBox intBox(int x, int w, int value, java.util.function.IntConsumer setter) {
        EditBox box = new EditBox(this.font, x, 0, w, 20, Component.empty());
        box.setMaxLength(8);
        box.setValue(Integer.toString(value));
        box.setResponder(s -> {
            try {
                setter.accept(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
            }
        });
        return box;
    }

    private EditBox doubleBox(int x, int w, double value, java.util.function.DoubleConsumer setter) {
        EditBox box = new EditBox(this.font, x, 0, w, 20, Component.empty());
        box.setMaxLength(8);
        box.setValue(Double.toString(value));
        box.setResponder(s -> {
            try {
                setter.accept(Double.parseDouble(s.trim()));
            } catch (NumberFormatException ignored) {
            }
        });
        return box;
    }

    private void layoutRows() {
        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;
        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        for (EntryRow row : rows) {
            int y = bodyTop + row.yOffset - (int) scrollOffset;
            boolean inView = y >= bodyTop && (y + 20) <= bodyBottom;
            if (row.widget != null) {
                row.widget.setPosition(row.widget.getX(), y);
                row.widget.setVisible(inView);
            }
            if (row.secondary != null) {
                row.secondary.setPosition(row.secondary.getX(), y);
                row.secondary.setVisible(inView);
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        layoutRows();

        // Dark backdrop for readability
        graphics.fill(0, 0, this.width, this.height, 0xCC111114);
        graphics.fill(0, 0, this.width, HEADER_HEIGHT, 0xAA000000);
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height, 0xAA000000);

        // Title
        int titleW = this.font.width(this.title);
        graphics.text(this.font, this.title, (this.width - titleW) / 2, 12, 0xFFFFFFFF, true);

        int colW = Math.min(CONTENT_WIDTH, this.width - 32);
        int leftX = (this.width - colW) / 2;
        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;

        graphics.enableScissor(0, bodyTop, this.width, bodyBottom);
        for (EntryRow row : rows) {
            int y = bodyTop + row.yOffset - (int) scrollOffset;
            if (y + row.height < bodyTop || y > bodyBottom) continue;
            if (row.isHeader) {
                graphics.text(this.font, row.label, leftX, y + 6, row.labelColor, true);
            } else {
                String clipped = this.font.plainSubstrByWidth(row.label.getString(), row.widget == null ? colW : Math.max(40, colW - 190));
                graphics.text(this.font, clipped, leftX, y + 6, row.labelColor, false);
            }
        }
        graphics.disableScissor();

        // Scrollbar
        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        if (contentHeight > viewHeight) {
            int maxScroll = contentHeight - viewHeight;
            int sbX = leftX + colW + 8;
            int thumbH = Math.max(18, (int) ((double) viewHeight / contentHeight * viewHeight));
            int thumbY = bodyTop + (int) (scrollOffset / maxScroll * (viewHeight - thumbH));
            graphics.fill(sbX, bodyTop, sbX + 4, bodyBottom, 0x33FFFFFF);
            graphics.fill(sbX, thumbY, sbX + 4, thumbY + thumbH, 0xAAFFFFFF);
        }

        super.extractRenderState(graphics);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;
        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        if (maxScroll > 0) {
            scrollOffset = Math.max(0, Math.min(scrollOffset - verticalAmount * 22.0, maxScroll));
            layoutRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;
        if (event.y() >= bodyTop && event.y() <= bodyBottom) {
            return super.mouseClicked(event, doubleClick);
        }
        // Outside body: only allow footer clicks
        if (event.y() > bodyBottom) {
            return super.mouseClicked(event, doubleClick);
        }
        return false;
    }

    private void saveAndClose() {
        LimelightConfig c = Limelight.CONFIG;
        c.pauseGameWhileInScreen(pauseGame);
        c.implicitWikiSearch(implicitWikiSearch);
        c.showResultCounter(showResultCounter);
        c.theme(theme);
        c.horizontalPercent(horizontalPercent);
        c.verticalPercent(verticalPercent);
        c.clearJeiSearchOnClose(clearJeiSearchOnClose);

        c.aiShowFallbackEntry(aiShowFallbackEntry);
        c.aiBaseUrl(aiBaseUrl);
        c.aiApiKey(aiApiKey);
        c.aiModel(aiModel);
        c.aiMaxTokens(aiMaxTokens);
        c.aiTemperature(aiTemperature);
        c.aiReasoningEffort(aiReasoningEffort);
        c.aiVisionMode(aiVisionMode);
        c.aiEnableWebSearch(aiEnableWebSearch);
        c.aiSearchProvider(aiSearchProvider);
        c.aiSearchBaseUrl(aiSearchBaseUrl);
        c.aiSearchApiKey(aiSearchApiKey);
        c.aiSearchMaxResults(aiSearchMaxResults);

        c.enabledExtensions().clear();
        c.enabledExtensions().putAll(enabledExtensions);
        c.notifyExtensionsChanged();
        c.save();

        this.onClose();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static final class EntryRow {
        final Component label;
        final @Nullable AbstractWidget widget;
        final @Nullable AbstractWidget secondary;
        final int height;
        final boolean isHeader;
        final int labelColor;
        int yOffset;

        EntryRow(Component label, @Nullable AbstractWidget widget, @Nullable AbstractWidget secondary, int height, boolean isHeader, int labelColor) {
            this.label = label;
            this.widget = widget;
            this.secondary = secondary;
            this.height = height;
            this.isHeader = isHeader;
            this.labelColor = labelColor;
        }
    }
}
