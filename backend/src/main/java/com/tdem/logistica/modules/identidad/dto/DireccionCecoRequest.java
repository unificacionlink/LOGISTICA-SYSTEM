package com.tdem.logistica.modules.identidad.dto;

import jakarta.validation.constraints.Size;

/** Direccion de entrega del CECO (DEC-L112); vacia = quitarla. */
public record DireccionCecoRequest(
        @Size(max = 250, message = "La direccion admite hasta 250 caracteres.") String direccion) {
}
