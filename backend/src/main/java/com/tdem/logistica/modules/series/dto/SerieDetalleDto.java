package com.tdem.logistica.modules.series.dto;

import java.time.Instant;
import java.util.List;

/** Una serie y su historial, el de los rangos de los que salio incluido (DEC-L125). */
public record SerieDetalleDto(SerieDto serie, List<Movimiento> movimientos) {

    /**
     * @param documento OC, Nota de Inventario o serie de la que se dividio.
     * @param requerimiento REQ de la Nota de Inventario, si la hay.
     */
    public record Movimiento(Instant fecha, String tipo, String documento, String requerimiento, String cecoCode,
                             String usuario, String notas) {
    }
}
