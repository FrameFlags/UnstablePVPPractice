package com.frameflags.unstablepvppractice.primebot.bot;

import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.network.ServerPlayerEntity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies a {@code bots/<id>.json} team to a freshly spawned bot.
 *
 * <p>Team membership is a name set on the scoreboard, so a respawn under the
 * same name keeps it and this never runs twice for one bot's lifetime. Called
 * from {@code PrimeBotManager.spawn} after {@code PrimeBotPlayerEntity.create}
 * returns, which is after {@code PlayerManager.onPlayerConnect}.
 */
public final class BotTeamJoiner {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private BotTeamJoiner() {}

    /**
     * @return the team name the bot joined, or {@code null} when the definition
     *         is teamless
     */
    public static String apply(ServerPlayerEntity bot, String teamName) {
        if (teamName == null || teamName.isBlank()) {
            return null;
        }

        Scoreboard scoreboard = bot.getEntityWorld().getServer().getScoreboard();
        Team team = scoreboard.getTeam(teamName);
        if (team == null) {
            team = scoreboard.addTeam(teamName);
            team.setFriendlyFireAllowed(false);
            LOGGER.info("[PrimeBot] created team '{}' for bot '{}'",
                    teamName, bot.getNameForScoreboard());
        }
        scoreboard.addScoreHolderToTeam(bot.getNameForScoreboard(), team);
        return team.getName();
    }
}
