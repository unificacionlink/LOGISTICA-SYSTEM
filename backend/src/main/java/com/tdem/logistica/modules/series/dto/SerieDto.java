package com.tdem.logistica.modules.series.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Una serie con su producto, donde esta y de que compra vino (DEC-L125). */
public record SerieDto(
        UUID serialId,
        String numero,
        String estado,
        BigDecimal cantidad,
        String sku,
        String producto,
        String atributo,
        String cecoCode,
        String cecoNombre,
        String marca,
        String ordenCode,
        String proveedor,
        Instant ingreso) {
}
