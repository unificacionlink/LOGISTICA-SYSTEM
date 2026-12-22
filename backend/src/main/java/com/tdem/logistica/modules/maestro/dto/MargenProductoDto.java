package com.tdem.logistica.modules.maestro.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Un SKU en la pantalla de margenes (DEC-L128).
 * {@code costo}: ultimo costo de compra sin IGV de una OC aprobada; null si no hay
 * compra o si fue en otra moneda ({@code monedaCompra} lo dice).
 * {@code precios}: precio de venta vigente por empresa compradora.
 */
public record MargenProductoDto(UUID productId, String sku, String nombre, String familia, String unidad,
                                BigDecimal costo, String monedaCompra, String ordenCodigo, Instant fechaCompra,
                                BigDecimal margen, String base, Map<UUID, BigDecimal> precios) {
}
