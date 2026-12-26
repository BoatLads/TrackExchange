package me.pigalala.trackexchange.trackcomponents;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Matches a board's league and season, which a file names, against the leagues of this server. Pure, so it is tested
 * without a server. League names match ignoring case; a season matches ignoring case and spaces, as commands spell it
 * (TimingSystem's {@code Season.getCommandName}).
 */
public final class BoardScopes {

    /** A league as this server has it. */
    public record League(int id, String name, Set<String> seasons) {
    }

    /** The scope found for a board: {@code leagueId} 0 is unscoped. */
    public record Scope(int leagueId, String season) {
        public static final Scope UNSCOPED = new Scope(0, null);
    }

    private BoardScopes() {
    }

    /**
     * @return {@link Scope#UNSCOPED} when the file names no league (and no season), the league and season when both are
     *         here, or null when the file names a league or season this server does not have
     */
    public static Scope resolve(String league, String season, List<League> leagues) {
        if (league == null && season == null) {
            return Scope.UNSCOPED;
        }
        if (league == null) {
            return null;                                       // a season needs a league
        }
        for (League l : leagues) {
            if (!l.name().equalsIgnoreCase(league)) {
                continue;
            }
            if (season == null) {
                return new Scope(l.id(), null);
            }
            for (String s : l.seasons()) {
                if (commandName(s).equals(commandName(season))) {
                    return new Scope(l.id(), season);
                }
            }
            return null;
        }
        return null;
    }

    /** Why {@code resolve} found nothing, for a player to read. */
    public static String why(String league, String season, List<League> leagues) {
        String name = league == null ? "no league" : league;
        String what = "board for " + name + (season == null ? "" : " " + season);
        if (league == null) {
            return what + ": a season needs a league";
        }
        boolean known = leagues.stream().anyMatch(l -> l.name().equalsIgnoreCase(league));
        return what + (known ? ": no such season" : ": no such league");
    }

    static String commandName(String season) {
        return season.replace(" ", "").toLowerCase(Locale.ROOT);
    }
}
