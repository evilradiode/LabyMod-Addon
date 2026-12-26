package de.evilradio.core.service;

import com.google.gson.JsonObject;
import de.evilradio.core.EvilConstants;
import de.evilradio.core.EvilRadioAddon;
import net.labymod.api.util.io.web.request.Request;
import net.labymod.api.util.logging.Logging;

public class EventService {

  private final Logging logging = Logging.create("EvilRadio-EventService");

  private EventData eventData = null;
  private final EvilRadioAddon addon;

  public EventService(EvilRadioAddon addon) {
    this.addon = addon;
  }

  public void loadEvent() {
    Request.ofGson(JsonObject.class)
        .url(EvilConstants.API_DATA)
        .async()
        .connectTimeout(5000)
        .readTimeout(5000)
        .userAgent(this.addon.apiUserAgent())
        .execute(response -> {
          if (response.hasException()) {
            logging.error("Failed to load current event", response.exception());
            return;
          }
          JsonObject object = response.get();
          if (object.has("appData") && object.get("appData").isJsonObject()) {
            JsonObject appDataObject = object.get("appData").getAsJsonObject();
            if(appDataObject.has("event") && appDataObject.get("event").isJsonObject()) {
              JsonObject eventObject = appDataObject.get("event").getAsJsonObject();
              this.eventData = new EventData(
                  eventObject.get("enabled").getAsBoolean(),
                  eventObject.get("text").getAsString(),
                  eventObject.get("color").getAsString(),
                  eventObject.get("link").getAsString()
              );
            }
          }
          logging.info("Loaded current event");
        });
  }

  public EventData getEventData() {
    return eventData;
  }

  public record EventData(boolean enabled, String text, String color, String link) {}

}
