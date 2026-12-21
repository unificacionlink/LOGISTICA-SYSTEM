package com.tdem.logistica.modules.maestro.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CrearProductoRequest(
        @NotNull(message = "Selecciona la familia.") UUID familyId,
        @NotBlank(message = "Ingresa el nombre.") @Size(max = 220, message = "Nombre demasiado largo.") String nombre,
        @NotNull(message = "Selecciona la unidad.") UUID uomId,
        List<VarianteInput> variantes,
        /* Detalle opcional del catalogo (DEC-L124). */
        @Size(max = 80, message = "La marca admite hasta 80 caracteres.") String marca,
        @Size(max = 120, message = "El modelo admite hasta 120 caracteres.") String modelo,
        @Pattern(regexp = "GASTO|ACTIVO_MENOR|ACTIVO", message = "Tipo invalido.") String tipoCosto,
        Boolean critico,
        @Pattern(regexp = "NINGUNA|UNIDAD|RANGO", message = "Modo de serie invalido.") String modoSerie) {

    /** Alta sin detalle (solicitudes de alta y llamadas anteriores). */
    public CrearProductoRequest(UUID familyId, String nombre, UUID uomId, List<VarianteInput> variantes) {
        this(familyId, nombre, uomId, variantes, null, null, null, null, null);
    }
}
