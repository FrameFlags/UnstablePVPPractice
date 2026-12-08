package com.frameflags.unstablepvppractice.primebot.simulation;

import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Reads {@code data/primebot/scenarios/<id>.json} from the server's active
 * resource packs.
 *
 * <p>Scenario files ship in the mod jar, so no reload is needed to see them; a
 * server pack overrides one by id exactly like a profile or kit. A broken file
 * is logged and skipped: one bad scenario must not take down the suite.
 *
 * <p>Bot names are globally unique because the manager indexes bots by name and
 * every GameTest shares one server. A collision across files is therefore a
 * rejected file, not a surprise at spawn time.
 */
public final class ScenarioLibrary {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");
    private static final String NAMESPACE = "primebot";
    private static final String DIRECTORY = "scenarios";

    private ScenarioLibrary() {}

    public static Map<String, ScenarioDefinition> load(ResourceManager manager) {
        Map<String, String> files = new TreeMap<>();
        manager.findResources(DIRECTORY, id -> NAMESPACE.equals(id.getNamespace())
                        && id.getPath().endsWith(".json"))
                .forEach((id, resource) -> {
                    String stem = stem(id);
                    try {
                        files.put(stem, read(resource));
                    } catch (IOException e) {
                        LOGGER.warn("[PrimeBot] could not read scenario {}: {}", id, e.getMessage());
                        files.put(stem, null);
                    }
                });
        return parseAll(files);
    }

    /**
     * Merge step exposed for unit tests: id to raw JSON, null when unreadable.
     * Ids are parsed in sorted order so a warning always appears in the same
     * place.
     */
    public static Map<String, ScenarioDefinition> parseAll(Map<String, String> files) {
        Map<String, ScenarioDefinition> scenarios = new LinkedHashMap<>();
        Set<String> botNames = new HashSet<>();
        for (Map.Entry<String, String> entry : new TreeMap<>(files).entrySet()) {
            String id = entry.getKey();
            String json = entry.getValue();
            if (json == null) {
                LOGGER.warn("[PrimeBot] scenario '{}' skipped: resource could not be read", id);
                continue;
            }
            ScenarioDefinition scenario;
            try {
                scenario = ScenarioParser.parse(id, json);
            } catch (SimulationValidationException | RuntimeException e) {
                LOGGER.warn("[PrimeBot] scenario '{}' skipped: {}", id, e.getMessage());
                continue;
            }
            String clash = scenario.bots().stream()
                    .map(ScenarioBot::name)
                    .filter(botNames::contains)
                    .findFirst()
                    .orElse(null);
            if (clash != null) {
                LOGGER.warn("[PrimeBot] scenario '{}' skipped: bot name '{}' is already used",
                        id, clash);
                continue;
            }
            scenario.bots().forEach(bot -> botNames.add(bot.name()));
            scenarios.put(id, scenario);
        }
        return scenarios;
    }

    private static String stem(Identifier id) {
        String path = id.getPath();
        return path.substring(DIRECTORY.length() + 1, path.length() - ".json".length());
    }

    private static String read(Resource resource) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
