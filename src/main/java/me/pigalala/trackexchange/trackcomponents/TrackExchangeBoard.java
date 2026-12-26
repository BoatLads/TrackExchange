package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonObject;
import me.makkuusen.timing.system.ApiUtilities;
import net.boatlabs.core.api.BoatLabsCore;
import net.boatlabs.core.api.timetrial.CoreBoardLocation;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.function.IntFunction;

/**
 * One trackside leaderboard hologram, kept as an entry of the file's optional {@code boards} list (format version stays 5,
 * like {@code animations}): {@code {index, x, y, z, yaw, pitch, league?, season?}}. Positions are in the file's coordinates
 * like the locations; there is no world. {@code league} and {@code season} are <b>names</b>, since ids mean nothing on
 * another server: matched on paste by {@link BoardScopes}, with the paster asked about any that match nothing.
 */
public class TrackExchangeBoard implements TrackComponent {

    private final int index;
    private final SimpleLocation location;
    private final String league;
    private final String season;

    /**
     * @param leagueNames the league's name by id, or null for a league that is gone: that board is exported unscoped
     * @throws IllegalArgumentException when the stored location cannot be read
     */
    public TrackExchangeBoard(CoreBoardLocation board, IntFunction<String> leagueNames) {
        index = board.index();
        location = parse(board.location());
        String name = board.leagueId() > 0 ? leagueNames.apply(board.leagueId()) : null;
        league = name;
        season = name != null && board.season() != null && !board.season().isBlank() ? board.season() : null;
    }

    public TrackExchangeBoard(JsonObject body, int fallbackIndex) {
        index = body.has("index") && !body.get("index").isJsonNull() ? body.get("index").getAsInt() : fallbackIndex;
        JsonObject position = new JsonObject();
        for (String axis : new String[]{"x", "y", "z"}) {
            position.add(axis, body.get(axis));
        }
        position.addProperty("yaw", number(body, "yaw"));
        position.addProperty("pitch", number(body, "pitch"));
        location = new SimpleLocation(position);
        league = text(body, "league");
        season = text(body, "season");
    }

    public int getIndex() {
        return index;
    }

    public String getLeague() {
        return league;
    }

    public String getSeason() {
        return season;
    }

    /** Create it on the pasted track, moved like the rest of it, with {@code scope} (unscoped is {@link BoardScopes.Scope#UNSCOPED}). */
    public void createOn(BoatLabsCore api, int trackId, World world, Vector offset, BoardScopes.Scope scope) {
        Location loc = location.toLocation(world).clone();
        loc.setWorld(world);
        loc.subtract(offset);
        api.saveBoardLocation(trackId, scope.leagueId(), scope.season(), null, CoreBoardLocation.TRACKSIDE, index,
                ApiUtilities.locationToString(loc));
    }

    public JsonObject asJson() {
        var body = location.asJson();
        body.addProperty("index", index);
        if (league != null) {
            body.addProperty("league", league);
        }
        if (season != null) {
            body.addProperty("season", season);
        }
        return body;
    }

    /** "world x y z yaw pitch", the world possibly the {@code @track} placeholder: the world is not in the file. */
    private static SimpleLocation parse(String stored) {
        String[] p = stored == null ? new String[0] : stored.trim().split(" ");
        if (p.length != 6) {
            throw new IllegalArgumentException("board location '" + stored + "' is not 'world x y z yaw pitch'");
        }
        JsonObject o = new JsonObject();
        o.addProperty("x", Double.parseDouble(p[1]));
        o.addProperty("y", Double.parseDouble(p[2]));
        o.addProperty("z", Double.parseDouble(p[3]));
        o.addProperty("yaw", Float.parseFloat(p[4]));
        o.addProperty("pitch", Float.parseFloat(p[5]));
        return new SimpleLocation(o);
    }

    private static float number(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsFloat() : 0f;
    }

    private static String text(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) {
            return null;
        }
        String s = o.get(key).getAsString().strip();
        return s.isEmpty() ? null : s;
    }
}
