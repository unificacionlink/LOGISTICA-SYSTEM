package com.tdem.logistica.modules.series.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Dar de baja una serie (o un tramo de un rango) con motivo (DEC-L125). */
public record BajaSerieRequest(
        @NotBlank(message = "Indica el motivo de la baja.")
        @Size(min = 5, max = 300, message = "El motivo debe tener entre 5 y 300 caracteres.") String motivo,
        @Size(max = 20) String desde,
        @Size(max = 20) String hasta) {
}
