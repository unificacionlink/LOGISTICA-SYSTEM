package com.tdem.logistica.modules.series.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Serie en el almacen que se puede elegir al despachar; en un rango, desde-hasta (DEC-L125). */
public record SerieDisponibleDto(UUID serialId, String numero, String desde, String hasta, BigDecimal cantidad,
                                 String marca) {
}
