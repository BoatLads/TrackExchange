package me.pigalala.trackexchange.trackcomponents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class BoardScopesTest {

    private static final List<BoardScopes.League> LEAGUES =
            List.of(new BoardScopes.League(3, "IBRI", Set.of("Season 4", "Season 5")));

    @Test
    void aBoardWithNoLeagueIsUnscoped() {
        assertEquals(BoardScopes.Scope.UNSCOPED, BoardScopes.resolve(null, null, LEAGUES));
    }

    @Test
    void leagueMatchesIgnoringCaseAndSeasonIgnoringCaseAndSpaces() {
        assertEquals(new BoardScopes.Scope(3, null), BoardScopes.resolve("ibri", null, LEAGUES));
        assertEquals(new BoardScopes.Scope(3, "season5"), BoardScopes.resolve("IBRI", "season5", LEAGUES));
        assertEquals(new BoardScopes.Scope(3, "Season 4"), BoardScopes.resolve("IBRI", "Season 4", LEAGUES));
    }

    @Test
    void anythingElseMatchesNothing() {
        assertNull(BoardScopes.resolve("Nope", null, LEAGUES));
        assertNull(BoardScopes.resolve("IBRI", "Season 9", LEAGUES));
        assertNull(BoardScopes.resolve(null, "Season 5", LEAGUES));
        assertNull(BoardScopes.resolve("IBRI", "Season 5", List.of()));
    }

    @Test
    void theReasonSaysWhichPartIsMissing() {
        assertTrue(BoardScopes.why("Nope", null, LEAGUES).endsWith("no such league"));
        assertTrue(BoardScopes.why("IBRI", "Season 9", LEAGUES).endsWith("no such season"));
        assertTrue(BoardScopes.why(null, "Season 5", LEAGUES).endsWith("a season needs a league"));
    }
}
