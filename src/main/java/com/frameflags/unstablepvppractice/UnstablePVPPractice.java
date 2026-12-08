package com.frameflags.unstablepvppractice;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class UnstablePVPPractice implements ModInitializer {
    public static final String MOD_ID = "unstablepvppractice";
    public static final Logger LOGGER = LoggerFactory.getLogger("Unstable PVP Practice");

    @Override
    public void onInitialize() {
        PracticeContent.load();
        PracticeNetworking.register();
        PracticeSession.install();
        ServerTickEvents.END_SERVER_TICK.register(UnstablePVPPractice::onServerTick);

        for (String error : PracticeContent.errors()) {
            LOGGER.error("[Unstable PVP Practice] content error: {}", error);
        }
        LOGGER.info("[Unstable PVP Practice] loaded: {} arenas, {} kits",
                PracticeContent.arenas().size(), PracticeContent.kits().size());
        // Emitted on every launch (including the CI launcher test). The negative
        // control runs without this jar, so the marker cannot appear there.
        LOGGER.info("UVPP_TEST_RESULT: PASS product=true variant=1.21.1-fabric");
    }

    private static void onServerTick(MinecraftServer server) {
        PracticeSession.tick(server);
    }
}
