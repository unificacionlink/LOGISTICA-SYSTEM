package com.tdem.logistica.modules.requerimientos;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Direccion de envio de un requerimiento (DEC-L111). Nadie la escribe en el REQ
 * (`delivery_address_snapshot` queda vacio), asi que se deduce: la escrita en el
 * REQ, si la hubiera; si no, el punto de entrega de su ultima Nota de Inventario
 * vigente; si no, el punto de entrega activo del CECO (primero el de tipo CECO).
 * Es la misma regla para el Tracking (pantalla, Excel y PDF) y el F-LOG-02.
 */
@Component
public class DireccionEntrega {

    /** Expresion SQL sobre el alias {@code r} de {@code requerimiento}. */
    public static final String SQL_REQ = """
            coalesce(nullif(r.delivery_address_snapshot, ''),
                     (select concat_ws(', ', p.address, nullif(p.district, ''), nullif(p.province, ''),
                                       nullif(p.department, ''))
                        from nota_inventario n
                        join punto_entrega p on p.delivery_point_id = n.delivery_point_id
                       where n.request_id = r.request_id and n.status <> 'ANULADA'
                       order by n.created_at desc limit 1),
                     (select concat_ws(', ', p.address, nullif(p.district, ''), nullif(p.province, ''),
                                       nullif(p.department, ''))
                        from punto_entrega p
                       where p.ceco_id = r.ceco_id and p.active
                       order by (p.point_type = 'CECO') desc, p.created_at limit 1))""";

    private final JdbcTemplate jdbc;

    public DireccionEntrega(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Direccion del REQ o null si su CECO no tiene punto de entrega. */
    public String delRequerimiento(UUID requestId) {
        return jdbc.query("select " + SQL_REQ + " from requerimiento r where r.request_id = ?",
                rs -> rs.next() ? rs.getString(1) : null, requestId);
    }
}
