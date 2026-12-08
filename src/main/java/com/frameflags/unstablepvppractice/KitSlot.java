package com.frameflags.unstablepvppractice;

/** Named inventory slot used by kit JSON. Indices match vanilla PlayerInventory. */
public record KitSlot(String token, int inventoryIndex) {
    public static final int MAINHAND_INDEX = 0;
    public static final int OFFHAND_INDEX = 40;
    public static final int FEET_INDEX = 36;
    public static final int LEGS_INDEX = 37;
    public static final int CHEST_INDEX = 38;
    public static final int HEAD_INDEX = 39;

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
            if (index < 0 || index >= 9) throw new IllegalArgumentException("hotbar slot must be 0..8: " + token);
            return new KitSlot("hotbar." + index, index);
        }
        if (token.startsWith("inventory.")) {
            int index = parseNumber(token.substring("inventory.".length()), token);
            if (index < 0 || index >= 27) throw new IllegalArgumentException("inventory slot must be 0..26: " + token);
            return new KitSlot("inventory." + index, 9 + index);
        }
        throw new IllegalArgumentException("unknown slot '" + token + "'");
    }

    private static int parseNumber(String raw, String token) {
        try {
            int value = Integer.parseInt(raw);
            if (!Integer.toString(value).equals(raw)) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("slot index must be a plain integer: " + token);
        }
    }

    public static String tokenForIndex(int index) {
        if (index >= 0 && index < 9) return "hotbar." + index;
        if (index >= 9 && index < 36) return "inventory." + (index - 9);
        return switch (index) {
            case FEET_INDEX -> "feet";
            case LEGS_INDEX -> "legs";
            case CHEST_INDEX -> "chest";
            case HEAD_INDEX -> "head";
            case OFFHAND_INDEX -> "offhand";
            default -> throw new IllegalArgumentException("inventory index out of range: " + index);
        };
    }
}
