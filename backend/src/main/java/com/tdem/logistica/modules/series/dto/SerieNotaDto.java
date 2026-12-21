package com.tdem.logistica.modules.series.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Serie que salio en una linea de la Nota de Inventario y en que estado esta hoy (DEC-L125). */
public record SerieNotaDto(UUID serialId, String numero, String estado, BigDecimal cantidad) {
}
