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
        List<Variante> variantes,
        /** Precios de la ultima compra por proveedor, de la hoja de Logistica (DEC-L130). */
        List<PrecioProveedor> preciosUltimaCompra) {

    public record Variante(UUID variantId, String codigo, String atributo, String codigoAnterior) {
    }

    /** Un precio de la hoja: sin IGV, en soles; {@code proveedor} null si el RUC no esta registrado. */
    public record PrecioProveedor(String proveedor, String ruc, String variante, BigDecimal precio) {
    }
}
