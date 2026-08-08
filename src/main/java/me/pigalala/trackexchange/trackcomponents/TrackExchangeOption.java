package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonObject;
import me.makkuusen.timing.system.track.options.TrackOption;
import net.boatlabs.core.api.BoatLabsCore;

import java.util.Optional;

public class TrackExchangeOption implements TrackComponent {

    private final int id;

    public TrackExchangeOption(TrackOption trackOption) {
        id = trackOption.getId();
    }

    public TrackExchangeOption(JsonObject optionBody) {
        id = optionBody.get("id").getAsInt();
    }

    public Optional<TrackOption> toTrackOption() {
        try {
            return Optional.of(TrackOption.fromID(id));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** #88: attach this option to the track backend-side ({@code editTrackOption}), skipping unknown ids. */
    public void createOn(BoatLabsCore api, int trackId) {
        if (toTrackOption().isPresent()) {
            api.editTrackOption(trackId, id, true);
        }
    }

    public JsonObject asJson() {
        var optionBody = new JsonObject();
        optionBody.addProperty("id", id);
        return optionBody;
    }
}
