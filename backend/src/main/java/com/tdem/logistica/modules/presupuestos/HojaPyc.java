package com.tdem.logistica.modules.presupuestos;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Presupuesto aprobado a la hoja de Google de PyC (DEC-L123): encola el envio en
 * la transaccion de la decision y arma lo que se manda desde la version
 * congelada, con las columnas del Excel del presupuesto ({@link PresupuestoExcel}).
 * Una pestana por CECO + periodo; cada envio la reescribe entera.
 */
@Component
public class HojaPyc {

    static final String APROBADO = "APROBADO";
    static final String ANULADO = "ANULADO";
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final JdbcTemplate jdbc;

    public HojaPyc(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Encola la version para la hoja; sin version (nunca aprobado) no hay nada que mandar. */
    void encolar(UUID budgetId, UUID versionId, String evento) {
        if (versionId == null) {
            return;
        }
        jdbc.update("insert into envio_hoja_pyc (budget_id, budget_version_id, event_type) values (?, ?, ?)",
                budgetId, versionId, evento);
    }

    /** La version aprobada cambio de precios (DEC-L133): se reenvia una vez, aunque se registren varios seguidos. */
    void encolarActualizacion(UUID budgetId, UUID versionId) {
        jdbc.update("""
                insert into envio_hoja_pyc (budget_id, budget_version_id, event_type)
                select ?, ?, ? where not exists (select 1 from envio_hoja_pyc
                  where budget_version_id = ? and status = 'PENDIENTE' and attempts = 0)""",
                budgetId, versionId, APROBADO, versionId);
    }

    /** Nombre de la pestana: Sheets no admite {@code [ ] * ? / \ :} y corta en 100 caracteres. */
    static String pestana(String cecoCode, int anio, int semestre) {
        String nombre = cecoCode.replaceAll("[\\[\\]*?/\\\\:]", "-") + " " + anio + "-S" + semestre;
        return nombre.length() > 100 ? nombre.substring(0, 100) : nombre;
    }

    /** Lo que recibe el Apps Script: cabecera, columnas y una fila por SKU. */
    Map<String, Object> datos(UUID versionId, String evento) {
        record Cabecera(String codigo, int version, Timestamp aprobadoEn, String aprobadoPor, String empresa,
                        String cecoCode, String cecoNombre, int anio, int semestre, String solicitante) {
        }
        Cabecera c = jdbc.queryForObject("""
                select b.budget_code, v.version_no, v.approved_at, ua.display_name, e.code, c.code, c.name,
                       pp.year, pp.semester, us.display_name
                from presupuesto_version v
                join presupuesto b on b.budget_id = v.budget_id
                join periodo_presupuestal pp on pp.budget_period_id = b.budget_period_id
                join ceco c on c.ceco_id = pp.ceco_id
                join empresa e on e.company_id = c.company_id
                join usuario us on us.user_id = b.requester_user_id
                left join usuario ua on ua.user_id = v.approved_by
                where v.budget_version_id = ?""", (rs, i) -> new Cabecera(rs.getString(1), rs.getInt(2),
                rs.getTimestamp(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8),
                rs.getInt(9), rs.getString(10)), versionId);

        List<String> columnas = new ArrayList<>(List.of("SKU", "Producto", "Familia", "Unidad", "Stock inicial"));
        for (int m = 1; m <= 6; m++) {
            columnas.add(MesesSemestre.nombre(c.semestre(), m));
        }
        columnas.addAll(List.of("Total", "Por cubrir", "Precio de venta", "Importe"));

        BigDecimal[] total = {BigDecimal.ZERO};
        int[] sinPrecio = {0};
        List<List<Object>> filas = jdbc.query("""
                select p.sku_base, p.name, f.name, u.code, vl.initial_stock,
                       vl.qty_m1, vl.qty_m2, vl.qty_m3, vl.qty_m4, vl.qty_m5, vl.qty_m6, vl.sale_price
                from presupuesto_version_linea vl
                join producto p on p.product_id = vl.product_id
                join familia_producto f on f.family_id = p.family_id
                join unidad_medida u on u.uom_id = p.base_uom_id
                where vl.budget_version_id = ?
                order by f.name, p.sku_base""", (rs, i) -> {
            BigDecimal stock = rs.getBigDecimal(5);
            List<Object> fila = new ArrayList<>(List.of(rs.getString(1), rs.getString(2), rs.getString(3),
                    rs.getString(4), stock));
            BigDecimal cantidad = BigDecimal.ZERO;
            for (int m = 6; m <= 11; m++) {
                BigDecimal q = rs.getBigDecimal(m);
                fila.add(q);
                cantidad = cantidad.add(q);
            }
            BigDecimal precio = rs.getBigDecimal(12);
            BigDecimal importe = precio == null ? null : precio.multiply(cantidad).setScale(2, RoundingMode.HALF_UP);
            if (importe == null) {
                sinPrecio[0]++;
            } else {
                total[0] = total[0].add(importe);
            }
            fila.add(cantidad);
            // DEC-L120: lo requerido que el stock inicial del proyecto no cubre.
            fila.add(cantidad.subtract(stock).max(BigDecimal.ZERO));
            fila.add(precio == null ? "Sin precio" : precio);
            fila.add(importe == null ? "" : importe);
            return fila;
        }, versionId);

        Map<String, Object> datos = new LinkedHashMap<>();
        datos.put("pestana", pestana(c.cecoCode(), c.anio(), c.semestre()));
        datos.put("estado", evento);
        datos.put("cabecera", List.of(
                List.of("Presupuesto", c.codigo() + " v" + c.version()),
                List.of("Estado", evento),
                List.of("Empresa", c.empresa()),
                List.of("CECO", c.cecoCode() + " " + c.cecoNombre()),
                List.of("Periodo", c.anio() + "-S" + c.semestre()),
                List.of("Solicitante", texto(c.solicitante())),
                List.of("Aprobado por", texto(c.aprobadoPor()) + (c.aprobadoEn() == null ? ""
                        : " · " + FECHA.format(c.aprobadoEn().toInstant().atZone(LIMA)))),
                List.of("Total (PEN)", sinPrecio[0] > 0 ? "INCOMPLETO" : total[0])));
        datos.put("columnas", columnas);
        datos.put("filas", filas);
        return datos;
    }

    private static String texto(String s) {
        return s == null ? "" : s;
    }
}
