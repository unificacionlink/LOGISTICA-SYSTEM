package com.tdem.logistica.modules.presupuestos.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Partida: SKU base x 6 meses. {@code precio} = congelado si el presupuesto esta
 * APROBADO, si no el precio de venta vigente (null = sin precio registrado).
 * {@code stockInicial}: lo que el proyecto ya tiene del SKU, para compararlo con
 * {@code cantidad} (DEC-L120, informativo).
 */
public record LineaPresupuestoDto(UUID productId, String sku, String nombre, String familia, String unidad,
                                  List<BigDecimal> meses, BigDecimal cantidad, BigDecimal precio,
                                  BigDecimal importe, boolean precioCongelado, BigDecimal stockInicial) {

    /** La misma partida sin precio de venta ni importe, para quien no los ve (DEC-L128). */
    public LineaPresupuestoDto sinPrecios() {
        return new LineaPresupuestoDto(productId, sku, nombre, familia, unidad, meses, cantidad, null, null, false,
                stockInicial);
    }
}
