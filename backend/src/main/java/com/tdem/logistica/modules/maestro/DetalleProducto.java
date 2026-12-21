package com.tdem.logistica.modules.maestro;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Escribe el detalle del catalogo de un producto (DEC-L124) manteniendo al dia las columnas que
 * leen los modulos: {@code active} = estado ACTIVO, {@code is_asset} = no es gasto y
 * {@code serial_control} = lleva serie.
 */
final class DetalleProducto {

    private DetalleProducto() {
    }

    /** Claves: brand, model, cost_class, is_critical, catalog_status, serial_mode. */
    static void guardar(JdbcTemplate jdbc, UUID productId, Map<String, Object> d) {
        String estado = (String) d.get("catalog_status");
        String tipo = (String) d.get("cost_class");
        String serie = (String) d.get("serial_mode");
        jdbc.update("""
                update producto set brand = ?, model = ?, cost_class = ?, is_critical = ?, catalog_status = ?,
                  serial_mode = ?, active = ?, is_asset = ?, serial_control = ?
                where product_id = ?""",
                d.get("brand"), d.get("model"), tipo, d.get("is_critical"), estado, serie,
                "ACTIVO".equals(estado), !"GASTO".equals(tipo), !"NINGUNA".equals(serie), productId);
    }

    /** Detalle de un alta: lo que no se indica queda en gasto, no critico y sin serie. */
    static void alta(JdbcTemplate jdbc, UUID productId, String marca, String modelo, String tipoCosto,
                     Boolean critico, String modoSerie) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("brand", texto(marca));
        d.put("model", texto(modelo));
        d.put("cost_class", tipoCosto != null ? tipoCosto : "GASTO");
        d.put("is_critical", critico != null && critico);
        d.put("catalog_status", "ACTIVO");
        d.put("serial_mode", modoSerie != null ? modoSerie : "NINGUNA");
        guardar(jdbc, productId, d);
    }

    /** Marca y modelo: sin espacios de mas y en mayusculas, como el nombre; vacio = sin dato. */
    static String texto(String s) {
        return s == null || s.isBlank() ? null : s.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }
}
