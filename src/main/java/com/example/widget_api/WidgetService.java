package com.example.widget_api;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class WidgetService {
  private final WidgetRepository repo;

  public WidgetService(WidgetRepository repo) {
    this.repo = repo;
  }

  public Widget create(String name) {
    var w = new Widget();
    w.setName(name);
    w.setCreatedAt(Instant.now());
    return repo.save(w);
  }

  public List<Widget> all() {
    return repo.findAll();
  }
}
