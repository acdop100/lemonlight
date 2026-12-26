package io.wispforest.limelight.impl.config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class ModelSelectScreen extends Screen {
    private static final int CONTENT_WIDTH = 340;
    private static final int HEADER_HEIGHT = 56;
    private static final int FOOTER_HEIGHT = 36;
    private static final int ROW_HEIGHT = 22;

    private final @Nullable Screen parent;
    private final List<String> allModels;
    private final String currentModel;
    private final Consumer<String> onSelect;

    private EditBox filterBox;
    private String filterText = "";
    private final List<Button> modelButtons = new ArrayList<>();
    private double scrollOffset = 0;
    private int contentHeight = 0;

    public ModelSelectScreen(@Nullable Screen parent, List<String> models, String currentModel, Consumer<String> onSelect) {
        super(Component.translatable("text.config.limelight.models.title"));
        this.parent = parent;
        this.allModels = models;
        this.currentModel = currentModel;
        this.onSelect = onSelect;
    }

    @Override
    protected void init() {
        this.clearWidgets();

        int colW = Math.min(CONTENT_WIDTH, this.width - 32);
        int leftX = (this.width - colW) / 2;

        this.filterBox = new EditBox(this.font, leftX, 28, colW, 20, Component.translatable("text.config.limelight.models.filter"));
        this.filterBox.setMaxLength(128);
        this.filterBox.setHint(Component.translatable("text.config.limelight.models.filter"));
        this.filterBox.setValue(filterText);
        this.filterBox.setResponder(s -> {
            this.filterText = s;
            this.scrollOffset = 0;
            rebuildModelButtons();
        });
        this.addRenderableWidget(this.filterBox);
        this.setInitialFocus(this.filterBox);

        this.addRenderableWidget(
            Button.builder(CommonComponents.GUI_CANCEL, b -> this.onClose())
                .bounds(this.width / 2 - 75, this.height - 28, 150, 20).build()
        );

        rebuildModelButtons();
    }

    private void rebuildModelButtons() {
        for (Button b : modelButtons) {
            b.setVisible(false);
            this.removeWidget(b);
        }
        modelButtons.clear();

        int colW = Math.min(CONTENT_WIDTH, this.width - 32);
        int leftX = (this.width - colW) / 2;
        String needle = filterText.trim().toLowerCase(Locale.ROOT);

        for (String model : allModels) {
            if (!needle.isEmpty() && !model.toLowerCase(Locale.ROOT).contains(needle)) continue;
            String label = model.equals(currentModel) ? "● " + model : model;
            Button btn = Button.builder(Component.literal(label), b -> {
                onSelect.accept(model);
                this.onClose();
            }).bounds(leftX, 0, colW, 20).build();
            modelButtons.add(btn);
            this.addRenderableWidget(btn);
        }

        contentHeight = modelButtons.size() * ROW_HEIGHT;
        layoutButtons();
    }

    private void layoutButtons() {
        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;
        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        for (int i = 0; i < modelButtons.size(); i++) {
            Button btn = modelButtons.get(i);
            int y = bodyTop + i * ROW_HEIGHT - (int) scrollOffset;
            btn.setPosition(btn.getX(), y);
            btn.setVisible(y >= bodyTop && (y + 20) <= bodyBottom);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        layoutButtons();

        graphics.fill(0, 0, this.width, this.height, 0xCC111114);
        graphics.fill(0, 0, this.width, HEADER_HEIGHT, 0xAA000000);
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height, 0xAA000000);

        String titleText = this.title.getString() + " (" + modelButtons.size() + "/" + allModels.size() + ")";
        int titleW = this.font.width(titleText);
        graphics.text(this.font, titleText, (this.width - titleW) / 2, 10, 0xFFFFFFFF, true);

        int bodyTop = HEADER_HEIGHT;
        int bodyBottom = this.height - FOOTER_HEIGHT;
        if (modelButtons.isEmpty()) {
            Component empty = Component.translatable("text.config.limelight.models.empty");
            int ew = this.font.width(empty);
            graphics.text(this.font, empty, (this.width - ew) / 2, bodyTop + 20, 0xFFAAAAAA, false);
        }

        int viewHeight = Math.max(1, bodyBottom - bodyTop);
        if (contentHeight > viewHeight) {
            int maxScroll = contentHeight - viewHeight;
            int colW = Math.min(CONTENT_WIDTH, this.width - 32);
            int sbX = (this.width + colW) / 2 + 8;
            int thumbH = Math.max(18, (int) ((double) viewHeight / contentHeight * viewHeight));
            int thumbY = bodyTop + (int) (scrollOffset / maxScroll * (viewHeight - thumbH));
            graphics.fill(sbX, bodyTop, sbX + 4, bodyBottom, 0x33FFFFFF);
            graphics.fill(sbX, thumbY, sbX + 4, thumbY + thumbH, 0xAAFFFFFF);
        }

        super.extractRenderState(graphics);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int viewHeight = Math.max(1, (this.height - FOOTER_HEIGHT) - HEADER_HEIGHT);
        int maxScroll = Math.max(0, contentHeight - viewHeight);
        if (maxScroll > 0) {
            scrollOffset = Math.max(0, Math.min(scrollOffset - verticalAmount * 22.0, maxScroll));
            layoutButtons();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }
}
