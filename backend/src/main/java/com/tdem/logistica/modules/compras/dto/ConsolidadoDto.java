package com.tdem.logistica.modules.compras.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ConsolidadoDto(
        UUID consolidationId,
        String consolidationCode,
        String empresaCode,
        UUID productId,
        String skuBase,
        String codigoVariante,
        String nombreProducto,
        String atributo,
        String unidadMedida,
        BigDecimal totalQty,
        /** DEC-L129: unidades para reponer stock que se suman a la cotizacion. */
        BigDecimal reposicion,
        String status,
        List<OrigenDto> origenes,
        List<String> proveedores,
        int cotizaciones,
        BigDecimal cantidadCotizada,
        AdjudicacionDto adjudicado,
        Instant createdAt) {
}
