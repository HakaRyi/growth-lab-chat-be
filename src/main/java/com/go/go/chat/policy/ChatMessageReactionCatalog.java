package com.go.go.chat.policy;

import com.go.go.exception.FieldValidationException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates and normalizes chat message reaction emojis, keeping backward compatibility
 * with the legacy 6 fixed reaction names (LIKE, HEART, LAUGH, WOW, SAD, ANGRY).
 */
public final class ChatMessageReactionCatalog {

    private static final Map<String, String> LEGACY_CODE_TO_EMOJI = Map.of(
            "LIKE", "👍",
            "HEART", "❤️",
            "LAUGH", "😂",
            "WOW", "😮",
            "SAD", "😢",
            "ANGRY", "😡");

    private static final Set<String> ALLOWED_REACTION_EMOJIS;

    static {
        List<String> orderedEmojis = List.of(
                // Smileys (24 from #477 + legacy angry emoji)
                "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣",
                "😊", "😇", "🙂", "😉", "😍", "🥰", "😘", "😋",
                "😎", "🤩", "🥳", "🤔", "😮", "😢", "😭", "😴",
                "😡",
                // Gestures (24)
                "👍", "👎", "👏", "🙌", "🙏", "👋", "🤝", "✌️",
                "🤞", "🤟", "👌", "🤙", "👊", "✊", "💪", "🤲",
                "👀", "🙋", "🙆", "🙅", "🤷", "🤦", "💁", "🙇",
                // Hearts & Symbols (24)
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
                "💖", "💕", "💞", "💔", "💯", "✨", "🔥", "⭐",
                "🌟", "💫", "✅", "❗", "❓", "💤", "🎵", "💬",
                // Food & Drink (24)
                "🍎", "🍓", "🍑", "🍉", "🍋", "🥑", "🍕", "🍔",
                "🍟", "🌮", "🍣", "🍜", "🍙", "🍗", "🥟", "🍰",
                "🍩", "🍪", "🍫", "🍦", "☕", "🧋", "🍺", "🥂",
                // Activity & Travel (24)
                "🎉", "🎊", "🎁", "🎂", "🎈", "🏆", "🥇", "⚽",
                "🏀", "⚾", "🎾", "🎮", "🎧", "🎨", "📷", "🎬",
                "📚", "💻", "✈️", "🚗", "🏖️", "⛺", "🌙", "☀️");
        ALLOWED_REACTION_EMOJIS = Collections.unmodifiableSet(new LinkedHashSet<>(orderedEmojis));
    }

    private ChatMessageReactionCatalog() {
    }

    /** Validates user input reactionType and maps legacy codes to standard Unicode emojis. */
    public static String normalizeAndValidate(String rawReaction) {
        if (rawReaction == null || rawReaction.isBlank()) {
            throw new FieldValidationException("reactionType", "reactionType is required");
        }
        String trimmedReaction = rawReaction.trim();
        String legacyMappedEmoji = LEGACY_CODE_TO_EMOJI.get(trimmedReaction.toUpperCase(Locale.ROOT));
        if (legacyMappedEmoji != null) {
            return legacyMappedEmoji;
        }
        if (ALLOWED_REACTION_EMOJIS.contains(trimmedReaction)) {
            return trimmedReaction;
        }
        throw new FieldValidationException("reactionType", "Unsupported reaction emoji");
    }

    /** Normalizes a reaction value stored in MongoDB without failing on legacy rows. */
    public static String normalizeStoredReaction(String storedReaction) {
        if (storedReaction == null || storedReaction.isBlank()) {
            return null;
        }
        String trimmedReaction = storedReaction.trim();
        String legacyMappedEmoji = LEGACY_CODE_TO_EMOJI.get(trimmedReaction.toUpperCase(Locale.ROOT));
        return legacyMappedEmoji != null ? legacyMappedEmoji : trimmedReaction;
    }

    public static Set<String> allowedEmojis() {
        return ALLOWED_REACTION_EMOJIS;
    }
}
