package io.wispforest.limelight.impl.resource;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import io.wispforest.endec.Endec;
import io.wispforest.endec.impl.StructEndecBuilder;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.util.EndecJsonCompat;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public class CalculatorResourceLoader extends SimplePreparableReloadListener<CalculatorResourceLoader.Payload> {
    public static final Identifier ID = Limelight.id("calculator_resources");
    public static final CalculatorResourceLoader INSTANCE = new CalculatorResourceLoader();

    private static final FileToIdConverter FINDER = FileToIdConverter.json("limelight/calculator");
    private static final Gson GSON = new GsonBuilder().setLenient().disableHtmlEscaping().create();
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/CalculatorResourceLoader");

    public static Map<String, Double> CONSTANTS = Map.of();

    private CalculatorResourceLoader() {
    }

    @Override
    protected Payload prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, Double> constants = new HashMap<>();

        for (var entry : FINDER.listMatchingResources(manager).entrySet()) {
            FileData data;

            try (var reader = entry.getValue().openAsReader()) {
                JsonElement element = GsonHelper.fromJson(GSON, reader, JsonElement.class);
                data = EndecJsonCompat.decodeJson(FileData.ENDEC, element);
            } catch (Exception e) {
                LOGGER.warn("Could not load calculator resource '{}'", entry.getKey(), e);
                continue;
            }

            constants.putAll(data.constants());
        }

        return new Payload(constants);
    }

    @Override
    protected void apply(Payload prepared, ResourceManager manager, ProfilerFiller profiler) {
        CONSTANTS = prepared.constants();
    }

    public record Payload(Map<String, Double> constants) {
    }

    public record FileData(Map<String, Double> constants) {
        public static final Endec<FileData> ENDEC = StructEndecBuilder.of(
            Endec.map(Function.identity(), Function.identity(), Endec.DOUBLE)
                .optionalFieldOf("constants", FileData::constants, Map.of()),
            FileData::new
        );
    }
}
