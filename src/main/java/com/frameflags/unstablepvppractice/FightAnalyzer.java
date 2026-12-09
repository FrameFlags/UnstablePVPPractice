package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Turns one recorded fight into evidence: per-side statistics, plain-language
 * findings about what the human did, and bounded proposals for the bots.
 *
 * <p>Only <em>facts observed in the recording</em> are reported as findings;
 * every proposed change carries the number of examples and a confidence label
 * so a proposal can be reviewed instead of trusted.
 */
public final class FightAnalyzer {
    /** An attack counts as a hit if damage lands within this many ticks. */
    public static final int HIT_WINDOW_TICKS = 3;
    /** Attack attempts needed before accuracy is compared. */
    public static final int MIN_ATTACKS = 8;
    /** Examples needed before a proposal is called high confidence. */
    public static final int MIN_EXAMPLES = 5;
    /** Accuracy gap that makes the human's timing worth learning from. */
    public static final double ACCURACY_GAP = 0.10;

    private FightAnalyzer() {
    }

    public record ParticipantStats(
            String name,
            boolean human,
            int ticks,
            double averageHealth,
            double lowestHealth,
            int attacks,
            int hits,
            double accuracy,
            int sprintAttacks,
            int airAttacks,
            int consumableUses,
            double averageHealthAtConsume,
            int pearlUses,
            double averageHealthAtPearl,
            double damageDealt,
            double damageTaken,
            int blockedHits,
            double averageAttackDistance) {
    }

    public record Proposal(String parameter,
                           double value,
                           int examples,
                           String confidence,
                           String observed,
                           String change) {
    }

    public record Result(List<ParticipantStats> participants,
                         List<Proposal> proposals,
                         Map<GoalType, Double> goalSteps,
                         String report) {
    }

    public static Result analyze(Map<String, List<FightFrame>> framesByParticipant,
                                 String humanName) {
        List<ParticipantStats> participants = new ArrayList<>();
        ParticipantStats human = null;
        List<ParticipantStats> bots = new ArrayList<>();
        int totalTicks = 0;
        if (framesByParticipant != null) {
            for (Map.Entry<String, List<FightFrame>> entry : framesByParticipant.entrySet()) {
                boolean isHuman = entry.getKey().equals(humanName);
                ParticipantStats stats = stats(entry.getKey(), entry.getValue(), isHuman);
                participants.add(stats);
                totalTicks = Math.max(totalTicks, stats.ticks());
                if (isHuman) {
                    human = stats;
                } else {
                    bots.add(stats);
                }
            }
        }
        if (human == null) {
            return new Result(participants, List.of(), Map.of(),
                    "# Fight analysis\n\nNo recording rows were found for " + humanName + ".\n");
        }

        int botAttacks = bots.stream().mapToInt(ParticipantStats::attacks).sum();
        int botHits = bots.stream().mapToInt(ParticipantStats::hits).sum();
        double botAccuracy = botAttacks == 0 ? 0.0 : (double) botHits / botAttacks;

        List<Proposal> proposals = new ArrayList<>();
        if (human.pearlUses() > 0) {
            proposals.add(new Proposal(
                    PracticeLearning.KEY_PEARL_HEALTH,
                    clamp(human.averageHealthAtPearl(),
                            PracticeLearning.MIN_HEALTH, PracticeLearning.MAX_HEALTH),
                    human.pearlUses(),
                    confidence(human.pearlUses()),
                    String.format("You reset with a pearl at %.1f HP on average (%d times).",
                            human.averageHealthAtPearl(), human.pearlUses()),
                    "Bots share a retreat threshold learned from your pearl timing."));
        }
        if (human.consumableUses() > 0) {
            proposals.add(new Proposal(
                    PracticeLearning.KEY_CONSUME_HEALTH,
                    clamp(human.averageHealthAtConsume(),
                            PracticeLearning.MIN_HEALTH, PracticeLearning.MAX_HEALTH),
                    human.consumableUses(),
                    confidence(human.consumableUses()),
                    String.format("You healed at %.1f HP on average (%d uses).",
                            human.averageHealthAtConsume(), human.consumableUses()),
                    "Consume threshold recommendation recorded for review."));
        }

        Map<GoalType, Double> goalSteps = new EnumMap<>(GoalType.class);
        if (human.attacks() >= MIN_ATTACKS && human.accuracy() > botAccuracy + ACCURACY_GAP) {
            goalSteps.merge(GoalType.MELEE_ENGAGE, 0.05, Double::sum);
            goalSteps.merge(GoalType.SUSTAIN, 0.05, Double::sum);
        }
        if (human.pearlUses() > 0
                && human.averageHealthAtPearl() > averagePearlHealth(bots)) {
            goalSteps.merge(GoalType.EMERGENCY_SURVIVAL, 0.05, Double::sum);
        }
        if (human.damageDealt() > 0 && human.damageDealt() < human.damageTaken()
                && human.attacks() >= MIN_ATTACKS) {
            goalSteps.merge(GoalType.SUSTAIN, 0.05, Double::sum);
            goalSteps.merge(GoalType.EMERGENCY_SURVIVAL, 0.05, Double::sum);
        }

        String report = report(participants, human, bots, botAccuracy, proposals, goalSteps, totalTicks);
        return new Result(participants, proposals, goalSteps, report);
    }

    private static ParticipantStats stats(String name, List<FightFrame> frames, boolean human) {
        if (frames == null || frames.isEmpty()) {
            return new ParticipantStats(name, human, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
        int attacks = 0;
        int hits = 0;
        int sprintAttacks = 0;
        int airAttacks = 0;
        int consumableUses = 0;
        int pearlUses = 0;
        int blockedHits = 0;
        double healthSum = 0;
        double lowestHealth = Double.MAX_VALUE;
        double consumeHealthSum = 0;
        double pearlHealthSum = 0;
        double damageDealt = 0;
        double damageTaken = 0;
        double attackDistanceSum = 0;
        int attackDistanceCount = 0;

        for (int i = 0; i < frames.size(); i++) {
            FightFrame frame = frames.get(i);
            healthSum += frame.health();
            lowestHealth = Math.min(lowestHealth, frame.health());
            damageDealt += frame.damageDealt();
            damageTaken += frame.damageTaken();
            if (frame.blockedHit()) {
                blockedHits++;
            }
            if (frame.attack()) {
                attacks++;
                if (frame.sprint()) {
                    sprintAttacks++;
                }
                if (!frame.onGround()) {
                    airAttacks++;
                }
                if (frame.opponentDistance() >= 0) {
                    attackDistanceSum += frame.opponentDistance();
                    attackDistanceCount++;
                }
                if (damageWithin(frames, i)) {
                    hits++;
                }
            }
            if (frame.use()) {
                if (isConsumable(frame.heldItem())) {
                    consumableUses++;
                    consumeHealthSum += frame.health();
                }
                if (frame.heldItem().contains("ender_pearl")) {
                    pearlUses++;
                    pearlHealthSum += frame.health();
                }
            }
        }

        return new ParticipantStats(
                name,
                human,
                frames.size(),
                healthSum / frames.size(),
                lowestHealth,
                attacks,
                hits,
                attacks == 0 ? 0.0 : (double) hits / attacks,
                sprintAttacks,
                airAttacks,
                consumableUses,
                consumableUses == 0 ? 0.0 : consumeHealthSum / consumableUses,
                pearlUses,
                pearlUses == 0 ? 0.0 : pearlHealthSum / pearlUses,
                damageDealt,
                damageTaken,
                blockedHits,
                attackDistanceCount == 0 ? -1.0 : attackDistanceSum / attackDistanceCount);
    }

    private static boolean damageWithin(List<FightFrame> frames, int attackIndex) {
        int end = Math.min(frames.size() - 1, attackIndex + HIT_WINDOW_TICKS);
        for (int i = attackIndex; i <= end; i++) {
            if (frames.get(i).damageDealt() > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isConsumable(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return false;
        }
        return itemId.contains("golden_apple") || itemId.contains("potion")
                || itemId.contains("carrot") || itemId.contains("beef")
                || itemId.contains("bread") || itemId.contains("stew")
                || itemId.contains("berry") || itemId.contains("melon")
                || itemId.contains("chicken") || itemId.contains("cod")
                || itemId.contains("salmon");
    }

    private static double averagePearlHealth(List<ParticipantStats> bots) {
        int uses = 0;
        double sum = 0;
        for (ParticipantStats bot : bots) {
            uses += bot.pearlUses();
            sum += bot.averageHealthAtPearl() * bot.pearlUses();
        }
        return uses == 0 ? 0.0 : sum / uses;
    }

    private static String confidence(int examples) {
        if (examples >= MIN_EXAMPLES) {
            return "high";
        }
        return examples >= 2 ? "medium" : "low";
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String report(List<ParticipantStats> participants,
                                 ParticipantStats human,
                                 List<ParticipantStats> bots,
                                 double botAccuracy,
                                 List<Proposal> proposals,
                                 Map<GoalType, Double> goalSteps,
                                 int ticks) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("# Fight analysis\n\n");
        sb.append(String.format("Recorded %d ticks (%.1f seconds).%n%n", ticks, ticks / 20.0));
        sb.append("## Participants\n\n");
        sb.append("| | attacks | hits | accuracy | sprint hits | air hits | heals | pearls | dmg dealt | dmg taken | blocked |\n");
        sb.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (ParticipantStats stats : participants) {
            sb.append(String.format("| %s%s | %d | %d | %.0f%% | %d | %d | %d | %d | %.1f | %.1f | %d |%n",
                    stats.name(), stats.human() ? " (you)" : "",
                    stats.attacks(), stats.hits(), stats.accuracy() * 100,
                    stats.sprintAttacks(), stats.airAttacks(), stats.consumableUses(),
                    stats.pearlUses(), stats.damageDealt(), stats.damageTaken(),
                    stats.blockedHits()));
        }
        sb.append('\n');

        sb.append("## What you did\n\n");
        sb.append(String.format("- Accuracy: %.0f%% (%d hits / %d attacks); bots: %.0f%%.%n",
                human.accuracy() * 100, human.hits(), human.attacks(), botAccuracy * 100));
        if (human.averageHealthAtConsume() > 0) {
            sb.append(String.format("- Healed at %.1f HP on average.%n",
                    human.averageHealthAtConsume()));
        }
        if (human.pearlUses() > 0) {
            sb.append(String.format("- Reset with pearls %d times, at %.1f HP on average.%n",
                    human.pearlUses(), human.averageHealthAtPearl()));
        }
        if (human.sprintAttacks() > 0) {
            sb.append(String.format("- Sprint-hit %d times (knockback space control).%n",
                    human.sprintAttacks()));
        }
        sb.append(String.format("- Damage dealt %.1f, taken %.1f.%n%n",
                human.damageDealt(), human.damageTaken()));

        sb.append("## Proposed bot changes\n\n");
        if (proposals.isEmpty() && goalSteps.isEmpty()) {
            sb.append("_None - this fight did not show a clear habit to learn._\n");
        }
        for (Proposal proposal : proposals) {
            sb.append(String.format("- **%s** -> %.1f (from %d examples, %s confidence). %s %s%n",
                    proposal.parameter(), proposal.value(), proposal.examples(),
                    proposal.confidence(), proposal.observed(), proposal.change()));
        }
        for (Map.Entry<GoalType, Double> step : goalSteps.entrySet()) {
            sb.append(String.format("- goal %s +%.2f weight.%n", step.getKey(), step.getValue()));
        }
        sb.append('\n');
        return sb.toString();
    }
}
