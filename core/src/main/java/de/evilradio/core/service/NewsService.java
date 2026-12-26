package de.evilradio.core.service;

import com.google.gson.JsonObject;
import de.evilradio.core.EvilConstants;
import de.evilradio.core.EvilRadioAddon;
import java.util.ArrayList;
import java.util.List;

import net.labymod.api.util.io.web.request.Request;
import net.labymod.api.util.logging.Logging;

public class NewsService {

  private final Logging logging = Logging.create("EvilRadio-NewsService");

  private final List<NewsEntry> news = new ArrayList<>();
  private final List<String> categories = new ArrayList<>();
  private final EvilRadioAddon addon;

  public NewsService(EvilRadioAddon addon) {
    this.addon = addon;
  }

  public void loadNews() {
    this.categories.clear();
    Request.ofGson(JsonObject.class)
        .url(EvilConstants.API_NEWS)
        .async()
        .connectTimeout(5000)
        .readTimeout(5000)
        .userAgent(this.addon.apiUserAgent())
        .execute(response -> {
          if (response.hasException()) {
            logging.error("Failed to load news", response.exception());
            return;
          }
          JsonObject object = response.get();
          List<NewsEntry> loaded = new ArrayList<>();
          if (object.has("news") && object.get("news").isJsonArray()) {
            object.get("news").getAsJsonArray().forEach(jsonElement -> {
              if (jsonElement.isJsonObject()) {
                JsonObject newsObject = jsonElement.getAsJsonObject();
                loaded.add(new NewsEntry(
                    newsObject.get("title").getAsString(),
                    newsObject.get("text").getAsString(),
                    newsObject.get("date").getAsString(),
                    newsObject.get("image").getAsString(),
                    newsObject.get("link").getAsString(),
                    newsObject.get("category").getAsString(),
                    newsObject.get("author").getAsString(),
                    newsObject.get("author_avatar").getAsString()

                ));
              }
            });
          }
          if (object.has("categories") && object.get("categories").isJsonArray()) {
            object.get("categories").getAsJsonArray().forEach(jsonElement -> {
              if (jsonElement.isJsonPrimitive()) {
                this.categories.add(jsonElement.getAsString());
              }
            });
          }

          synchronized (this.news) {
            this.news.clear();
            this.news.addAll(loaded);
          }
          logging.info("Loaded " + loaded.size() + " news and " + this.categories.size() + " categories");
        });
  }

  public List<NewsEntry> news() {
    return news;
  }

  public List<NewsEntry> sortedNews(String category) {
    if(category == null || category.equals("NONE")) return news;
    List<NewsEntry> sorted = new ArrayList<>();
    synchronized (this.news) {
      for (NewsEntry newsEntry : this.news) {
        if (newsEntry.category().equals(category)) {
          sorted.add(newsEntry);
        }
      }
    }
    return sorted;
  }

  public List<String> categories() {
    return categories;
  }

  public record NewsEntry(String title, String text, String date, String image, String link,
                          String category, String author, String authorImage) {}

}
