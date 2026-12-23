package com.tdem.logistica.modules.busqueda;

import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.modules.busqueda.dto.ResultadoBusquedaDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Busqueda rapida de datos (DEC-L131): requerimientos, presupuestos, ordenes de compra, notas de
 * inventario, proveedores y productos, en una sola consulta. Cada fuente se busca solo si el rol
 * puede abrir su pantalla, y con la misma regla de visibilidad que esa pantalla:
 * <ul>
 *   <li>Requerimiento: {@code RequerimientoService.exigirLectura} (dueno, LOGISTICA/ADMIN, los CECOs del
 *       SOLICITANTE, el aprobador asignado/suplente/que decidio, GERENCIA en su ambito); un borrador solo
 *       lo ve su dueno, como la bandeja.</li>
 *   <li>Presupuesto: {@code PresupuestoService.puedeVer}.</li>
 *   <li>Orden de compra: {@code OrdenCompraService.esDecisorDeOrden}.</li>
 *   <li>Nota de inventario y proveedor: LOGISTICA/ADMIN.</li>
 *   <li>Producto: quien abre el catalogo (LOGISTICA/ADMIN/PYC/GERENCIA).</li>
 * </ul>
 * Una fuente nueva debe copiar la regla de su pantalla: aqui no hay otro filtro.
 */
@Service
@Transactional(readOnly = true)
public class BusquedaService {

    static final int MINIMO = 2;
    static final int POR_TIPO = 6;
    private static final int MAX_PALABRAS = 5;
    private static final int MAX_LARGO = 80;

    private final NamedParameterJdbcTemplate jdbc;

    public BusquedaService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ResultadoBusquedaDto> buscar(String consulta, UsuarioPrincipal p) {
        List<String> palabras = palabras(consulta);
        if (palabras.isEmpty() || String.join("", palabras).length() < MINIMO) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource("yo", p.userId())
                .addValue("gestor", p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN))
                .addValue("solicitante", p.tieneAlgunRol(Roles.SOLICITANTE))
                .addValue("aprobador", p.tieneAlgunRol(Roles.APROBADOR, Roles.GERENCIA))
                .addValue("gerencia", p.tieneAlgunRol(Roles.GERENCIA))
                .addValue("presupuestosTodos", p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN, Roles.PYC));
        for (int i = 0; i < palabras.size(); i++) {
            params.addValue("w" + i, "%" + palabras.get(i) + "%");
        }

        List<String> partes = new ArrayList<>();
        partes.add(requerimientos(palabras.size()));
        partes.add(presupuestos(palabras.size()));
        if (p.tieneAlgunRol(Roles.GERENCIA, Roles.LOGISTICA, Roles.PYC, Roles.ADMIN)) {
            partes.add(ordenes(palabras.size()));
        }
        if (p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            partes.add(notas(palabras.size()));
            partes.add(proveedores(palabras.size()));
        }
        if (p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN, Roles.PYC, Roles.GERENCIA)) {
            partes.add(productos(palabras.size()));
        }
        String sql = "select tipo, id, titulo, detalle, estado from ("
                + String.join("\nunion all\n", partes) + ") x order by grupo, fecha desc nulls last, titulo";
        return jdbc.query(sql, params, (rs, i) -> new ResultadoBusquedaDto(rs.getString(1),
                rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5)));
    }

    // ---------------------------------------------------------------- fuentes

    private static String requerimientos(int n) {
        return """
                (select 'REQUERIMIENTO' as tipo, r.request_id as id, r.request_code as titulo,
                        concat_ws(' · ', c.code || ' ' || c.name, u.display_name) as detalle, r.status as estado,
                        1 as grupo, coalesce(r.submitted_at, r.created_at) as fecha
                 from requerimiento r
                 join empresa e on e.company_id = r.company_id
                 left join ceco c on c.ceco_id = r.ceco_id
                 left join usuario u on u.user_id = r.requester_user_id
                 where (r.status <> 'BORRADOR' or r.requester_user_id = :yo)
                   and (:gestor or r.requester_user_id = :yo
                        or (:solicitante and exists (select 1 from usuario_ceco uc
                                                      where uc.user_id = :yo and uc.ceco_id = r.ceco_id))
                        or (:aprobador and (c.backup_approver_user_id = :yo
                            or exists (select 1 from aprobacion a
                                       where a.entity_type = 'REQUERIMIENTO' and a.entity_id = r.request_id
                                         and (a.assigned_to = :yo or a.decided_by = :yo
                                              or (a.assigned_to is null and :gerencia)))
                            or (:gerencia and exists (select 1 from usuario_ceco uc
                                                      where uc.user_id = :yo and uc.ceco_id = r.ceco_id)))))
                   and """ + coincide("concat_ws(' ', r.request_code, e.code, c.code, c.name, u.display_name)", n)
                + "\n order by fecha desc limit " + POR_TIPO + ")";
    }

    private static String presupuestos(int n) {
        return """
                (select 'PRESUPUESTO', b.budget_id, b.budget_code,
                        concat_ws(' · ', c.code || ' ' || c.name, pp.year || '-' || pp.semester), b.status,
                        2, coalesce(b.updated_at, b.created_at)
                 from presupuesto b
                 join periodo_presupuestal pp on pp.budget_period_id = b.budget_period_id
                 join ceco c on c.ceco_id = pp.ceco_id
                 where (:presupuestosTodos or c.approver_user_id = :yo or b.approver_user_id = :yo
                        or b.requester_user_id = :yo
                        or exists (select 1 from usuario_ceco uc where uc.user_id = :yo and uc.ceco_id = pp.ceco_id))
                   and """ + coincide("concat_ws(' ', b.budget_code, c.code, c.name)", n)
                + "\n order by 7 desc limit " + POR_TIPO + ")";
    }

    private static String ordenes(int n) {
        return """
                (select 'ORDEN', o.order_id, o.order_code, concat_ws(' · ', s.legal_name, s.ruc), o.status,
                        3, o.created_at
                 from orden_abastecimiento o
                 left join proveedor s on s.supplier_id = o.supplier_id
                 where """ + coincide("concat_ws(' ', o.order_code, s.legal_name, s.trade_name, s.ruc)", n)
                + "\n order by 7 desc limit " + POR_TIPO + ")";
    }

    private static String notas(int n) {
        return """
                (select 'NOTA', ni.inventory_note_id, ni.inventory_note_code,
                        concat_ws(' · ', r.request_code, c.code || ' ' || c.name), ni.status,
                        4, ni.created_at
                 from nota_inventario ni
                 left join requerimiento r on r.request_id = ni.request_id
                 left join ceco c on c.ceco_id = ni.destination_ceco_id
                 where """ + coincide("concat_ws(' ', ni.inventory_note_code, r.request_code, c.code, c.name)", n)
                + "\n order by 7 desc limit " + POR_TIPO + ")";
    }

    private static String proveedores(int n) {
        return """
                (select 'PROVEEDOR', s.supplier_id, s.legal_name, concat_ws(' · ', 'RUC ' || s.ruc, s.trade_name),
                        s.status, 5, s.created_at
                 from proveedor s
                 where """ + coincide("concat_ws(' ', s.legal_name, s.trade_name, s.ruc)", n)
                + "\n order by s.active desc, 7 desc limit " + POR_TIPO + ")";
    }

    private static String productos(int n) {
        return """
                (select 'PRODUCTO', p.product_id, p.sku_base, p.name, null::varchar, 6, null::timestamptz
                 from producto p
                 where p.active and """ + coincide("""
                        concat_ws(' ', p.sku_base, p.name, p.brand, p.model,
                                  (select string_agg(v.legacy_code, ' ') from producto_variante v
                                   where v.product_id = p.product_id))""", n)
                + "\n order by p.sku_base limit " + POR_TIPO + ")";
    }

    // ---------------------------------------------------------------- texto

    /** Todas las palabras dentro del texto, sin mayusculas ni tildes. */
    private static String coincide(String texto, int palabras) {
        String normal = "translate(lower(" + texto + "), 'áéíóúüñ', 'aeiouun')";
        List<String> condiciones = new ArrayList<>();
        for (int i = 0; i < palabras; i++) {
            condiciones.add(normal + " like :w" + i);
        }
        return "(" + String.join(" and ", condiciones) + ")";
    }

    /** Palabras de la consulta: minusculas, sin tildes y con los comodines de LIKE escapados. */
    static List<String> palabras(String consulta) {
        if (consulta == null) {
            return List.of();
        }
        String corta = consulta.length() > MAX_LARGO ? consulta.substring(0, MAX_LARGO) : consulta;
        String sinTildes = Normalizer.normalize(corta, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return Arrays.stream(sinTildes.trim().split("\\s+"))
                .filter(s -> !s.isBlank())
                .limit(MAX_PALABRAS)
                .map(s -> s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"))
                .toList();
    }
}
