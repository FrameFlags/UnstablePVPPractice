package com.frameflags.unstablepvppractice.primebot.tuning;

/**
 * Named inventory slot used by kit JSON.
 *
 * <p>Indices match vanilla {@code PlayerInventory}: hotbar {@code 0..8},
 * main inventory {@code 9..35}, armor {@code 36..39} in feet-to-head order,
 * offhand {@code 40}. The parser stays free of Minecraft types so schema tests
 * run without a server.
 *
 * @param token          the canonical JSON token, e.g. {@code hotbar.3}
 * @param inventoryIndex vanilla slot index {@code 0..40}
 */
public record KitSlot(String token, int inventoryIndex) {

    public static final int MAINHAND_INDEX = 0;
    public static final int OFFHAND_INDEX = 40;
    public static final int FEET_INDEX = 36;
    public static final int LEGS_INDEX = 37;
    public static final int CHEST_INDEX = 38;
    public static final int HEAD_INDEX = 39;

    public KitSlot {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("slot token must not be blank");
        }
        if (inventoryIndex < MAINHAND_INDEX || inventoryIndex > OFFHAND_INDEX) {
            throw new IllegalArgumentException("slot index out of range: " + inventoryIndex);
        }
    }

    /**
     * Parses a schema slot token.
     *
     * @throws IllegalArgumentException when the token is unknown or the index
     *                                  is outside the allowed range
     */
    public static KitSlot parse(String token) {
        if (token == null) {
            throw new IllegalArgumentException("slot is required");
        }
        return switch (token) {
            case "mainhand" -> new KitSlot("mainhand", MAINHAND_INDEX);
            case "offhand" -> new KitSlot("offhand", OFFHAND_INDEX);
            case "feet" -> new KitSlot("feet", FEET_INDEX);
            case "legs" -> new KitSlot("legs", LEGS_INDEX);
            case "chest" -> new KitSlot("chest", CHEST_INDEX);
            case "head" -> new KitSlot("head", HEAD_INDEX);
            default -> parseIndexed(token);
        };
    }

    private static KitSlot parseIndexed(String token) {
        if (token.startsWith("hotbar.")) {
            int index = parseNumber(token.substring("hotbar.".length()), token);
            if (index < 0 || index >= 9) {
                throw new IllegalArgumentException("hotbar slot must be 0..8: " + token);
            }
            return new KitSlot("hotbar." + index, index);
        }
        if (token.startsWith("inventory.")) {
            int index = parseNumber(token.substring("inventory.".length()), token);
            if (index < 0 || index >= 27) {
                throw new IllegalArgumentException("inventory slot must be 0..26: " + token);
            }
            return new KitSlot("inventory." + index, 9 + index);
        }
        throw new IllegalArgumentException(
                "unknown slot '" + token + "' (use mainhand, offhand, head, chest, legs, feet, "
                        + "hotbar.N or inventory.N)");
    }

    private static int parseNumber(String raw, String token) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("slot index must be an integer: " + token);
        }
        if (!Integer.toString(value).equals(raw)) {
            throw new IllegalArgumentException("slot index must be a plain integer: " + token);
        }
        return value;
    }

    /**
     * Inverse of {@link #parse(String)} for capture paths that walk the
     * vanilla inventory by index.
     *
     * @throws IllegalArgumentException when the index is outside {@code 0..40}
     */
    public static String tokenForIndex(int index) {
        if (index >= 0 && index < 9) {
            return "hotbar." + index;
        }
        if (index >= 9 && index < 36) {
            return "inventory." + (index - 9);
        }
        return switch (index) {
            case FEET_INDEX -> "feet";
            case LEGS_INDEX -> "legs";
            case CHEST_INDEX -> "chest";
            case HEAD_INDEX -> "head";
            case OFFHAND_INDEX -> "offhand";
            default -> throw new IllegalArgumentException("inventory index out of range: " + index);
        };
    }

    public boolean isArmor() {
        return inventoryIndex >= FEET_INDEX && inventoryIndex <= HEAD_INDEX;
    }

    public boolean isMainhand() {
        return inventoryIndex == MAINHAND_INDEX;
    }
}
