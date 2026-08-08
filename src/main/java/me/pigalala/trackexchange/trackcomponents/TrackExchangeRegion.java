package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sk89q.worldedit.math.BlockVector2;
import me.makkuusen.timing.system.ApiUtilities;
import me.makkuusen.timing.system.track.regions.TrackPolyRegion;
import me.makkuusen.timing.system.track.regions.TrackRegion;
import net.boatlabs.core.api.BoatLabsCore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public class TrackExchangeRegion implements TrackComponent {

    private final int regionIndex;
    private final String regionType;
    private final String regionShape;
    private final SimpleLocation spawnLocation;
    private final SimpleLocation minP;
    private final SimpleLocation maxP;
    private final List<String> points;

    public TrackExchangeRegion(TrackRegion trackRegion) {
        regionIndex = trackRegion.getRegionIndex();
        regionType = trackRegion.getRegionType().toString();
        regionShape = trackRegion.getShape().toString();
        spawnLocation = new SimpleLocation(trackRegion.getSpawnLocation());
        minP = new SimpleLocation(trackRegion.getMinP());
        maxP = new SimpleLocation(trackRegion.getMaxP());

        if (trackRegion instanceof TrackPolyRegion polyRegion) {
            points = polyRegion.getPolygonal2DRegion().getPoints().stream().map(vec -> vec.x() + " " + vec.z()).toList();
        } else {
            points = List.of();
        }
    }

    public TrackExchangeRegion(JsonObject regionBody) {
        regionIndex = regionBody.get("index").getAsInt();
        regionType = regionBody.get("type").getAsString();
        regionShape = regionBody.get("shape").getAsString();
        spawnLocation = new SimpleLocation(regionBody.get("spawn").getAsJsonObject());
        minP = new SimpleLocation(regionBody.get("minP").getAsJsonObject());
        maxP = new SimpleLocation(regionBody.get("maxP").getAsJsonObject());

        JsonElement pointsArrayRaw = regionBody.get("points");
        if (pointsArrayRaw == null) {
            points = List.of();
        } else {
            points = pointsArrayRaw.getAsJsonArray().asList().stream()
                    .map(JsonElement::getAsString)
                    .toList();
        }
    }

    public TrackRegion.RegionType getRegionType() {
        return TrackRegion.RegionType.valueOf(regionType);
    }

    public TrackRegion.RegionShape getRegionShape() {
        return TrackRegion.RegionShape.valueOf(regionShape);
    }

    public Location getSpawnLocation(World world) {
        return spawnLocation.toLocation(world);
    }

    public Location getMinP(World world) {
        return minP.toLocation(world);
    }

    public Location getMaxP(World world) {
        return maxP.toLocation(world);
    }

    public List<BlockVector2> getPoints() {
        return points.stream().map(s -> {
            String[] vectorString = s.split(" ");
            return BlockVector2.at(Integer.parseInt(vectorString[0]), Integer.parseInt(vectorString[1]));
        }).toList();
    }

    /**
     * #88: create this region on the backend via the client-lib facade (the same {@code createTrackRegion}
     * RPC TimingSystem uses), instead of the retired {@code TrackDatabase} SQL path. min/max/spawn are
     * serialized with TimingSystem's {@code ApiUtilities} so the wire format matches; poly points carry the
     * paste offset. Off-main (the RPC blocks for the new id).
     */
    public void createOn(BoatLabsCore api, int trackId, World world, Vector offset) {
        Location spawn = getSpawnLocation(world).subtract(offset);
        Location minPLoc = getMinP(world).subtract(offset);
        Location maxPLoc = getMaxP(world).subtract(offset);

        List<int[]> pointList = new ArrayList<>();
        if (getRegionShape() == TrackRegion.RegionShape.POLY) {
            for (BlockVector2 point : getPoints()) {
                pointList.add(new int[]{point.getBlockX() - offset.getBlockX(), point.getBlockZ() - offset.getBlockZ()});
            }
        }

        api.createTrackRegion(trackId, regionIndex, regionType, regionShape,
                ApiUtilities.locationToString(minPLoc), ApiUtilities.locationToString(maxPLoc),
                ApiUtilities.locationToString(spawn), pointList);
    }

    @Override
    public JsonObject asJson() {
        var regionBody = new JsonObject();
        regionBody.addProperty("index", regionIndex);
        regionBody.addProperty("type", regionType);
        regionBody.addProperty("shape", regionShape);
        regionBody.add("spawn", spawnLocation.asJson());
        regionBody.add("minP", minP.asJson());
        regionBody.add("maxP", maxP.asJson());

        if (!points.isEmpty()) {
            var pointsArray = new JsonArray();
            points.forEach(pointsArray::add);
            regionBody.add("points", pointsArray);
        }

        return regionBody;
    }
}
