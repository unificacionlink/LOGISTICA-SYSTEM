package com.tdem.logistica.modules.almacen.dto;

import com.tdem.logistica.modules.series.dto.SerieElegida;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record DespachoItemInput(
        @NotNull(message = "Falta el item del requerimiento.") UUID requestItemId,
        @NotNull(message = "Indica la cantidad a despachar.")
        @DecimalMin(value = "0", message = "La cantidad no puede ser negativa.")
        @Digits(integer = 6, fraction = 0, message = "La cantidad debe ser un numero entero de hasta 6 digitos.")
        BigDecimal qty,
        /* DEC-L125: series que salen (en un rango, el tramo); lo demas sale del stock sin serie. */
        @jakarta.validation.constraints.Size(max = 2000)
        java.util.List<@jakarta.validation.Valid SerieElegida> series) {

    /** Linea sin series (productos sin serie). */
    public DespachoItemInput(UUID requestItemId, BigDecimal qty) {
        this(requestItemId, qty, null);
    }
}
