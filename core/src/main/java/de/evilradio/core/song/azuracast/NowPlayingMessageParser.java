package de.evilradio.core.song.azuracast;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.evilradio.core.song.CurrentSong;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Parst AzuraCast-/Centrifugo-Now-Playing-Nachrichten.
 * <p>
 * Die WS-Daten dienen nur als Songwechsel-Trigger (Song-ID/Titel, Sender, Startzeit) –
 * angezeigt wird ausschließlich, was die Evil-Radio-API ({@code radioInfo}) liefert.
 */
public final class NowPlayingMessageParser {

  private NowPlayingMessageParser() {
  }

  public static Optional<JsonObject> parseJsonObject(String raw) {
    if (raw == null || raw.isBlank()) {
      return Optional.empty();
    }
    try {
      JsonElement element = JsonParser.parseString(raw);
      if (element == null || !element.isJsonObject()) {
        return Optional.empty();
      }
      return Optional.of(element.getAsJsonObject());
    } catch (RuntimeException ignored) {
      return Optional.empty();
    }
  }

  public static boolean isKeepalive(JsonObject message) {
    return message != null && message.entrySet().isEmpty();
  }

  public static Optional<ParsedPublication> extractPublication(JsonObject message) {
    return latestPublication(extractAllPublications(message));
  }

  /**
   * Bei {@code recover:true} liefert Centrifugo die History älteste zuerst.
   * Die erste Publication ist oft ein schon fertiger Track, deshalb die zeitlich neueste nehmen.
   */
  static Optional<ParsedPublication> latestPublication(List<ParsedPublication> publications) {
    if (publications == null || publications.isEmpty()) {
      return Optional.empty();
    }
    ParsedPublication latest = publications.getFirst();
    for (int i = 1; i < publications.size(); i++) {
      if (isNewerPublication(publications.get(i), latest)) {
        latest = publications.get(i);
      }
    }
    return Optional.of(latest);
  }

  /**
   * Pro Sender nur eine Publication: lieber noch laufend, sonst neuestes {@code played_at}.
   */
  static List<ParsedPublication> collapseRecoveredPublications(List<ParsedPublication> publications) {
    if (publications == null || publications.size() <= 1) {
      return publications == null ? List.of() : publications;
    }
    Map<String, ParsedPublication> byChannel = new LinkedHashMap<>();
    for (ParsedPublication publication : publications) {
      if (publication == null || publication.song() == null) {
        continue;
      }
      String key = publicationKey(publication);
      ParsedPublication existing = byChannel.get(key);
      if (existing == null || isNewerPublication(publication, existing)) {
        byChannel.put(key, publication);
      }
    }
    return new ArrayList<>(byChannel.values());
  }

  private static boolean isNewerPublication(ParsedPublication candidate, ParsedPublication current) {
    boolean candidateLive = isStillPlaying(candidate);
    boolean currentLive = isStillPlaying(current);
    if (candidateLive != currentLive) {
      return candidateLive;
    }
    return playedAt(candidate) >= playedAt(current);
  }

  private static boolean isStillPlaying(ParsedPublication publication) {
    CurrentSong song = publication == null ? null : publication.song();
    if (song == null) {
      return false;
    }
    if (!song.hasKnownDuration()) {
      return true;
    }
    return song.getCurrentElapsedSeconds() < song.getDuration();
  }

  private static String publicationKey(ParsedPublication publication) {
    if (publication.channel() != null && !publication.channel().isBlank()) {
      return publication.channel();
    }
    String shortcode = publication.song() == null ? null : publication.song().getStationShortcode();
    return shortcode == null || shortcode.isBlank() ? "" : "station:" + shortcode;
  }

  private static long playedAt(ParsedPublication publication) {
    if (publication == null || publication.song() == null) {
      return 0L;
    }
    return publication.song().getPlayedAt();
  }

  /**
   * Alle Now-Playing-Publikationen einer Nachricht (wichtig bei Multi-Subscribe-Connect).
   */
  public static List<ParsedPublication> extractAllPublications(JsonObject message) {
    List<ParsedPublication> result = new ArrayList<>();
    if (message == null) {
      return result;
    }

    if (message.has("connect") && message.get("connect").isJsonObject()) {
      JsonObject connect = message.getAsJsonObject("connect");
      if (connect.has("subs") && connect.get("subs").isJsonObject()) {
        JsonObject subs = connect.getAsJsonObject("subs");
        for (String channel : subs.keySet()) {
          JsonObject sub = subs.getAsJsonObject(channel);
          if (sub == null || !sub.has("publications") || !sub.get("publications").isJsonArray()) {
            continue;
          }
          var publications = sub.getAsJsonArray("publications");
          for (int i = 0; i < publications.size(); i++) {
            parsePublicationElement(channel, publications.get(i))
                .ifPresent(song -> result.add(new ParsedPublication(channel, song)));
          }
        }
      }
      if (result.isEmpty() && connect.has("data") && connect.get("data").isJsonArray()) {
        var data = connect.getAsJsonArray("data");
        for (int i = 0; i < data.size(); i++) {
          parsePublicationElement(null, data.get(i)).ifPresent(song -> {
            String shortcode = song.getStationShortcode();
            result.add(new ParsedPublication(shortcode == null ? null : "station:" + shortcode, song));
          });
        }
      }
      // recover:true sendet die History – nur den noch laufenden / neuesten Track pro Sender.
      return collapseRecoveredPublications(result);
    }

    if (message.has("pub")) {
      String channel = message.has("channel") && !message.get("channel").isJsonNull()
          ? message.get("channel").getAsString()
          : null;
      parsePublicationElement(channel, message.get("pub"))
          .ifPresent(song -> result.add(new ParsedPublication(channel, song)));
    }

    return result;
  }

  private static Optional<CurrentSong> parsePublicationElement(String channel, JsonElement element) {
    if (element == null || !element.isJsonObject()) {
      return Optional.empty();
    }
    JsonObject publication = element.getAsJsonObject();
    JsonObject data = publication;
    if (publication.has("data") && publication.get("data").isJsonObject()) {
      data = publication.getAsJsonObject("data");
    }

    Optional<CurrentSong> song = parseNowPlaying(data, System.currentTimeMillis());
    if (song.isPresent()
        && (song.get().getStationShortcode() == null || song.get().getStationShortcode().isBlank())
        && channel != null
        && channel.startsWith("station:")) {
      return Optional.of(song.get().withStationShortcode(channel.substring("station:".length())));
    }
    return song;
  }

  /**
   * Aktuell laufender Song ({@code now_playing}) aus einer AzuraCast-Now-Playing-Payload.
   */
  private static Optional<CurrentSong> parseNowPlaying(JsonObject npRoot, long receivedAt) {
    if (npRoot == null) {
      return Optional.empty();
    }

    JsonObject np = npRoot;
    if (npRoot.has("np") && npRoot.get("np").isJsonObject()) {
      np = npRoot.getAsJsonObject("np");
    }

    String stationName = null;
    String stationShortcode = null;
    if (np.has("station") && np.get("station").isJsonObject()) {
      JsonObject station = np.getAsJsonObject("station");
      stationName = textOrNull(station, "name");
      stationShortcode = textOrNull(station, "shortcode");
    }

    JsonObject nowPlaying = np.has("now_playing") && np.get("now_playing").isJsonObject()
        ? np.getAsJsonObject("now_playing")
        : null;
    if (nowPlaying == null || !nowPlaying.has("song") || !nowPlaying.get("song").isJsonObject()) {
      return Optional.empty();
    }

    JsonObject song = nowPlaying.getAsJsonObject("song");
    String title = textOrEmpty(song, "title");
    if (title.isBlank()) {
      title = textOrEmpty(song, "text");
    }
    if (title.isBlank()) {
      return Optional.empty();
    }

    long playedAt = longOrZero(nowPlaying, "played_at");
    long duration = Math.round(doubleOrZero(nowPlaying, "duration"));
    long elapsed = Math.round(doubleOrZero(nowPlaying, "elapsed"));
    // Absolute Startzeit rekonstruieren, falls AzuraCast kein played_at liefert
    if (playedAt <= 0L && elapsed >= 0L && receivedAt > 0L) {
      playedAt = (receivedAt / 1000L) - elapsed;
    }

    return Optional.of(new CurrentSong(
        stationName,
        stationShortcode,
        title,
        textOrEmpty(song, "artist"),
        textOrNull(song, "art"),
        textOrNull(song, "id"),
        playedAt,
        duration,
        elapsed,
        receivedAt,
        false
    ));
  }

  private static String textOrEmpty(JsonObject object, String key) {
    String value = textOrNull(object, key);
    return value == null ? "" : value;
  }

  private static String textOrNull(JsonObject object, String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return null;
    }
    try {
      String value = object.get(key).getAsString();
      return value == null || value.isBlank() ? null : value;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private static long longOrZero(JsonObject object, String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return 0L;
    }
    try {
      return object.get(key).getAsLong();
    } catch (RuntimeException ignored) {
      try {
        return Math.round(object.get(key).getAsDouble());
      } catch (RuntimeException ignoredAgain) {
        return 0L;
      }
    }
  }

  private static double doubleOrZero(JsonObject object, String key) {
    if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
      return 0.0d;
    }
    try {
      return object.get(key).getAsDouble();
    } catch (RuntimeException ignored) {
      return 0.0d;
    }
  }

  /** Eine WS-Publication: Kanal ({@code station:<shortcode>}) + gemeldeter Song. */
  public record ParsedPublication(String channel, CurrentSong song) {
  }
}
