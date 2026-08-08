package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonObject;
import me.makkuusen.timing.system.ApiUtilities;
import me.makkuusen.timing.system.track.locations.TrackLocation;
import net.boatlabs.core.api.BoatLabsCore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

public class TrackExchangeLocation implements TrackComponent {

    private final int index;
    private final SimpleLocation location;
    private final String type;

    public TrackExchangeLocation(TrackLocation trackLocation) {
        index = trackLocation.getIndex();
        location = new SimpleLocation(trackLocation.getLocation());
        type = trackLocation.getLocationType().toString();
    }

    public TrackExchangeLocation(JsonObject locationBody) {
        index = locationBody.get("index").getAsInt();
        location = new SimpleLocation(locationBody.get("location").getAsJsonObject());
        type = locationBody.get("type").getAsString();
    }

    public TrackLocation.Type getType() {
        return TrackLocation.Type.valueOf(type);
    }

    /**
     * #88: create this location on the backend via the client-lib facade ({@code createTrackLocation}),
     * instead of the retired {@code TrackDatabase} SQL path. Serialized with {@code ApiUtilities} so the
     * wire format matches TimingSystem's; the paste offset is applied.
     */
    public void createOn(BoatLabsCore api, int trackId, World world, Vector offset) {
        Location loc = this.location.toLocation(world).clone();
        loc.setWorld(world);
        loc.subtract(offset);
        api.createTrackLocation(trackId, index, type, ApiUtilities.locationToString(loc));
    }

    public JsonObject asJson() {
        var locationBody = new JsonObject();
        locationBody.addProperty("index", index);
        locationBody.add("location", location.asJson());
        locationBody.addProperty("type", type);
        return locationBody;
    }
}
