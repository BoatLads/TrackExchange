# TrackExchange → 2028 migration plan (ServerBackend#88)

Goal: make TrackExchange a proper 2028 thin-client — no direct DB/Redis, tracks created
through the backend client lib (the `BoatLabsCore` API facade, same as TimingSystem),
and imported tracks scoped to the importing server (like `/te server here`).

## Architecture

Two client layers exist; **plugins use the facade, not the raw transport**:

- `net.boatlabs:ServerBackend-client` → `BackendClient`/`RpcClient` (raw RabbitMQ). Not used by plugins.
- `net.boatlabs:BoatLabsCore-api` → `net.boatlabs.core.api.BoatLabsCore` — the facade TimingSystem uses.
  `BoatLabsCore.getApi()` gives `createTrack`, `createTrackRegion`, `createTrackLocation`,
  `setTrackField`/`setTrackCore`, `editTrackTag`, `editTrackOption`, `setTrackMedal`, `deleteTrack`;
  the static `BoatLabsCore.serverName()` gives this server's scope label (#83, set by BoatLabsPlugin).

The backend already has every RPC needed to build a track — **no new track RPCs required**. The
only backend addition is a `track.created` broadcast (see §4), chosen over reusing `track.updated`.

## 1. Dependencies (`build.gradle`, `plugin.yml`)

- `me.makkuusen.timing.system:TimingSystem:600` → `:2028-132` (latest 2028; still needed for
  `ApiUtilities` serialization, TS enums, and `TimingSystemAPI` reads). `compileOnly`.
- **add** `compileOnly net.boatlabs:BoatLabsCore-api:2028-102`.
- `plugin.yml`: `depend: [TimingSystem, FastAsyncWorldEdit, BoatLabsCore]`, `softdepend: [BoatLabsPlugin]`
  (so `serverName()` is populated before any import).
- Nexus repo + creds already present in `build.gradle`.

## 2. Import rewrite — `TrackExchangeTrack.createTrack()` returns `int trackId`

Assemble off-main (create/region/sector RPCs block on a reply). All via `BoatLabsCore api = BoatLabsCore.getApi()`:

| Old (direct DB) | New (Core API) |
|---|---|
| `TimingSystem.getDatabase().createTrack(...)` + `Db.fetchFirst("SELECT … ts_tracks")` + `new Track(row)` + `TrackDatabase.tracks.add` | `CoreTrack t = api.createTrack(owner, name, ts, weight, guiItem, spawn, boatUtilsMode)`; `int id = t.id()` |
| *(new — requirement)* | `if (!serverName().isBlank()) api.setTrackField(id, "server", BoatLabsCore.serverName())` (= `/te server here`) |
| `track.setDifficulty(...)` | `api.setTrackField(id, "difficulty", difficulty)` |
| `TrackDatabase.trackRegionNew(...)` + `addTrackRegion` | `api.createTrackRegion(id, index, type, shape, minP, maxP, spawn, points)` (checkpoints = `type=CHECKPOINT`) |
| `TrackDatabase.trackLocationNew(...)` + `createOrUpdateHologram()` | `api.createTrackLocation(id, index, type, location)` (holograms render TS-side) |
| `track.getTrackTags().create(tag)` | `api.editTrackTag(id, tagValue, true)` |
| `track.getTrackOptions().create(op)` | `api.editTrackOption(id, optionId, true)` |
| `track.addContributor(...)` / `TSDatabase.getPlayer` | `api.setTrackField(id, "contributors", uuidListString)` |
| `track.getBoatUtilsSetting().add(...)` | `api.setTrackField(id, "openBoatUtils", settingsJson)` |
| **Undo** `TrackDatabase.removeTrack(track)` | `api.deleteTrack(trackId)` |

Removes all direct-DB coupling: `TrackDatabase`, `TSDatabase`, `blutils.db.*` raw SQL. (No Redis existed.)
Keep TS `ApiUtilities.*` for the serialized string args (locations/items/uuid-lists) so blobs match the
backend format. `ProcessLoad`/`createInverse` store/act on the `int trackId` instead of a `Track`.

## 3. Read-side plumbing
- tab-complete `TrackDatabase.getTracksAsStrings` → `TimingSystemAPI.getAvailableTracks(player)`
- dup-check `TrackDatabase.trackNameNotAvailable` → `TimingSystemAPI.getTrack(loadAs).isPresent()`
- arg resolver `TimingSystemAPI.getTrack(name)` — unchanged (already public)

## 4. `track.created` event (the live-sync fix — signed off)

Problem: a track created by a *separate* plugin via the backend won't be resident in TimingSystem until
`/ts reload` — `BackendTrackSync` ignores `track.updated` for non-resident ids. Fix = a dedicated event,
mirroring the existing `track.released` precedent.

The event is emitted from the **`track.create` RPC handler**, so it is **universal** — it fires for
`/te create`, TrackExchange imports, and debug-cli alike (not a TrackExchange-specific mechanism).

- **ServerBackend**: add `Protocol.EVENT_TRACK_CREATED` + `TrackCreated` model (mirror `TrackUpdated`);
  publish it from the `track.create` handler after insert (mirror `EventPublisher.java:166`).
- **BoatLabsCore**: add `CoreTrackCreated` DTO + `onTrackCreated(Consumer<CoreTrackCreated>)` on the
  `BoatLabsCore` facade (mirror `onTrackReleased`, line 884); wire in `CoreApiImpl`.
- **TimingSystem**: in `BackendTrackSync`, register `api.onTrackCreated(...)` → hydrate a `Track` and add
  to `TrackDatabase.tracks`, with two guards:
  1. **idempotent** — no-op if the id is already resident. Manual `/te create` (`TrackDatabase.trackNew`)
     already does an optimistic local `tracks.add`, so the origin server must not double-add.
  2. **scope-gated** — only add if `appliesToThisServer()` (respect #92). A fresh `/te` track is briefly
     global (server set via a follow-up `setCore`); to avoid a remote server transiently holding it, also
     evict in `onTrackUpdated` when a resident track's update makes it no longer apply here.
  Follow-up `track.updated` events (server/difficulty/contributors/tags/options/boatutils) then apply
  normally since the track is now resident; geometry lazy-loads on first play.
- **TrackExchange**: nothing extra — the broadcast fires from `createTrack`.

## 5. Unchanged / out of scope
- Export (`/tx copy`) — read-only via `Track` getters. Butler HTTP transfer, WorldEdit paste,
  `.trackexchange` v5 format, taskchain orchestration — all kept.
- Sectors/splits are **not** in the v5 file format (pre-existing) — not added here.

## 6. Build/deploy sequence (cascade order)
1. ServerBackend (`track.created`) → CI → bump `BoatLabsCore` client pin if needed.
2. BoatLabsCore (`onTrackCreated`) → CI → new `BoatLabsCore-api:2028-<n>`.
3. TimingSystem (`BackendTrackSync` hydrate) → bump `boatlabscore_version` → CI → `2028-<n>`.
4. TrackExchange (rewrite) → bump TS + Core-api pins to the above → CI → deploy `plugin TrackExchange`.
Deploy backend + Core + TS + TrackExchange together (Core-api change ⇒ redeploy consumers).
