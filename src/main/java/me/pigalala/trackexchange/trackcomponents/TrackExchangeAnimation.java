package me.pigalala.trackexchange.trackcomponents;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.boatlabs.core.api.BoatLabsCore;
import net.boatlabs.core.api.timetrial.CoreTrackAnimations;
import org.bukkit.World;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.function.Consumer;

/**
 * One animation of the track, kept as the JSON of the file's optional {@code animations} list.
 *
 * <p>Format (also in TrackImporter's README): {@code {name, lengthTicks, trigger?, keyframes[], cues[], props[]}}. Positions
 * are in the file's coordinates like everything else. A keyframe has no world; inside a cue's payload every object with
 * {@code world, x, y, z} is a place, and its world is always {@value #WORLD}.
 */
public class TrackExchangeAnimation implements TrackComponent {

    /** Stands for the track's own world. Also what the backend stores for a blob track. */
    public static final String WORLD = "@track";
    private static final String COMMAND = "COMMAND";

    private final JsonObject body;

    public TrackExchangeAnimation(JsonObject body) {
        this.body = body;
    }

    /**
     * @param trackWorld the world the track is in; a keyframe or cue placed in any other cannot go in the file, which has
     *                   one frame of reference, and is reported to {@code skipped}
     */
    public TrackExchangeAnimation(CoreTrackAnimations.Animation animation, String trackWorld, Consumer<String> skipped) {
        body = new JsonObject();
        body.addProperty("name", animation.name());
        body.addProperty("lengthTicks", animation.lengthTicks());
        if (animation.triggerName() != null) {
            body.addProperty("trigger", animation.triggerName());
        }

        JsonArray keyframes = new JsonArray();
        for (CoreTrackAnimations.Keyframe k : orEmpty(animation.keyframes())) {
            if (!isHere(k.world(), trackWorld)) {
                skipped.accept(animation.name() + ": " + k.channel() + " keyframe at tick " + k.tick()
                        + " is in the world '" + k.world() + "'");
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("tick", k.tick());
            o.addProperty("channel", k.channel());
            o.addProperty("x", k.x());
            o.addProperty("y", k.y());
            o.addProperty("z", k.z());
            o.addProperty("yaw", k.yaw());
            o.addProperty("pitch", k.pitch());
            o.addProperty("roll", k.roll());
            o.addProperty("scaleX", k.scaleX());
            o.addProperty("scaleY", k.scaleY());
            o.addProperty("scaleZ", k.scaleZ());
            o.addProperty("pathCurve", k.pathCurve());
            o.addProperty("easing", k.easing());
            o.addProperty("affects", k.affects() == null ? "BOTH" : k.affects());
            keyframes.add(o);
        }
        body.add("keyframes", keyframes);

        JsonArray cues = new JsonArray();
        for (CoreTrackAnimations.Cue c : orEmpty(animation.cues())) {
            JsonObject payload = parse(c.payload());
            if (payload == null || !allHere(payload, trackWorld)) {
                skipped.accept(animation.name() + ": " + c.type() + " cue at tick " + c.tick()
                        + (payload == null ? " cannot be read" : " is in another world"));
                continue;
            }
            move(payload, WORLD, 0, 0, 0);
            JsonObject o = new JsonObject();
            o.addProperty("tick", c.tick());
            o.addProperty("type", c.type());
            o.add("payload", payload);
            cues.add(o);
        }
        body.add("cues", cues);

        JsonArray props = new JsonArray();
        for (CoreTrackAnimations.Prop p : orEmpty(animation.props())) {
            JsonObject data = parse(p.data());
            if (data == null) {
                skipped.accept(animation.name() + ": prop '" + p.name() + "' cannot be read");
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("name", p.name());
            o.addProperty("kind", p.kind());
            o.add("data", data);
            props.add(o);
        }
        body.add("props", props);
    }

    public String getName() {
        return body.get("name").getAsString();
    }

    /**
     * Create it on a pasted track, moved like the rest of it.
     *
     * @param withCommands whether console command cues come along: they run as the console, so only for an op, the same
     *                     rule as writing one with /te
     * @return how many command cues were left out
     */
    public int createOn(BoatLabsCore api, int trackId, World world, Vector offset, String createdBy, boolean withCommands) {
        double dx = -offset.getX();
        double dy = -offset.getY();
        double dz = -offset.getZ();
        int leftOut = 0;
        int id = api.createTrackAnimation(trackId, getName(), body.get("lengthTicks").getAsInt(), createdBy);
        if (body.has("trigger") && !body.get("trigger").isJsonNull()) {
            api.setTrackAnimationTrigger(id, body.get("trigger").getAsString());
        }
        for (JsonElement e : list("props")) {
            JsonObject p = e.getAsJsonObject();
            api.setTrackAnimationProp(id, p.get("name").getAsString(), p.get("kind").getAsString(), p.get("data").toString());
        }
        for (JsonElement e : list("keyframes")) {
            JsonObject k = e.getAsJsonObject();
            api.setTrackAnimationKeyframe(id, text(k, "channel", "CAMERA"), k.get("tick").getAsInt(), world.getName(),
                    k.get("x").getAsDouble() + dx, k.get("y").getAsDouble() + dy, k.get("z").getAsDouble() + dz,
                    number(k, "yaw", 0), number(k, "pitch", 0), number(k, "roll", 0),
                    number(k, "scaleX", 1), number(k, "scaleY", 1), number(k, "scaleZ", 1),
                    text(k, "pathCurve", "BEZIER"), text(k, "easing", "LINEAR"), text(k, "affects", "BOTH"));
        }
        for (JsonElement e : list("cues")) {
            JsonObject c = e.getAsJsonObject();
            String type = c.get("type").getAsString();
            if (COMMAND.equalsIgnoreCase(type) && !withCommands) {
                leftOut++;
                continue;
            }
            JsonObject payload = c.getAsJsonObject("payload").deepCopy();
            move(payload, world.getName(), dx, dy, dz);
            api.setTrackAnimationCue(id, c.get("tick").getAsInt(), type, payload.toString());
        }
        return leftOut;
    }

    @Override
    public JsonObject asJson() {
        return body;
    }

    private JsonArray list(String key) {
        return body.has(key) && body.get(key).isJsonArray() ? body.getAsJsonArray(key) : new JsonArray();
    }

    private static boolean isHere(String world, String trackWorld) {
        return WORLD.equals(world) || trackWorld.equals(world);
    }

    private static boolean isPlace(JsonObject o) {
        return o.has("world") && o.get("world").isJsonPrimitive() && o.has("x") && o.has("y") && o.has("z");
    }

    private static boolean allHere(JsonElement e, String trackWorld) {
        if (e.isJsonArray()) {
            return e.getAsJsonArray().asList().stream().allMatch(item -> allHere(item, trackWorld));
        }
        if (!e.isJsonObject()) {
            return true;
        }
        JsonObject o = e.getAsJsonObject();
        return (!isPlace(o) || isHere(o.get("world").getAsString(), trackWorld))
                && o.entrySet().stream().allMatch(member -> allHere(member.getValue(), trackWorld));
    }

    private static void move(JsonElement e, String world, double dx, double dy, double dz) {
        if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(item -> move(item, world, dx, dy, dz));
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (isPlace(o)) {
                o.addProperty("x", o.get("x").getAsDouble() + dx);
                o.addProperty("y", o.get("y").getAsDouble() + dy);
                o.addProperty("z", o.get("z").getAsDouble() + dz);
                o.addProperty("world", world);
            }
            o.entrySet().forEach(member -> move(member.getValue(), world, dx, dy, dz));
        }
    }

    private static JsonObject parse(String json) {
        try {
            return JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(JsonObject o, String key, String absent) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : absent;
    }

    private static float number(JsonObject o, String key, float absent) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsFloat() : absent;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
