package io.wispforest.limelight.impl.builtin;

import io.wispforest.limelight.api.entry.InvokeResultEntry;
import io.wispforest.limelight.api.entry.ResultEntry;
import io.wispforest.limelight.api.entry.ResultGatherContext;
import io.wispforest.limelight.api.extension.LimelightExtension;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.mixin.KeyBindingAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

public class KeyBindingsExtension implements LimelightExtension {
    public static final Identifier ID = Limelight.id("key_bindings");
    public static final KeyBindingsExtension INSTANCE = new KeyBindingsExtension();

    private KeyBindingsExtension() {
    }

    @Override
    public Identifier id() {
        return ID;
    }

    @Override
    public void gatherEntries(ResultGatherContext ctx, Consumer<ResultEntry> entryConsumer) {
        for (var key : ctx.client().options.keyMappings) {
            var entry = new KeyBindingResult(key);
            if (!ctx.matches(entry.text().getString())) continue;
            entryConsumer.accept(entry);
        }
    }

    private record KeyBindingResult(KeyMapping binding) implements InvokeResultEntry {
        @Override
        public LimelightExtension extension() {
            return INSTANCE;
        }

        @Override
        public String entryId() {
            return Limelight.MOD_ID + ":key_bindings/" + binding.getName();
        }

        @Override
        public Component text() {
            return Component.empty()
                .append(this.binding.getCategory().label())
                .append(" > ")
                .append(Component.translatable(this.binding.getName()));
        }

        @Override
        public void run() {
            var access = (KeyBindingAccessor) binding;
            access.setClickCount(access.getClickCount() + 1);

            binding.setDown(true);
            binding.setDown(false);

            Minecraft.getInstance().missTime = 0;
        }
    }
}
