package com.tdem.logistica.modules.maestro.dto;

import java.util.UUID;

/** Producto fuera del catalogo (INACTIVO o DESCONTINUADO), para reactivarlo desde el maestro. */
public record ProductoInactivoDto(UUID productId, String skuBase, String nombre, String familia, String estado) {
}
