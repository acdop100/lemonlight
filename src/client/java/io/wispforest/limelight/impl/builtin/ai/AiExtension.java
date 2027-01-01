package io.wispforest.limelight.impl.builtin.ai;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.wispforest.limelight.api.builtin.bangs.BangDefinition;
import io.wispforest.limelight.api.builtin.bangs.BangsProvider;
import io.wispforest.limelight.api.entry.InvokeResultEntry;
import io.wispforest.limelight.api.entry.ResultEntry;
import io.wispforest.limelight.api.entry.ResultGatherContext;
import io.wispforest.limelight.api.extension.LimelightExtension;
import io.wispforest.limelight.impl.Limelight;
import io.wispforest.limelight.impl.builtin.wiki.WikiExtension;
import io.wispforest.limelight.impl.config.LimelightConfigScreen;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.net.http.HttpClient;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class AiExtension implements LimelightExtension, BangsProvider {
    public static final Identifier ID = Limelight.id("ai");
    public static final AiExtension INSTANCE = new AiExtension();

    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .executor(Util.ioPool())
        .build();

    private static final Cache<String, AiResponse> RESPONSE_CACHE = CacheBuilder.newBuilder()
        .expireAfterAccess(15, TimeUnit.MINUTES)
        .maximumSize(30)
        .build();

    private AiExtension() {
    }

    @Override
    public Identifier id() {
        return ID;
    }

    @Override
    public void gatherEntries(ResultGatherContext ctx, Consumer<ResultEntry> entryConsumer) {
        if (!Limelight.CONFIG.aiShowFallbackEntry()) return;
        String query = ctx.searchText().trim();
        if (query.isEmpty() || query.startsWith("!") || query.startsWith("=")) return;

        entryConsumer.accept(new AskAiEntry(query, false));
    }

    @Override
    public List<BangDefinition> bangs() {
        return List.of(new BangDefinition("ai", name(), (ctx, entryConsumer) -> {
            String query = ctx.searchText().trim();
            if (query.isEmpty()) {
                entryConsumer.accept(new AiHintEntry());
                entryConsumer.accept(new OpenAiSettingsEntry());
                return;
            }
            entryConsumer.accept(new AskAiEntry(query, true));
            entryConsumer.accept(new OpenAiSettingsEntry());
        }));
    }

    public static CompletableFuture<AiResponse> query(
        String question,
        boolean bypassCache,
        CompletableFuture<VisionSnapshot> snapshotFuture,
        Consumer<String> statusConsumer
    ) {
        return queryConversation(question, List.of(), bypassCache, snapshotFuture, statusConsumer);
    }

    public static CompletableFuture<AiResponse> queryConversation(
        String question,
        List<OpenAiClient.ChatMessage> history,
        boolean bypassCache,
        CompletableFuture<VisionSnapshot> snapshotFuture,
        Consumer<String> statusConsumer
    ) {
        boolean isFirstTurn = history == null || history.isEmpty();
        boolean useVision = isFirstTurn && VisionCapture.shouldUseVision(question, Limelight.CONFIG) && snapshotFuture != null;

        // Do not serve stale cached answers for visual queries or multi-turn follow-ups!
        if (isFirstTurn && !useVision && !bypassCache) {
            AiResponse cached = RESPONSE_CACHE.getIfPresent(cacheKey(question));
            if (cached != null) {
                return CompletableFuture.completedFuture(cached);
            }
        }

        String mcVersion = SharedConstants.getCurrentVersion().id();
        CompletableFuture<VisionSnapshot> resolvedVision;
        if (useVision) {
            statusConsumer.accept("Capturing view...");
            VisionSnapshot fallback = new VisionSnapshot(null, VisionCapture.getLastWorldContext());
            resolvedVision = snapshotFuture
                .completeOnTimeout(fallback, 3, TimeUnit.SECONDS)
                .exceptionally(ex -> fallback);
        } else {
            resolvedVision = CompletableFuture.completedFuture(new VisionSnapshot(null, ""));
        }

        return resolvedVision.thenCompose(vision ->
            OpenAiClient.ask(CLIENT, WikiExtension.getUserAgent(), question, history == null ? List.of() : history, mcVersion, Limelight.CONFIG, vision, statusConsumer)
                .thenApply(response -> {
                    if (isFirstTurn && !useVision) {
                        RESPONSE_CACHE.put(cacheKey(question), response);
                    }
                    return response;
                })
        );
    }

    public static CompletableFuture<List<String>> fetchModels(String baseUrl, String apiKey) {
        return OpenAiClient.listModels(CLIENT, WikiExtension.getUserAgent(), baseUrl, apiKey);
    }

    public static CompletableFuture<OpenAiClient.TestResult> testConnection(String baseUrl, String apiKey, String model, io.wispforest.limelight.impl.config.LimelightConfig.ReasoningEffort reasoningEffort) {
        return OpenAiClient.testConnection(CLIENT, WikiExtension.getUserAgent(), baseUrl, apiKey, model, reasoningEffort);
    }

    private static String cacheKey(String question) {
        var c = Limelight.CONFIG;
        return c.aiBaseUrl() + "|" + c.aiModel() + "|" + c.aiReasoningEffort() + "|" + c.aiEnableWebSearch() + "|" + c.aiSearchProvider() + "|" + question.trim().toLowerCase();
    }

    public record AskAiEntry(String question, boolean fromBang) implements InvokeResultEntry {
        @Override
        public LimelightExtension extension() {
            return INSTANCE;
        }

        @Override
        public String entryId() {
            return Limelight.MOD_ID + ":ai/ask";
        }

        @Override
        public Component text() {
            return Component.translatable("text.limelight.ai.ask_entry", question);
        }

        @Override
        public boolean closesScreen() {
            return false;
        }

        @Override
        public void run() {
            var mc = Minecraft.getInstance();
            var previous = mc.gui.screen();
            mc.gui.setScreen(new AiResponseScreen(previous, question));
        }
    }

    private record AiHintEntry() implements InvokeResultEntry {
        @Override
        public LimelightExtension extension() {
            return INSTANCE;
        }

        @Override
        public String entryId() {
            return Limelight.MOD_ID + ":ai/hint";
        }

        @Override
        public Component text() {
            return Component.translatable("text.limelight.ai.hint");
        }

        @Override
        public boolean closesScreen() {
            return false;
        }

        @Override
        public void run() {
        }
    }

    private record OpenAiSettingsEntry() implements InvokeResultEntry {
        @Override
        public LimelightExtension extension() {
            return INSTANCE;
        }

        @Override
        public String entryId() {
            return Limelight.MOD_ID + ":ai/settings";
        }

        @Override
        public Component text() {
            return Component.translatable("text.limelight.ai.open_settings");
        }

        @Override
        public boolean closesScreen() {
            return false;
        }

        @Override
        public void run() {
            var mc = Minecraft.getInstance();
            mc.gui.setScreen(new LimelightConfigScreen(mc.gui.screen()));
        }
    }
}
