package io.wispforest.limelight.impl.builtin.wiki;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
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

public class WikiLoader extends SimplePreparableReloadListener<Map<Identifier, WikiDescription<?>>> {
    public static final Identifier ID = Limelight.id("wiki");
    public static final WikiLoader INSTANCE = new WikiLoader();

    private static final FileToIdConverter FINDER = FileToIdConverter.json("limelight/wiki");
    private static final Gson GSON = new GsonBuilder().setLenient().disableHtmlEscaping().create();
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/WikiLoader");

    public static Map<Identifier, WikiDescription<?>> WIKIS = Map.of();

    private WikiLoader() {
    }

    @Override
    protected Map<Identifier, WikiDescription<?>> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<Identifier, WikiDescription<?>> descs = new HashMap<>();

        for (var entry : FINDER.listMatchingResources(manager).entrySet()) {
            WikiDescription<?> data;

            try (var reader = entry.getValue().openAsReader()) {
                JsonElement element = GsonHelper.fromJson(GSON, reader, JsonElement.class);
                data = EndecJsonCompat.decodeJson(WikiDescription.ENDEC, element);
            } catch (Exception e) {
                LOGGER.warn("Could not load wiki '{}'", entry.getKey(), e);
                continue;
            }

            descs.put(FINDER.fileToId(entry.getKey()), data);
        }

        return descs;
    }

    @Override
    protected void apply(Map<Identifier, WikiDescription<?>> prepared, ResourceManager manager, ProfilerFiller profiler) {
        WIKIS = prepared;
    }
}
