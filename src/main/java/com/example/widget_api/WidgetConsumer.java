package com.example.widget_api;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class WidgetConsumer {
  private final WidgetService svc;

  public WidgetConsumer(WidgetService svc) {
    this.svc = svc;
  }

  @KafkaListener(topics = "widget-created", groupId = "widget-api")
  public void onCreated(String name) {
    svc.create(name);
  }
}
