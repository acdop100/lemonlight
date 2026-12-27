package io.wispforest.limelight.impl.builtin.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.wispforest.limelight.impl.config.LimelightConfig;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class WebSearchClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("Limelight/WebSearch");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);

    private WebSearchClient() {
    }

    public record SearchResult(String title, String url, String snippet) {
    }

    public record SearchOutcome(List<SearchResult> results, String warning) {
        public static SearchOutcome empty(String warning) {
            return new SearchOutcome(List.of(), warning);
        }
    }

    public static CompletableFuture<SearchOutcome> search(HttpClient client, String userAgent, String query, LimelightConfig config) {
        return search(client, userAgent, query, null, config);
    }

    public static CompletableFuture<SearchOutcome> search(HttpClient client, String userAgent, String query, @Nullable String modNameHint, LimelightConfig config) {
        if (!config.aiEnableWebSearch()) {
            return CompletableFuture.completedFuture(SearchOutcome.empty(null));
        }

        var provider = config.aiSearchProvider();
        if (provider == LimelightConfig.SearchProvider.NONE) {
            return CompletableFuture.completedFuture(SearchOutcome.empty(null));
        }

        String searchQuery = enrichMinecraftQuery(query, modNameHint);
        int maxResults = Math.max(1, Math.min(10, config.aiSearchMaxResults()));

        return switch (provider) {
            case TAVILY -> searchTavily(client, userAgent, searchQuery, maxResults, config);
            case BRAVE -> searchBrave(client, userAgent, searchQuery, maxResults, config);
            case SEARXNG -> searchSearxng(client, userAgent, searchQuery, maxResults, config);
            case NONE -> CompletableFuture.completedFuture(SearchOutcome.empty(null));
        };
    }

    private static String enrichMinecraftQuery(String query, @Nullable String modNameHint) {
        String lower = query.toLowerCase();
        StringBuilder sb = new StringBuilder(query);
        if (modNameHint != null && !modNameHint.isBlank() && !lower.contains(modNameHint.toLowerCase())) {
            sb.append(" \"").append(modNameHint).append("\"");
        }
        if (!lower.contains("minecraft") && !lower.contains("mc ")) {
            sb.append(" minecraft");
        }
        return sb.toString();
    }

    private static CompletableFuture<SearchOutcome> searchTavily(HttpClient client, String userAgent, String query, int maxResults, LimelightConfig config) {
        String apiKey = config.aiSearchApiKey().trim();
        if (apiKey.isEmpty()) {
            return CompletableFuture.completedFuture(SearchOutcome.empty("Tavily web search enabled, but Search API Key is empty."));
        }

        String endpoint = config.aiSearchBaseUrl().trim();
        if (endpoint.isEmpty()) {
            endpoint = "https://api.tavily.com/search";
        } else if (!endpoint.endsWith("/search")) {
            endpoint = stripTrailingSlash(endpoint) + "/search";
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("api_key", apiKey);
        payload.addProperty("query", query);
        payload.addProperty("max_results", maxResults);
        payload.addProperty("search_depth", "basic");
        payload.addProperty("include_answer", false);

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
            .build();

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            .thenApply(res -> {
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    LOGGER.warn("Tavily search failed with HTTP {}: {}", res.statusCode(), res.body());
                    return SearchOutcome.empty("Web search failed (HTTP " + res.statusCode() + ").");
                }
                List<SearchResult> results = new ArrayList<>();
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                JsonArray arr = json.has("results") && json.get("results").isJsonArray() ? json.getAsJsonArray("results") : null;
                if (arr != null) {
                    for (JsonElement el : arr) {
                        if (!el.isJsonObject()) continue;
                        JsonObject obj = el.getAsJsonObject();
                        String title = getString(obj, "title");
                        String url = getString(obj, "url");
                        String content = getString(obj, "content");
                        if (!url.isEmpty()) {
                            results.add(new SearchResult(title.isEmpty() ? url : title, url, truncate(content, 450)));
                        }
                    }
                }
                return new SearchOutcome(results, null);
            })
            .exceptionally(ex -> {
                LOGGER.warn("Tavily search error", ex);
                return SearchOutcome.empty("Web search error: " + rootMessage(ex));
            });
    }

    private static CompletableFuture<SearchOutcome> searchBrave(HttpClient client, String userAgent, String query, int maxResults, LimelightConfig config) {
        String apiKey = config.aiSearchApiKey().trim();
        if (apiKey.isEmpty()) {
            return CompletableFuture.completedFuture(SearchOutcome.empty("Brave web search enabled, but Search API Key is empty."));
        }

        String baseUrl = config.aiSearchBaseUrl().trim();
        if (baseUrl.isEmpty()) {
            baseUrl = "https://api.search.brave.com/res/v1/web/search";
        }
        String url = baseUrl + (baseUrl.contains("?") ? "&" : "?")
            + "q=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
            + "&count=" + maxResults;

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .header("X-Subscription-Token", apiKey)
            .header("User-Agent", userAgent)
            .GET()
            .build();

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            .thenApply(res -> {
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    LOGGER.warn("Brave search failed with HTTP {}: {}", res.statusCode(), res.body());
                    return SearchOutcome.empty("Web search failed (HTTP " + res.statusCode() + ").");
                }
                List<SearchResult> results = new ArrayList<>();
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                JsonObject web = json.has("web") && json.get("web").isJsonObject() ? json.getAsJsonObject("web") : null;
                JsonArray arr = web != null && web.has("results") && web.get("results").isJsonArray() ? web.getAsJsonArray("results") : null;
                if (arr != null) {
                    for (JsonElement el : arr) {
                        if (!el.isJsonObject()) continue;
                        JsonObject obj = el.getAsJsonObject();
                        String title = getString(obj, "title");
                        String resultUrl = getString(obj, "url");
                        String description = getString(obj, "description");
                        if (!resultUrl.isEmpty()) {
                            results.add(new SearchResult(title.isEmpty() ? resultUrl : title, resultUrl, truncate(description, 450)));
                        }
                    }
                }
                return new SearchOutcome(results, null);
            })
            .exceptionally(ex -> {
                LOGGER.warn("Brave search error", ex);
                return SearchOutcome.empty("Web search error: " + rootMessage(ex));
            });
    }

    private static CompletableFuture<SearchOutcome> searchSearxng(HttpClient client, String userAgent, String query, int maxResults, LimelightConfig config) {
        String baseUrl = config.aiSearchBaseUrl().trim();
        if (baseUrl.isEmpty()) {
            return CompletableFuture.completedFuture(SearchOutcome.empty("SearXNG selected, but Search Base URL is empty."));
        }

        String endpoint = stripTrailingSlash(baseUrl);
        if (!endpoint.endsWith("/search")) {
            endpoint = endpoint + "/search";
        }
        String url = endpoint + "?format=json&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .GET();

        String apiKey = config.aiSearchApiKey().trim();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }

        return client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            .thenApply(res -> {
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    LOGGER.warn("SearXNG search failed with HTTP {}: {}", res.statusCode(), res.body());
                    return SearchOutcome.empty("Web search failed (HTTP " + res.statusCode() + ").");
                }
                List<SearchResult> results = new ArrayList<>();
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                JsonArray arr = json.has("results") && json.get("results").isJsonArray() ? json.getAsJsonArray("results") : null;
                if (arr != null) {
                    for (JsonElement el : arr) {
                        if (results.size() >= maxResults) break;
                        if (!el.isJsonObject()) continue;
                        JsonObject obj = el.getAsJsonObject();
                        String title = getString(obj, "title");
                        String resultUrl = getString(obj, "url");
                        String content = getString(obj, "content");
                        if (!resultUrl.isEmpty()) {
                            results.add(new SearchResult(title.isEmpty() ? resultUrl : title, resultUrl, truncate(content, 450)));
                        }
                    }
                }
                return new SearchOutcome(results, null);
            })
            .exceptionally(ex -> {
                LOGGER.warn("SearXNG search error", ex);
                return SearchOutcome.empty("Web search error: " + rootMessage(ex));
            });
    }

    private static String stripTrailingSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String getString(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return s.substring(0, max - 3) + "...";
    }

    private static String rootMessage(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() != null ? cur.getMessage() : cur.getClass().getSimpleName();
    }
}
