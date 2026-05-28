package com.example.widget_api;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/widgets")
public class WidgetController {
  private static final String TOPIC = "widget-created";

  private final WidgetService svc;
  private final KafkaTemplate<String, String> kafka;

  public WidgetController(WidgetService svc, KafkaTemplate<String, String> kafka) {
    this.svc = svc;
    this.kafka = kafka;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public void create(@RequestBody @Valid WidgetRequest req) {
    kafka.send(TOPIC, req.name());
  }

  @GetMapping
  public List<Widget> list() {
    return svc.all();
  }
}
