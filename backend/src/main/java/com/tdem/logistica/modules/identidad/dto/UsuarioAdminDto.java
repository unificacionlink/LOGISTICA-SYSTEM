package com.tdem.logistica.modules.identidad.dto;

import com.tdem.logistica.modules.identidad.CredencialesService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UsuarioAdminDto(
        UUID id,
        String nombre,
        String correo,
        String dni,
        String empresaCode,
        String cargo,
        List<String> roles,
        List<UUID> cecoIds,
        String fuente,
        boolean activo,
        Instant sincronizadoEn,
        boolean tieneAcceso,
        boolean debeCambiarPassword,
        /** Tiene firma escaneada para el F-LOG-08 (DEC-L102). */
        boolean tieneFirma,
        /** Telefono del F-LOG-02 (DEC-L105). */
        String telefono,
        /** Decide tambien sus propios REQ (DEC-L141). */
        boolean apruebaPropios,
        /** Si ya ingreso, cuando, y su ultimo correo de credenciales (DEC-L136). */
        CredencialesService.Ingreso ingreso) {
}
