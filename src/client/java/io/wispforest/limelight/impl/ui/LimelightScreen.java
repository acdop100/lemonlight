package io.wispforest.limelight.impl.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.wispforest.limelight.api.entry.ExpandableResultEntry;
import io.wispforest.limelight.api.entry.InvokeResultEntry;
import io.wispforest.limelight.api.entry.ResultEntry;
import io.wispforest.limelight.api.entry.SetSearchTextEntry;
import io.wispforest.limelight.api.entry.ToggleResultEntry;
import io.wispforest.limelight.api.util.CancellationTokenSource;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.ResultGatherContextImpl;
import io.wispforest.limelight.impl.ResultGatherer;
import io.wispforest.limelight.impl.builtin.ai.AiExtension;
import io.wispforest.limelight.impl.compat.jei.JeiCompat;
import io.wispforest.limelight.impl.config.LimelightTheme;
import io.wispforest.limelight.impl.util.Observable;
import io.wispforest.limelight.impl.util.ReactiveUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class LimelightScreen extends Screen {
    private static String LAST_SEARCH_TEXT = "";

    private static final int PADDING = 6;
    private static final int SEARCH_ROW_HEIGHT = 22;
    private static final int ROW_PAD_Y = 3;
    private static final int ROW_PAD_X = 4;
    private static final int LINE_HEIGHT = 10;

    private EditBox searchBox;
    private @Nullable CancellationTokenSource resultsTokenSource;
    private final List<ResultEntry> rawResults = new CopyOnWriteArrayList<>();
    private final Set<String> expandedIds = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();

    private int selectedIndex = -1;
    private double scrollOffset = 0;
    private int totalContentHeight = 0;

    private int boxX, boxY, boxW, boxH;
    private int listTop, listBottom;

    private Observable<String> searchObservable;

    public LimelightScreen() {
        super(Component.literal("Limelight"));
    }

    @Override
    protected void init() {
        boxW = Math.max(220, (int) (this.width * Limelight.CONFIG.horizontalPercent() / 100.0));
        boxW = Math.min(boxW, this.width - 16);
        boxH = Math.max(120, (int) (this.height * Limelight.CONFIG.verticalPercent() / 100.0));
        boxH = Math.min(boxH, this.height - 16);
        boxX = (this.width - boxW) / 2;
        boxY = (this.height - boxH) / 2;

        listTop = boxY + SEARCH_ROW_HEIGHT + 5;
        listBottom = boxY + boxH - PADDING;

        int counterReserve = Limelight.CONFIG.showResultCounter() ? 32 : 0;
        int searchX = boxX + PADDING + 14;
        int searchW = Math.max(60, boxW - PADDING * 2 - 14 - counterReserve);

        String initialText = searchBox != null ? searchBox.getValue() : LAST_SEARCH_TEXT;

        this.searchBox = new EditBox(this.font, searchX, boxY + 8, searchW, 14, Component.translatable("text.limelight.search_hint"));
        this.searchBox.setMaxLength(Integer.MAX_VALUE);
        this.searchBox.setBordered(false);
        this.searchBox.setTextShadow(false);
        this.searchBox.setTextColor(LimelightTheme.current().searchBoxColor());
        this.searchBox.setHint(Component.translatable("text.limelight.search_hint"));
        this.searchBox.setValue(initialText);
        this.searchBox.moveCursorToEnd(false);
        this.searchBox.setHighlightPos(0);

        this.searchObservable = Observable.of(initialText);
        this.searchBox.setResponder(this.searchObservable::set);

        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);

        if (this.minecraft != null) {
            ReactiveUtils.throttle(this.searchObservable, TimeUnit.MILLISECONDS.toNanos(100), this.minecraft)
                .observe(this::rebuildSearch);
        }

        rebuildSearch(initialText);
    }

    private void rebuildSearch(String searchText) {
        if (resultsTokenSource != null) resultsTokenSource.cancel();
        resultsTokenSource = new CancellationTokenSource();
        CancellationTokenSource myToken = resultsTokenSource;

        rawResults.clear();
        expandedIds.clear();
        selectedIndex = -1;
        scrollOffset = 0;

        if (searchText.isEmpty()) {
            rebuildRows();
            updateSuggestion();
            return;
        }

        var ctx = new ResultGatherContextImpl(searchText, myToken.token());
        boolean[] scheduled = {false};

        Consumer<ResultEntry> consumer = entry -> {
            if (myToken.token().cancelled()) return;
            rawResults.add(entry);
            if (!scheduled[0] && this.minecraft != null) {
                scheduled[0] = true;
                this.minecraft.execute(() -> {
                    scheduled[0] = false;
                    if (myToken != resultsTokenSource || myToken.token().cancelled()) return;
                    rebuildRows();
                });
            }
        };

        ResultGatherer.findResults(ctx, consumer);
        rebuildRows();
        updateSuggestion();
    }

    private void rebuildRows() {
        List<ResultEntry> sorted = new ArrayList<>(rawResults);
        sorted.sort(Comparator.comparingInt(entry -> {
            int pos = Limelight.ENTRY_USES.indexOf(entry.entryId());
            if (pos != -1) return pos;
            if (entry instanceof AiExtension.AskAiEntry ai && !ai.fromBang()) {
                return Limelight.ENTRY_USES.capacity() + 1;
            }
            return Limelight.ENTRY_USES.capacity();
        }));

        rows.clear();
        int rowWidth = boxW - PADDING * 2 - 6;

        for (ResultEntry entry : sorted) {
            addRow(entry, false, rowWidth);
            if (entry instanceof ExpandableResultEntry expandable && expandedIds.contains(entry.entryId())) {
                for (ResultEntry child : expandable.children()) {
                    addRow(child, true, rowWidth - 10);
                }
            }
        }

        if (rows.isEmpty()) {
            selectedIndex = -1;
        } else if (selectedIndex >= rows.size()) {
            selectedIndex = rows.size() - 1;
        }

        totalContentHeight = 0;
        for (Row row : rows) {
            row.y = totalContentHeight;
            totalContentHeight += row.height;
        }

        int viewHeight = Math.max(1, listBottom - listTop);
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, totalContentHeight - viewHeight)));
    }

    private void addRow(ResultEntry entry, boolean isChild, int maxTextWidth) {
        LimelightTheme theme = LimelightTheme.current();
        int extraRight = 0;
        if (entry instanceof ToggleResultEntry) extraRight = 18;
        else if (entry instanceof ExpandableResultEntry && !isChild) extraRight = 14;

        Component prefix = Component.empty()
            .append(entry.prefix())
            .withColor(isChild ? theme.childSourceExtensionColor() : theme.sourceExtensionColor());

        Component full = Component.empty()
            .append(prefix)
            .append(" ")
            .append(Component.empty().append(entry.text()).withColor(theme.resultEntryTextColor()));

        int wrapWidth = Math.max(40, maxTextWidth - ROW_PAD_X * 2 - extraRight);
        List<FormattedCharSequence> lines = this.font.split(full, wrapWidth);
        if (lines.isEmpty()) lines = List.of(FormattedCharSequence.EMPTY);

        int height = lines.size() * LINE_HEIGHT + ROW_PAD_Y * 2;
        int prefixWidth = this.font.width(prefix);
        rows.add(new Row(entry, isChild, lines, height, prefixWidth));
    }

    private void runRow(Row row) {
        ResultEntry entry = row.entry;
        Limelight.ENTRY_USES.bump(entry.entryId());

        switch (entry) {
            case InvokeResultEntry invoke -> {
                if (invoke.closesScreen()) this.onClose();
                invoke.run();
            }
            case SetSearchTextEntry setSearchText -> {
                String newText = setSearchText.newSearchText();
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> {
                        this.searchBox.setValue(newText);
                        this.searchBox.moveCursorToEnd(false);
                        this.searchBox.setHighlightPos(newText.length());
                        this.setFocused(this.searchBox);
                    });
                }
            }
            case ToggleResultEntry toggle -> toggle.setValue(!toggle.getValue());
            case ExpandableResultEntry ignored -> {
                if (!row.isChild) {
                    if (!expandedIds.add(entry.entryId())) {
                        expandedIds.remove(entry.entryId());
                    }
                    rebuildRows();
                }
            }
        }
    }

    private void updateSuggestion() {
        if (selectedIndex >= 0 && selectedIndex < rows.size()) {
            ResultEntry entry = rows.get(selectedIndex).entry;
            if (entry instanceof SetSearchTextEntry setSearchText) {
                String newText = setSearchText.newSearchText();
                String current = this.searchBox.getValue();
                this.searchBox.setSuggestion(newText.startsWith(current) ? newText.substring(current.length()) : null);
                return;
            }
        }
        this.searchBox.setSuggestion(null);
    }

    private void ensureSelectedVisible() {
        if (selectedIndex < 0 || selectedIndex >= rows.size()) return;
        Row row = rows.get(selectedIndex);
        int viewHeight = Math.max(1, listBottom - listTop);
        if (row.y < scrollOffset) {
            scrollOffset = row.y;
        } else if (row.y + row.height > scrollOffset + viewHeight) {
            scrollOffset = row.y + row.height - viewHeight;
        }
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, totalContentHeight - viewHeight)));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        LimelightTheme theme = LimelightTheme.current();

        // Popup backdrop & border
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, theme.popupBackground());
        graphics.outline(boxX, boxY, boxW, boxH, theme.borderColor());

        // Minimal magnifying glass icon (no owo texture dependency!)
        int iconX = boxX + PADDING + 1;
        int iconY = boxY + 8;
        graphics.outline(iconX, iconY, 7, 7, theme.sourceExtensionColor());
        graphics.fill(iconX + 6, iconY + 6, iconX + 8, iconY + 8, theme.sourceExtensionColor());
        graphics.fill(iconX + 8, iconY + 8, iconX + 10, iconY + 10, theme.sourceExtensionColor());

        // Result counter
        if (Limelight.CONFIG.showResultCounter() && !rows.isEmpty()) {
            String count = Integer.toString(rows.size());
            int cw = this.font.width(count);
            graphics.text(this.font, count, boxX + boxW - PADDING - cw, boxY + 8, theme.resultCounterColor(), false);
        }

        // Render searchBox (and other widgets)
        super.extractRenderState(graphics);

        // Divider line
        if (!rows.isEmpty()) {
            graphics.fill(boxX + PADDING, boxY + SEARCH_ROW_HEIGHT + 2, boxX + boxW - PADDING, boxY + SEARCH_ROW_HEIGHT + 3, theme.dividerColor());
        }

        // Scrollable results list
        int viewHeight = listBottom - listTop;
        int rowX = boxX + PADDING;
        int rowW = boxW - PADDING * 2 - (totalContentHeight > viewHeight ? 6 : 0);
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        List<Component> pendingTooltip = null;

        graphics.enableScissor(boxX + PADDING, listTop, boxX + boxW - PADDING, listBottom);

        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = listTop + row.y - (int) scrollOffset;
            if (y + row.height < listTop) continue;
            if (y > listBottom) break;

            int indent = row.isChild ? 10 : 0;
            int rx = rowX + indent;
            int rw = rowW - indent;

            boolean hovered = mouseX >= rx && mouseX < rx + rw && mouseY >= Math.max(y, listTop) && mouseY < Math.min(y + row.height, listBottom);
            boolean selected = i == selectedIndex;

            if (row.isChild) {
                graphics.fill(rx, y, rx + rw, y + row.height, theme.childBackgroundColor());
            }
            if (selected) {
                graphics.fill(rx, y, rx + rw, y + row.height, theme.focusBackgroundColor());
                graphics.outline(rx, y, rw, row.height, theme.focusOutlineColor());
            } else if (hovered) {
                graphics.fill(rx, y, rx + rw, y + row.height, 0x16888888);
            }

            int ty = y + ROW_PAD_Y;
            for (FormattedCharSequence line : row.lines) {
                graphics.text(this.font, line, rx + ROW_PAD_X, ty, theme.resultEntryTextColor(), false);
                ty += LINE_HEIGHT;
            }

            // Toggle checkbox indicator
            if (row.entry instanceof ToggleResultEntry toggle) {
                int cx = rx + rw - 13;
                int cy = y + (row.height - 9) / 2;
                graphics.outline(cx, cy, 9, 9, theme.sourceExtensionColor());
                if (toggle.getValue()) {
                    graphics.fill(cx + 2, cy + 2, cx + 7, cy + 7, theme.focusOutlineColor());
                }
            }

            // Expandable chevron indicator
            if (row.entry instanceof ExpandableResultEntry && !row.isChild) {
                String chev = expandedIds.contains(row.entry.entryId()) ? "v" : ">";
                int cx = rx + rw - 10;
                int cy = y + (row.height - 8) / 2;
                graphics.text(this.font, chev, cx, cy, theme.sourceExtensionColor(), false);
            }

            // Tooltip on prefix hover
            if (hovered && mouseX >= rx + ROW_PAD_X && mouseX <= rx + ROW_PAD_X + row.prefixWidth && mouseY <= y + ROW_PAD_Y + LINE_HEIGHT) {
                pendingTooltip = row.entry.extension().tooltip();
            }
        }

        graphics.disableScissor();

        // Scrollbar
        if (totalContentHeight > viewHeight && viewHeight > 0) {
            int maxScroll = totalContentHeight - viewHeight;
            int sbX = boxX + boxW - PADDING - 3;
            int thumbH = Math.max(14, (int) ((double) viewHeight / totalContentHeight * viewHeight));
            int thumbY = listTop + (int) (scrollOffset / maxScroll * (viewHeight - thumbH));
            graphics.fill(sbX, listTop, sbX + 3, listBottom, 0x22888888);
            graphics.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, theme.sourceExtensionColor());
        }

        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            List<FormattedCharSequence> seq = new ArrayList<>();
            for (Component c : pendingTooltip) {
                seq.addAll(this.font.split(c, 220));
            }
            graphics.setTooltipForNextFrame(this.font, seq, mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();

        if (key == InputConstants.KEY_ESCAPE) {
            this.onClose();
            return true;
        }

        if (key == InputConstants.KEY_DOWN) {
            if (!rows.isEmpty()) {
                selectedIndex = (selectedIndex + 1) % rows.size();
                ensureSelectedVisible();
                updateSuggestion();
            }
            return true;
        }

        if (key == InputConstants.KEY_UP) {
            if (!rows.isEmpty()) {
                selectedIndex = selectedIndex <= 0 ? rows.size() - 1 : selectedIndex - 1;
                ensureSelectedVisible();
                updateSuggestion();
            }
            return true;
        }

        if (key == InputConstants.KEY_TAB) {
            if (!rows.isEmpty()) {
                if (event.hasShiftDown()) {
                    selectedIndex = selectedIndex <= 0 ? rows.size() - 1 : selectedIndex - 1;
                } else {
                    selectedIndex = (selectedIndex + 1) % rows.size();
                }
                ensureSelectedVisible();
                updateSuggestion();
            }
            return true;
        }

        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (!rows.isEmpty()) {
                int idx = selectedIndex >= 0 ? selectedIndex : 0;
                runRow(rows.get(idx));
            }
            return true;
        }

        this.setFocused(this.searchBox);
        return this.searchBox.keyPressed(event) || super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        this.setFocused(this.searchBox);
        return this.searchBox.charTyped(event) || super.charTyped(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.isLeftMouse()) {
            double mx = event.x();
            double my = event.y();

            if (mx >= boxX + PADDING && mx < boxX + boxW - PADDING && my >= listTop && my < listBottom) {
                for (int i = 0; i < rows.size(); i++) {
                    Row row = rows.get(i);
                    int y = listTop + row.y - (int) scrollOffset;
                    if (my >= y && my < y + row.height) {
                        selectedIndex = i;
                        runRow(row);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int viewHeight = Math.max(1, listBottom - listTop);
        int maxScroll = Math.max(0, totalContentHeight - viewHeight);
        if (maxScroll > 0) {
            scrollOffset = Math.max(0, Math.min(scrollOffset - verticalAmount * 18.0, maxScroll));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean isPauseScreen() {
        return Limelight.CONFIG.pauseGameWhileInScreen();
    }

    @Override
    public void removed() {
        super.removed();
        if (this.searchBox != null) {
            LAST_SEARCH_TEXT = this.searchBox.getValue();
        }
        if (this.resultsTokenSource != null) {
            this.resultsTokenSource.cancel();
        }
        if (Limelight.CONFIG.clearJeiSearchOnClose()) {
            JeiCompat.clearSearchFilter();
        }
    }

    private static final class Row {
        final ResultEntry entry;
        final boolean isChild;
        final List<FormattedCharSequence> lines;
        final int height;
        final int prefixWidth;
        int y;

        Row(ResultEntry entry, boolean isChild, List<FormattedCharSequence> lines, int height, int prefixWidth) {
            this.entry = entry;
            this.isChild = isChild;
            this.lines = lines;
            this.height = height;
            this.prefixWidth = prefixWidth;
        }
    }
}
