package com.tdem.logistica.modules.almacen.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import com.tdem.logistica.modules.series.dto.SerieInput;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record RecepcionItemInput(
        @NotNull(message = "Falta el item de la orden.") UUID orderItemId,
        @NotNull(message = "Indica la cantidad recibida (0 si no llego).")
        @DecimalMin(value = "0", message = "La cantidad recibida no puede ser negativa.")
        @Digits(integer = 6, fraction = 0, message = "La cantidad debe ser un numero entero de hasta 6 digitos.")
        BigDecimal qtyReceived,
        String conditionStatus,
        String observation,
        @Valid IncidenciaInput incidencia,
        /* DEC-L125: series de lo recibido (cantidad = series) y la marca, si se anota al recibir. */
        @Size(max = 2000, message = "Demasiadas series en una línea.") List<@Valid SerieInput> series,
        @Size(max = 80, message = "La marca admite hasta 80 caracteres.") String marca) {

    /** Linea sin series ni marca (productos sin serie). */
    public RecepcionItemInput(UUID orderItemId, BigDecimal qtyReceived, String conditionStatus, String observation,
                              IncidenciaInput incidencia) {
        this(orderItemId, qtyReceived, conditionStatus, observation, incidencia, null, null);
    }
}
