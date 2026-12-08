package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.Set;

/**
 * Strict parser for {@code data/primebot/bots/<id>.json}.
 *
 * <p>Reference existence is deliberately not checked here. The loader resolves
 * profile and kit ids against the merged registry, which is the only place that
 * knows about saved config kits and code built-ins.
 */
public final class BotDefinitionParser {

    private static final Set<String> ROOT_KEYS = Set.of("id", "profile", "kit", "team");

    private BotDefinitionParser() {}

    public static BotDefinition parse(String expectedId, String json)
            throws TuningValidationException {
        if (expectedId == null || expectedId.isBlank()) {
            throw new TuningValidationException("bot filename must not be blank");
        }
        if (json == null || json.isBlank()) {
            throw new TuningValidationException("bot is empty");
        }

        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new TuningValidationException("invalid JSON: " + e.getMessage(), e);
        }
        if (!root.isJsonObject()) {
            throw new TuningValidationException("root must be a JSON object");
        }
        return parse(expectedId, root.getAsJsonObject());
    }

    public static BotDefinition parse(String expectedId, JsonObject root)
            throws TuningValidationException {
        rejectUnknown(root, ROOT_KEYS, "bot");

        JsonElement idElement = root.get("id");
        if (idElement == null || idElement.isJsonNull() || !idElement.isJsonPrimitive()
                || !idElement.getAsJsonPrimitive().isString()) {
            throw new TuningValidationException("bot.id must be a string");
        }
        String id = idElement.getAsString();
        if (!id.equals(expectedId)) {
            throw new TuningValidationException(
                    "bot.id '" + id + "' does not match filename '" + expectedId + "'");
        }

        String profileId = requireString(root, "profile", "bot");
        String kitId = requireString(root, "kit", "bot");

        String team = null;
        JsonElement teamElement = root.get("team");
        if (teamElement != null) {
            if (teamElement.isJsonNull() || !teamElement.isJsonPrimitive()
                    || !teamElement.getAsJsonPrimitive().isString()) {
                throw new TuningValidationException("bot.team must be a string");
            }
            team = teamElement.getAsString();
            if (team.isBlank() || !BotDefinition.TEAM_PATTERN.matcher(team).matches()) {
                throw new TuningValidationException("bot.team is invalid: " + team);
            }
        }

        try {
            return new BotDefinition(id, profileId, kitId, team);
        } catch (IllegalArgumentException e) {
            throw new TuningValidationException("bot: " + e.getMessage(), e);
        }
    }

    private static void rejectUnknown(JsonObject object, Set<String> allowed, String path)
            throws TuningValidationException {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new TuningValidationException(path + "." + key + ": unknown field");
            }
        }
    }

    private static String requireString(JsonObject object, String key, String path)
            throws TuningValidationException {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw new TuningValidationException(path + "." + key + " must be a string");
        }
        return element.getAsString();
    }
}
