package io.wispforest.limelight.impl.compat.jei;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JeiCompat {
    private static final String JEI_MOD_ID = "jei";
    private static final Set<String> IGNORED_CONNECTORS = Set.of("of", "the", "a", "an", "and", "for", "with");
    private static final Set<String> QUESTION_STOPWORDS = Set.of(
        "how", "to", "do", "i", "you", "we", "make", "craft", "brew", "create", "build", "get", "find",
        "obtain", "use", "uses", "used", "for", "what", "is", "are", "was", "this", "that", "these", "those",
        "the", "a", "an", "in", "of", "with", "on", "at", "from", "minecraft", "mod", "modded", "recipe",
        "recipes", "looking", "picture", "image", "screenshot", "front", "me", "my", "here", "there", "it",
        "can", "does", "item", "block", "entity", "mob", "identify", "recognize", "am"
    );
    private static final Map<String, String> TOKEN_SYNONYMS = Map.of(
        "regen", "regeneration",
        "invis", "invisibility",
        "res", "resistance",
        "vis", "vision",
        "heal", "healing",
        "str", "strength",
        "swift", "swiftness",
        "weak", "weakness",
        "slow", "slowness",
        "slime", "slimeball"
    );
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9 ]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern REGISTRY_ID_PATTERN = Pattern.compile("\\b([a-z0-9_.-]+:[a-z0-9_./-]+)\\b");
    private static final Pattern BOLD_PATTERN = Pattern.compile("\\*\\*([^*]{2,60})\\*\\*");

    private JeiCompat() {
    }

    public static boolean isModLoaded() {
        return FabricLoader.getInstance().isModLoaded(JEI_MOD_ID);
    }

    public static boolean isRuntimeReady() {
        if (!isModLoaded()) return false;
        return JeiRuntimeAccess.isReady();
    }

    public static boolean openRelevantPage(String question, String answer, boolean visionUsed, @Nullable String jeiTarget) {
        if (!isModLoaded()) return false;
        return JeiRuntimeAccess.open(question, answer, visionUsed, jeiTarget);
    }

    public static @Nullable String previewTargetName(String question, String answer, boolean visionUsed, @Nullable String jeiTarget) {
        if (!isModLoaded()) return null;
        return JeiRuntimeAccess.previewName(question, answer, visionUsed, jeiTarget);
    }

    public static void clearSearchFilter() {
        if (!isModLoaded()) return;
        JeiRuntimeAccess.clearFilter();
    }

    private static @Nullable ItemStack findBestMatch(
        Collection<ItemStack> candidates,
        String question,
        String answer,
        boolean visionUsed,
        @Nullable String jeiTarget
    ) {
        // 1. Explicit target emitted by the model (`JEI: Slimeball`, `JEI: Potion of Regeneration`, etc.)
        if (jeiTarget != null && !jeiTarget.isBlank()) {
            ItemStack fromTarget = findByExplicitTarget(candidates, jeiTarget);
            if (fromTarget != null) return fromTarget;
        }

        // 2. For vision queries, prefer the answer (which describes what's on screen) before the question.
        if (visionUsed && answer != null && !answer.isBlank()) {
            ItemStack fromAnswer = findBestInAnswer(candidates, answer);
            if (fromAnswer != null) return fromAnswer;
        }

        // 3. Match against the question (with synonym + prefix matching for things like "regen potion" / "fire res").
        ItemStack fromQuestion = findBestInQuestion(candidates, question);
        if (fromQuestion != null) return fromQuestion;

        // 4. Fallback: match against the answer text.
        if (answer != null && !answer.isBlank()) {
            return findBestInAnswer(candidates, answer);
        }
        return null;
    }

    private static @Nullable ItemStack findByExplicitTarget(Collection<ItemStack> candidates, String jeiTarget) {
        String lower = jeiTarget.toLowerCase(Locale.ROOT).trim();

        // Registry ID form (e.g. "minecraft:slime_ball")
        if (lower.contains(":")) {
            Identifier parsed = Identifier.tryParse(lower);
            if (parsed != null) {
                ItemStack byId = findFirstById(candidates, parsed);
                if (byId != null) return byId;
            }
        }

        String norm = normalize(jeiTarget);
        if (norm.isEmpty()) return null;

        ItemStack exact = findExactOrTokenMatch(candidates, norm);
        if (exact != null) return exact;

        return findBestInQuestion(candidates, norm);
    }

    private static @Nullable ItemStack findBestInQuestion(Collection<ItemStack> candidates, String question) {
        String normalizedText = normalize(question);
        if (normalizedText.isEmpty()) return null;

        Set<String> rawTokens = new HashSet<>(tokenize(normalizedText, false));
        Set<String> expandedTokens = expandSynonyms(rawTokens);

        List<String> coreQueryTokens = new ArrayList<>();
        for (String t : tokenize(normalizedText, false)) {
            if (!QUESTION_STOPWORDS.contains(t) && t.length() >= 2) {
                coreQueryTokens.add(TOKEN_SYNONYMS.getOrDefault(t, t));
            }
        }

        ItemStack bestStack = null;
        int bestScore = 0;

        for (ItemStack stack : candidates) {
            if (stack.isEmpty() || stack.getItem() == Items.AIR) continue;

            String displayName = normalize(stack.getHoverName().getString());
            if (displayName.length() < 3) continue;

            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String pathName = id != null ? normalize(id.getPath().replace('_', ' ')) : "";
            List<String> nameTokens = tokenize(displayName, true);
            Set<String> nameTokenSet = new HashSet<>(nameTokens);

            int score = 0;

            // Tier 1: Exact whole-phrase match on display name (e.g. "cake", "potion of regeneration")
            if (containsWholePhrase(normalizedText, displayName)) {
                score = 10_000 + displayName.length() * 100;
            }
            // Tier 2: All candidate tokens appear in query (with synonyms/prefixes, e.g. "regen potion" -> "Potion of Regeneration")
            else if (!nameTokens.isEmpty() && allCandidateTokensMatched(nameTokens, expandedTokens)) {
                int charSum = 0;
                for (String t : nameTokens) charSum += t.length();
                score = 6_000 + charSum * 100 + nameTokens.size() * 40;
            }
            // Tier 3: Registry path phrase match (useful for modded items)
            else if (pathName.length() >= 3 && containsWholePhrase(normalizedText, pathName)) {
                score = 4_500 + pathName.length() * 80;
            }
            // Tier 4: All core query tokens appear in candidate name (e.g. "fire resistance" -> "Potion of Fire Resistance")
            else if (!coreQueryTokens.isEmpty() && allQueryTokensMatched(coreQueryTokens, nameTokenSet)) {
                int extraTokens = Math.max(0, nameTokens.size() - coreQueryTokens.size());
                score = 2_000 + coreQueryTokens.size() * 100 - extraTokens * 80 - displayName.length();
            }

            if (score <= 0) continue;

            score += variantAdjustment(displayName, rawTokens);

            if (score > bestScore) {
                bestScore = score;
                bestStack = stack;
            }
        }

        return bestStack;
    }

    private static @Nullable ItemStack findBestInAnswer(Collection<ItemStack> candidates, String answer) {
        String lowerRaw = answer.toLowerCase(Locale.ROOT);

        // 1. Explicit registry ID in answer
        Matcher idMatcher = REGISTRY_ID_PATTERN.matcher(lowerRaw);
        while (idMatcher.find()) {
            Identifier parsed = Identifier.tryParse(idMatcher.group(1));
            if (parsed == null) continue;
            ItemStack byId = findFirstById(candidates, parsed);
            if (byId != null) return byId;
        }

        // 2. Last bolded multi-word potion/item if any, otherwise first bolded match
        Matcher boldMatcher = BOLD_PATTERN.matcher(answer);
        ItemStack firstBold = null;
        while (boldMatcher.find()) {
            String phrase = normalize(boldMatcher.group(1));
            if (phrase.isEmpty()) continue;
            ItemStack boldMatch = findExactOrTokenMatch(candidates, phrase);
            if (boldMatch != null) {
                if (firstBold == null) firstBold = boldMatch;
                if (phrase.contains("potion")) return boldMatch;
            }
        }
        if (firstBold != null) return firstBold;

        // 3. Earliest mention in answer
        String normalizedText = normalize(answer);
        if (normalizedText.isEmpty()) return null;

        Set<String> allTokens = new HashSet<>(tokenize(normalizedText, false));
        ItemStack bestStack = null;
        int bestPos = Integer.MAX_VALUE;
        int bestLength = 0;

        for (ItemStack stack : candidates) {
            if (stack.isEmpty() || stack.getItem() == Items.AIR) continue;

            String displayName = normalize(stack.getHoverName().getString());
            if (displayName.length() < 3) continue;

            int pos = indexOfWholePhrase(normalizedText, displayName);
            if (pos == -1) continue;

            int effectivePos = pos;
            if (variantAdjustment(displayName, allTokens) < 0) {
                effectivePos += 20;
            }

            if (effectivePos < bestPos || (effectivePos == bestPos && displayName.length() > bestLength)) {
                bestPos = effectivePos;
                bestLength = displayName.length();
                bestStack = stack;
            }
        }

        return bestStack;
    }

    private static Set<String> expandSynonyms(Set<String> rawTokens) {
        Set<String> expanded = new HashSet<>(rawTokens);
        for (String t : rawTokens) {
            String syn = TOKEN_SYNONYMS.get(t);
            if (syn != null) expanded.add(syn);
        }
        return expanded;
    }

    private static boolean allCandidateTokensMatched(List<String> nameTokens, Set<String> queryTokens) {
        for (String nt : nameTokens) {
            boolean matched = queryTokens.contains(nt);
            if (!matched && nt.length() >= 5) {
                for (String qt : queryTokens) {
                    if (qt.length() >= 4 && nt.startsWith(qt)) {
                        matched = true;
                        break;
                    }
                }
            }
            if (!matched) return false;
        }
        return true;
    }

    private static boolean allQueryTokensMatched(List<String> coreQueryTokens, Set<String> nameTokenSet) {
        for (String qt : coreQueryTokens) {
            boolean matched = nameTokenSet.contains(qt);
            if (!matched && qt.length() >= 3) {
                for (String nt : nameTokenSet) {
                    if (nt.startsWith(qt)) {
                        matched = true;
                        break;
                    }
                }
            }
            if (!matched) return false;
        }
        return true;
    }

    private static @Nullable ItemStack findFirstById(Collection<ItemStack> candidates, Identifier targetId) {
        ItemStack fallback = null;
        for (ItemStack stack : candidates) {
            if (stack.isEmpty() || stack.getItem() == Items.AIR) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (targetId.equals(id)) {
                if (fallback == null) fallback = stack;
                String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
                if (!name.startsWith("splash ") && !name.startsWith("lingering ")) {
                    return stack;
                }
            }
        }
        return fallback;
    }

    private static @Nullable ItemStack findExactOrTokenMatch(Collection<ItemStack> candidates, String normalizedPhrase) {
        Set<String> rawTokens = new HashSet<>(tokenize(normalizedPhrase, true));
        Set<String> phraseTokens = expandSynonyms(rawTokens);
        if (phraseTokens.isEmpty()) return null;

        ItemStack best = null;
        int bestScore = 0;

        for (ItemStack stack : candidates) {
            if (stack.isEmpty() || stack.getItem() == Items.AIR) continue;
            String displayName = normalize(stack.getHoverName().getString());
            if (displayName.length() < 3) continue;

            int score = 0;
            if (displayName.equals(normalizedPhrase)) {
                score = 10_000;
            } else {
                List<String> nameTokens = tokenize(displayName, true);
                if (!nameTokens.isEmpty() && nameTokens.size() == rawTokens.size() && allCandidateTokensMatched(nameTokens, phraseTokens)) {
                    score = 5_000;
                } else if (!nameTokens.isEmpty() && allCandidateTokensMatched(nameTokens, phraseTokens)) {
                    score = 1_000 + displayName.length() * 10;
                }
            }
            if (score <= 0) continue;
            score += variantAdjustment(displayName, rawTokens);
            if (score > bestScore) {
                bestScore = score;
                best = stack;
            }
        }
        return best;
    }

    private static int variantAdjustment(String displayName, Set<String> contextTokens) {
        int adj = 0;
        if (!contextTokens.contains("splash") && displayName.startsWith("splash ")) adj -= 40;
        if (!contextTokens.contains("lingering") && displayName.startsWith("lingering ")) adj -= 40;
        if (!contextTokens.contains("arrow") && displayName.startsWith("arrow of ")) adj -= 40;
        return adj;
    }

    private static List<String> tokenize(String normalized, boolean dropConnectors) {
        List<String> out = new ArrayList<>();
        for (String part : normalized.split(" ")) {
            if (part.isEmpty()) continue;
            if (dropConnectors && IGNORED_CONNECTORS.contains(part)) continue;
            out.add(part);
        }
        return out;
    }

    private static boolean containsWholePhrase(String haystack, String phrase) {
        return indexOfWholePhrase(haystack, phrase) != -1;
    }

    private static int indexOfWholePhrase(String haystack, String phrase) {
        int start = 0;
        while (true) {
            int idx = haystack.indexOf(phrase, start);
            if (idx == -1) return -1;
            boolean leftOk = idx == 0 || !Character.isLetterOrDigit(haystack.charAt(idx - 1));
            int end = idx + phrase.length();
            boolean rightOk = end == haystack.length() || !Character.isLetterOrDigit(haystack.charAt(end));
            if (leftOk && rightOk) return idx;
            start = idx + 1;
        }
    }

    private static boolean looksLikeUsesQuery(String question) {
        if (question == null) return false;
        String q = question.toLowerCase(Locale.ROOT);
        return q.contains("used for")
            || q.contains("uses for")
            || q.contains("uses of")
            || q.contains("what can i make with")
            || q.contains("what is it used")
            || q.contains("recipes using");
    }

    private static String fallbackFilter(String question, @Nullable String jeiTarget) {
        if (jeiTarget != null && !jeiTarget.isBlank()) {
            return jeiTarget;
        }
        if (question == null) return "";
        String cleaned = question.toLowerCase(Locale.ROOT)
            .replaceAll("\\b(how|to|do|i|you|make|craft|brew|get|find|obtain|use|uses|used|for|what|is|are|the|a|an|in|of|with|on|minecraft|mod|recipe|recipes)\\b", " ")
            .replaceAll("[^a-z0-9 ]", " ")
            .replaceAll("\\s+", " ")
            .trim();
        return cleaned.length() > 32 ? cleaned.substring(0, 32).trim() : cleaned;
    }

    private static String normalize(String text) {
        if (text == null) return "";
        return MULTI_SPACE.matcher(
            NON_ALNUM.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ")
        ).replaceAll(" ").trim();
    }

    /**
     * Separate class so JEI API types are only loaded when JEI is actually installed.
     */
    private static final class JeiRuntimeAccess {
        static boolean isReady() {
            return LimelightJeiPlugin.getRuntime() != null;
        }

        static void clearFilter() {
            var runtime = LimelightJeiPlugin.getRuntime();
            if (runtime == null) return;
            runtime.getGuiRuntime().getIngredientFilter().setFilterText("");
        }

        static @Nullable String previewName(String question, String answer, boolean visionUsed, @Nullable String jeiTarget) {
            var runtime = LimelightJeiPlugin.getRuntime();
            if (runtime == null) return null;
            Collection<ItemStack> allIngredients = runtime.getIngredientManager()
                .getAllIngredients(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);
            ItemStack stack = findBestMatch(allIngredients, question, answer, visionUsed, jeiTarget);
            return stack != null && !stack.isEmpty() ? stack.getHoverName().getString() : null;
        }

        static boolean open(String question, String answer, boolean visionUsed, @Nullable String jeiTarget) {
            var runtime = LimelightJeiPlugin.getRuntime();
            if (runtime == null) return false;

            Collection<ItemStack> allIngredients = runtime.getIngredientManager()
                .getAllIngredients(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);

            ItemStack stack = findBestMatch(allIngredients, question, answer, visionUsed, jeiTarget);
            boolean wantsUses = looksLikeUsesQuery(question);
            var guiRuntime = runtime.getGuiRuntime();

            if (stack != null && !stack.isEmpty()) {
                var role = wantsUses
                    ? mezz.jei.api.recipe.RecipeIngredientRole.INPUT
                    : mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT;
                var focus = runtime.getJeiHelpers().getFocusFactory()
                    .createFocus(role, mezz.jei.api.constants.VanillaTypes.ITEM_STACK, stack);
                guiRuntime.getIngredientFilter().setFilterText(stack.getHoverName().getString());
                guiRuntime.getRecipesGui().show(focus);
                return true;
            }

            String filterFallback = fallbackFilter(question, jeiTarget);
            if (!filterFallback.isEmpty()) {
                guiRuntime.getIngredientFilter().setFilterText(filterFallback);
            }
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player != null) {
                mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                return true;
            }
            return false;
        }
    }
}
