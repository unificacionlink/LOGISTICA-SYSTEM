package com.tdem.logistica.modules.identidad.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Nombre nuevo de un CECO (DEC-L138). */
public record RenombrarCecoRequest(
        @NotBlank(message = "Ingresa el nombre.") @Size(max = 120, message = "El nombre es muy largo.") String nombre) {
}
