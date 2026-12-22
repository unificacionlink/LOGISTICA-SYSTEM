package com.tdem.logistica.modules.compras.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * DEC-L129: stock del almacen central del producto de un consolidado y la
 * reposicion que sugiere el sistema. {@code minimo}/{@code maximo} son null si
 * no estan fijados; {@code enCamino} es lo ya pedido para stock libre que aun no
 * llega; {@code sugerida} = objetivo (maximo, o minimo sin maximo) - disponible -
 * en camino, nunca negativa. {@code reposicion} es lo que ya se fijo (0 si el
 * consolidado sigue abierto).
 */
public record ReposicionDto(
        UUID consolidationId,
        BigDecimal requerimientos,
        BigDecimal disponible,
        BigDecimal minimo,
        BigDecimal maximo,
        BigDecimal enCamino,
        BigDecimal sugerida,
        BigDecimal reposicion) {
}
