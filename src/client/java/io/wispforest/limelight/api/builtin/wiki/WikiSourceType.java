package io.wispforest.limelight.api.builtin.wiki;

import com.mojang.serialization.Codec;
import io.wispforest.endec.Endec;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.util.EndecJsonCompat;
import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

/**
 * A serializable wiki source type.
 *
 * @param endec the endec describing how to serialize this source
 * @param <T>   the type of wiki source to use
 */
public record WikiSourceType<T extends WikiSource>(Endec<T> endec) {
    public static final Registry<WikiSourceType<?>> REGISTRY =
        FabricRegistryBuilder.<WikiSourceType<?>>create(ResourceKey.createRegistryKey(Limelight.id("wiki_source_type"))).buildAndRegister();

    /**
     * @param codec the codec describing how to serialize this source.
     */
    public WikiSourceType(Codec<T> codec) {
        this(EndecJsonCompat.codecToEndec(codec));
    }
}
