package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;

import java.util.Locale;
import java.util.Set;

/**
 * Strict parser for {@code data/primebot/profiles/<id>.json}.
 *
 * <p>Gson is used only as a tree reader. Every field is checked by hand so
 * unknown keys, wrong types, fractional integers and out-of-range values all
 * fail with a path-qualified message instead of silently becoming zero.
 *
 * <p>Weights are partial overrides: a profile that only sets
 * {@code melee_engage} keeps the duelist defaults for every other goal.
 */
public final class ProfileParser {

    private static final Set<String> ROOT_KEYS = Set.of(
            "id", "weights", "commit_margin", "activity_threshold", "score_jitter",
            "humanization", "bc_attack");

    private static final Set<String> HUMANIZATION_KEYS = Set.of(
            "aim_error_degrees", "reaction_delay_ticks", "miss_chance", "cadence_jitter",
            "knockback_delay_ticks");

    /** The original four stay required; knockback delay is an optional addition. */
    private static final Set<String> REQUIRED_HUMANIZATION_KEYS = Set.of(
            "aim_error_degrees", "reaction_delay_ticks", "miss_chance", "cadence_jitter");

    private static final double MAX_WEIGHT = 10.0;

    private ProfileParser() {}

    /**
     * Parses one JSON document.
     *
     * @param expectedId filename stem; must match the document's {@code id}
     * @param json       raw UTF-8 document contents
     * @throws TuningValidationException on syntax or schema failure
     */
    public static BotProfile parse(String expectedId, String json) throws TuningValidationException {
        if (expectedId == null || expectedId.isBlank()) {
            throw new TuningValidationException("profile filename must not be blank");
        }
        if (json == null || json.isBlank()) {
            throw new TuningValidationException("profile is empty");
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

    public static BotProfile parse(String expectedId, JsonObject root) throws TuningValidationException {
        rejectUnknown(root, ROOT_KEYS, "profile");

        String id = requireString(root, "id", "profile");
        if (!id.equals(expectedId)) {
            throw new TuningValidationException(
                    "profile.id '" + id + "' does not match filename '" + expectedId + "'");
        }

        PlaystyleProfile.Builder playstyle = PlaystyleProfile.builder();
        JsonElement weightsElement = root.get("weights");
        if (weightsElement != null) {
            if (!weightsElement.isJsonObject()) {
                throw new TuningValidationException("profile.weights must be an object");
            }
            JsonObject weights = weightsElement.getAsJsonObject();
            for (var entry : weights.entrySet()) {
                GoalType goal = parseGoal(entry.getKey());
                double weight = requireDouble(
                        entry.getValue(), "profile.weights." + entry.getKey(), 0.0, MAX_WEIGHT);
                playstyle.weight(goal, weight);
            }
        }

        if (root.has("commit_margin")) {
            playstyle.commitMargin(requireDouble(
                    root.get("commit_margin"), "profile.commit_margin", 0.0, 1.0));
        }
        if (root.has("activity_threshold")) {
            playstyle.activityThreshold(requireDouble(
                    root.get("activity_threshold"), "profile.activity_threshold", 0.0, 1.0));
        }
        if (root.has("score_jitter")) {
            playstyle.scoreJitter(requireDouble(
                    root.get("score_jitter"),
                    "profile.score_jitter",
                    0.0,
                    PlaystyleProfile.MAX_SCORE_JITTER));
        }

        HumanizationSettings humanization = HumanizationSettings.PERFECT;
        JsonElement humanizationElement = root.get("humanization");
        if (humanizationElement != null) {
            if (!humanizationElement.isJsonObject()) {
                throw new TuningValidationException("profile.humanization must be an object");
            }
            JsonObject object = humanizationElement.getAsJsonObject();
            rejectUnknown(object, HUMANIZATION_KEYS, "profile.humanization");
            requireAll(object, REQUIRED_HUMANIZATION_KEYS, "profile.humanization");

            double aim = requireDouble(
                    object.get("aim_error_degrees"),
                    "profile.humanization.aim_error_degrees",
                    0.0, HumanizationSettings.MAX_AIM_ERROR_DEGREES);
            int reaction = requireInt(
                    object.get("reaction_delay_ticks"),
                    "profile.humanization.reaction_delay_ticks",
                    0, HumanizationSettings.MAX_REACTION_DELAY_TICKS);
            double miss = requireDouble(
                    object.get("miss_chance"),
                    "profile.humanization.miss_chance",
                    0.0, 1.0);
            double jitter = requireDouble(
                    object.get("cadence_jitter"),
                    "profile.humanization.cadence_jitter",
                    0.0, HumanizationSettings.MAX_CADENCE_JITTER);

            int knockbackDelay = object.has("knockback_delay_ticks")
                    ? requireInt(object.get("knockback_delay_ticks"),
                            "profile.humanization.knockback_delay_ticks",
                            0, HumanizationSettings.MAX_KNOCKBACK_DELAY_TICKS)
                    : 0;

            humanization = new HumanizationSettings(aim, reaction, miss, jitter, knockbackDelay);
        }

        boolean bcAttack = root.has("bc_attack")
                && requireBoolean(root.get("bc_attack"), "profile.bc_attack");

        try {
            return new BotProfile(id, playstyle.build(), humanization, bcAttack);
        } catch (IllegalArgumentException e) {
            throw new TuningValidationException("profile: " + e.getMessage(), e);
        }
    }

    private static GoalType parseGoal(String key) throws TuningValidationException {
        for (GoalType goal : GoalType.values()) {
            if (goal.name().toLowerCase(Locale.ROOT).equals(key)) {
                return goal;
            }
        }
        throw new TuningValidationException("profile.weights." + key + ": unknown goal");
    }

    private static void rejectUnknown(JsonObject object, Set<String> allowed, String path)
            throws TuningValidationException {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new TuningValidationException(path + "." + key + ": unknown field");
            }
        }
    }

    private static void requireAll(JsonObject object, Set<String> required, String path)
            throws TuningValidationException {
        for (String key : required) {
            if (!object.has(key)) {
                throw new TuningValidationException(path + "." + key + ": field is required");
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

    private static boolean requireBoolean(JsonElement element, String path)
            throws TuningValidationException {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isBoolean()) {
            throw new TuningValidationException(path + " must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static double requireDouble(JsonElement element, String path, double min, double max)
            throws TuningValidationException {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new TuningValidationException(path + " must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new TuningValidationException(
                    path + " must be within [" + min + ", " + max + "]: " + value);
        }
        return value;
    }

    private static int requireInt(JsonElement element, String path, int min, int max)
            throws TuningValidationException {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new TuningValidationException(path + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value)) {
            throw new TuningValidationException(path + " must be a whole number: " + value);
        }
        if (value < min || value > max) {
            throw new TuningValidationException(
                    path + " must be within [" + min + ", " + max + "]: " + value);
        }
        return (int) value;
    }
}
