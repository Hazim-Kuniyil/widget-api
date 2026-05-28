package com.example.widget_api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WidgetApiIntegrationTest {

  @Autowired TestRestTemplate rest;

  @Test
  void postPublishesEventAndConsumerPersistsWidget() {
    rest.postForEntity("/widgets", new WidgetRequest("foo"), Void.class);

    await()
        .atMost(Duration.ofSeconds(10))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(
            () -> {
              var listed = rest.getForObject("/widgets", Widget[].class);
              assertThat(listed).hasSize(1);
              assertThat(listed[0].getName()).isEqualTo("foo");
            });
  }
}
