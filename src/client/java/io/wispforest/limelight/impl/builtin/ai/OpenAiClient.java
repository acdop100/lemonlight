package io.wispforest.limelight.impl.builtin.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.wispforest.limelight.impl.config.LimelightConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class OpenAiClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(45);
    private static final Pattern JEI_LINE_PATTERN = Pattern.compile(
        "(?im)^\\s*(?:\\*\\*)?JEI(?:\\s+item)?(?:\\*\\*)?\\s*:\\s*(.+?)\\s*$"
    );
    private static final Pattern NON_ANSWER_PATTERN = Pattern.compile(
        "\\b(i don'?t know|i do not know|i'?m not sure|i am not sure|i cannot answer|i can'?t answer|i cannot help|i can'?t help|i couldn'?t find|i could not find|not enough information|don'?t have (?:enough )?information|do not have (?:enough )?information|no information (?:about|on)|unable to (?:identify|determine|answer|tell)|can'?t (?:identify|determine|tell)|cannot (?:identify|determine|tell)|unclear what|unfamiliar with|doesn'?t appear to exist|does not appear to exist|does not exist in|not a valid minecraft|i'?m unable to)\\b",
        Pattern.CASE_INSENSITIVE
    );

    private OpenAiClient() {
    }

    public record ChatMessage(String role, String content) {
    }

    public static CompletableFuture<AiResponse> ask(
        HttpClient client,
        String userAgent,
        String question,
        String mcVersion,
        LimelightConfig config,
        VisionSnapshot vision,
        Consumer<String> statusConsumer
    ) {
        return ask(client, userAgent, question, List.of(), mcVersion, config, vision, statusConsumer);
    }

    public static CompletableFuture<AiResponse> ask(
        HttpClient client,
        String userAgent,
        String question,
        List<ChatMessage> history,
        String mcVersion,
        LimelightConfig config,
        VisionSnapshot vision,
        Consumer<String> statusConsumer
    ) {
        String baseUrl = config.aiBaseUrl().trim();
        if (baseUrl.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException("AI Base URL is not configured."));
        }

        String apiKey = config.aiApiKey().trim();
        if (apiKey.isEmpty() && isHostedOpenAi(baseUrl)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Set AI API Key in Limelight config (!config)."));
        }

        String endpoint = normalizeChatCompletionsUrl(baseUrl);
        String model = config.aiModel().trim();
        if (model.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException("AI Model is not configured."));
        }

        boolean hasVision = vision != null && !vision.isEmpty();
        boolean hasImage = vision != null && vision.hasImage();
        boolean willSearch = config.aiEnableWebSearch() && config.aiSearchProvider() != LimelightConfig.SearchProvider.NONE;
        if (willSearch) {
            statusConsumer.accept(hasImage ? "Analyzing view & searching web..." : "Searching the web...");
        } else {
            statusConsumer.accept(hasImage ? "Analyzing view..." : "Thinking...");
        }

        String modNameHint = InstalledModsContext.getBestModNameForSearch(question);
        String installedModContext = InstalledModsContext.buildContextPrompt(question);

        return WebSearchClient.search(client, userAgent, question, modNameHint, config)
            .thenCompose(searchOutcome -> {
                statusConsumer.accept(hasImage ? "Analyzing view..." : "Thinking...");

                JsonObject body = new JsonObject();
                body.addProperty("model", model);
                body.addProperty("temperature", config.aiTemperature());
                body.addProperty("max_tokens", config.aiMaxTokens());
                String reasoningEffort = config.aiReasoningEffort().apiValue();
                if (reasoningEffort != null) {
                    body.addProperty("reasoning_effort", reasoningEffort);
                }

                JsonArray messages = new JsonArray();
                String systemPrompt = config.aiSystemPrompt().trim();
                StringBuilder sys = new StringBuilder();
                if (!systemPrompt.isEmpty()) {
                    sys.append(systemPrompt.replace("{mc_version}", mcVersion));
                }
                if (hasVision) {
                    if (!sys.isEmpty()) sys.append(" ");
                    sys.append("When a screenshot and game view context are attached, focus on the primary item, mob, or block ")
                        .append("the player is looking at (especially dropped items near the crosshair/center) and identify it clearly and concisely.");
                }
                if (!sys.isEmpty()) sys.append(" ");
                sys.append("At the very end of your response, on a new line, output exactly: `JEI: <item name>` ")
                    .append("with the single primary Minecraft item, block, or potion name for the user's question or view ")
                    .append("(e.g. `JEI: Slimeball`, `JEI: Potion of Regeneration`, `JEI: Diamond`). ")
                    .append("If you cannot answer the question, are unsure, or no specific item applies, output `JEI: none`.");
                messages.add(message("system", sys.toString()));

                if (installedModContext != null && !installedModContext.isEmpty()) {
                    messages.add(message("system", installedModContext));
                }

                if (!searchOutcome.results().isEmpty()) {
                    StringBuilder context = new StringBuilder();
                    context.append("Web search results for reference (cite source numbers like [1] when useful):\n\n");
                    for (int i = 0; i < searchOutcome.results().size(); i++) {
                        var r = searchOutcome.results().get(i);
                        context.append("[").append(i + 1).append("] ").append(r.title()).append("\n");
                        context.append("URL: ").append(r.url()).append("\n");
                        if (!r.snippet().isEmpty()) {
                            context.append(r.snippet()).append("\n");
                        }
                        context.append("\n");
                    }
                    messages.add(message("system", context.toString()));
                }

                if (history != null) {
                    for (ChatMessage prev : history) {
                        if (prev != null && prev.role() != null && prev.content() != null && !prev.content().isBlank()) {
                            messages.add(message(prev.role(), prev.content()));
                        }
                    }
                }

                String userText = question;
                if (vision != null && vision.hasContext()) {
                    userText = question + "\n\n[Game view context]\n" + vision.worldContext();
                }

                if (hasImage) {
                    JsonObject userMsg = new JsonObject();
                    userMsg.addProperty("role", "user");
                    JsonArray parts = new JsonArray();

                    JsonObject textPart = new JsonObject();
                    textPart.addProperty("type", "text");
                    textPart.addProperty("text", userText);
                    parts.add(textPart);

                    JsonObject imagePart = new JsonObject();
                    imagePart.addProperty("type", "image_url");
                    JsonObject imageUrl = new JsonObject();
                    imageUrl.addProperty("url", vision.imageDataUri());
                    imagePart.add("image_url", imageUrl);
                    parts.add(imagePart);

                    userMsg.add("content", parts);
                    messages.add(userMsg);
                } else {
                    messages.add(message("user", userText));
                }
                body.add("messages", messages);

                HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", userAgent)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));

                if (!apiKey.isEmpty()) {
                    req.header("Authorization", "Bearer " + apiKey);
                }

                return client.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                    .thenApply(res -> parseResponse(res, searchOutcome, hasVision));
            });
    }

    private static AiResponse parseResponse(HttpResponse<String> res, WebSearchClient.SearchOutcome searchOutcome, boolean visionUsed) {
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            String errorDetail = extractErrorMessage(res.body());
            throw new IllegalStateException("AI API HTTP " + res.statusCode() + (errorDetail.isEmpty() ? "" : ": " + errorDetail));
        }

        JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
        String answer = extractAnswerText(json);
        if (answer.isEmpty()) {
            String reasoning = extractReasoningText(json);
            String finishReason = extractFinishReason(json);
            if (!reasoning.isEmpty()) {
                throw new IllegalStateException("Model returned reasoning only (finish_reason=" + finishReason + "). Try increasing AI Max Tokens.");
            }
            throw new IllegalStateException("AI API returned an empty response" + (finishReason.isEmpty() ? "" : " (finish_reason=" + finishReason + ")") + ".");
        }

        Map<String, AiResponse.SourceLink> dedupSources = new LinkedHashMap<>();
        for (var r : searchOutcome.results()) {
            dedupSources.put(r.url(), new AiResponse.SourceLink(r.title(), r.url()));
        }

        // Also support server-side citations returned by Perplexity / OpenRouter / compatible APIs.
        if (json.has("citations") && json.get("citations").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("citations")) {
                if (el.isJsonPrimitive()) {
                    String url = el.getAsString();
                    if (!url.isEmpty()) {
                        dedupSources.putIfAbsent(url, new AiResponse.SourceLink(url, url));
                    }
                }
            }
        }

        // Support OpenAI-style url_citation annotations if present.
        if (json.has("choices") && json.get("choices").isJsonArray()) {
            JsonArray choices = json.getAsJsonArray("choices");
            if (!choices.isEmpty() && choices.get(0).isJsonObject()) {
                JsonObject choice = choices.get(0).getAsJsonObject();
                if (choice.has("message") && choice.get("message").isJsonObject()) {
                    JsonObject msg = choice.getAsJsonObject("message");
                    if (msg.has("annotations") && msg.get("annotations").isJsonArray()) {
                        for (JsonElement el : msg.getAsJsonArray("annotations")) {
                            if (!el.isJsonObject()) continue;
                            JsonObject ann = el.getAsJsonObject();
                            if (ann.has("url_citation") && ann.get("url_citation").isJsonObject()) {
                                JsonObject cit = ann.getAsJsonObject("url_citation");
                                String url = cit.has("url") && cit.get("url").isJsonPrimitive() ? cit.get("url").getAsString() : "";
                                String title = cit.has("title") && cit.get("title").isJsonPrimitive() ? cit.get("title").getAsString() : url;
                                if (!url.isEmpty()) {
                                    dedupSources.putIfAbsent(url, new AiResponse.SourceLink(title.isEmpty() ? url : title, url));
                                }
                            }
                        }
                    }
                }
            }
        }

        String rawAnswer = answer.trim();
        JeiTag jeiTag = extractJeiTag(rawAnswer);
        String displayAnswer = stripJeiLines(rawAnswer);
        if (displayAnswer.isEmpty()) {
            displayAnswer = rawAnswer;
        }

        boolean jeiDisabled = jeiTag.explicitlyNone() || looksLikeNonAnswer(displayAnswer);
        String jeiTarget = jeiDisabled ? null : jeiTag.target();

        return new AiResponse(
            displayAnswer,
            new ArrayList<>(dedupSources.values()),
            !searchOutcome.results().isEmpty(),
            visionUsed,
            jeiTarget,
            jeiDisabled,
            searchOutcome.warning()
        );
    }

    private record JeiTag(String target, boolean explicitlyNone) {
    }

    private static JeiTag extractJeiTag(String text) {
        Matcher matcher = JEI_LINE_PATTERN.matcher(text);
        String found = null;
        boolean sawNone = false;
        while (matcher.find()) {
            String candidate = matcher.group(1).trim();
            candidate = candidate.replaceAll("^[\"`'*\\[]+|[\"`'*\\].!]+$", "").trim();
            if (candidate.isEmpty()) continue;
            if (candidate.equalsIgnoreCase("none") || candidate.equalsIgnoreCase("n/a") || candidate.equalsIgnoreCase("null")) {
                found = null;
                sawNone = true;
            } else {
                found = candidate;
                sawNone = false;
            }
        }
        return new JeiTag(found, sawNone);
    }

    private static boolean looksLikeNonAnswer(String answer) {
        return answer != null && NON_ANSWER_PATTERN.matcher(answer).find();
    }

    private static String stripJeiLines(String text) {
        return JEI_LINE_PATTERN.matcher(text).replaceAll("").trim();
    }

    private static String extractAnswerText(JsonObject json) {
        if (!json.has("choices") || !json.get("choices").isJsonArray()) return "";
        JsonArray choices = json.getAsJsonArray("choices");
        if (choices.isEmpty() || !choices.get(0).isJsonObject()) return "";

        JsonObject choice = choices.get(0).getAsJsonObject();
        JsonObject msg = choice.has("message") && choice.get("message").isJsonObject()
            ? choice.getAsJsonObject("message") : null;
        if (msg != null && msg.has("content")) {
            JsonElement content = msg.get("content");
            if (content.isJsonPrimitive()) {
                return content.getAsString();
            }
            if (content.isJsonArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonElement part : content.getAsJsonArray()) {
                    if (part.isJsonObject() && part.getAsJsonObject().has("text") && part.getAsJsonObject().get("text").isJsonPrimitive()) {
                        sb.append(part.getAsJsonObject().get("text").getAsString());
                    }
                }
                return sb.toString();
            }
        }
        // Some OpenAI-compatible endpoints return "text" directly on the choice.
        if (choice.has("text") && choice.get("text").isJsonPrimitive()) {
            return choice.get("text").getAsString();
        }
        return "";
    }

    private static String extractReasoningText(JsonObject json) {
        if (!json.has("choices") || !json.get("choices").isJsonArray()) return "";
        JsonArray choices = json.getAsJsonArray("choices");
        if (choices.isEmpty() || !choices.get(0).isJsonObject()) return "";
        JsonObject choice = choices.get(0).getAsJsonObject();
        JsonObject msg = choice.has("message") && choice.get("message").isJsonObject()
            ? choice.getAsJsonObject("message") : null;
        if (msg == null) return "";
        for (String key : new String[]{"reasoning_content", "reasoning"}) {
            if (msg.has(key) && msg.get(key).isJsonPrimitive()) {
                String val = msg.get(key).getAsString();
                if (!val.isBlank()) return val;
            }
        }
        return "";
    }

    private static String extractFinishReason(JsonObject json) {
        if (!json.has("choices") || !json.get("choices").isJsonArray()) return "";
        JsonArray choices = json.getAsJsonArray("choices");
        if (choices.isEmpty() || !choices.get(0).isJsonObject()) return "";
        JsonObject choice = choices.get(0).getAsJsonObject();
        if (choice.has("finish_reason") && choice.get("finish_reason").isJsonPrimitive()) {
            return choice.get("finish_reason").getAsString();
        }
        return "";
    }

    private static String extractErrorMessage(String body) {
        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            if (json.has("error")) {
                JsonElement err = json.get("error");
                if (err.isJsonObject() && err.getAsJsonObject().has("message")) {
                    return err.getAsJsonObject().get("message").getAsString();
                }
                if (err.isJsonPrimitive()) {
                    return err.getAsString();
                }
            }
        } catch (Exception ignored) {
        }
        return body == null ? "" : body.substring(0, Math.min(body.length(), 180)).trim();
    }

    private static JsonObject message(String role, String content) {
        JsonObject msg = new JsonObject();
        msg.addProperty("role", role);
        msg.addProperty("content", content);
        return msg;
    }

    private static boolean isHostedOpenAi(String baseUrl) {
        try {
            String host = URI.create(baseUrl).getHost();
            return host != null && host.equalsIgnoreCase("api.openai.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    public record TestResult(boolean ok, String message, long latencyMs) {
    }

    public static CompletableFuture<List<String>> listModels(
        HttpClient client,
        String userAgent,
        String baseUrl,
        String apiKey
    ) {
        String trimmedUrl = baseUrl == null ? "" : baseUrl.trim();
        if (trimmedUrl.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException("AI Base URL is not configured."));
        }

        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (trimmedKey.isEmpty() && isHostedOpenAi(trimmedUrl)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Set AI API Key first."));
        }

        String endpoint = normalizeModelsUrl(trimmedUrl);
        HttpRequest.Builder req = HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(15))
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .GET();

        if (!trimmedKey.isEmpty()) {
            req.header("Authorization", "Bearer " + trimmedKey);
        }

        return client.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            .thenApply(res -> {
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    String errorDetail = extractErrorMessage(res.body());
                    throw new IllegalStateException("HTTP " + res.statusCode() + (errorDetail.isEmpty() ? "" : ": " + errorDetail));
                }

                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                List<String> models = new ArrayList<>();
                if (json.has("data") && json.get("data").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("data")) {
                        if (el.isJsonObject() && el.getAsJsonObject().has("id") && el.getAsJsonObject().get("id").isJsonPrimitive()) {
                            String id = el.getAsJsonObject().get("id").getAsString().trim();
                            if (!id.isEmpty()) models.add(id);
                        }
                    }
                } else if (json.has("models") && json.get("models").isJsonArray()) {
                    // Fallback for endpoints like Ollama's native tags format if ever pointed there
                    for (JsonElement el : json.getAsJsonArray("models")) {
                        if (el.isJsonObject()) {
                            JsonObject obj = el.getAsJsonObject();
                            String id = obj.has("id") && obj.get("id").isJsonPrimitive() ? obj.get("id").getAsString()
                                : (obj.has("name") && obj.get("name").isJsonPrimitive() ? obj.get("name").getAsString() : "");
                            if (!id.isBlank()) models.add(id.trim());
                        } else if (el.isJsonPrimitive()) {
                            String id = el.getAsString().trim();
                            if (!id.isEmpty()) models.add(id);
                        }
                    }
                }

                if (models.isEmpty()) {
                    throw new IllegalStateException("Endpoint returned no models.");
                }

                models.sort(String.CASE_INSENSITIVE_ORDER);
                return models;
            });
    }

    public static CompletableFuture<TestResult> testConnection(
        HttpClient client,
        String userAgent,
        String baseUrl,
        String apiKey,
        String model,
        LimelightConfig.ReasoningEffort reasoningEffort
    ) {
        String trimmedUrl = baseUrl == null ? "" : baseUrl.trim();
        if (trimmedUrl.isEmpty()) {
            return CompletableFuture.completedFuture(new TestResult(false, "AI Base URL is empty.", 0));
        }
        String trimmedModel = model == null ? "" : model.trim();
        if (trimmedModel.isEmpty()) {
            return CompletableFuture.completedFuture(new TestResult(false, "AI Model is empty.", 0));
        }
        String trimmedKey = apiKey == null ? "" : apiKey.trim();
        if (trimmedKey.isEmpty() && isHostedOpenAi(trimmedUrl)) {
            return CompletableFuture.completedFuture(new TestResult(false, "AI API Key is required for api.openai.com.", 0));
        }

        String endpoint = normalizeChatCompletionsUrl(trimmedUrl);
        JsonObject body = new JsonObject();
        body.addProperty("model", trimmedModel);
        body.addProperty("max_tokens", 128);
        if (reasoningEffort != null && reasoningEffort.apiValue() != null) {
            body.addProperty("reasoning_effort", reasoningEffort.apiValue());
        }

        JsonArray messages = new JsonArray();
        messages.add(message("user", "Reply with OK."));
        body.add("messages", messages);

        HttpRequest.Builder req = HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));

        if (!trimmedKey.isEmpty()) {
            req.header("Authorization", "Bearer " + trimmedKey);
        }

        long startNanos = System.nanoTime();
        return client.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            .thenApply(res -> {
                long ms = (System.nanoTime() - startNanos) / 1_000_000L;
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    String errorDetail = extractErrorMessage(res.body());
                    return new TestResult(false, "HTTP " + res.statusCode() + (errorDetail.isEmpty() ? "" : ": " + errorDetail), ms);
                }
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                String answer = extractAnswerText(json);
                if (answer.isEmpty()) {
                    String reasoning = extractReasoningText(json);
                    String finishReason = extractFinishReason(json);
                    if (!reasoning.isEmpty()) {
                        return new TestResult(true, "Connected (" + ms + " ms, reasoning only" + (finishReason.isEmpty() ? "" : ", " + finishReason) + ") · " + trimmedModel, ms);
                    }
                    String detail = finishReason.isEmpty() ? "" : " (finish_reason=" + finishReason + ")";
                    return new TestResult(false, "Connected, but response contained no message text" + detail + ".", ms);
                }
                return new TestResult(true, "Connected (" + ms + " ms) · " + trimmedModel, ms);
            })
            .exceptionally(ex -> {
                long ms = (System.nanoTime() - startNanos) / 1_000_000L;
                Throwable cause = ex;
                while (cause.getCause() != null) cause = cause.getCause();
                String msg = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                return new TestResult(false, msg, ms);
            });
    }

    static String normalizeChatCompletionsUrl(String baseUrl) {
        String trimmed = stripTrailingSlash(baseUrl);
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed;
        }
        return trimmed + "/chat/completions";
    }

    static String normalizeModelsUrl(String baseUrl) {
        String trimmed = stripTrailingSlash(baseUrl);
        if (trimmed.endsWith("/models")) {
            return trimmed;
        }
        if (trimmed.endsWith("/chat/completions")) {
            trimmed = trimmed.substring(0, trimmed.length() - "/chat/completions".length());
        }
        return trimmed + "/models";
    }

    private static String stripTrailingSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
