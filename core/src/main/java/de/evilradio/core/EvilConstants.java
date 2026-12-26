package de.evilradio.core;

public class EvilConstants {

  public static final String BASE_URL = "https://evil-radio.de";
  public static final String API_BASE_URL = "https://api.evil-radio.de";
  public static final String API_RADIO_INFO = API_BASE_URL + "/?radioInfo=";
  public static final String API_NEWS = API_BASE_URL + "/news";
  public static final String API_DATA = API_BASE_URL + "/data";
  public static final String AZURACAST_NOW_PLAYING_URL = "https://broadcast.evil-radio.de/api/nowplaying";
  public static final String SCHEDULE_ENDPOINT = API_BASE_URL + "/sp";
  public static final String SCHEDULE_API_URL = API_BASE_URL + "/sp?opt=sendeplan";

  public static final String DEEZER_SEARCH_ENDPOINT = BASE_URL + "/sendeplan/deezer-search?q=";

  public static final String TWITCH_URL = "https://www.twitch.tv/evilradiode";
  public static final String TWITTER_URL = "https://x.com/EvilRadioDE";
  public static final String INSTAGRAM_URL = "https://instagram.com/evil_radio";
  public static final String DISCORD_URL = BASE_URL + "/discord";
  public static final String TIKTOK_URL = "https://tiktok.com/@evilradio";
  public static final String YOUTUBE_URL = "https://youtube.com/channel/UCX4tEK8lov9tB3e82rdnk6w";


  public static final String AD_BREAK_MARKER = "START_AD_BREAK";


  public static class HudWidgetVariables {

    // General Keys

    public static final float MAX_PLAYER_WIDTH = 160f;

    public static final String PROGRESS_FILL_WIDTH_KEY = "--song-widget-progress-width";
    public static final String MAX_PLAYER_WIDTH_KEY = "--song-widget-max-player-width";

    // Customization Keys

    public static final String BACKGROUND_VARIABLE_KEY = "--song-widget-bg";
    public static final String BACKGROUND_BLUR_VARIABLE_KEY = "--song-widget-blur";
    public static final String BORDER_COLOR_VARIABLE_KEY = "--song-widget-border-color";
    public static final String PROGRESS_BAR_COLOR_VARIABLE_KEY = "--song-widget-progress-bar-color";
    public static final String OPACITY_VARIABLE_KEY = "--song-widget-opacity";

  }

}
