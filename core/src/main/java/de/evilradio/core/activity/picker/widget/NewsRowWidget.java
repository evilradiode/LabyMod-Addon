package de.evilradio.core.activity.picker.widget;

import de.evilradio.core.EvilTextures;
import de.evilradio.core.activity.popup.BannerPreviewActivity;
import net.labymod.api.Laby;
import de.evilradio.core.service.NewsService.NewsEntry;
import net.labymod.api.client.component.Component;
import net.labymod.api.client.component.format.NamedTextColor;
import net.labymod.api.client.component.format.TextColor;
import net.labymod.api.client.gui.icon.Icon;
import net.labymod.api.client.gui.lss.property.annotation.AutoWidget;
import net.labymod.api.client.gui.screen.Parent;
import net.labymod.api.client.gui.screen.activity.Link;
import net.labymod.api.client.gui.screen.widget.attributes.ObjectFitType;
import net.labymod.api.client.gui.screen.widget.widgets.ComponentWidget;
import net.labymod.api.client.gui.screen.widget.widgets.DivWidget;
import net.labymod.api.client.gui.screen.widget.widgets.renderer.IconWidget;
import org.jetbrains.annotations.Nullable;

@AutoWidget
@Link("widget/news-row.lss")
public class NewsRowWidget extends DivWidget {

  private static final TextColor TIME_ORANGE = TextColor.color(230, 126, 34);

  private static final String NEWS_ROW_HEIGHT_VAR = "--news-row-height";

  /** Muss zu "top" von .news-text in news-row.lss passen. */
  private static final float TEXT_TOP = 20;
  /** Unterkante der linken Spalte: Banner (top 70 + height 60) bzw. Kategorie-Badge. */
  private static final float META_HEIGHT_WITH_BANNER = 132;
  private static final float META_HEIGHT_NO_BANNER = 70;
  private static final float BOTTOM_SPACING = 4;

  private final NewsEntry newsEntry;

  private ComponentWidget textWidget;
  private float metaHeight;
  private float appliedHeight = -1;

  public NewsRowWidget(NewsEntry newsEntry) {
    this.newsEntry = newsEntry;
  }

  @Override
  public void initialize(Parent parent) {
    super.initialize(parent);
    this.children.clear();

    DivWidget meta = new DivWidget().addId("news-meta");
    DivWidget metaStack = new DivWidget().addId("news-meta-stack");
    metaStack.addChild(ComponentWidget.component(
            Component.text(this.newsEntry.date()).color(TIME_ORANGE))
        .addId("news-date"));
    metaStack.addChild(new IconWidget(this.iconFromUrl(this.newsEntry.authorImage()))
        .addId("news-author-image"));
    metaStack.addChild(ComponentWidget.component(
            Component.text(this.newsEntry.author()).color(NamedTextColor.GRAY))
        .addId("news-author"));
    metaStack.addChild(ComponentWidget.component(
            Component.text(this.newsEntry.category()).color(NamedTextColor.GRAY))
        .addId("news-category"));

    String bannerUrl = this.newsEntry.image();
    boolean hasBanner = bannerUrl != null && !bannerUrl.isBlank();
    this.metaHeight = hasBanner ? META_HEIGHT_WITH_BANNER : META_HEIGHT_NO_BANNER;
    if (hasBanner) {
      IconWidget banner = new IconWidget(Icon.url(bannerUrl)).addId("news-banner");
      banner.objectFit().set(ObjectFitType.CONTAIN);
      banner.setPressable(() -> Laby.labyAPI().minecraft().executeNextTick(() ->
          Laby.labyAPI().minecraft().minecraftWindow().displayScreen(new BannerPreviewActivity(
              bannerUrl,
              Laby.labyAPI().minecraft().minecraftWindow().currentScreen()
          ))));
      metaStack.addChild(banner);
    } else {
      this.addId("no-banner");
    }

    meta.addChild(metaStack);
    this.addChild(meta);

    DivWidget main = new DivWidget().addId("news-main");
    main.addChild(ComponentWidget.component(
            Component.text(this.newsEntry.title()).color(NamedTextColor.WHITE))
        .addId("news-title"));

    this.textWidget = ComponentWidget.component(
        Component.text(this.newsEntry.text()).color(NamedTextColor.WHITE));
    main.addChild(this.textWidget.addId("news-text"));

    this.addChild(main);

    // Startwert, bis der Text einmal gelayoutet wurde
    this.appliedHeight = -1;
    this.applyHeight(this.metaHeight);
  }

  @Override
  public void tick() {
    super.tick();
    if (this.textWidget == null) return;

    // Erst hier ist der Text umgebrochen und hat seine echte Höhe
    float textHeight = this.textWidget.bounds().getHeight();
    if (textHeight <= 0) return;

    this.applyHeight(Math.max(this.metaHeight, TEXT_TOP + textHeight) + BOTTOM_SPACING);
  }

  private void applyHeight(float height) {
    // Nur bei Änderung setzen, sonst wird jeden Tick neu gelayoutet
    if (Math.abs(height - this.appliedHeight) < 0.5F) return;
    this.appliedHeight = height;
    this.setVariable(NEWS_ROW_HEIGHT_VAR, height);
  }

  private Icon iconFromUrl(@Nullable String url) {
    if (url == null || url.isBlank()) return EvilTextures.LOGO;
    return Icon.url(url);
  }
}
