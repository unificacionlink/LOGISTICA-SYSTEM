package com.tdem.logistica.modules.presupuestos.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Partida a guardar. {@code stockInicial}: lo que el proyecto ya tiene del SKU
 * (DEC-L120, solo comparativa; null = 0).
 */
public record LineaRequest(@NotNull UUID productId,
                           @NotNull @Size(min = 6, max = 6)
                           List<@NotNull @PositiveOrZero @Digits(integer = 6, fraction = 0) BigDecimal> meses,
                           @PositiveOrZero @Digits(integer = 8, fraction = 0) BigDecimal stockInicial) {

    public LineaRequest(UUID productId, List<BigDecimal> meses) {
        this(productId, meses, null);
    }

    public BigDecimal stockInicialOCero() {
        return stockInicial == null ? BigDecimal.ZERO : stockInicial;
    }
}
