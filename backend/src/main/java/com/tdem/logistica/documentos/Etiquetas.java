package com.tdem.logistica.documentos;

import java.util.Locale;
import java.util.Map;

/**
 * Codigos de estado o catalogo (EN_ATENCION, IMPLEMENTACION) como texto legible y
 * con tildes para los PDF ("En atención", "Implementación"), DEC-L105.
 */
final class Etiquetas {

    private static final Map<String, String> TILDES = Map.ofEntries(
            Map.entry("atencion", "atención"),
            Map.entry("aprobacion", "aprobación"),
            Map.entry("implementacion", "implementación"),
            Map.entry("revision", "revisión"),
            Map.entry("cotizacion", "cotización"),
            Map.entry("recepcion", "recepción"),
            Map.entry("anulacion", "anulación"),
            Map.entry("devolucion", "devolución"),
            Map.entry("verificacion", "verificación"),
            Map.entry("prestamo", "préstamo"),
            Map.entry("transito", "tránsito"),
            Map.entry("credito", "crédito"),
            Map.entry("almacen", "almacén"),
            Map.entry("logistica", "logística"),
            Map.entry("rapido", "rápido"));

    private Etiquetas() {
    }

    static String legible(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            return "";
        }
        String[] palabras = codigo.trim().replace('_', ' ').toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : palabras) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(TILDES.getOrDefault(p, p));
        }
        return Character.toUpperCase(sb.charAt(0)) + sb.substring(1);
    }

    /** Modalidad de envio del F-LOG-02 ("TERRESTRE NORMAL"). */
    static String modalidad(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            return "TERRESTRE NORMAL";
        }
        return switch (codigo) {
            case "PROVEEDOR_ENTREGA" -> "ENTREGA DEL PROVEEDOR";
            case "PROPIO" -> "TRANSPORTE PROPIO";
            default -> legible(codigo).toUpperCase(Locale.ROOT);
        };
    }
}
