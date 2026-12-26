package de.evilradio.core.activity.widget;

import de.evilradio.core.service.EventService.EventData;
import net.labymod.api.client.gui.lss.property.annotation.AutoWidget;
import net.labymod.api.client.gui.screen.Parent;
import net.labymod.api.client.gui.screen.activity.Link;
import net.labymod.api.client.gui.screen.widget.widgets.ComponentWidget;
import net.labymod.api.client.gui.screen.widget.widgets.layout.FlexibleContentWidget;
import net.labymod.api.models.OperatingSystem;

@Link("widget/event-banner.lss")
@AutoWidget
public class EventBannerWidget extends FlexibleContentWidget {

  private EventData eventData;

  private final String BACKGROUND_COLOR_VARIABLE = "--event-banner-background-color";

  public EventBannerWidget(EventData eventData) {
    this.eventData = eventData;
  }

  @Override
  public void initialize(Parent parent) {
    super.initialize(parent);

    if(eventData == null) return;
    if(!eventData.enabled()) return;

    setVariable(BACKGROUND_COLOR_VARIABLE, this.eventData.color());

    ComponentWidget componentWidget = ComponentWidget.text(this.eventData.text()).addId("event-text");
    this.addContent(componentWidget);

    if(this.eventData.link() != null && !this.eventData.link().isEmpty()) {
      this.setPressable(() -> OperatingSystem.getPlatform().openUrl(this.eventData.link()));
      this.interactable().set(true);
    }

  }
}
