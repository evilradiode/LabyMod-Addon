package de.evilradio.core.song;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.evilradio.core.EvilConstants;
import de.evilradio.core.EvilRadioAddon;
import de.evilradio.core.hudwidget.CurrentSongHudWidget;
import de.evilradio.core.radio.RadioStream;
import de.evilradio.core.song.artwork.ArtworkCache;
import de.evilradio.core.song.azuracast.AzuraCastNowPlayingService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.labymod.api.client.component.Component;
import net.labymod.api.client.gui.icon.Icon;
import net.labymod.api.util.io.web.request.Request;
import net.labymod.api.util.logging.Logging;

public class CurrentSongService {

  /** Mindestabstand zwischen radioInfo-Calls (Song-Spam / Reconnects). */
  private static final long SHOW_STATUS_MIN_INTERVAL_MS = 5_000L;
  /** Soft-Heartbeat für Presence, falls Songs sehr lange laufen. */
  private static final long SHOW_STATUS_HEARTBEAT_MS = 12L * 60L * 1_000L;
  /** Badges nach letztem API-true behalten (Abmoderation nach Sendeplan-Ende). */
  private static final long LIVE_STATUS_GRACE_MS = 10L * 60L * 1_000L;
  /** {@code ?radioInfo=all}: Songs aller Sender in einem Request. */
  private static final String BULK_RADIO_INFO_KEY = "all";
  /** Nach fehlgeschlagenem Bulk-Request so lange auf Einzelabrufe ausweichen. */
  private static final long BULK_RETRY_AFTER_MS = 10L * 60L * 1_000L;
  private static final ZoneId SHOW_TIME_ZONE = ZoneId.of("Europe/Berlin");
  private static final DateTimeFormatter SHOW_TIME_FORMAT = DateTimeFormatter.ofPattern("H:mm");

  private final Logging logging = Logging.create("EvilRadio-CurrentSongService");

  private final AtomicReference<CurrentSong> currentSong = new AtomicReference<>();
  private final AtomicReference<CurrentSong> previousSong = new AtomicReference<>();
  /** Letzte Sendungsdaten aus radioInfo – einzige Quelle für OnAir/Twitch/DJ/Sendezeit. */
  private final AtomicReference<CurrentSong.Show> currentShow = new AtomicReference<>(CurrentSong.Show.NONE);
  private final AtomicReference<AzuraCastNowPlayingService.NowPlayingConnectionState> connectionState =
      new AtomicReference<>(AzuraCastNowPlayingService.NowPlayingConnectionState.IDLE);
  private final AtomicReference<String> currentShortcode = new AtomicReference<>();
  private final AtomicReference<String> currentStreamName = new AtomicReference<>();
  private final ArtworkCache artworkCache = new ArtworkCache(32);
  private final AzuraCastNowPlayingService nowPlayingService = new AzuraCastNowPlayingService();
  private final AtomicLong lastShowStatusFetchAt = new AtomicLong(0L);
  private final AtomicLong lastStuckRefreshAt = new AtomicLong(0L);
  /** Verwirft veraltete radioInfo-Antworten (Senderwechsel / neuerer Songwechsel). */
  private final AtomicLong apiRequestGeneration = new AtomicLong(0L);
  /** Identität des letzten WS-Songwechsels, damit nur echte Wechsel einen API-Call auslösen. */
  private final AtomicReference<String> lastTriggerKey = new AtomicReference<>();
  /** Bulk-Endpoint nicht verfügbar → bis zu diesem Zeitpunkt Einzelabrufe nutzen. */
  private final AtomicLong bulkUnsupportedUntil = new AtomicLong(0L);
  /** Zuletzt geladene Songs pro Sender (Shortcode lowercase) – sofortige Anzeige im Picker. */
  private final ConcurrentHashMap<String, CurrentSong> stationSongCache = new ConcurrentHashMap<>();
  /** Pro Sender: letztes radioInfo-true für OnAir/Twitch-Grace. */
  private final ConcurrentHashMap<String, LiveGrace> liveGraceByStation = new ConcurrentHashMap<>();

  private EvilRadioAddon addon;
  private final AtomicReference<Boolean> pendingStreamSelectedNotification =
      new AtomicReference<>(false);

  public CurrentSongService(EvilRadioAddon addon) {
    this.addon = addon;
    // WS ist nur Trigger – Song, Verlauf und Sendung kommen aus radioInfo.
    this.nowPlayingService.setSongListener(this::onNowPlayingTrigger);
    this.nowPlayingService.setStateListener(this::onConnectionState);
  }

  public void startUpdater() {
    this.nowPlayingService.start();
    RadioStream currentStream = this.addon.radioManager() == null
        ? null
        : this.addon.radioManager().getCurrentStream();
    if (currentStream != null && this.addon.radioManager().isPlaying()) {
      switchStation(currentStream);
    }
  }

  public void stopUpdater() {
    this.nowPlayingService.stop();
  }

  public void shutdown() {
    this.nowPlayingService.shutdown();
  }

  /**
   * Wechselt die WebSocket-Subscription auf den angegebenen Sender.
   */
  public void switchStation(RadioStream stream) {
    if (stream == null) {
      logging.warn("Cannot subscribe NowPlaying – missing AzuraCast shortcode because Stream is null.");
      resetCurrentSong();
      this.nowPlayingService.clearSubscription();
      this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);
      return;
    }

    String shortcode = stream.getAzuraCastShortcode();
    String previousShortcode = this.currentShortcode.get();
    String previousStreamName = this.currentStreamName.get();
    boolean stationChanged = previousShortcode != null && !previousShortcode.equals(shortcode);

    if (stationChanged) {
      this.clearLiveGrace(previousStreamName);
    }

    this.currentStreamName.set(stream.getName());
    this.currentShortcode.set(shortcode);
    this.artworkCache.bumpGeneration();
    this.currentSong.set(null);
    this.previousSong.set(null);
    this.currentShow.set(CurrentSong.Show.NONE);
    this.connectionState.set(AzuraCastNowPlayingService.NowPlayingConnectionState.LOADING);
    this.lastShowStatusFetchAt.set(0L);
    this.lastStuckRefreshAt.set(0L);
    this.lastTriggerKey.set(null);
    this.apiRequestGeneration.incrementAndGet();

    this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);
    this.nowPlayingService.switchStation(shortcode);
  }

  private void onConnectionState(AzuraCastNowPlayingService.NowPlayingConnectionState state, String shortcode) {
    String active = this.currentShortcode.get();
    if (shortcode != null && active != null && !active.equals(shortcode)) {
      return;
    }
    this.connectionState.set(state == null ? AzuraCastNowPlayingService.NowPlayingConnectionState.DISCONNECTED : state);
    this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);
  }

  /**
   * Zeigt den nächsten aus radioInfo geladenen Song als „Sender gewählt“-Toast.
   */
  public void armStreamSelectedNotification() {
    this.pendingStreamSelectedNotification.set(true);
  }

  /**
   * WebSocket-Trigger: Der AzuraCast-WS meldet nur, dass sich der Song geändert hat. Alle
   * angezeigten Daten (Titel, Interpret, Cover, {@code startedAt}, {@code duration}, Verlauf,
   * Sendung) kommen ausschließlich aus der Evil-Radio-API ({@code radioInfo}).
   */
  private void onNowPlayingTrigger(CurrentSong wsSong) {
    if (wsSong == null || !wsSong.isValid()) {
      return;
    }
    String activeShortcode = this.currentShortcode.get();
    if (activeShortcode == null) {
      return;
    }
    if (wsSong.getStationShortcode() != null && !activeShortcode.equals(wsSong.getStationShortcode())) {
      return;
    }

    String key = triggerKey(wsSong);
    String previousKey = this.lastTriggerKey.getAndSet(key);
    if (!key.equals(previousKey)) {
      // Echter Songwechsel → neue Request-Generation (ältere Antworten verwerfen)
      this.loadSongFromApi(this.apiRequestGeneration.incrementAndGet());
      return;
    }

    // Gleicher Song: nur nachladen, wenn noch nichts angezeigt wird oder Heartbeat fällig ist.
    boolean missing = this.currentSong.get() == null;
    long sinceLastFetch = System.currentTimeMillis() - this.lastShowStatusFetchAt.get();
    if (missing ? sinceLastFetch >= SHOW_STATUS_MIN_INTERVAL_MS : shouldHeartbeatShowStatus()) {
      this.loadSongFromApi(this.apiRequestGeneration.get());
    }
  }

  /** Song-Identität einer WS-Nachricht – nur zur Erkennung eines Songwechsels. */
  public static String triggerKey(CurrentSong wsSong) {
    if (wsSong.getSongId() != null && !wsSong.getSongId().isBlank()) {
      return "id:" + wsSong.getSongId();
    }
    return "t:" + wsSong.getTitle() + "|" + wsSong.getArtist();
  }

  /**
   * Lädt aktuellen Song + Verlauf + Sendung aus radioInfo und übernimmt sie.
   *
   * @param generation Request-Generation; veraltete Antworten werden verworfen
   */
  private void loadSongFromApi(long generation) {
    String streamName = this.resolveStreamName();
    if (streamName == null) {
      return;
    }

    this.lastShowStatusFetchAt.set(System.currentTimeMillis());
    final String expectedShortcode = this.currentShortcode.get();
    this.fetchRadioInfo(streamName, object -> {
      if (generation != this.apiRequestGeneration.get()
          || !Objects.equals(expectedShortcode, this.currentShortcode.get())) {
        return;
      }
      if (object == null) {
        this.logging.warn("radioInfo for " + streamName + " unavailable");
        return;
      }
      CurrentSong apiSong = parseApiSong(jsonObject(object, "current"), expectedShortcode, streamName);
      if (apiSong == null || !apiSong.isValid()) {
        return;
      }
      this.applySong(
          apiSong,
          parseApiPreviousSong(object, expectedShortcode, streamName),
          parseShowStatus(object, streamName));
    });
  }

  private String resolveStreamName() {
    String streamName = this.currentStreamName.get();
    if (streamName == null || streamName.isBlank()) {
      RadioStream stream = this.addon.radioManager() == null
          ? null
          : this.addon.radioManager().getCurrentStream();
      streamName = stream == null ? null : stream.getName();
    }
    return streamName == null || streamName.isBlank() ? null : streamName;
  }

  /**
   * Lädt den aktuellen Song eines beliebigen Senders aus radioInfo (z. B. für den Sender-Picker).
   * Callback {@code null} bei Fehler.
   */
  public void fetchStationSong(RadioStream stream, Consumer<CurrentSong> callback) {
    if (stream == null || stream.getName() == null || stream.getName().isBlank()) {
      callback.accept(null);
      return;
    }
    String streamName = stream.getName();
    String shortcode = stream.getAzuraCastShortcode();
    this.fetchRadioInfo(streamName, object -> {
      if (object == null) {
        callback.accept(null);
        return;
      }
      CurrentSong song = parseApiSong(jsonObject(object, "current"), shortcode, streamName);
      if (song == null || !song.isValid()) {
        callback.accept(null);
        return;
      }
      song = song.withShow(toShow(parseShowStatus(object, streamName)));
      this.cacheStationSong(song);
      callback.accept(song);
    });
  }

  /**
   * Lädt die aktuellen Songs mehrerer Sender – bevorzugt mit einem Bulk-Request
   * ({@code ?radioInfo=all}), sonst per Einzelabruf. Der Bulk-Endpoint liefert nur {@code current}
   * pro Sender (ohne Sendung/Verlauf); Sendungsdaten für Mashup kommen separat.
   *
   * @param callback wird pro erfolgreich geladenem Sender aufgerufen (Thread des HTTP-Callbacks)
   */
  public void fetchAllStationSongs(Collection<RadioStream> streams, BiConsumer<RadioStream, CurrentSong> callback) {
    List<RadioStream> targets = new ArrayList<>();
    if (streams != null) {
      for (RadioStream stream : streams) {
        if (stream != null && stream.getName() != null && !stream.getName().isBlank()
            && stream.getUrl() != null && !stream.getUrl().isEmpty()) {
          targets.add(stream);
        }
      }
    }
    if (targets.isEmpty()) {
      return;
    }
    if (System.currentTimeMillis() < this.bulkUnsupportedUntil.get()) {
      this.fetchStationSongsIndividually(targets, callback);
      return;
    }

    this.fetchRadioInfo(BULK_RADIO_INFO_KEY, object -> {
      // Ohne Bulk-Support liefert die API einen leeren Body bzw. ein Einzel-radioInfo-Objekt.
      List<RadioStream> missing = new ArrayList<>(targets);
      if (object != null && !object.has("current")) {
        for (RadioStream stream : targets) {
          CurrentSong song = parseBulkEntry(object, stream);
          if (song != null) {
            missing.remove(stream);
            this.cacheStationSong(song);
            callback.accept(stream, song);
          }
        }
      }
      if (missing.size() == targets.size()) {
        this.bulkUnsupportedUntil.set(System.currentTimeMillis() + BULK_RETRY_AFTER_MS);
      }
      // Sender, die im Bulk fehlen (oder Bulk nicht verfügbar), einzeln nachladen.
      this.fetchStationSongsIndividually(missing, callback);
    });
  }

  /** Lädt alle abspielbaren Sender im Hintergrund vor, damit der Picker sofort Daten hat. */
  public void prefetchStationSongs() {
    this.fetchAllStationSongs(this.addon.radioStreamService().streams(), (stream, song) -> {
    });
  }

  /**
   * Zuletzt geladene Songs pro Sender (Key = AzuraCast-Shortcode, lowercase) zur sofortigen
   * Anzeige; werden bei jedem Abruf aktualisiert.
   */
  public Map<String, CurrentSong> cachedStationSongs() {
    return Collections.unmodifiableMap(this.stationSongCache);
  }

  private void fetchStationSongsIndividually(List<RadioStream> streams, BiConsumer<RadioStream, CurrentSong> callback) {
    for (RadioStream stream : streams) {
      this.fetchStationSong(stream, song -> {
        if (song != null) {
          callback.accept(stream, song);
        }
      });
    }
  }

  /** Eintrag {@code <Sendername>: {"current": {...}}} (Key case-insensitiv) aus der Bulk-Antwort. */
  private static CurrentSong parseBulkEntry(JsonObject bulk, RadioStream stream) {
    JsonObject entry = null;
    for (Map.Entry<String, JsonElement> candidate : bulk.entrySet()) {
      if (candidate.getKey().equalsIgnoreCase(stream.getName()) && candidate.getValue().isJsonObject()) {
        entry = candidate.getValue().getAsJsonObject();
        break;
      }
    }
    if (entry == null) {
      return null;
    }
    JsonObject current = entry.has("current") ? jsonObject(entry, "current") : entry;
    CurrentSong song = parseApiSong(current, stream.getAzuraCastShortcode(), stream.getName());
    return song == null || !song.isValid() ? null : song;
  }

  private void cacheStationSong(CurrentSong song) {
    String shortcode = song.getStationShortcode();
    if (shortcode != null && !shortcode.isBlank()) {
      this.stationSongCache.put(shortcode.trim().toLowerCase(Locale.ROOT), song);
    }
  }

  /**
   * Übernimmt einen Song aus radioInfo inkl. Sendung, Verlauf, Artwork-Cache und
   * Benachrichtigungen.
   *
   * @param previousSong erster echter Eintrag aus {@code lastSongs}, darf {@code null} sein
   * @param rawShow      Sendungsdaten aus radioInfo
   */
  private void applySong(CurrentSong song, CurrentSong previousSong, ShowStatus rawShow) {
    if (song == null || !song.isValid()) {
      return;
    }
    String activeShortcode = this.currentShortcode.get();
    if (activeShortcode == null) {
      return;
    }

    CurrentSong.Show info = toShow(this.applyLiveGrace(this.currentStreamName.get(), rawShow));
    CurrentSong.Show previousInfo = this.currentShow.getAndSet(info);
    // Während OnAir bzw. direkt nach Sendungsende keinen „Vorherigen Song“ (Live-Müll/Autopilot)
    if (info.onAir() || previousInfo.onAir()) {
      this.previousSong.set(null);
    }

    CurrentSong previous = this.currentSong.get();
    boolean songChanged = isSongIdentityChanged(previous, song);
    boolean streamSelectedToast = Boolean.TRUE.equals(
        this.pendingStreamSelectedNotification.getAndSet(false));

    song = song.withShow(info);

    String cacheKey = ArtworkCache.key(activeShortcode, song.getSongId(), song.getImageUrl());
    long artworkGeneration = this.artworkCache.currentGeneration();
    this.artworkCache.put(cacheKey, song.getImageUrl());

    this.currentSong.set(song);
    this.connectionState.set(AzuraCastNowPlayingService.NowPlayingConnectionState.CONNECTED);
    // Während OnAir keinen „Vorherigen Song“ (History oft Live-Müll / Autopilot)
    if (song.isOnAir() && this.previousSong.get() != null) {
      this.previousSong.set(null);
    }
    this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);

    this.onPreviousSong(previousSong);

    this.artworkCache.applyIfCurrent(artworkGeneration, song.getImageUrl(), url -> {
      // Cover-URL ist bereits im Snapshot; Generation verhindert spätere Alt-Downloads
    });

    if (streamSelectedToast) {
      if (song.isAdBreak()) {
        // Werbung nicht im Toast – auf nächsten echten Track warten.
        this.pendingStreamSelectedNotification.set(true);
      } else {
        this.pushStreamSelectedNotification(song);
      }
    } else if (songChanged
        && previous != null
        && !song.isAdBreak()
        && this.addon.configuration().showSongChangeNotification().get()) {
      RadioStream notificationStream = this.addon.radioManager().getCurrentStream();
      Icon streamIcon = notificationStream == null ? null : notificationStream.getIcon();
      String imageUrl = song.getImageUrl();
      this.addon.notification(
          Component.translatable("evilradio.notification.songChanged.title"),
          Component.translatable("evilradio.notification.songChanged.text",
              Component.text(song.getFormatted())),
          imageUrl == null || imageUrl.isBlank() ? null : Icon.url(imageUrl),
          streamIcon
      );
      this.addon.sharingController().broadcastCurrentStream();
    }
  }

  private static boolean isElapsedToEnd(CurrentSong song) {
    return song != null
        && song.hasKnownDuration()
        && song.getCurrentElapsedSeconds() >= song.getDuration();
  }

  /**
   * Wenn der lokale Fortschritt am Ende klebt (z. B. WS-Wechsel verpasst),
   * aktuellen Song aus radioInfo nachladen – unabhängig vom Picker.
   */
  public void refreshIfStuckAtEnd() {
    if (this.addon.radioManager() == null || !this.addon.radioManager().isPlaying()) {
      return;
    }
    CurrentSong song = this.currentSong.get();
    if (!isElapsedToEnd(song)) {
      return;
    }
    long now = System.currentTimeMillis();
    if (now - this.lastStuckRefreshAt.get() < 5_000L) {
      return;
    }
    this.lastStuckRefreshAt.set(now);

    String expectedShortcode = this.currentShortcode.get();
    if (expectedShortcode == null || expectedShortcode.isBlank()) {
      return;
    }
    // Aktuelle Generation (kein Bump), damit ein laufender Songwechsel-Abruf nicht verworfen wird.
    this.loadSongFromApi(this.apiRequestGeneration.get());
  }

  private static boolean isSongIdentityChanged(CurrentSong previous, CurrentSong next) {
    if (previous == null || next == null) {
      return true;
    }
    if (previous.getSongId() != null && !previous.getSongId().isBlank()
        && next.getSongId() != null && !next.getSongId().isBlank()) {
      return !previous.getSongId().equals(next.getSongId());
    }
    return !Objects.equals(previous.getTitle(), next.getTitle())
        || !Objects.equals(previous.getArtist(), next.getArtist());
  }

  private boolean shouldHeartbeatShowStatus() {
    long last = this.lastShowStatusFetchAt.get();
    return last <= 0L || System.currentTimeMillis() - last >= SHOW_STATUS_HEARTBEAT_MS;
  }

  /**
   * Song aus einem radioInfo-Eintrag ({@code current} bzw. {@code lastSongs[i]}):
   * {@code title}, {@code artist}, {@code image}, {@code startedAt}, {@code duration},
   * {@code advertisement}.
   *
   * @param shortcode   AzuraCast-Shortcode des Senders, darf {@code null} sein
   * @param stationName Sendername ({@code radioInfo}-Name), darf {@code null} sein
   */
  private static CurrentSong parseApiSong(JsonObject entry, String shortcode, String stationName) {
    if (entry == null) {
      return null;
    }
    String title = jsonString(entry, "title");
    String artist = jsonString(entry, "artist");
    boolean advertisement = jsonBoolean(entry, "advertisement");
    if ((title == null || title.isBlank()) && !advertisement) {
      return null;
    }
    long startedAt = jsonLong(entry, "startedAt");
    long duration = jsonLong(entry, "duration");
    long now = System.currentTimeMillis();
    long elapsed = startedAt > 0L ? Math.max(0L, now / 1000L - toUnixSeconds(startedAt)) : 0L;
    return new CurrentSong(
        stationName,
        shortcode,
        title,
        artist,
        jsonString(entry, "image"),
        null,
        startedAt,
        duration,
        elapsed,
        now,
        advertisement);
  }

  private static long toUnixSeconds(long value) {
    return value >= 1_000_000_000_000L ? value / 1000L : value;
  }

  /** Erster echter (nicht-Werbung) Eintrag aus {@code lastSongs}. */
  private static CurrentSong parseApiPreviousSong(JsonObject object, String shortcode, String stationName) {
    if (object == null || !object.has("lastSongs") || !object.get("lastSongs").isJsonArray()) {
      return null;
    }
    for (JsonElement element : object.getAsJsonArray("lastSongs")) {
      if (element == null || !element.isJsonObject()) {
        continue;
      }
      CurrentSong song = parseApiSong(element.getAsJsonObject(), shortcode, stationName);
      if (song != null && song.isValid() && !song.isAdBreak()) {
        return song;
      }
    }
    return null;
  }

  private static JsonObject jsonObject(JsonObject object, String key) {
    return object != null && object.has(key) && object.get(key).isJsonObject()
        ? object.getAsJsonObject(key)
        : null;
  }

  private static String jsonString(JsonObject object, String key) {
    if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
      return null;
    }
    return object.get(key).getAsString();
  }

  private static long jsonLong(JsonObject object, String key) {
    if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
      return 0L;
    }
    try {
      return Math.max(0L, object.get(key).getAsLong());
    } catch (NumberFormatException | UnsupportedOperationException ignored) {
      return 0L;
    }
  }

  private static boolean jsonBoolean(JsonObject object, String key) {
    if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
      return false;
    }
    try {
      return object.get(key).getAsBoolean();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  /**
   * Übernimmt Live-Flags, DJ-Namen, Wunschbox und ggf. Sendezeit (start/end) aus radioInfo.
   */
  public CurrentSong applyShowToSong(CurrentSong song, ShowStatus show) {
    if (song == null || show == null) {
      return song;
    }
    return song.withShow(toShow(show));
  }

  private static CurrentSong.Show toShow(ShowStatus show) {
    if (show == null) {
      return CurrentSong.Show.NONE;
    }
    // Sendezeit (z. B. 14:00–16:00) nur bei Live – Azura-Trackdauer ist dann oft 0.
    boolean window = show.onAir() && show.hasShowWindow();
    return new CurrentSong.Show(
        show.onAir(),
        show.twitch(),
        show.stream(),
        show.name(),
        show.pictureUrl(),
        show.moderatorName(),
        show.moderatorImage(),
        show.startHHmm(),
        show.endHHmm(),
        show.event(),
        show.wishBoxEnabled(),
        window ? show.showPlayedAtSec() : 0L,
        window ? show.showDurationSec() : 0L,
        window ? CurrentSong.formatShowClock(show.startHHmm(), show.endHHmm()) : null);
  }

  /**
   * Hält OnAir/Twitch nach Sendeschluss noch bis max. {@link #LIVE_STATUS_GRACE_MS} nach
   * geplanter Endzeit (Abmoderation). Wenn die API die Sendung klar beendet hat
   * ({@code start}/{@code end} = NONE), sofort löschen.
   */
  private ShowStatus applyLiveGrace(String streamName, ShowStatus raw) {
    if (raw == null) {
      return null;
    }
    String key = normalizeStationKey(streamName);
    if (key == null) {
      return raw;
    }

    if (raw.onAir() || raw.twitch()) {
      this.liveGraceByStation.put(key, new LiveGrace(
          System.currentTimeMillis(),
          raw.onAir(),
          raw.twitch(),
          raw.showPlayedAtSec(),
          raw.showDurationSec(),
          raw.startHHmm(),
          raw.endHHmm()));
      return raw;
    }

    // Server meldet klar „keine Sendung“ → Badges sofort weg (nicht 10 Min Grace).
    if (!raw.hasShowSchedule()) {
      this.liveGraceByStation.remove(key);
      return raw;
    }

    LiveGrace grace = this.liveGraceByStation.get(key);
    if (grace != null && (grace.onAir || grace.twitch)) {
      long graceUntilMs = graceGraceUntilMs(grace);
      if (System.currentTimeMillis() < graceUntilMs) {
        return raw.withLiveWindow(
            grace.onAir,
            grace.twitch,
            grace.showPlayedAtSec,
            grace.showDurationSec,
            grace.startHHmm,
            grace.endHHmm);
      }
    }

    this.liveGraceByStation.remove(key);
    return raw;
  }

  /** Ende der Abmoderations-Grace: geplantes Sendungsende + 10 Min, sonst lastTrue + 10 Min. */
  private static long graceGraceUntilMs(LiveGrace grace) {
    if (grace.showPlayedAtSec > 0L && grace.showDurationSec > 0L) {
      return (grace.showPlayedAtSec + grace.showDurationSec) * 1000L + LIVE_STATUS_GRACE_MS;
    }
    return grace.lastTrueAt + LIVE_STATUS_GRACE_MS;
  }

  private void clearLiveGrace(String streamName) {
    String key = normalizeStationKey(streamName);
    if (key != null) {
      this.liveGraceByStation.remove(key);
    }
  }

  private static String normalizeStationKey(String streamName) {
    if (streamName == null || streamName.isBlank()) {
      return null;
    }
    return streamName.trim().toLowerCase(Locale.ROOT);
  }

  private record LiveGrace(
      long lastTrueAt,
      boolean onAir,
      boolean twitch,
      long showPlayedAtSec,
      long showDurationSec,
      String startHHmm,
      String endHHmm
  ) {
  }

  /**
   * Roh-Abruf von {@code radioInfo}. Callback {@code null} bei Netzwerk-/HTTP-Fehler.
   */
  private void fetchRadioInfo(String streamName, Consumer<JsonObject> callback) {
    if (streamName == null || streamName.isBlank()) {
      callback.accept(null);
      return;
    }
    Request.ofGson(JsonObject.class)
        .url(EvilConstants.API_RADIO_INFO + URLEncoder.encode(streamName, StandardCharsets.UTF_8))
        .async()
        .connectTimeout(5000)
        .readTimeout(5000)
        .userAgent(this.addon.apiUserAgent())
        .execute(response -> {
          if (response.getStatusCode() != 200 || response.hasException()) {
            callback.accept(null);
            return;
          }
          JsonObject object;
          try {
            object = response.get();
          } catch (RuntimeException error) {
            this.logging.warn("Failed to read radioInfo for " + streamName + " – " + error.getMessage());
            object = null;
          }
          callback.accept(object);
        });
  }

  private void fetchShowStatus(String streamName, Consumer<ShowStatus> callback) {
    this.fetchRadioInfo(streamName, object ->
        callback.accept(object == null ? null : parseShowStatus(object, streamName)));
  }

  /**
   * OnAir/Twitch aus {@code radioInfo} ({@code show}), ohne Abhängigkeit vom {@code current}-Song-Block.
   * Callback {@code null} bei Netzwerk-/Parse-Fehler. Grace gilt auch hier (Picker).
   */
  public void fetchLiveFlags(String streamName, Consumer<ShowStatus> callback) {
    this.fetchShowStatus(streamName, raw -> {
      if (raw == null) {
        callback.accept(null);
        return;
      }
      callback.accept(this.applyLiveGrace(streamName, raw));
    });
  }

  /**
   * @param requestedStream Sendername der Anfrage; {@code radioInfo} liefert die aktuelle Sendung
   *                        für jeden Sender – gehört sie zu einem anderen ({@code show.stream}),
   *                        wie „keine Sendung“ behandeln. {@code null} = nicht filtern.
   */
  private static ShowStatus parseShowStatus(JsonObject object, String requestedStream) {
    JsonObject showObject = object.has("show") && object.get("show").isJsonObject()
        ? object.get("show").getAsJsonObject()
        : new JsonObject();
    // Abgesagte Sendung wie „keine Sendung“ behandeln – keine Badges/DJ/Sendezeit.
    if (showBoolean(showObject, "canceled")) {
      showObject = new JsonObject();
    }
    String showStream = showString(showObject, "stream");
    if (requestedStream != null && showStream != null
        && !showStream.equalsIgnoreCase(requestedStream.trim())) {
      showObject = new JsonObject();
    }
    String start = showString(showObject, "start");
    String end = showString(showObject, "end");
    long[] window = resolveShowWindow(start, end);
    return new ShowStatus(
        showBoolean(showObject, "live"),
        showBoolean(showObject, "twitch"),
        showString(showObject, "stream"),
        showString(showObject, "name"),
        showString(showObject, "picture"),
        showString(showObject, "dj"),
        showString(showObject, "djImage"),
        start,
        end,
        showBoolean(showObject, "event"),
        showBoolean(showObject, "wishBox"),
        window[0],
        window[1]);
  }

  private static String showString(JsonObject showObject, String key) {
    if (!showObject.has(key) || !showObject.get(key).isJsonPrimitive()) {
      return null;
    }
    return normalizeShowField(showObject.get(key).getAsString());
  }

  private static boolean showBoolean(JsonObject showObject, String key) {
    return showObject.has(key)
        && showObject.get(key).isJsonPrimitive()
        && showObject.get(key).getAsBoolean();
  }

  private static String normalizeShowField(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.equalsIgnoreCase("NONE") || trimmed.equals("-") || trimmed.equalsIgnoreCase("null")) {
      return null;
    }
    return trimmed;
  }

  /**
   * @return {@code [playedAtUnixSec, durationSec]} oder {@code [0, 0]} wenn unbekannt
   */
  private static long[] resolveShowWindow(String startHHmm, String endHHmm) {
    if (startHHmm == null || startHHmm.isBlank() || endHHmm == null || endHHmm.isBlank()) {
      return new long[]{0L, 0L};
    }
    try {
      LocalTime start = LocalTime.parse(startHHmm.trim(), SHOW_TIME_FORMAT);
      LocalTime end = LocalTime.parse(endHHmm.trim(), SHOW_TIME_FORMAT);
      ZonedDateTime now = ZonedDateTime.now(SHOW_TIME_ZONE);
      LocalDate day = now.toLocalDate();
      ZonedDateTime startDt = ZonedDateTime.of(day, start, SHOW_TIME_ZONE);
      ZonedDateTime endDt = ZonedDateTime.of(day, end, SHOW_TIME_ZONE);
      if (!endDt.isAfter(startDt)) {
        endDt = endDt.plusDays(1);
      }
      // Über Mitternacht: Sendung gestern gestartet
      if (now.isBefore(startDt)) {
        ZonedDateTime startYesterday = startDt.minusDays(1);
        ZonedDateTime endYesterday = endDt.minusDays(1);
        if (!now.isBefore(startYesterday) && now.isBefore(endYesterday)) {
          startDt = startYesterday;
          endDt = endYesterday;
        }
      }
      long durationSec = Duration.between(startDt, endDt).getSeconds();
      if (durationSec <= 0L) {
        return new long[]{0L, 0L};
      }
      return new long[]{startDt.toEpochSecond(), durationSec};
    } catch (DateTimeParseException | ArithmeticException ignored) {
      return new long[]{0L, 0L};
    }
  }

  public record ShowStatus(
      boolean onAir,
      boolean twitch,
      String stream,
      String name,
      String pictureUrl,
      String moderatorName,
      String moderatorImage,
      String startHHmm,
      String endHHmm,
      boolean event,
      boolean wishBoxEnabled,
      long showPlayedAtSec,
      long showDurationSec
  ) {
    /** Kopie mit Live-Flags und Sendezeit aus der Grace (Rest der Daten bleibt aktuell). */
    ShowStatus withLiveWindow(
        boolean onAir, boolean twitch, long playedAtSec, long durationSec, String startHHmm, String endHHmm) {
      return new ShowStatus(
          onAir, twitch, this.stream, this.name, this.pictureUrl, this.moderatorName, this.moderatorImage,
          startHHmm, endHHmm, this.event, this.wishBoxEnabled, playedAtSec, durationSec);
    }

    public boolean hasShowWindow() {
      return this.showPlayedAtSec > 0L && this.showDurationSec > 0L;
    }

    /** False wenn die API keine Sendungszeiten mehr liefert (z. B. start/end = NONE). */
    public boolean hasShowSchedule() {
      return (this.startHHmm != null && !this.startHHmm.isBlank())
          || (this.endHHmm != null && !this.endHHmm.isBlank());
    }
  }

  private void pushStreamSelectedNotification(CurrentSong song) {
    RadioStream stream = this.addon.radioManager().getCurrentStream();
    String stationName = stream != null ? stream.getDisplayName() : song.getStationName();
    if (stationName == null || stationName.isBlank()) {
      stationName = this.currentStreamName.get();
    }
    if (stationName == null) {
      stationName = "";
    }

    Component title = Component.translatable(
        "evilradio.notification.streamSelected.titleWithStation",
        Component.text(stationName)
    );
    String songText = song.getFormatted();
    final Component text;
    final Icon artwork;
    if (songText != null && !songText.isBlank()) {
      text = Component.translatable(
          "evilradio.notification.streamSelected.textWithSong",
          Component.text(songText)
      );
      String imageUrl = song.getImageUrl();
      artwork = imageUrl == null || imageUrl.isBlank() ? null : Icon.url(imageUrl);
    } else {
      text = Component.translatable("evilradio.notification.streamSelected.text");
      artwork = null;
    }

    final Icon streamIcon = stream == null ? null : stream.getIcon();
    this.addon.labyAPI().minecraft().executeOnRenderThread(() ->
        this.addon.notification(title, text, artwork, streamIcon));
  }

  private void onPreviousSong(CurrentSong song) {
    // Werbung: letzten echten Track behalten
    if (song != null && song.isAdBreak()) {
      return;
    }
    // Während Live-Sendung keinen „Vorherigen Song“ zeigen
    CurrentSong current = this.currentSong.get();
    if (current != null && current.isOnAir()) {
      if (this.previousSong.get() != null) {
        this.previousSong.set(null);
        this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);
      }
      return;
    }
    if (song != null && song.isValid()) {
      String activeShortcode = this.currentShortcode.get();
      if (activeShortcode != null
          && song.getStationShortcode() != null
          && !activeShortcode.equals(song.getStationShortcode())) {
        return;
      }
    }
    // Live-Tag-/Autopilot-Müll nach Sendungsende → leer, bis wieder ein echter Track kommt
    CurrentSong next = (song != null && song.isUsableAsPreviousSong()) ? song : null;
    if (Objects.equals(this.previousSong.get(), next)) {
      return;
    }
    this.previousSong.set(next);
    this.addon.requestHudWidgetUpdate(CurrentSongHudWidget.SONG_CHANGE_REASON);
  }

  /**
   * Setzt den aktuellen Song zurück, wenn der Stream gestoppt wird.
   */
  public void resetCurrentSong() {
    this.clearLiveGrace(this.currentStreamName.get());
    this.currentSong.set(null);
    this.previousSong.set(null);
    this.currentShow.set(CurrentSong.Show.NONE);
    this.currentStreamName.set(null);
    this.currentShortcode.set(null);
    this.connectionState.set(AzuraCastNowPlayingService.NowPlayingConnectionState.IDLE);
    this.pendingStreamSelectedNotification.set(false);
    this.lastShowStatusFetchAt.set(0L);
    this.lastStuckRefreshAt.set(0L);
    this.lastTriggerKey.set(null);
    this.apiRequestGeneration.incrementAndGet();
    this.artworkCache.bumpGeneration();
  }

  public CurrentSong getCurrentSong() {
    return currentSong.get();
  }

  public CurrentSong getPreviousSong() {
    return previousSong.get();
  }

  public AzuraCastNowPlayingService.NowPlayingConnectionState getConnectionState() {
    return connectionState.get();
  }

  public ArtworkCache artworkCache() {
    return artworkCache;
  }

  /** Beendet die WS-Trigger-Subscription (z. B. beim Stream-Stop). */
  public void clearSubscription() {
    this.nowPlayingService.clearSubscription();
  }

}
