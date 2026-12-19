package de.evilradio.core.configuration;

import net.labymod.api.client.gui.screen.widget.widgets.input.SwitchWidget.SwitchSetting;
import net.labymod.api.client.gui.screen.widget.widgets.input.dropdown.DropdownWidget.DropdownEntryTranslationPrefix;
import net.labymod.api.client.gui.screen.widget.widgets.input.dropdown.DropdownWidget.DropdownSetting;
import net.labymod.api.configuration.loader.Config;
import net.labymod.api.configuration.loader.annotation.Exclude;
import net.labymod.api.configuration.loader.annotation.IntroducedIn;
import net.labymod.api.configuration.loader.annotation.ShowSettingInParent;
import net.labymod.api.configuration.loader.annotation.SpriteSlot;
import net.labymod.api.configuration.loader.annotation.SpriteTexture;
import net.labymod.api.configuration.loader.property.ConfigProperty;
import net.labymod.api.configuration.settings.annotation.SettingSection;

@SpriteTexture("sprite/settings")
public class MenuPlayerConfiguration extends Config {

  public static final String MAIN_MENU_ACTIVITY_ID = "labymod:main_menu";
  public static final String MULTIPLAYER_ACTIVITY_ID = "labymod:multiplayer";

  @SpriteSlot(x = 3)
  @IntroducedIn(namespace = "evilradio", value = "2.0.0")
  @DropdownSetting
  @ShowSettingInParent
  @DropdownEntryTranslationPrefix("evilradio.settings.menuPlayerPosition.type")
  private final ConfigProperty<MenuPlayerPosition> playerPosition = new ConfigProperty<>(MenuPlayerPosition.BOTTOM_RIGHT);

  @Exclude
  private final ConfigProperty<Boolean> playerMinimized = new ConfigProperty<>(false);

  @SettingSection("visibleMenus")

  @SwitchSetting
  private final ConfigProperty<Boolean> visibleMainMenu = new ConfigProperty<>(true);

  @SwitchSetting
  private final ConfigProperty<Boolean> visibleMultiplayer = new ConfigProperty<>(true);

  public ConfigProperty<MenuPlayerPosition> playerPosition() {
    return playerPosition;
  }

  public ConfigProperty<Boolean> playerMinimized() {
    return playerMinimized;
  }

  public ConfigProperty<Boolean> getVisibleMainMenu() {
    return visibleMainMenu;
  }

  public ConfigProperty<Boolean> getVisibleMultiplayer() {
    return visibleMultiplayer;
  }

  public enum MenuPlayerPosition {
    DISABLED,
    BOTTOM_RIGHT,
    BOTTOM_LEFT;

    public boolean isLeft() {
      return this == BOTTOM_LEFT;
    }
  }

}
