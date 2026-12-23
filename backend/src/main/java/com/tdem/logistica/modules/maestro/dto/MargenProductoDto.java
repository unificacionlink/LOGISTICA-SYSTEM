package com.tdem.logistica.modules.maestro.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Un SKU en la pantalla de margenes (DEC-L128).
 * {@code costo}: ultimo costo de compra sin IGV de una OC aprobada; null si no hay
 * compra o si fue en otra moneda ({@code monedaCompra} lo dice). Sin OC aprobada, el
 * promedio de los precios de la hoja de Logistica (DEC-L130).
 * {@code origenCosto}: OC, REFERENCIA (la hoja) o null; {@code proveedoresReferencia}:
 * cuantos proveedores promedia la referencia.
 * {@code precios}: precio de venta vigente por empresa compradora.
 */
public record MargenProductoDto(UUID productId, String sku, String nombre, String familia, String unidad,
                                BigDecimal costo, String monedaCompra, String ordenCodigo, Instant fechaCompra,
                                BigDecimal margen, String base, String origenCosto,
                                Integer proveedoresReferencia, Map<UUID, BigDecimal> precios) {
}
