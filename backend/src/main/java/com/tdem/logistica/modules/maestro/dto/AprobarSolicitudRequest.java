package com.tdem.logistica.modules.maestro.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Logistica puede corregir nombre, familia, unidad y el atributo (talla, color...) antes
 * de crear el SKU (DEC-L107). {@code atributoValor} null = el de la solicitud; vacio = sin atributo.
 */
public record AprobarSolicitudRequest(
        @NotNull(message = "Selecciona la familia.") UUID familyId,
        @NotBlank(message = "Ingresa el nombre.") String nombre,
        @NotNull(message = "Selecciona la unidad.") UUID uomId,
        String atributoTipo,
        String atributoValor) {

    public AprobarSolicitudRequest(UUID familyId, String nombre, UUID uomId) {
        this(familyId, nombre, uomId, null, null);
    }
}
