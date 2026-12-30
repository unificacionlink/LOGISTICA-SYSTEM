package com.tdem.logistica.modules.auth;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "Ingresa tu correo.") String correo,
        @NotBlank(message = "Ingresa tu contrasena.") String password,
        Boolean recordar) {

    /** Sin el dato (cliente anterior) no se recuerda la sesion. */
    public boolean debeRecordar() {
        return Boolean.TRUE.equals(recordar);
    }
}
