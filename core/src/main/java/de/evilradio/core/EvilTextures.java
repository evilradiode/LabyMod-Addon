package de.evilradio.core;

import net.labymod.api.client.gui.icon.Icon;
import net.labymod.api.client.resources.ResourceLocation;
import net.labymod.api.client.resources.texture.ThemeTextureLocation;

public class EvilTextures {

  public static final ResourceLocation LOGO_LOCATION = ResourceLocation.create("evilradio", "textures/logo.png");

  public static final Icon LOGO = Icon.texture(LOGO_LOCATION);

  public static final Icon SOCIAL_DISCORD = Icon.texture(ResourceLocation.create("evilradio", "textures/social/discord.png"));
  public static final Icon SOCIAL_INSTAGRAM = Icon.texture(ResourceLocation.create("evilradio", "textures/social/instagram.png"));
  public static final Icon SOCIAL_TIKTOK = Icon.texture(ResourceLocation.create("evilradio", "textures/social/tiktok.png"));
  public static final Icon SOCIAL_TWITCH = Icon.texture(ResourceLocation.create("evilradio", "textures/social/twitch.png"));
  public static final Icon SOCIAL_X_TWITTER = Icon.texture(ResourceLocation.create("evilradio", "textures/social/x-twitter.png"));
  public static final Icon SOCIAL_YOUTUBE = Icon.texture(ResourceLocation.create("evilradio", "textures/social/youtube.png"));
  public static final Icon SOCIAL_WEBSITE = Icon.texture(ResourceLocation.create("evilradio", "textures/social/website.png"));

  public static class SpriteControls {

    public static final ThemeTextureLocation TEXTURE = ThemeTextureLocation.of("evilradio:controls", 20, 20);

    public static final Icon STOP = Icon.sprite(TEXTURE, 0, 0, 10);
    public static final Icon PLAY = Icon.sprite(TEXTURE, 1, 0, 10);
    public static final Icon NEXT = Icon.sprite(TEXTURE, 0, 1, 10);
    public static final Icon PREVIOUS = Icon.sprite(TEXTURE, 1, 1, 10);

  }

  public static class SpriteCommon {

    public static final ThemeTextureLocation COMMON = ThemeTextureLocation.of("evilradio:common", 128, 128);

    public static final Icon X = Icon.sprite(COMMON, 0, 0, 16);
    public static final Icon ARROW_RIGHT = Icon.sprite(COMMON, 1, 0, 16);
    public static final Icon ARROW_LEFT = Icon.sprite(COMMON, 2, 0, 16);

    public static final Icon EQ_ICON = Icon.sprite(COMMON, 0, 1, 16);
    public static final Icon SETTINGS = Icon.sprite(COMMON, 1, 1, 16);

    public static final Icon TWITCH_ICON = Icon.sprite(COMMON, 0, 2, 16);
    public static final Icon WISH_BOX_ICON = Icon.sprite(COMMON, 1, 2, 16);

  }

}
