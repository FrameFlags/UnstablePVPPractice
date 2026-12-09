package com.frameflags.unstablepvppractice;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persists {@link PracticeLearning} in {@code config/unstablepvppractice/adaptive.json}.
 * Writes go through a temp file + atomic replace so an interrupted analysis
 * never leaves a half-written tuning file.
 */
public final class AdaptiveTuningStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir()
            .resolve("unstablepvppractice").resolve("adaptive.json");

    private AdaptiveTuningStore() {
    }

    public static Path file() {
        return FILE;
    }

    public static synchronized void load() {
        if (!Files.exists(FILE)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) {
                return;
            }
            Map<String, Double> values = new LinkedHashMap<>();
            for (Map.Entry<String, com.google.gson.JsonElement> entry : root.entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    values.put(entry.getKey(), entry.getValue().getAsDouble());
                }
            }
            PracticeLearning.load(values);
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Could not read adaptive tuning: {}", e.toString());
        }
    }

    public static synchronized void save() {
        try {
            Files.createDirectories(FILE.getParent());
            JsonObject root = new JsonObject();
            for (Map.Entry<String, Double> entry : PracticeLearning.snapshot().entrySet()) {
                root.addProperty(entry.getKey(), entry.getValue());
            }
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Could not save adaptive tuning: {}", e.toString());
        }
    }
}
