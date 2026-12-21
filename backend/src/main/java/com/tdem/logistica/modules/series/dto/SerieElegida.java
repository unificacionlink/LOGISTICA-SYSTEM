package com.tdem.logistica.modules.series.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Una serie elegida para salir (DEC-L125). En un rango se puede tomar solo un tramo
 * {@code desde}-{@code hasta}; null en ambos = toda la serie o todo el rango.
 */
public record SerieElegida(
        @NotNull(message = "Falta la serie.") UUID serialId,
        @Size(max = 20) String desde,
        @Size(max = 20) String hasta) {
}
