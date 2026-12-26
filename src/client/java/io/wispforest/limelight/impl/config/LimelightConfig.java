package io.wispforest.limelight.impl.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.wispforest.limelight.impl.util.Observable;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class LimelightConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/Config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("limelight.json");

    public static final String DEFAULT_AI_SYSTEM_PROMPT =
        "You are a concise Minecraft assistant embedded in an in-game command palette (Minecraft {mc_version}). " +
        "Answer questions about vanilla and modded Minecraft items, recipes, resources, and mechanics accurately and briefly. " +
        "If web search results are provided, rely on them for modded content and cite sources with [1], [2], etc.";

    private boolean pauseGameWhileInScreen = false;
    private boolean implicitWikiSearch = true;
    private Theme theme = Theme.LIGHT;
    private boolean showResultCounter = false;
    private int horizontalPercent = 40;
    private int verticalPercent = 50;
    private boolean clearJeiSearchOnClose = false;

    // OpenAI-compatible AI & web search settings
    private boolean aiShowFallbackEntry = true;
    private String aiBaseUrl = "https://api.openai.com/v1";
    private String aiApiKey = "";
    private String aiModel = "gpt-4o-mini";
    private String aiSystemPrompt = DEFAULT_AI_SYSTEM_PROMPT;
    private int aiMaxTokens = 512;
    private double aiTemperature = 0.3;
    private ReasoningEffort aiReasoningEffort = ReasoningEffort.DEFAULT;
    private VisionMode aiVisionMode = VisionMode.AUTO;
    private boolean aiEnableWebSearch = true;
    private SearchProvider aiSearchProvider = SearchProvider.NONE;
    private String aiSearchBaseUrl = "";
    private String aiSearchApiKey = "";
    private int aiSearchMaxResults = 5;

    private final Map<Identifier, Boolean> enabledExtensions = new HashMap<>();
    private final Observable<Map<Identifier, Boolean>> enabledExtensionsObservable = Observable.of(Map.of());

    public static LimelightConfig createAndLoad() {
        LimelightConfig config = new LimelightConfig();
        config.load();
        config.save();
        return config;
    }

    public void load() {
        if (!Files.exists(CONFIG_PATH)) return;

        try {
            String raw = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(raw).getAsJsonObject();

            if (hasBool(json, "pauseGameWhileInScreen")) pauseGameWhileInScreen = json.get("pauseGameWhileInScreen").getAsBoolean();
            if (hasBool(json, "implicitWikiSearch")) implicitWikiSearch = json.get("implicitWikiSearch").getAsBoolean();
            if (hasString(json, "theme")) theme = parseEnum(json.get("theme").getAsString(), Theme.class, Theme.LIGHT);
            if (hasBool(json, "showResultCounter")) showResultCounter = json.get("showResultCounter").getAsBoolean();
            if (hasNum(json, "horizontalPercent")) horizontalPercent = clamp(json.get("horizontalPercent").getAsInt(), 20, 100);
            if (hasNum(json, "verticalPercent")) verticalPercent = clamp(json.get("verticalPercent").getAsInt(), 20, 100);
            if (hasBool(json, "clearJeiSearchOnClose")) clearJeiSearchOnClose = json.get("clearJeiSearchOnClose").getAsBoolean();

            if (hasBool(json, "aiShowFallbackEntry")) aiShowFallbackEntry = json.get("aiShowFallbackEntry").getAsBoolean();
            if (hasString(json, "aiBaseUrl")) aiBaseUrl = json.get("aiBaseUrl").getAsString();
            if (hasString(json, "aiApiKey")) aiApiKey = json.get("aiApiKey").getAsString();
            if (hasString(json, "aiModel")) aiModel = json.get("aiModel").getAsString();
            if (hasString(json, "aiSystemPrompt")) aiSystemPrompt = json.get("aiSystemPrompt").getAsString();
            if (hasNum(json, "aiMaxTokens")) aiMaxTokens = clamp(json.get("aiMaxTokens").getAsInt(), 64, 4096);
            if (hasNum(json, "aiTemperature")) aiTemperature = clamp(json.get("aiTemperature").getAsDouble(), 0.0, 2.0);
            if (hasString(json, "aiReasoningEffort")) aiReasoningEffort = parseEnum(json.get("aiReasoningEffort").getAsString(), ReasoningEffort.class, ReasoningEffort.DEFAULT);
            if (hasString(json, "aiVisionMode")) aiVisionMode = parseEnum(json.get("aiVisionMode").getAsString(), VisionMode.class, VisionMode.AUTO);
            if (hasBool(json, "aiEnableWebSearch")) aiEnableWebSearch = json.get("aiEnableWebSearch").getAsBoolean();
            if (hasString(json, "aiSearchProvider")) aiSearchProvider = parseEnum(json.get("aiSearchProvider").getAsString(), SearchProvider.class, SearchProvider.NONE);
            if (hasString(json, "aiSearchBaseUrl")) aiSearchBaseUrl = json.get("aiSearchBaseUrl").getAsString();
            if (hasString(json, "aiSearchApiKey")) aiSearchApiKey = json.get("aiSearchApiKey").getAsString();
            if (hasNum(json, "aiSearchMaxResults")) aiSearchMaxResults = clamp(json.get("aiSearchMaxResults").getAsInt(), 1, 10);

            if (json.has("enabledExtensions") && json.get("enabledExtensions").isJsonObject()) {
                enabledExtensions.clear();
                for (var entry : json.getAsJsonObject("enabledExtensions").entrySet()) {
                    if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isBoolean()) {
                        Identifier id = Identifier.tryParse(entry.getKey());
                        if (id != null) {
                            enabledExtensions.put(id, entry.getValue().getAsBoolean());
                        }
                    }
                }
                notifyExtensionsChanged();
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load Limelight config from {}, using defaults", CONFIG_PATH, e);
        }
    }

    public void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());

            JsonObject json = new JsonObject();
            json.addProperty("pauseGameWhileInScreen", pauseGameWhileInScreen);
            json.addProperty("implicitWikiSearch", implicitWikiSearch);
            json.addProperty("theme", theme.name());
            json.addProperty("showResultCounter", showResultCounter);
            json.addProperty("horizontalPercent", horizontalPercent);
            json.addProperty("verticalPercent", verticalPercent);
            json.addProperty("clearJeiSearchOnClose", clearJeiSearchOnClose);

            json.addProperty("aiShowFallbackEntry", aiShowFallbackEntry);
            json.addProperty("aiBaseUrl", aiBaseUrl);
            json.addProperty("aiApiKey", aiApiKey);
            json.addProperty("aiModel", aiModel);
            json.addProperty("aiSystemPrompt", aiSystemPrompt);
            json.addProperty("aiMaxTokens", aiMaxTokens);
            json.addProperty("aiTemperature", aiTemperature);
            json.addProperty("aiReasoningEffort", aiReasoningEffort.name());
            json.addProperty("aiVisionMode", aiVisionMode.name());
            json.addProperty("aiEnableWebSearch", aiEnableWebSearch);
            json.addProperty("aiSearchProvider", aiSearchProvider.name());
            json.addProperty("aiSearchBaseUrl", aiSearchBaseUrl);
            json.addProperty("aiSearchApiKey", aiSearchApiKey);
            json.addProperty("aiSearchMaxResults", aiSearchMaxResults);

            JsonObject ext = new JsonObject();
            for (var entry : enabledExtensions.entrySet()) {
                ext.addProperty(entry.getKey().toString(), entry.getValue());
            }
            json.add("enabledExtensions", ext);

            Files.writeString(CONFIG_PATH, GSON.toJson(json), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save Limelight config to {}", CONFIG_PATH, e);
        }
    }

    public boolean pauseGameWhileInScreen() { return pauseGameWhileInScreen; }
    public void pauseGameWhileInScreen(boolean v) { pauseGameWhileInScreen = v; }

    public boolean implicitWikiSearch() { return implicitWikiSearch; }
    public void implicitWikiSearch(boolean v) { implicitWikiSearch = v; }

    public Theme theme() { return theme; }
    public void theme(Theme v) { theme = v; }

    public boolean showResultCounter() { return showResultCounter; }
    public void showResultCounter(boolean v) { showResultCounter = v; }

    public int horizontalPercent() { return horizontalPercent; }
    public void horizontalPercent(int v) { horizontalPercent = clamp(v, 20, 100); }

    public int verticalPercent() { return verticalPercent; }
    public void verticalPercent(int v) { verticalPercent = clamp(v, 20, 100); }

    public boolean clearJeiSearchOnClose() { return clearJeiSearchOnClose; }
    public void clearJeiSearchOnClose(boolean v) { clearJeiSearchOnClose = v; }

    public boolean aiShowFallbackEntry() { return aiShowFallbackEntry; }
    public void aiShowFallbackEntry(boolean v) { aiShowFallbackEntry = v; }

    public String aiBaseUrl() { return aiBaseUrl; }
    public void aiBaseUrl(String v) { aiBaseUrl = v == null ? "" : v; }

    public String aiApiKey() { return aiApiKey; }
    public void aiApiKey(String v) { aiApiKey = v == null ? "" : v; }

    public String aiModel() { return aiModel; }
    public void aiModel(String v) { aiModel = v == null ? "" : v; }

    public String aiSystemPrompt() { return aiSystemPrompt; }
    public void aiSystemPrompt(String v) { aiSystemPrompt = v == null ? "" : v; }

    public int aiMaxTokens() { return aiMaxTokens; }
    public void aiMaxTokens(int v) { aiMaxTokens = clamp(v, 64, 4096); }

    public double aiTemperature() { return aiTemperature; }
    public void aiTemperature(double v) { aiTemperature = clamp(v, 0.0, 2.0); }

    public ReasoningEffort aiReasoningEffort() { return aiReasoningEffort; }
    public void aiReasoningEffort(ReasoningEffort v) { aiReasoningEffort = v; }

    public VisionMode aiVisionMode() { return aiVisionMode; }
    public void aiVisionMode(VisionMode v) { aiVisionMode = v; }

    public boolean aiEnableWebSearch() { return aiEnableWebSearch; }
    public void aiEnableWebSearch(boolean v) { aiEnableWebSearch = v; }

    public SearchProvider aiSearchProvider() { return aiSearchProvider; }
    public void aiSearchProvider(SearchProvider v) { aiSearchProvider = v; }

    public String aiSearchBaseUrl() { return aiSearchBaseUrl; }
    public void aiSearchBaseUrl(String v) { aiSearchBaseUrl = v == null ? "" : v; }

    public String aiSearchApiKey() { return aiSearchApiKey; }
    public void aiSearchApiKey(String v) { aiSearchApiKey = v == null ? "" : v; }

    public int aiSearchMaxResults() { return aiSearchMaxResults; }
    public void aiSearchMaxResults(int v) { aiSearchMaxResults = clamp(v, 1, 10); }

    public Map<Identifier, Boolean> enabledExtensions() { return enabledExtensions; }

    public Observable<Map<Identifier, Boolean>> enabledExtensionsObservable() {
        return enabledExtensionsObservable;
    }

    public void notifyExtensionsChanged() {
        enabledExtensionsObservable.set(Map.copyOf(enabledExtensions));
    }

    public enum Theme {
        LIGHT,
        DARK
    }

    public enum ReasoningEffort {
        DEFAULT("Default", null),
        NONE("None", "none"),
        LOW("Low (Fast)", "low"),
        MEDIUM("Medium", "medium"),
        HIGH("High (Thorough)", "high");

        private final String displayName;
        private final String apiValue;

        ReasoningEffort(String displayName, String apiValue) {
            this.displayName = displayName;
            this.apiValue = apiValue;
        }

        public String displayName() {
            return displayName;
        }

        public String apiValue() {
            return apiValue;
        }
    }

    public enum VisionMode {
        AUTO("Auto (Visual questions)"),
        ALWAYS("Always attach screenshot"),
        OFF("Off");

        private final String displayName;

        VisionMode(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public enum SearchProvider {
        NONE("None (model built-in / no search)"),
        TAVILY("Tavily"),
        BRAVE("Brave Search"),
        SEARXNG("SearXNG");

        private final String displayName;

        SearchProvider(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    private static boolean hasBool(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isBoolean();
    }

    private static boolean hasString(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isString();
    }

    private static boolean hasNum(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static <E extends Enum<E>> E parseEnum(String raw, Class<E> cls, E fallback) {
        for (E val : cls.getEnumConstants()) {
            if (val.name().equalsIgnoreCase(raw)) return val;
        }
        return fallback;
    }
}
