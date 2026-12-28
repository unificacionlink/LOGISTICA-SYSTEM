package com.tdem.logistica.modules.identidad.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Correo de ingreso de cualquier usuario (DEC-L137). */
public record CambiarCorreoRequest(
        @NotBlank(message = "Ingresa el correo.")
        @Email(regexp = "^\\s*[^@\\s]+@[^@\\s]+\\.[^@\\s]+\\s*$", message = "Correo invalido.")
        @Size(max = 180, message = "El correo es demasiado largo.") String correo) {
}
