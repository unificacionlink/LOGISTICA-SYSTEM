package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.EntidadAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoRequerimiento;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.entity.Aprobacion;
import com.tdem.logistica.entity.Requerimiento;
import com.tdem.logistica.modules.notificaciones.AvisosPlataforma;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto;
import com.tdem.logistica.repository.AprobacionRepository;
import com.tdem.logistica.repository.RequerimientoRepository;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DEC-L106: Logistica devuelve un requerimiento ya aprobado para corregirlo (cantidades,
 * articulo equivocado) y vuelve a aprobacion al reenviarlo. Deshace lo que hizo la
 * aprobacion: borra sus reservas de stock y sus necesidades de compra, que salen del
 * consolidado ABIERTO. Solo mientras nada se haya movido: sin despacho ni nota de
 * inventario, sin recepcion directa, sin caja chica y sin compra en cotizacion u OC.
 * El REQ queda OBSERVADO con el motivo (el solicitante o Logistica lo corrigen).
 */
@Service
public class DevolucionRequerimientoService {

    /** Marca de la fila de aprobacion que deja la devolucion (Tracking la nombra asi). */
    public static final String COMENTARIO = "DEVUELTO_POR_LOGISTICA";

    private final JdbcTemplate jdbc;
    private final RequerimientoRepository requerimientos;
    private final AprobacionRepository aprobaciones;
    private final RequerimientoService requerimientoService;
    private final Auditoria auditoria;
    private final AvisosPlataforma avisos;

    public DevolucionRequerimientoService(JdbcTemplate jdbc, RequerimientoRepository requerimientos,
                                          AprobacionRepository aprobaciones, RequerimientoService requerimientoService,
                                          Auditoria auditoria, AvisosPlataforma avisos) {
        this.jdbc = jdbc;
        this.requerimientos = requerimientos;
        this.aprobaciones = aprobaciones;
        this.requerimientoService = requerimientoService;
        this.auditoria = auditoria;
        this.avisos = avisos;
    }

    @Transactional
    public RequerimientoDetalleDto devolver(UUID id, String motivo, UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("Solo Logística devuelve un requerimiento aprobado.");
        }
        String razon = motivo == null ? "" : motivo.trim();
        if (razon.isEmpty()) {
            throw ApiException.badRequest("Indica el motivo de la devolución.");
        }
        Requerimiento r = requerimientos.findById(id)
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));
        // Bloquea el REQ: dos devoluciones o una devolucion y un despacho a la vez no se cruzan.
        jdbc.queryForObject("select 1 from requerimiento where request_id = ? for update", Integer.class, id);
        if (!EstadoRequerimiento.EN_ATENCION.equals(r.getStatus())) {
            throw ApiException.badRequest("Solo se devuelve un requerimiento aprobado que aún no tiene entregas.");
        }
        List<String> bloqueos = bloqueos(id);
        if (!bloqueos.isEmpty()) {
            throw ApiException.badRequest("No se puede devolver: " + String.join("; ", bloqueos) + ".");
        }

        Map<String, Object> antes = new LinkedHashMap<>();
        antes.put("estado", r.getStatus());
        antes.put("reservado", jdbc.queryForObject("""
                select coalesce(sum(s.qty_reserved), 0) from reserva_stock s
                  join requerimiento_item i on i.request_item_id = s.request_item_id
                 where i.request_id = ? and s.status = 'RESERVADA'""", BigDecimal.class, id));
        antes.put("porComprar", jdbc.queryForObject("""
                select coalesce(sum(n.qty), 0) from necesidad_compra n
                  join requerimiento_item i on i.request_item_id = n.request_item_id
                 where i.request_id = ? and n.status <> 'ANULADA'""", BigDecimal.class, id));
        deshacerAprobacion(id, r.getRequestCode());

        r.setStatus(EstadoRequerimiento.OBSERVADO);
        requerimientos.save(r);
        // Fila de aprobacion OBSERVADA: el detalle muestra el motivo y quien lo devolvio,
        // y al reenviarlo se crea otra PENDIENTE como en una observacion.
        Aprobacion a = new Aprobacion();
        a.setApprovalId(UUID.randomUUID());
        a.setEntityType(EntidadAprobacion.REQUERIMIENTO);
        a.setEntityId(id);
        a.setStatus(EstadoAprobacion.OBSERVADO);
        a.setDecidedBy(principal.userId());
        a.setDecidedAt(OffsetDateTime.now());
        a.setDecisionReason(razon);
        a.setComment(COMENTARIO);
        aprobaciones.insertar(a);

        auditoria.registrar("REQUERIMIENTO", id, "DEVOLVER", antes,
                Map.of("estado", EstadoRequerimiento.OBSERVADO, "motivo", razon), principal.userId());
        avisos.devuelto(id, razon, principal.userId());
        return requerimientoService.obtener(id, principal);
    }

    /** Lo que ya se movio y por eso impide devolverlo; vacio = se puede. */
    private List<String> bloqueos(UUID id) {
        List<String> out = new ArrayList<>();
        String notas = jdbc.queryForObject("""
                select string_agg(inventory_note_code, ', ' order by inventory_note_code)
                  from nota_inventario where request_id = ?""", String.class, id);
        if (notas != null) {
            out.add("tiene notas de inventario (" + notas + ")");
        }
        Integer salidas = jdbc.queryForObject("select count(*) from salida where request_id = ?", Integer.class, id);
        if (notas == null && salidas != null && salidas > 0) {
            out.add("ya tiene salidas del almacén");
        }
        Integer movidos = jdbc.queryForObject("""
                with i as (select request_item_id from requerimiento_item where request_id = ?),
                     n as (select need_id from necesidad_compra where request_item_id in (select request_item_id from i))
                select (select count(*) from recepcion_item x where x.request_item_id in (select request_item_id from i))
                     + (select count(*) from caja_chica_item x where x.request_item_id in (select request_item_id from i))
                     + (select count(*) from rfq_item x where x.request_item_id in (select request_item_id from i))
                     + (select count(*) from orden_item x where x.request_item_id in (select request_item_id from i))
                     + (select count(*) from recepcion_item x where x.need_id in (select need_id from n))
                     + (select count(*) from caja_chica_item x where x.need_id in (select need_id from n))""",
                Integer.class, id);
        if (movidos != null && movidos > 0) {
            out.add("ya tiene compras, recepciones o caja chica registradas");
        }
        String consolidados = jdbc.queryForObject("""
                select string_agg(distinct c.consolidation_code, ', ')
                  from necesidad_compra n
                  join requerimiento_item i on i.request_item_id = n.request_item_id
                  join consolidacion c on c.consolidation_id = n.consolidation_id
                 where i.request_id = ? and n.status <> 'ANULADA' and c.status <> 'ABIERTA'""", String.class, id);
        if (consolidados != null) {
            out.add("su compra ya está en cotización u orden de compra (" + consolidados + ")");
        }
        Integer cajaChica = jdbc.queryForObject("""
                select count(*) from necesidad_compra n
                  join requerimiento_item i on i.request_item_id = n.request_item_id
                 where i.request_id = ? and n.status = 'CAJA_CHICA'""", Integer.class, id);
        if (cajaChica != null && cajaChica > 0) {
            out.add("Logística ya decidió comprar parte por caja chica");
        }
        return out;
    }

    /** Borra reservas y necesidades del REQ; lo pendiente de compra sale de su consolidado abierto. */
    private void deshacerAprobacion(UUID id, String codigo) {
        jdbc.update("""
                update consolidacion c set total_qty = greatest(c.total_qty - x.qty, 0)
                  from (select n.consolidation_id, sum(n.qty) as qty
                          from necesidad_compra n
                          join requerimiento_item i on i.request_item_id = n.request_item_id
                         where i.request_id = ? and n.status = 'COMPRA'
                         group by n.consolidation_id) x
                 where c.consolidation_id = x.consolidation_id and c.status = 'ABIERTA'""", id);
        jdbc.update("""
                update consolidacion c set status = 'ANULADA', cancel_reason = ?
                 where c.status = 'ABIERTA' and c.total_qty = 0
                   and exists (select 1 from necesidad_compra n
                                 join requerimiento_item i on i.request_item_id = n.request_item_id
                                where i.request_id = ? and n.consolidation_id = c.consolidation_id)
                   and not exists (select 1 from necesidad_compra n
                                    join requerimiento_item i on i.request_item_id = n.request_item_id
                                   where n.consolidation_id = c.consolidation_id and i.request_id <> ?
                                     and n.status <> 'ANULADA')""",
                "Sin necesidades: " + codigo + " devuelto para corregir", id, id);
        jdbc.update("""
                delete from reserva_stock
                 where request_item_id in (select request_item_id from requerimiento_item where request_id = ?)""", id);
        jdbc.update("""
                delete from necesidad_compra
                 where request_item_id in (select request_item_id from requerimiento_item where request_id = ?)""", id);
    }
}
