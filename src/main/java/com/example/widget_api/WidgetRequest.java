package com.example.widget_api;

import jakarta.validation.constraints.NotBlank;

public record WidgetRequest(@NotBlank String name) {}
