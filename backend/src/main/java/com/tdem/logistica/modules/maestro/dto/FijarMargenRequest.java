package com.tdem.logistica.modules.maestro.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

/** Margen de TDEM para un SKU (DEC-L128): % sobre el precio de compra o sobre el de venta. */
public record FijarMargenRequest(
        @NotNull(message = "Ingresa el porcentaje de margen.")
        @DecimalMin(value = "0", message = "El margen no puede ser negativo.")
        @DecimalMax(value = "1000", message = "El margen no puede pasar de 1000 %.")
        @Digits(integer = 4, fraction = 2, message = "El margen admite hasta 2 decimales.")
        BigDecimal porcentaje,
        @NotNull(message = "Indica si el margen es sobre la compra o sobre la venta.")
        @Pattern(regexp = "COMPRA|VENTA", message = "El margen es sobre COMPRA o sobre VENTA.")
        String base) {
}
