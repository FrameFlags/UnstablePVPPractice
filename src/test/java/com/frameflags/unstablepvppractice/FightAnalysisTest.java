package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FightAnalysisTest {
    private static FightFrame frame(int tick, String name, float health, boolean attack,
                                    boolean use, String held, float dealt) {
        return new FightFrame(tick, name, health, 0.0f, 20, 4, 1.0f, attack, use, false,
                true, false, false, held, 0, 0, "", 2.0, 0.0f, 0.0f,
                20.0f, false, 0, dealt, 0.0f, false);
    }

    private static Map<String, List<FightFrame>> sampleFight() {
        List<FightFrame> human = new ArrayList<>();
        List<FightFrame> bot = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            boolean attack = i % 4 == 0;
            String held = "minecraft:diamond_sword";
            boolean use = false;
            if (i == 10) {
                held = "minecraft:golden_apple";
                use = true;
            }
            if (i == 20) {
                held = "minecraft:ender_pearl";
                use = true;
            }
            human.add(frame(i, "Steve", 20.0f - i * 0.1f, attack, use, held,
                    attack ? 3.0f : 0.0f));
            boolean botAttack = i % 4 == 0;
            bot.add(frame(i, "PVPBot1", 20.0f, botAttack, false,
                    "minecraft:diamond_sword", i % 8 == 0 ? 2.0f : 0.0f));
        }
        Map<String, List<FightFrame>> frames = new LinkedHashMap<>();
        frames.put("Steve", human);
        frames.put("PVPBot1", bot);
        return frames;
    }

    @Test
    void analyzerFindsHumanHabits() {
        FightAnalyzer.Result result = FightAnalyzer.analyze(sampleFight(), "Steve");
        assertEquals(2, result.participants().size());
        FightAnalyzer.ParticipantStats human = result.participants().stream()
                .filter(FightAnalyzer.ParticipantStats::human).findFirst().orElseThrow();
        assertEquals(10, human.attacks());
        assertEquals(10, human.hits());
        assertEquals(1.0, human.accuracy(), 1e-9);
        assertEquals(1, human.pearlUses());
        assertEquals(1, human.consumableUses());

        assertTrue(result.proposals().stream().anyMatch(p ->
                p.parameter().equals(PracticeLearning.KEY_PEARL_HEALTH)));
        assertTrue(result.proposals().stream().anyMatch(p ->
                p.parameter().equals(PracticeLearning.KEY_CONSUME_HEALTH)));
        assertTrue(result.goalSteps().containsKey(GoalType.MELEE_ENGAGE));
        assertTrue(result.report().contains("Fight analysis"));
    }

    @Test
    void learningBlendsAndStaysBounded() {
        PracticeLearning.reset();
        try {
            double before = PracticeLearning.pearlRetreatHealth();
            FightAnalyzer.Result result = new FightAnalyzer.Result(List.of(), List.of(
                    new FightAnalyzer.Proposal(PracticeLearning.KEY_PEARL_HEALTH, 20.0,
                            10, "high", "", "")),
                    Map.of(GoalType.MELEE_ENGAGE, 0.05), "");
            assertTrue(PracticeLearning.apply(result));
            assertTrue(PracticeLearning.pearlRetreatHealth() > before);
            assertTrue(PracticeLearning.pearlRetreatHealth() <= PracticeLearning.MAX_HEALTH);

            for (int i = 0; i < 100; i++) {
                PracticeLearning.apply(new FightAnalyzer.Result(List.of(), List.of(),
                        Map.of(GoalType.MELEE_ENGAGE, 0.05), ""));
            }
            assertEquals(PracticeLearning.MAX_GOAL_MULTIPLIER,
                    PracticeLearning.multiplier(GoalType.MELEE_ENGAGE), 1e-9);
        } finally {
            PracticeLearning.reset();
        }
    }

    @Test
    void learnedMultiplierReachesTheBotProfile() {
        PracticeLearning.reset();
        try {
            PracticeLearning.apply(new FightAnalyzer.Result(List.of(), List.of(),
                    Map.of(GoalType.MELEE_ENGAGE, 0.05), ""));
            BotProfile base = new BotProfile("expert", PlaystyleProfile.defaults(),
                    HumanizationSettings.PERFECT);
            KitDefinition kit = new KitDefinition("test", "test", List.of(
                    new KitEntry(KitSlot.parse("hotbar.0"), "minecraft:stick", 1, null)),
                    0, 0.0, 0.0, 0.0);
            BotProfile tuned = PracticeBotTuning.tune(base, kit);
            assertEquals(base.playstyle().weight(GoalType.MELEE_ENGAGE) * 1.05,
                    tuned.playstyle().weight(GoalType.MELEE_ENGAGE), 1e-9);
        } finally {
            PracticeLearning.reset();
        }
    }
}
