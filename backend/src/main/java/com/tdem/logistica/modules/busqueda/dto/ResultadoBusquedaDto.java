package com.tdem.logistica.modules.busqueda.dto;

import java.util.UUID;

/**
 * Un resultado de la busqueda rapida (DEC-L131).
 * {@code tipo}: REQUERIMIENTO, PRESUPUESTO, ORDEN, NOTA, PROVEEDOR o PRODUCTO.
 * {@code estado}: el estado del documento tal cual la BD (la pantalla lo traduce); null si no aplica.
 */
public record ResultadoBusquedaDto(String tipo, UUID id, String titulo, String detalle, String estado) {
}
