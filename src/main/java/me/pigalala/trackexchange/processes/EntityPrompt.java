package me.pigalala.trackexchange.processes;

import com.sk89q.worldedit.entity.Entity;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Registry;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Asks the paster whether boats, passive mobs and hostile mobs inside a schematic should be pasted.
 * A kind is only asked about if the schematic holds at least one. Declined (or unanswered) entities are
 * removed from the in-memory clipboard before it is pasted. Blocks the calling (async) thread while waiting.
 */
public final class EntityPrompt {

    private static final long TIMEOUT_SECONDS = 60;
    /** What to say back for a yes and for a no, per player with a question waiting. */
    private static final Map<UUID, String[]> PENDING_REPLY = new ConcurrentHashMap<>();
    private static final Map<UUID, CompletableFuture<Boolean>> PENDING = new ConcurrentHashMap<>();

    private enum Kind {
        BOAT("boat", "boats"), PASSIVE("passive mob", "passive mobs"), HOSTILE("hostile mob", "hostile mobs");

        final String singular, plural;

        Kind(String singular, String plural) {
            this.singular = singular;
            this.plural = plural;
        }
    }

    private EntityPrompt() {
    }

    /** Called by {@code /tex answer}. Returns false if there was nothing to answer. */
    public static boolean answer(Player player, boolean include) {
        CompletableFuture<Boolean> future = PENDING.get(player.getUniqueId());
        if (future == null || !future.complete(include)) {
            return false;
        }
        String[] reply = PENDING_REPLY.getOrDefault(player.getUniqueId(), new String[]{"Including them.", "Leaving out them."});
        player.sendMessage(include
                ? Component.text(reply[0], NamedTextColor.GREEN)
                : Component.text(reply[1], NamedTextColor.RED));
        return true;
    }

    public static void filter(Player player, Clipboard clipboard) {
        for (Kind kind : Kind.values()) {
            List<Entity> matching = new ArrayList<>();
            for (Entity entity : clipboard.getEntities()) {
                if (classify(entity) == kind) {
                    matching.add(entity);
                }
            }
            if (matching.isEmpty()) {
                continue;
            }

            boolean include = ask(player, kind, matching.size());
            if (!include) {
                matching.forEach(Entity::remove);
            }
        }
    }

    private static boolean ask(Player player, Kind kind, int count) {
        String what = count + " " + (count == 1 ? kind.singular : kind.plural);
        return askYesNo(player, Component.text("This schematic contains " + what + ". Paste them? ", NamedTextColor.YELLOW),
                "Including " + what + ".", "Leaving out " + what + ".",
                "No answer, leaving out the " + kind.plural + ".");
    }

    /**
     * Ask the paster a yes/no question in chat and wait for {@code /trackexchange answer}. Blocks the calling (async) thread,
     * and a player has only one question at a time, so ask from a stage that does not run beside another that asks.
     *
     * @return the answer; false when there is none within the timeout
     */
    public static boolean askYesNo(Player player, Component question, String yesReply, String noReply, String timeoutReply) {
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        PENDING_REPLY.put(player.getUniqueId(), new String[]{yesReply, noReply});
        PENDING.put(player.getUniqueId(), future);

        player.sendMessage(question
                .append(Component.text("[Yes]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/trackexchange answer yes")))
                .append(Component.text(" "))
                .append(Component.text("[No]", NamedTextColor.RED, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/trackexchange answer no"))));
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            player.sendMessage(Component.text(timeoutReply, NamedTextColor.GRAY));
            return false;
        } catch (Exception e) {
            return false;
        } finally {
            PENDING.remove(player.getUniqueId(), future);
            PENDING_REPLY.remove(player.getUniqueId());
        }
    }

    private static Kind classify(Entity entity) {
        if (entity.getState() == null) {
            return null;
        }
        NamespacedKey key = NamespacedKey.fromString(entity.getState().getType().id());
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        Class<?> cls = type == null ? null : type.getEntityClass();
        if (cls == null) {
            return null;
        }
        if (Boat.class.isAssignableFrom(cls)) {
            return Kind.BOAT;
        }
        if (!LivingEntity.class.isAssignableFrom(cls) || ArmorStand.class.isAssignableFrom(cls) || Player.class.isAssignableFrom(cls)) {
            return null;
        }
        return Enemy.class.isAssignableFrom(cls) ? Kind.HOSTILE : Kind.PASSIVE;
    }
}
