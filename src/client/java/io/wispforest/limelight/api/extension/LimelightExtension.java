package io.wispforest.limelight.api.extension;

import io.wispforest.limelight.api.entry.ResultEntry;
import io.wispforest.limelight.api.entry.ResultEntryGatherer;
import io.wispforest.limelight.api.entry.ResultGatherContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * An extension of Limelight functionality.
 */
public interface LimelightExtension extends ResultEntryGatherer {
    /**
     * @return the unique identifier of this specific Limelight extension
     */
    Identifier id();

    /**
     * @return the base translation key
     */
    default String baseTranslationKey() {
        return Util.makeDescriptionId("limelightExtension", id());
    }

    /**
     * @return the name of this extension, to be used in the main and config screens
     */
    default Component name() {
        return Component.translatable(baseTranslationKey());
    }

    /**
     * @return a list of texts to be used as a tooltip describing this extension
     */
    default List<Component> tooltip() {
        List<Component> tooltip = new ArrayList<>();

        tooltip.add(name().copy().withStyle(ChatFormatting.BOLD));

        var desc = description();
        if (desc != null) {
            tooltip.add(desc);
        }

        if (Minecraft.getInstance().options.advancedItemTooltips) {
            tooltip.add(Component.literal(id().toString()).withStyle(ChatFormatting.DARK_GRAY));
        }

        return tooltip;
    }

    /**
     * @return the description of this extension, to be used in the main and config screens
     */
    default @Nullable Component description() {
        String key = baseTranslationKey() + ".desc";
        if (!Language.getInstance().has(key)) return null;
        return Component.translatable(key);
    }

    /**
     * Check if this extension will exclusively handle this search.
     *
     * @param ctx the result gathering context
     * @return a result entry gatherer if this request should be handled exclusively, {@code null} otherwise
     */
    default @Nullable ResultEntryGatherer checkExclusiveGatherer(ResultGatherContext ctx) {
        return null;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    default void gatherEntries(ResultGatherContext ctx, Consumer<ResultEntry> entryConsumer) { }
}
