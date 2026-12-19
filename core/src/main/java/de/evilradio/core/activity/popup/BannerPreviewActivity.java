package de.evilradio.core.activity.popup;

import de.evilradio.core.EvilTextures.SpriteCommon;
import net.labymod.api.Laby;
import net.labymod.api.client.gui.icon.Icon;
import net.labymod.api.client.gui.screen.Parent;
import net.labymod.api.client.gui.screen.ScreenInstance;
import net.labymod.api.client.gui.screen.activity.AutoActivity;
import net.labymod.api.client.gui.screen.activity.Link;
import net.labymod.api.client.gui.screen.activity.types.SimpleActivity;
import net.labymod.api.client.gui.screen.key.InputType;
import net.labymod.api.client.gui.screen.key.Key;
import net.labymod.api.client.gui.screen.widget.attributes.ObjectFitType;
import net.labymod.api.client.gui.screen.widget.widgets.DivWidget;
import net.labymod.api.client.gui.screen.widget.widgets.input.ButtonWidget;
import net.labymod.api.client.gui.screen.widget.widgets.renderer.IconWidget;

@Link("widget/news-row.lss")
@AutoActivity
public class BannerPreviewActivity extends SimpleActivity {

  private final String imageUrl;
  private final ScreenInstance previousScreen;

  public BannerPreviewActivity(String imageUrl, ScreenInstance previousScreen) {
    this.imageUrl = imageUrl;
    this.previousScreen = previousScreen;
  }

  @Override
  public void initialize(Parent parent) {
    super.initialize(parent);

    DivWidget container = new DivWidget().addId("banner-preview-container");

    IconWidget image = new IconWidget(Icon.url(this.imageUrl)).addId("banner-preview-image");
    image.objectFit().set(ObjectFitType.CONTAIN);
    image.setPressable(this::close);
    container.addChild(image);

    container.addChild(ButtonWidget.icon(SpriteCommon.X, this::close)
        .addId("banner-preview-close"));

    this.document.addChild(container);
  }

  @Override
  public boolean keyPressed(Key key, InputType type) {
    if (key == Key.ESCAPE) {
      this.close();
      return true;
    }
    return super.keyPressed(key, type);
  }

  private void close() {
    Laby.labyAPI().minecraft().executeNextTick(() ->
        Laby.labyAPI().minecraft().minecraftWindow().displayScreen(this.previousScreen));
  }
}
