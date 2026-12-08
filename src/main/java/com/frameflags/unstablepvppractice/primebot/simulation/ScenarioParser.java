package com.frameflags.unstablepvppractice.primebot.simulation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strict parser for {@code data/primebot/scenarios/<id>.json}.
 *
 * <p>Unknown keys are rejected, matching the profile, kit and bot parsers. A
 * typo in a field name is a scenario that silently tests nothing, which is
 * worse than a load error.
 */
public final class ScenarioParser {

    private static final Set<String> ROOT_KEYS = Set.of("id", "description", "max_ticks", "bots", "expect");
    private static final Set<String> BOT_KEYS =
            Set.of("name", "profile", "kit", "team", "health", "offset");
    private static final Set<String> EXPECT_KEYS = Set.of("hits", "final_goals");
    private static final Set<String> HIT_KEYS = Set.of("tick", "attacker", "victim");

    private ScenarioParser() {}

    public static ScenarioDefinition parse(String expectedId, String json)
            throws SimulationValidationException {
        if (expectedId == null || expectedId.isBlank()) {
            throw new SimulationValidationException("scenario filename must not be blank");
        }
        if (json == null || json.isBlank()) {
            throw new SimulationValidationException("scenario is empty");
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new SimulationValidationException("invalid JSON: " + e.getMessage(), e);
        }
        if (!root.isJsonObject()) {
            throw new SimulationValidationException("root must be a JSON object");
        }
        return parse(expectedId, root.getAsJsonObject());
    }

    public static ScenarioDefinition parse(String expectedId, JsonObject root)
            throws SimulationValidationException {
        rejectUnknown(root, ROOT_KEYS, "scenario");

        String id = requireString(root, "id", "scenario");
        if (!id.equals(expectedId)) {
            throw new SimulationValidationException(
                    "scenario.id '" + id + "' does not match filename '" + expectedId + "'");
        }

        String description = null;
        JsonElement descriptionElement = root.get("description");
        if (descriptionElement != null) {
            if (!isString(descriptionElement)) {
                throw new SimulationValidationException("scenario.description must be a string");
            }
            description = descriptionElement.getAsString();
        }

        int maxTicks = requireInt(root, "max_ticks", "scenario");
        List<ScenarioBot> bots = parseBots(requireArray(root, "bots", "scenario"));
        ScenarioExpectation expectation = parseExpectation(requireObject(root, "expect", "scenario"));

        try {
            return new ScenarioDefinition(id, description, maxTicks, bots, expectation);
        } catch (IllegalArgumentException e) {
            throw new SimulationValidationException("scenario: " + e.getMessage(), e);
        }
    }

    private static List<ScenarioBot> parseBots(JsonArray array) throws SimulationValidationException {
        List<ScenarioBot> bots = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String path = "scenario.bots[" + i + "]";
            JsonElement element = array.get(i);
            if (!element.isJsonObject()) {
                throw new SimulationValidationException(path + " must be an object");
            }
            JsonObject object = element.getAsJsonObject();
            rejectUnknown(object, BOT_KEYS, path);

            String name = requireString(object, "name", path);
            String profile = requireString(object, "profile", path);
            String kit = requireString(object, "kit", path);

            String team = null;
            JsonElement teamElement = object.get("team");
            if (teamElement != null) {
                if (!isString(teamElement)) {
                    throw new SimulationValidationException(path + ".team must be a string");
                }
                team = teamElement.getAsString();
            }

            double health = requireDouble(object, "health", path);
            JsonArray offset = requireArray(object, "offset", path);
            if (offset.size() != 2) {
                throw new SimulationValidationException(path + ".offset must be [x, z]");
            }
            double x = requireDouble(offset.get(0), path + ".offset[0]");
            double z = requireDouble(offset.get(1), path + ".offset[1]");

            try {
                bots.add(new ScenarioBot(name, profile, kit, team, health, x, z));
            } catch (IllegalArgumentException e) {
                throw new SimulationValidationException(path + ": " + e.getMessage(), e);
            }
        }
        return bots;
    }

    private static ScenarioExpectation parseExpectation(JsonObject object)
            throws SimulationValidationException {
        rejectUnknown(object, EXPECT_KEYS, "scenario.expect");

        JsonArray hitsArray = requireArray(object, "hits", "scenario.expect");
        List<ExpectedHit> hits = new ArrayList<>(hitsArray.size());
        for (int i = 0; i < hitsArray.size(); i++) {
            String path = "scenario.expect.hits[" + i + "]";
            JsonElement element = hitsArray.get(i);
            if (!element.isJsonObject()) {
                throw new SimulationValidationException(path + " must be an object");
            }
            JsonObject hit = element.getAsJsonObject();
            rejectUnknown(hit, HIT_KEYS, path);
            try {
                hits.add(new ExpectedHit(
                        requireInt(hit, "tick", path),
                        requireString(hit, "attacker", path),
                        requireString(hit, "victim", path)));
            } catch (IllegalArgumentException e) {
                throw new SimulationValidationException(path + ": " + e.getMessage(), e);
            }
        }

        JsonObject goalsObject = requireObject(object, "final_goals", "scenario.expect");
        Map<String, String> finalGoals = new LinkedHashMap<>();
        for (String name : goalsObject.keySet()) {
            JsonElement value = goalsObject.get(name);
            if (!isString(value)) {
                throw new SimulationValidationException(
                        "scenario.expect.final_goals." + name + " must be a string");
            }
            finalGoals.put(name, value.getAsString());
        }
        return new ScenarioExpectation(hits, finalGoals);
    }

    private static void rejectUnknown(JsonObject object, Set<String> allowed, String path)
            throws SimulationValidationException {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new SimulationValidationException(path + "." + key + ": unknown field");
            }
        }
    }

    private static String requireString(JsonObject object, String key, String path)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (!isString(element)) {
            throw new SimulationValidationException(path + "." + key + " must be a string");
        }
        return element.getAsString();
    }

    private static int requireInt(JsonObject object, String key, String path)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new SimulationValidationException(path + "." + key + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value)
                || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new SimulationValidationException(path + "." + key + " must be an integer: " + value);
        }
        return (int) value;
    }

    private static double requireDouble(JsonObject object, String key, String path)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null) {
            throw new SimulationValidationException(path + "." + key + " is required");
        }
        return requireDouble(element, path + "." + key);
    }

    private static double requireDouble(JsonElement element, String path)
            throws SimulationValidationException {
        if (!element.isJsonPrimitive()) {
            throw new SimulationValidationException(path + " must be a number");
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            throw new SimulationValidationException(path + " must be a number");
        }
        double value = primitive.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new SimulationValidationException(path + " must be finite: " + value);
        }
        return value;
    }

    private static JsonArray requireArray(JsonObject object, String key, String path)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonArray()) {
            throw new SimulationValidationException(path + "." + key + " must be an array");
        }
        return element.getAsJsonArray();
    }

    private static JsonObject requireObject(JsonObject object, String key, String path)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonObject()) {
            throw new SimulationValidationException(path + "." + key + " must be an object");
        }
        return element.getAsJsonObject();
    }

    private static boolean isString(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }
}
