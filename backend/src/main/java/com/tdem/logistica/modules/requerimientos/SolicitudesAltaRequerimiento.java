package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.modules.requerimientos.dto.CrearRequerimientoRequest.SolicitudAlta;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto.SolicitudAltaDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * DEC-L107: las solicitudes de alta de producto (SMP) pedidas desde un requerimiento
 * quedan vinculadas a el con su cantidad; al aprobarse, el SKU nuevo entra como item
 * ({@code MaestroService.aprobarSolicitud}). Aqui se vinculan al guardar el REQ y se
 * listan las que aun no son item.
 */
@Component
public class SolicitudesAltaRequerimiento {

    private static final String PENDIENTE = "PENDIENTE_APROBACION_LOGISTICA";

    private final JdbcTemplate jdbc;

    public SolicitudesAltaRequerimiento(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Reemplaza las solicitudes pendientes del REQ por {@code solicitudes}; null = no se tocan. */
    public void vincular(UUID requestId, List<SolicitudAlta> solicitudes, UsuarioPrincipal principal) {
        if (solicitudes == null) {
            return;
        }
        List<UUID> ids = solicitudes.stream().map(SolicitudAlta::id).distinct().toList();
        jdbc.update("""
                update solicitud_maestro_producto set request_id = null, requested_qty = null
                 where request_id = ? and status = ? and not (product_master_request_id = any (?))""",
                requestId, PENDIENTE, ids.toArray(new UUID[0]));
        boolean gestor = principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN);
        for (SolicitudAlta s : solicitudes) {
            int n = jdbc.update("""
                    update solicitud_maestro_producto set request_id = ?, requested_qty = ?
                     where product_master_request_id = ? and status = ?
                       and (request_id is null or request_id = ?) and (? or requested_by = ?)""",
                    requestId, s.cantidad(), s.id(), PENDIENTE, requestId, gestor, principal.userId());
            if (n == 0) {
                String codigo = jdbc.queryForList(
                        "select request_code from solicitud_maestro_producto where product_master_request_id = ?",
                        String.class, s.id()).stream().findFirst().orElse("La solicitud");
                throw ApiException.badRequest(codigo + " ya no está pendiente: quítala del pedido.");
            }
        }
    }

    /** Las que aun no entraron como item: pendientes, rechazadas o aprobadas sin poder agregarse. */
    public List<SolicitudAltaDto> deRequerimiento(UUID requestId) {
        return jdbc.query("""
                select s.product_master_request_id, s.request_code, s.proposed_name,
                       nullif(concat_ws(' ', initcap(s.proposed_attribute_type), s.proposed_attribute_value), ''),
                       s.requested_qty, s.status, m.code
                  from solicitud_maestro_producto s
                  join unidad_medida m on m.uom_id = s.proposed_uom_id
                 where s.request_id = ? and s.request_item_id is null
                 order by s.request_code""",
                (rs, i) -> new SolicitudAltaDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5, BigDecimal.class), rs.getString(6), rs.getString(7)),
                requestId);
    }
}
