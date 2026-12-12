package de.evilradio.core.activity.widget;

import de.evilradio.core.EvilConstants;
import de.evilradio.core.EvilTextures;
import net.labymod.api.client.gui.lss.property.annotation.AutoWidget;
import net.labymod.api.client.gui.screen.Parent;
import net.labymod.api.client.gui.screen.activity.Link;
import net.labymod.api.client.gui.screen.widget.widgets.layout.FlexibleContentWidget;
import net.labymod.api.client.gui.screen.widget.widgets.layout.list.HorizontalListWidget;
import net.labymod.api.client.gui.screen.widget.widgets.renderer.IconWidget;
import net.labymod.api.models.OperatingSystem;

@Link("widget/social-links.lss")
@AutoWidget
public class SocialLinksContainerWidget extends FlexibleContentWidget {

  @Override
  public void initialize(Parent parent) {
    super.initialize(parent);

    HorizontalListWidget horizontalListWidget = new HorizontalListWidget().addId("social-links");

    IconWidget websiteIcon = new IconWidget(EvilTextures.SOCIAL_WEBSITE).addId("social-website");
    websiteIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.BASE_URL));
    horizontalListWidget.addEntry(websiteIcon);

    IconWidget discordIcon = new IconWidget(EvilTextures.SOCIAL_DISCORD).addId("social-discord");
    discordIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.DISCORD_URL));
    horizontalListWidget.addEntry(discordIcon);

    IconWidget instagramIcon = new IconWidget(EvilTextures.SOCIAL_INSTAGRAM).addId("social-instagram");
    instagramIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.INSTAGRAM_URL));
    horizontalListWidget.addEntry(instagramIcon);

    IconWidget twitchIcon = new IconWidget(EvilTextures.SOCIAL_TWITCH).addId("social-twitch");
    twitchIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.TWITCH_URL));
    horizontalListWidget.addEntry(twitchIcon);

    IconWidget xIcon = new IconWidget(EvilTextures.SOCIAL_X_TWITTER).addId("social-x");
    xIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.TWITTER_URL));
    horizontalListWidget.addEntry(xIcon);

    IconWidget tiktokIcon = new IconWidget(EvilTextures.SOCIAL_TIKTOK).addId("social-tiktok");
    tiktokIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.TIKTOK_URL));
    horizontalListWidget.addEntry(tiktokIcon);

    IconWidget youTubeIcon = new IconWidget(EvilTextures.SOCIAL_YOUTUBE).addId("social-youtube");
    youTubeIcon.setPressable(() -> OperatingSystem.getPlatform().openUrl(EvilConstants.YOUTUBE_URL));
    horizontalListWidget.addEntry(youTubeIcon);

    this.addContent(horizontalListWidget);
  }



}
