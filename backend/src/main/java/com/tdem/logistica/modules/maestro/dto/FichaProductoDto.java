package com.tdem.logistica.modules.maestro.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Ficha del producto en el maestro (DEC-L124): datos editables por Logistica. */
public record FichaProductoDto(
        UUID productId,
        String skuBase,
        String nombre,
        UUID uomId,
        String unidad,
        String familia,
        String marca,
        String modelo,
        String tipoCosto,
        boolean critico,
        String estado,
        String modoSerie,
        /** Stock fisico del almacen central (todas las variantes). */
        BigDecimal stockFisico,
        List<Variante> variantes) {

    public record Variante(UUID variantId, String codigo, String atributo, String codigoAnterior) {
    }
}
