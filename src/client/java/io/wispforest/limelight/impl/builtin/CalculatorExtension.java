package io.wispforest.limelight.impl.builtin;

import io.wispforest.limelight.api.entry.InvokeResultEntry;
import io.wispforest.limelight.api.entry.ResultEntry;
import io.wispforest.limelight.api.entry.ResultEntryGatherer;
import io.wispforest.limelight.api.entry.ResultGatherContext;
import io.wispforest.limelight.api.extension.LimelightExtension;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.resource.CalculatorResourceLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.objecthunter.exp4j.ExpressionBuilder;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

public class CalculatorExtension implements LimelightExtension {
    public static final Identifier ID = Limelight.id("calculator");
    public static final CalculatorExtension INSTANCE = new CalculatorExtension();

    private CalculatorExtension() {
    }

    @Override
    public Identifier id() {
        return ID;
    }

    @Override
    public void gatherEntries(ResultGatherContext ctx, Consumer<ResultEntry> entryConsumer) {
        var searchText = ctx.searchText();
        if (searchText.startsWith("=")) searchText = searchText.substring(1);
        if (searchText.isBlank()) return;

        double result;

        try {
            var expression = new ExpressionBuilder(searchText).variables(CalculatorResourceLoader.CONSTANTS.keySet()).build();
            expression.setVariables(CalculatorResourceLoader.CONSTANTS);

            var valid = expression.validate(true);
            if (!valid.isValid()) return;

            result = expression.evaluate();
        } catch (Exception ignored) {
            return;
        }
        entryConsumer.accept(new CalculationResultEntry(String.valueOf(result)));
    }

    @Override
    public @Nullable ResultEntryGatherer checkExclusiveGatherer(ResultGatherContext ctx) {
        if (!ctx.searchText().startsWith("=")) return null;

        return this;
    }

    private record CalculationResultEntry(String result) implements InvokeResultEntry {
        @Override
        public LimelightExtension extension() {
            return INSTANCE;
        }

        @Override
        public String entryId() {
            return ID.toString();
        }

        @Override
        public Component text() {
            var realResult = result;
            if (realResult.endsWith(".0")) realResult = realResult.substring(0, realResult.length() - 2);
            return Component.literal(realResult);
        }

        @Override
        public void run() {
            Minecraft.getInstance().keyboardHandler.setClipboard(result);
        }
    }
}
