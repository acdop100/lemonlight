package io.wispforest.limelight.impl.builtin.ai;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class InstalledModsContext {
    private static final Set<String> STOPWORDS = Set.of(
        "how", "to", "do", "i", "you", "we", "make", "craft", "brew", "create", "build", "get", "find",
        "obtain", "use", "uses", "used", "for", "what", "is", "are", "was", "this", "that", "these", "those",
        "the", "a", "an", "in", "of", "with", "on", "at", "from", "minecraft", "mod", "modded", "recipe",
        "recipes", "looking", "picture", "image", "screenshot", "front", "me", "my", "here", "there", "it",
        "can", "does", "item", "block", "entity", "mob", "identify", "recognize", "am", "about", "tell",
        "please", "give", "show", "where", "why", "and", "or"
    );
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9 ]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Map<String, String> MOD_NAME_CACHE = new ConcurrentHashMap<>();

    private InstalledModsContext() {
    }

    public record ModdedItemMatch(String displayName, Identifier id, String modName, int score) {
    }

    public static String modDisplayName(String namespace) {
        if (namespace == null || namespace.isEmpty()) return "Unknown";
        if (namespace.equals("minecraft")) return "Minecraft";
        return MOD_NAME_CACHE.computeIfAbsent(namespace, ns ->
            FabricLoader.getInstance().getModContainer(ns)
                .map(c -> c.getMetadata().getName())
                .orElseGet(() -> titleCase(ns.replace('_', ' ').replace('-', ' ')))
        );
    }

    public static List<String> installedContentModNames() {
        Set<String> namespaces = new LinkedHashSet<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (id != null && !id.getNamespace().equals("minecraft")) {
                namespaces.add(id.getNamespace());
            }
        }
        List<String> names = new ArrayList<>();
        for (String ns : namespaces) {
            names.add(modDisplayName(ns));
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public static @Nullable String buildContextPrompt(String question) {
        List<String> queryTokens = extractCoreTokens(question);
        if (queryTokens.isEmpty()) return null;

        boolean hasVanillaExact = hasExactVanillaItemMatch(normalize(question), queryTokens);
        List<ModdedItemMatch> moddedMatches = findMatchingModdedItems(question, queryTokens, 10);

        // If the query is clearly a vanilla item and no modded item strongly matches, skip extra context.
        if (hasVanillaExact && (moddedMatches.isEmpty() || moddedMatches.get(0).score() < 800)) {
            return null;
        }

        List<String> contentMods = installedContentModNames();
        if (moddedMatches.isEmpty() && contentMods.isEmpty()) {
            return null;
        }

        StringBuilder sb = new StringBuilder();
        if (!moddedMatches.isEmpty()) {
            sb.append("Installed modded items matching this query:\n");
            for (ModdedItemMatch match : moddedMatches) {
                sb.append("- ").append(match.displayName())
                    .append(" (").append(match.id())
                    .append(") [mod: ").append(match.modName()).append("]\n");
            }
        }
        if (!contentMods.isEmpty() && !hasVanillaExact) {
            if (!sb.isEmpty()) sb.append("\n");
            sb.append("Installed content mods: ").append(String.join(", ", contentMods)).append("\n");
        }
        String result = sb.toString().trim();
        return result.isEmpty() ? null : result;
    }

    public static @Nullable String getBestModNameForSearch(String question) {
        List<String> queryTokens = extractCoreTokens(question);
        if (queryTokens.isEmpty()) return null;

        boolean hasVanillaExact = hasExactVanillaItemMatch(normalize(question), queryTokens);
        List<ModdedItemMatch> matches = findMatchingModdedItems(question, queryTokens, 1);
        if (matches.isEmpty()) return null;

        ModdedItemMatch best = matches.get(0);
        if (hasVanillaExact && best.score() < 800) {
            return null;
        }
        if (best.score() >= 300) {
            return best.modName();
        }
        return null;
    }

    public static List<ModdedItemMatch> findMatchingModdedItems(String question, int maxResults) {
        return findMatchingModdedItems(question, extractCoreTokens(question), maxResults);
    }

    private static List<ModdedItemMatch> findMatchingModdedItems(String question, List<String> queryTokens, int maxResults) {
        if (queryTokens.isEmpty()) return List.of();
        String normQ = normalize(question);
        Set<String> querySet = new HashSet<>(queryTokens);

        List<ModdedItemMatch> matches = new ArrayList<>();

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null || id.getNamespace().equals("minecraft")) continue;

            ItemStack stack = item.getDefaultInstance();
            String displayName = stack.getHoverName().getString();
            String normName = normalize(displayName);
            String normPath = normalize(id.getPath().replace('_', ' '));
            String modName = modDisplayName(id.getNamespace());
            String normMod = normalize(modName);

            int score = 0;

            if (normName.length() >= 3 && containsWholePhrase(normQ, normName)) {
                score = 1_000 + normName.length() * 10;
            } else if (normPath.length() >= 3 && containsWholePhrase(normQ, normPath)) {
                score = 900 + normPath.length() * 10;
            } else {
                Set<String> itemTokens = new HashSet<>();
                itemTokens.addAll(tokenize(normName));
                itemTokens.addAll(tokenize(normPath));
                Set<String> modTokens = new HashSet<>(tokenize(normMod));

                int matchedOnItem = 0;
                int matchedOnMod = 0;
                for (String qt : querySet) {
                    if (tokenMatchesSet(qt, itemTokens)) {
                        matchedOnItem++;
                    } else if (tokenMatchesSet(qt, modTokens)) {
                        matchedOnMod++;
                    }
                }

                int totalMatched = matchedOnItem + matchedOnMod;
                if (matchedOnItem > 0 && totalMatched == querySet.size()) {
                    score = 500 + matchedOnItem * 80 + matchedOnMod * 40 - Math.max(0, itemTokens.size() - matchedOnItem) * 15;
                } else if (matchedOnItem >= 2 || (querySet.size() == 1 && matchedOnItem == 1)) {
                    score = 250 + matchedOnItem * 70 + matchedOnMod * 30 - Math.max(0, itemTokens.size() - matchedOnItem) * 10;
                }
            }

            if (score > 0) {
                matches.add(new ModdedItemMatch(displayName, id, modName, score));
            }
        }

        matches.sort(Comparator.comparingInt(ModdedItemMatch::score).reversed()
            .thenComparing(ModdedItemMatch::displayName, String.CASE_INSENSITIVE_ORDER));

        if (matches.size() > maxResults) {
            return new ArrayList<>(matches.subList(0, maxResults));
        }
        return matches;
    }

    private static boolean hasExactVanillaItemMatch(String normQuestion, List<String> queryTokens) {
        if (normQuestion.isEmpty()) return false;
        Set<String> querySet = new HashSet<>(queryTokens);

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null || !id.getNamespace().equals("minecraft")) continue;

            String normName = normalize(item.getDefaultInstance().getHoverName().getString());
            if (normName.length() < 3) continue;

            if (containsWholePhrase(normQuestion, normName)) {
                return true;
            }
            List<String> nameTokens = tokenize(normName);
            if (!nameTokens.isEmpty() && nameTokens.size() == querySet.size() && querySet.containsAll(nameTokens)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tokenMatchesSet(String qt, Set<String> targets) {
        if (targets.contains(qt)) return true;
        if (qt.length() >= 4) {
            for (String target : targets) {
                if (target.startsWith(qt) || (target.length() >= 4 && qt.startsWith(target))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> extractCoreTokens(String text) {
        List<String> out = new ArrayList<>();
        for (String t : tokenize(normalize(text))) {
            if (t.length() >= 2 && !STOPWORDS.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<String> tokenize(String normalized) {
        List<String> out = new ArrayList<>();
        if (normalized.isEmpty()) return out;
        for (String part : normalized.split(" ")) {
            if (!part.isEmpty()) out.add(part);
        }
        return out;
    }

    private static boolean containsWholePhrase(String haystack, String phrase) {
        int start = 0;
        while (true) {
            int idx = haystack.indexOf(phrase, start);
            if (idx == -1) return false;
            boolean leftOk = idx == 0 || !Character.isLetterOrDigit(haystack.charAt(idx - 1));
            int end = idx + phrase.length();
            boolean rightOk = end == haystack.length() || !Character.isLetterOrDigit(haystack.charAt(end));
            if (leftOk && rightOk) return true;
            start = idx + 1;
        }
    }

    private static String normalize(String text) {
        if (text == null) return "";
        return MULTI_SPACE.matcher(
            NON_ALNUM.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ")
        ).replaceAll(" ").trim();
    }

    private static String titleCase(String s) {
        StringBuilder sb = new StringBuilder();
        boolean cap = true;
        for (char c : s.toCharArray()) {
            if (Character.isWhitespace(c)) {
                cap = true;
                sb.append(c);
            } else if (cap) {
                sb.append(Character.toUpperCase(c));
                cap = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }
}
