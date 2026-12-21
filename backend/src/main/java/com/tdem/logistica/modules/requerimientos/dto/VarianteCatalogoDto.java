package com.tdem.logistica.modules.requerimientos.dto;

import java.util.UUID;

public record VarianteCatalogoDto(
        UUID variantId,
        UUID productId,
        String skuBase,
        String nombre,
        String atributo,
        String codigoVariante,
        String etiqueta,
        UUID familiaId,
        String familiaNombre,
        UUID tipoId,
        String tipoNombre,
        String imagenUrl,
        /** Plazo de atencion del SKU en dias calendario; null = sin configurar (DEC-L035). */
        Integer plazoAtencionDias,
        /* Detalle del catalogo (DEC-L124). */
        String marca,
        String modelo,
        String tipoCosto,
        boolean critico,
        String modoSerie,
        String codigoAnterior) {
}
