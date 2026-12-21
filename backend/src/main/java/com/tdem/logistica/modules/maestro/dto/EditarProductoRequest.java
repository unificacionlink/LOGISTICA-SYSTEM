package com.tdem.logistica.modules.maestro.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Cambios a un producto del maestro: lo que llega en null no cambia; marca o modelo vacios se
 * borran (DEC-L124). {@code activo} se mantiene por compatibilidad: false = INACTIVO.
 */
public record EditarProductoRequest(
        @Size(max = 220, message = "Nombre demasiado largo.") String nombre,
        UUID uomId,
        Boolean activo,
        @Size(max = 80, message = "La marca admite hasta 80 caracteres.") String marca,
        @Size(max = 120, message = "El modelo admite hasta 120 caracteres.") String modelo,
        @Pattern(regexp = "GASTO|ACTIVO_MENOR|ACTIVO", message = "Tipo invalido.") String tipoCosto,
        Boolean critico,
        @Pattern(regexp = "ACTIVO|INACTIVO|DESCONTINUADO", message = "Estado invalido.") String estado,
        @Pattern(regexp = "NINGUNA|UNIDAD|RANGO", message = "Modo de serie invalido.") String modoSerie,
        @Size(max = 500, message = "El motivo admite hasta 500 caracteres.") String motivo) {
}
