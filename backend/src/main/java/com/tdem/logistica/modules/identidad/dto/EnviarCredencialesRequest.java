package com.tdem.logistica.modules.identidad.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Usuarios que aun no ingresan a los que se envian sus credenciales (DEC-L136). */
public record EnviarCredencialesRequest(
        @NotEmpty(message = "Elige al menos un usuario.")
        @Size(max = 200, message = "Elige como maximo 200 usuarios.") List<UUID> userIds) {
}
