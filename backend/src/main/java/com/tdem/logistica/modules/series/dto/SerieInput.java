package com.tdem.logistica.modules.series.dto;

import jakarta.validation.constraints.Size;

/**
 * Una serie que entra (DEC-L125): en productos por unidad solo {@code numero}; en los de rango
 * (formateria) {@code numero} es el primer folio y {@code hasta} el ultimo (null = un solo folio).
 */
public record SerieInput(
        @Size(max = 80, message = "El número de serie admite hasta 80 caracteres.") String numero,
        @Size(max = 20, message = "El folio admite hasta 20 dígitos.") String hasta) {
}
