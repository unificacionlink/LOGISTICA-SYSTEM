package com.tdem.logistica.modules.almacen.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record ItemPorDespacharDto(
        UUID requestItemId,
        String skuBase,
        String nombreProducto,
        String atributo,
        String codigoVariante,
        String unidadMedida,
        BigDecimal qtyRequested,
        BigDecimal qtyDespachado,
        BigDecimal qtyEntregado,
        BigDecimal qtyPorDespachar,
        /* DEC-L125: NINGUNA, UNIDAD o RANGO; las series en el almacen y lo que hay sin serie. */
        String modoSerie,
        BigDecimal sinSerie,
        java.util.List<com.tdem.logistica.modules.series.dto.SerieDisponibleDto> seriesDisponibles) {
}
