package com.frameflags.unstablepvppractice.primebot.simulation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSONL codec for {@link TraceLine}.
 *
 * <p>One object per line, no pretty printing and no trailing newline; the
 * writer owns line breaks so a trace is exactly one line per event and diffs
 * stay readable. Unknown fields are ignored when decoding, since a version 1
 * consumer must tolerate a newer producer adding diagnostic fields.
 */
public final class TraceCodec {

    public static final int VERSION = 1;

    private TraceCodec() {}

    public static String encode(TraceLine line) {
        JsonObject object = new JsonObject();
        switch (line) {
            case TraceHeader header -> encodeHeader(object, header);
            case TraceTick tick -> encodeTick(object, tick);
            case TraceHit hit -> encodeHit(object, hit);
            case TraceEnd end -> encodeEnd(object, end);
        }
        return object.toString();
    }

    public static TraceLine decode(String json) throws SimulationValidationException {
        if (json == null || json.isBlank()) {
            throw new SimulationValidationException("trace line is empty");
        }
        JsonElement element;
        try {
            element = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new SimulationValidationException("invalid JSON: " + e.getMessage(), e);
        }
        if (!element.isJsonObject()) {
            throw new SimulationValidationException("trace line must be a JSON object");
        }
        JsonObject object = element.getAsJsonObject();
        String type = requireString(object, "type");
        return switch (type) {
            case "header" -> decodeHeader(object);
            case "tick" -> decodeTick(object);
            case "hit" -> decodeHit(object);
            case "end" -> decodeEnd(object);
            default -> throw new SimulationValidationException("unknown trace line type: " + type);
        };
    }

    // ── Encode ──────────────────────────────────────────────────────────

    private static void encodeHeader(JsonObject object, TraceHeader header) {
        object.addProperty("type", "header");
        object.addProperty("version", header.version());
        object.addProperty("scenario", header.scenarioId());
        object.addProperty("server_tick", header.serverTick());
        JsonArray bots = new JsonArray();
        for (TraceBot bot : header.bots()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", bot.name());
            entry.addProperty("profile", bot.profileId());
            entry.addProperty("kit", bot.kitId());
            entry.add("team", bot.team() == null ? JsonNull.INSTANCE : new JsonPrimitive(bot.team()));
            entry.addProperty("max_health", bot.maxHealth());
            bots.add(entry);
        }
        object.add("bots", bots);
    }

    private static void encodeTick(JsonObject object, TraceTick tick) {
        object.addProperty("type", "tick");
        object.addProperty("tick", tick.tick());
        JsonArray bots = new JsonArray();
        for (TraceBotState state : tick.bots()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", state.name());
            entry.addProperty("goal", state.goal());
            entry.addProperty("health", state.health());
            entry.add("x", rounded(state.x()));
            entry.add("y", rounded(state.y()));
            entry.add("z", rounded(state.z()));
            bots.add(entry);
        }
        object.add("bots", bots);
    }

    private static void encodeHit(JsonObject object, TraceHit hit) {
        object.addProperty("type", "hit");
        object.addProperty("tick", hit.tick());
        object.addProperty("attacker", hit.attacker());
        object.addProperty("victim", hit.victim());
        object.addProperty("damage", hit.damage());
    }

    private static void encodeEnd(JsonObject object, TraceEnd end) {
        object.addProperty("type", "end");
        object.addProperty("tick", end.tick());
        JsonObject goals = new JsonObject();
        for (Map.Entry<String, String> entry : end.finalGoals().entrySet()) {
            goals.addProperty(entry.getKey(), entry.getValue());
        }
        object.add("final_goals", goals);
    }

    /** Keeps traces small and diffs readable; 1e-4 blocks is far below one tick of movement. */
    private static JsonPrimitive rounded(double value) {
        return new JsonPrimitive(Math.round(value * 10_000.0) / 10_000.0);
    }

    // ── Decode ──────────────────────────────────────────────────────────

    private static TraceHeader decodeHeader(JsonObject object) throws SimulationValidationException {
        int version = requireInt(object, "version");
        if (version != VERSION) {
            throw new SimulationValidationException(
                    "unsupported trace version: " + version + " (expected " + VERSION + ")");
        }
        String scenario = requireString(object, "scenario");
        long serverTick = requireLong(object, "server_tick");
        JsonArray array = requireArray(object, "bots");
        List<TraceBot> bots = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String path = "header.bots[" + i + "]";
            JsonObject entry = requireObject(array.get(i), path);
            bots.add(new TraceBot(
                    requireString(entry, "name"),
                    requireString(entry, "profile"),
                    requireString(entry, "kit"),
                    optionalString(entry, "team"),
                    requireDouble(entry, "max_health")));
        }
        return new TraceHeader(version, scenario, serverTick, bots);
    }

    private static TraceTick decodeTick(JsonObject object) throws SimulationValidationException {
        int tick = requireInt(object, "tick");
        JsonArray array = requireArray(object, "bots");
        List<TraceBotState> bots = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String path = "tick.bots[" + i + "]";
            JsonObject entry = requireObject(array.get(i), path);
            bots.add(new TraceBotState(
                    requireString(entry, "name"),
                    requireString(entry, "goal"),
                    requireDouble(entry, "health"),
                    requireDouble(entry, "x"),
                    requireDouble(entry, "y"),
                    requireDouble(entry, "z")));
        }
        return new TraceTick(tick, bots);
    }

    private static TraceHit decodeHit(JsonObject object) throws SimulationValidationException {
        return new TraceHit(
                requireInt(object, "tick"),
                requireString(object, "attacker"),
                requireString(object, "victim"),
                requireDouble(object, "damage"));
    }

    private static TraceEnd decodeEnd(JsonObject object) throws SimulationValidationException {
        JsonObject goalsObject = requireObject(object.get("final_goals"), "end.final_goals");
        Map<String, String> goals = new LinkedHashMap<>();
        for (String name : goalsObject.keySet()) {
            JsonElement value = goalsObject.get(name);
            if (!isString(value)) {
                throw new SimulationValidationException("end.final_goals." + name + " must be a string");
            }
            goals.put(name, value.getAsString());
        }
        return new TraceEnd(requireInt(object, "tick"), goals);
    }

    private static JsonObject requireObject(JsonElement element, String path)
            throws SimulationValidationException {
        if (element == null || !element.isJsonObject()) {
            throw new SimulationValidationException(path + " must be an object");
        }
        return element.getAsJsonObject();
    }

    private static JsonArray requireArray(JsonObject object, String key)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonArray()) {
            throw new SimulationValidationException(key + " must be an array");
        }
        return element.getAsJsonArray();
    }

    private static String requireString(JsonObject object, String key)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (!isString(element)) {
            throw new SimulationValidationException(key + " must be a string");
        }
        return element.getAsString();
    }

    private static String optionalString(JsonObject object, String key)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!isString(element)) {
            throw new SimulationValidationException(key + " must be a string");
        }
        return element.getAsString();
    }

    private static int requireInt(JsonObject object, String key) throws SimulationValidationException {
        double value = requireDouble(object, key);
        if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new SimulationValidationException(key + " must be an integer: " + value);
        }
        return (int) value;
    }

    private static long requireLong(JsonObject object, String key) throws SimulationValidationException {
        double value = requireDouble(object, key);
        if (value != Math.rint(value) || value < Long.MIN_VALUE || value > Long.MAX_VALUE) {
            throw new SimulationValidationException(key + " must be an integer: " + value);
        }
        return (long) value;
    }

    private static double requireDouble(JsonObject object, String key)
            throws SimulationValidationException {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new SimulationValidationException(key + " must be a number");
        }
        return element.getAsDouble();
    }

    private static boolean isString(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }
}
