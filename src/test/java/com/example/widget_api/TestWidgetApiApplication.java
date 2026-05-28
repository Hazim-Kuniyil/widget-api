package com.example.widget_api;

import org.springframework.boot.SpringApplication;

public class TestWidgetApiApplication {

	public static void main(String[] args) {
		SpringApplication.from(WidgetApiApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
