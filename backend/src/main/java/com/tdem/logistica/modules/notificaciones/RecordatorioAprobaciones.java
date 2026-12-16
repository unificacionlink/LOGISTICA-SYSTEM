package com.tdem.logistica.modules.notificaciones;

import com.tdem.logistica.modules.compras.AprobacionPorMonto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Recordatorio diario (DEC-L066): a las 8:00, lunes a sabado, cada requerimiento
 * que sigue por aprobar desde antes de hoy se vuelve a avisar a quien puede
 * decidirlo. Una sola vez por dia y persona (dedupe_key).
 */
@Component
public class RecordatorioAprobaciones {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final Logger log = LoggerFactory.getLogger(RecordatorioAprobaciones.class);

    private final JdbcTemplate jdbc;
    private final AvisosCorreo avisos;
    private final AvisosOrden avisosOrden;

    public RecordatorioAprobaciones(JdbcTemplate jdbc, AvisosCorreo avisos, AvisosOrden avisosOrden) {
        this.jdbc = jdbc;
        this.avisos = avisos;
        this.avisosOrden = avisosOrden;
    }

    private record Pendiente(UUID approvalId, UUID requestId, UUID asignado) {
    }

    @Scheduled(cron = "${app.correo.recordatorio-cron:0 0 8 * * MON-SAT}", zone = "America/Lima")
    public void programado() {
        try {
            LocalDate hoy = LocalDate.now(LIMA);
            int n = recordar(hoy);
            int oc = recordarOrdenes(hoy);
            log.info("Recordatorio de aprobaciones: {} requerimiento(s) y {} orden(es) de compra pendiente(s).", n, oc);
        } catch (RuntimeException e) {
            log.warn("Recordatorio de aprobaciones fallo: {}", e.getMessage());
        }
    }

    /** Encola los recordatorios del dia; devuelve cuantos requerimientos siguen pendientes. */
    @Transactional
    public int recordar(LocalDate hoy) {
        List<Pendiente> pendientes = jdbc.query("""
                select a.approval_id, a.entity_id, a.assigned_to
                  from aprobacion a
                  join requerimiento r on r.request_id = a.entity_id
                 where a.entity_type = 'REQUERIMIENTO' and a.status = 'PENDIENTE'
                   and r.status = 'PENDIENTE_APROBACION'
                   and a.created_at < ?""",
                (rs, n) -> new Pendiente(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class)),
                Timestamp.from(hoy.atStartOfDay(LIMA).toInstant()));
        for (Pendiente p : pendientes) {
            avisos.recordatorioAprobacion(p.approvalId(), p.requestId(), p.asignado(), hoy);
        }
        return pendientes.size();
    }

    /**
     * DEC-L119: las OC que esperan a PyC o a Gerencia desde antes de hoy (las de hasta
     * S/ 3,000 las confirma Logistica y no se recuerdan). Devuelve cuantas se recordaron.
     */
    @Transactional
    public int recordarOrdenes(LocalDate hoy) {
        record Fila(UUID approvalId, AvisosOrden.OrdenPorAprobar orden) {
        }
        List<Fila> filas = jdbc.query("""
                select a.approval_id, o.order_id, o.order_code, p.legal_name, o.currency_code, o.total,
                       o.exchange_rate, u.display_name
                  from aprobacion a
                  join orden_abastecimiento o on o.order_id = a.entity_id
                  join proveedor p on p.supplier_id = o.supplier_id
                  join usuario u on u.user_id = o.created_by
                 where a.entity_type = 'COMPRA' and a.status = 'PENDIENTE'
                   and o.status = 'POR_APROBAR'
                   and a.created_at < ?""",
                (rs, n) -> {
                    BigDecimal total = rs.getBigDecimal(6);
                    String moneda = rs.getString(5);
                    BigDecimal soles = AprobacionPorMonto.totalEnSoles(total, moneda, rs.getBigDecimal(7));
                    return new Fila(rs.getObject(1, UUID.class), new AvisosOrden.OrdenPorAprobar(
                            rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), moneda, total, soles,
                            rs.getString(8), AprobacionPorMonto.nivel(soles)));
                },
                Timestamp.from(hoy.atStartOfDay(LIMA).toInstant()));
        int recordadas = 0;
        for (Fila f : filas) {
            if (!AprobacionPorMonto.LOGISTICA.equals(f.orden().nivel())) {
                avisosOrden.recordatorio(f.approvalId(), f.orden(), hoy);
                recordadas++;
            }
        }
        return recordadas;
    }
}
