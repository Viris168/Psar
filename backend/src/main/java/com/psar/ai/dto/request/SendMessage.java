package com.psar.ai.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

public record SendMessage(@NotNull UUID clientMessageId, @NotBlank String text,
                          @NotNull @Pattern(regexp = "en|km") String language) {}
