package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DEC-L109: Logistica fija desde la pantalla el numero con que sigue la numeracion de
 * requerimientos de cada empresa (el siguiente al ultimo del sistema anterior).
 * <ul>
 *   <li>La primera vez es el <b>corte</b>: lo ya enviado en el ERP (numerado en forma
 *   provisional desde 1) se renumera desde ese valor, en el mismo orden, y sus PDF se
 *   vuelven a archivar con el codigo nuevo.</li>
 *   <li>Despues solo puede subir (saltar numeros), nunca quedar en uno ya usado.</li>
 * </ul>
 * Cada cambio pide motivo y queda en el registro de cambios.
 */
@Service
public class CorteNumeracionService {

    /** Desplazamiento temporal al renumerar, para no chocar con el indice unico. */
    private static final int DESPLAZAMIENTO = 10_000_000;

    private final JdbcTemplate jdbc;
    private final Auditoria auditoria;

    public CorteNumeracionService(JdbcTemplate jdbc, Auditoria auditoria) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
    }

    public record EmpresaNumeracion(String empresa, String nombre, boolean corteHecho, OffsetDateTime corteEn,
                                    Integer ultimo, int proximo, int enviados) {
    }

    @Transactional(readOnly = true)
    public List<EmpresaNumeracion> estado(UsuarioPrincipal principal) {
        exigirGestor(principal);
        return jdbc.query("""
                select e.code, e.legal_name, e.request_number_cut_at,
                       max(r.request_number) as ultimo, count(r.request_number) as enviados,
                       e.request_number_start
                  from empresa e
                  left join requerimiento r on r.company_id = e.company_id and r.request_number is not null
                 where e.active
                 group by e.company_id, e.code, e.legal_name, e.request_number_cut_at, e.request_number_start
                 order by e.code""", (rs, i) -> {
            Integer ultimo = (Integer) rs.getObject("ultimo");
            int inicio = rs.getInt("request_number_start");
            return new EmpresaNumeracion(rs.getString("code"), rs.getString("legal_name"),
                    rs.getObject("request_number_cut_at") != null,
                    rs.getObject("request_number_cut_at", OffsetDateTime.class), ultimo,
                    Math.max(inicio, ultimo == null ? 1 : ultimo + 1), rs.getInt("enviados"));
        });
    }

    @Transactional
    public EmpresaNumeracion fijar(String empresaCode, Integer numero, String motivo, UsuarioPrincipal principal) {
        exigirGestor(principal);
        String razon = motivo == null ? "" : motivo.trim();
        if (razon.length() < 5) {
            throw ApiException.badRequest("Indica el motivo del cambio.");
        }
        if (numero == null || numero < 1 || numero > 999_999) {
            throw ApiException.badRequest("Escribe un número entre 1 y 999999.");
        }
        // Bloquea la empresa: ningun envio toma numero mientras se fija (NumeracionRequerimiento.asignar).
        List<Map<String, Object>> filas = jdbc.queryForList("""
                select company_id, request_number_start, request_number_cut_at
                  from empresa where code = ? for update""", empresaCode);
        if (filas.isEmpty()) {
            throw ApiException.notFound("Empresa no encontrada.");
        }
        UUID companyId = (UUID) filas.get(0).get("company_id");
        int inicioAntes = ((Number) filas.get(0).get("request_number_start")).intValue();
        boolean corte = filas.get(0).get("request_number_cut_at") == null;
        Integer ultimo = jdbc.queryForObject(
                "select max(request_number) from requerimiento where company_id = ?", Integer.class, companyId);

        int renumerados = 0;
        if (corte) {
            renumerados = renumerar(companyId, empresaCode, numero);
        } else if (ultimo != null && numero <= ultimo) {
            throw ApiException.badRequest("El número " + NumeracionRequerimiento.codigo(ultimo, empresaCode)
                    + " ya se usó: el próximo debe ser mayor.");
        }
        jdbc.update("""
                update empresa set request_number_start = ?,
                       request_number_cut_at = coalesce(request_number_cut_at, now())
                 where company_id = ?""", numero, companyId);

        Map<String, Object> antes = new LinkedHashMap<>();
        antes.put("inicio", inicioAntes);
        antes.put("ultimo", ultimo);
        Map<String, Object> despues = new LinkedHashMap<>();
        despues.put("inicio", numero);
        despues.put("corte", corte);
        despues.put("renumerados", renumerados);
        despues.put("motivo", razon);
        auditoria.registrar("empresa", companyId, corte ? "CORTE_NUMERACION_REQ" : "SALTO_NUMERACION_REQ",
                antes, despues, principal.userId());
        return estado(principal).stream().filter(e -> e.empresa().equals(empresaCode)).findFirst().orElseThrow();
    }

    /**
     * Corte: renumera lo ya enviado desde {@code inicio}, en el orden en que se numero
     * (el de envio). Primero se aparta todo del rango para no chocar con el indice unico.
     */
    private int renumerar(UUID companyId, String empresaCode, int inicio) {
        jdbc.update("""
                update requerimiento set request_number = request_number + ?
                 where company_id = ? and request_number is not null""", DESPLAZAMIENTO, companyId);
        int n = jdbc.update("""
                with numerados as (
                  select request_id, ? - 1 + row_number() over (order by request_number) as numero
                    from requerimiento where company_id = ? and request_number is not null)
                update requerimiento r
                   set request_number = n.numero,
                       request_code = 'REQ-' || lpad(n.numero::text, greatest(4, length(n.numero::text)), '0') || '-' || ?
                  from numerados n
                 where n.request_id = r.request_id""",
                inicio, companyId, NumeracionRequerimiento.nombreCorto(empresaCode));
        // El repositorio vuelve a archivar sus PDF con el codigo nuevo (los anteriores quedan en el bucket).
        jdbc.update("""
                delete from repositorio_documento
                 where doc_type = 'REQUERIMIENTO' and company_id = ?""", companyId);
        return n;
    }

    private static void exigirGestor(UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("Solo Logística configura la numeración de requerimientos.");
        }
    }
}
