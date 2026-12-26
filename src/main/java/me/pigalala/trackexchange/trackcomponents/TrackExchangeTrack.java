package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import lombok.Getter;
import lombok.Setter;
import me.pigalala.trackexchange.TrackExchange;
import me.makkuusen.timing.system.ApiUtilities;
import me.makkuusen.timing.system.track.Track;
import me.makkuusen.timing.system.track.TrackDifficulty;
import net.boatlabs.core.api.BoatLabsCore;
import net.boatlabs.core.api.timetrial.CoreTrack;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@Getter
public class TrackExchangeTrack implements TrackComponent {

    @Setter
    private String displayName;
    private final UUID owner;
    private final long dateCreated;
    private final String guiItem;
    private final int weight;
    private final short boatUtilsMode;
    private final int difficulty;

    private final List<UUID> contributors;
    private final List<TrackExchangeRegion> regions;
    private final List<TrackExchangeLocation> locations;
    private final List<TrackExchangeTag> tags;
    private final List<TrackExchangeOption> options;
    @Nullable
    private final TrackExchangeBoatUtilsSetting boatUtilsSetting;

    /** The track's own animations; a server's belong to no track and are never in a file. */
    private final List<TrackExchangeAnimation> animations;

    private final SimpleLocation spawnLocation;
    private final SimpleLocation origin;

    /** Reads the animations from the backend, so not on the main thread. {@code notes} gets what could not be exported. */
    public TrackExchangeTrack(Track track, SimpleLocation origin, Consumer<String> notes) {
        displayName = track.getDisplayName();
        owner = track.getOwnerUuid();
        dateCreated = track.getDateCreated();
        guiItem = ApiUtilities.itemToString(track.getItem());
        weight = track.getWeight();
        boatUtilsMode = track.getBoatUtilsMode().getId();
        difficulty = track.getDifficulty().map(TrackDifficulty::ordinal).orElse(-1);

        contributors = List.copyOf(track.getContributorUuids());
        regions = track.getTrackRegions().getAllRegions().stream().map(TrackExchangeRegion::new).toList();
        locations = track.getTrackLocations().getLocations().stream().map(TrackExchangeLocation::new).toList();
        tags = track.getTrackTags().get().stream().map(TrackExchangeTag::new).toList();
        options = track.getTrackOptions().getTrackOptions().stream().map(TrackExchangeOption::new).toList();
        boatUtilsSetting = new TrackExchangeBoatUtilsSetting(track.getBoatUtilsSetting());

        spawnLocation = new SimpleLocation(track.getSpawnLocation());
        this.origin = origin;

        BoatLabsCore api = BoatLabsCore.getApi();
        if (api == null) {
            throw new IllegalStateException("BoatLabsCore api unavailable — cannot read the track's animations");
        }
        String world = track.getSpawnLocation().getWorld().getName();
        animations = api.getTrackAnimations(track.getId()).animations().stream()
                .map(a -> new TrackExchangeAnimation(a, world, skipped -> notes.accept("Animation part not exported. " + skipped)))
                .toList();
    }

    public TrackExchangeTrack(JsonObject trackBody) {
        owner = has(trackBody, "owner") ? UUID.fromString(trackBody.get("owner").getAsString()) : null;
        // Older TrackExchange files (and other TimingSystems) wrote the EXPORT time here, and some may
        // omit it; fall back to now so an import never lands a zero/absent date.
        dateCreated = has(trackBody, "dateCreated") ? trackBody.get("dateCreated").getAsLong() : ApiUtilities.getTimestamp();
        guiItem = trackBody.get("guiItem").getAsString();
        weight = trackBody.get("weight").getAsInt();
        boatUtilsMode = trackBody.get("boatUtilsMode").getAsShort();
        difficulty = trackBody.has("difficulty") ? trackBody.get("difficulty").getAsInt() : -1;

        contributors = trackBody.get("contributors").getAsJsonArray().asList().stream()
                .map(json -> UUID.fromString(json.getAsString()))
                .toList();

        regions = trackBody.get("regions").getAsJsonArray().asList().stream()
                .map(json -> new TrackExchangeRegion(json.getAsJsonObject()))
                .toList();

        if (trackBody.has("boatUtilsSetting")) {
            boatUtilsSetting = new TrackExchangeBoatUtilsSetting(trackBody.get("boatUtilsSetting").getAsJsonObject());
        } else {
            boatUtilsSetting = null;
        }

        locations = trackBody.get("locations").getAsJsonArray().asList().stream()
                .map(json -> new TrackExchangeLocation(json.getAsJsonObject()))
                .toList();

        tags = trackBody.get("tags").getAsJsonArray().asList().stream()
                .map(json -> new TrackExchangeTag(json.getAsJsonObject()))
                .toList();

        options = trackBody.get("options").getAsJsonArray().asList().stream()
                .map(json -> new TrackExchangeOption(json.getAsJsonObject()))
                .toList();

        // Not in files from before animations were exported.
        animations = !has(trackBody, "animations") ? List.of()
                : trackBody.get("animations").getAsJsonArray().asList().stream()
                        .map(json -> new TrackExchangeAnimation(json.getAsJsonObject()))
                        .toList();

        spawnLocation = new SimpleLocation(trackBody.get("spawn").getAsJsonObject());
        origin = new SimpleLocation(trackBody.get("origin").getAsJsonObject());
    }

    /**
     * #88: import the track through the backend client-lib facade — the same {@code createTrack} + follow-up
     * RPCs TimingSystem uses — instead of the retired direct-SQL path (no {@code TrackDatabase}/{@code Db}).
     * {@code createTrack} blocks and returns the new id; the rest is assembled with fire-and-forget writes.
     * Runs off the main thread (the process chain is async). Returns the new track id (for undo/delete).
     * {@code notes} gets what did not come along; an animation that fails does not fail the track.
     */
    public int createTrack(Player playerPasting, Consumer<String> notes) {
        BoatLabsCore api = BoatLabsCore.getApi();
        if (api == null) {
            throw new IllegalStateException("BoatLabsCore api unavailable — cannot create track");
        }

        // Use the builder's uuid straight from the file. This used to go through
        // TimingSystemAPI.getTPlayer, which is ONLINE-HERE-only (#89) — and a track's builder is almost
        // never online on the importing server, so every import silently reassigned the track to whoever
        // pasted it. No resolution is needed: the backend stores owner as a plain uuid string
        // (ts_tracks.uuid, nullable) and Track.getOwnerName() renders it offline via player.displays,
        // which is exactly what the contributor writes below already rely on.
        // Fall back to the pasting player only for a file that genuinely carries no owner.
        UUID ownerUuid = this.owner != null ? this.owner : playerPasting.getUniqueId();

        World world = playerPasting.getWorld();
        Vector offset = SimpleLocation.getOffset(origin.toLocation(world).toBlockLocation(), playerPasting.getLocation().toBlockLocation());
        Location newSpawnLocation = spawnLocation.toLocation(world).subtract(offset);

        CoreTrack coreTrack = api.createTrack(ownerUuid.toString(), displayName, dateCreated, weight,
                guiItem, ApiUtilities.locationToString(newSpawnLocation), boatUtilsMode);
        if (coreTrack == null) {
            throw new RuntimeException("Backend could not create track " + displayName);
        }
        int trackId = coreTrack.id();

        // #88: scope the imported track to THIS server (like `/te server here`); an admin can globalize later.
        String serverName = BoatLabsCore.serverName();
        if (serverName != null && !serverName.isBlank()) {
            api.setTrackField(trackId, "server", serverName);
        }

        if (difficulty > -1) {
            api.setTrackField(trackId, "difficulty", difficulty);
        }

        contributors.forEach(uuid -> api.editTrackContributor(trackId, uuid.toString(), true));
        regions.forEach(region -> region.createOn(api, trackId, world, offset));
        locations.forEach(location -> location.createOn(api, trackId, world, offset));
        tags.forEach(tag -> tag.createOn(api, trackId));
        options.forEach(option -> option.createOn(api, trackId));

        if (boatUtilsSetting != null) {
            api.setTrackField(trackId, "openBoatUtils", boatUtilsSetting.asJson().toString());
        }

        int commandsLeftOut = 0;
        for (TrackExchangeAnimation animation : animations) {
            try {
                commandsLeftOut += animation.createOn(api, trackId, world, offset, playerPasting.getUniqueId().toString(),
                        playerPasting.isOp());
            } catch (RuntimeException e) {
                TrackExchange.instance.getSLF4JLogger().warn("Could not create an animation of {}", displayName, e);
                notes.accept("An animation could not be created in full: " + e.getMessage());
            }
        }
        if (commandsLeftOut > 0) {
            notes.accept(commandsLeftOut + " console command cue(s) in the animations were left out: only an op can add those.");
        }

        return trackId;
    }

    /** Present AND non-null — Gson hands back a JsonNull for an explicit {@code null} in the file. */
    private static boolean has(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull();
    }

    @Override
    public JsonObject asJson() {
        var trackBody = new JsonObject();
        if (owner != null) {
            trackBody.addProperty("owner", owner.toString());
        }
        trackBody.addProperty("dateCreated", dateCreated);
        trackBody.addProperty("guiItem", guiItem);
        trackBody.addProperty("weight", weight);
        trackBody.addProperty("trackType", "BOAT"); // For compatibility for other TimingSystems.
        trackBody.addProperty("boatUtilsMode", boatUtilsMode);
        if (difficulty > -1) {
            trackBody.addProperty("difficulty", difficulty);
        }
        trackBody.add("spawn", spawnLocation.asJson());
        trackBody.add("origin", origin.asJson());

        trackBody.addProperty("boatUtilsMode", boatUtilsMode); // For compatibility between TimingSystems
        if (boatUtilsSetting != null) {
            trackBody.add("boatUtilsSetting", boatUtilsSetting.asJson());
        }

        var contributorsArray = new JsonArray();
        contributors.stream()
                .map(UUID::toString)
                .forEach(contributorsArray::add);
        trackBody.add("contributors", contributorsArray);

        var regionsArray = new JsonArray();
        regions.stream()
                .map(TrackExchangeRegion::asJson)
                .forEach(regionsArray::add);
        trackBody.add("regions", regionsArray);

        var locationsArray = new JsonArray();
        locations.forEach(location -> locationsArray.add(location.asJson()));
        trackBody.add("locations", locationsArray);

        var tagsArray = new JsonArray();
        tags.stream()
                .map(TrackExchangeTag::asJson)
                .forEach(tagsArray::add);
        trackBody.add("tags", tagsArray);

        var optionsArray = new JsonArray();
        options.stream()
                .map(TrackExchangeOption::asJson)
                .forEach(optionsArray::add);
        trackBody.add("options", optionsArray);

        var animationsArray = new JsonArray();
        animations.forEach(animation -> animationsArray.add(animation.asJson()));
        trackBody.add("animations", animationsArray);

        return trackBody;
    }
}
