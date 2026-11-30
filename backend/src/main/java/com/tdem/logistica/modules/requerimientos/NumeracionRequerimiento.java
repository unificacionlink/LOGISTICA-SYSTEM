package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.entity.Requerimiento;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * DEC-L105: numero correlativo del requerimiento por empresa (REQ-0730-TDEM),
 * continuando la numeracion del sistema anterior ({@code empresa.request_number_start}).
 * Se asigna al primer envio a aprobacion: un borrador lleva un codigo provisional
 * (BOR-TDEM-XXXXXX) y no consume numero, asi la secuencia no tiene huecos.
 */
@Component
public class NumeracionRequerimiento {

    private final JdbcTemplate jdbc;

    public NumeracionRequerimiento(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** "TDEMSRL" -> "TDEM", "GOYDELSAC" -> "GOYDEL": como lo nombran los formatos. */
    public static String nombreCorto(String empresaCode) {
        return empresaCode.replaceFirst("(SRL|SAC|SA)$", "");
    }

    public static String codigo(int numero, String empresaCode) {
        return String.format("REQ-%04d-%s", numero, nombreCorto(empresaCode));
    }

    /** Codigo de un borrador (tambien los que genera un presupuesto). */
    public static String provisional(String empresaCode) {
        String sufijo = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        return "BOR-" + nombreCorto(empresaCode) + "-" + sufijo;
    }

    /**
     * Le da su numero al REQ si aun no lo tiene. Bloquea la fila de la empresa
     * hasta el fin de la transaccion: dos envios a la vez no toman el mismo numero.
     */
    public void asignar(Requerimiento r) {
        if (r.getRequestNumber() != null) {
            return;
        }
        UUID empresa = r.getEmpresa().getCompanyId();
        Integer inicio = jdbc.queryForObject(
                "select request_number_start from empresa where company_id = ? for update", Integer.class, empresa);
        Integer ultimo = jdbc.queryForObject(
                "select coalesce(max(request_number), 0) from requerimiento where company_id = ?", Integer.class, empresa);
        int numero = Math.max(inicio == null ? 1 : inicio, (ultimo == null ? 0 : ultimo) + 1);
        r.setRequestNumber(numero);
        r.setRequestCode(codigo(numero, r.getEmpresa().getCode()));
    }

    /**
     * Valor unitario del F-LOG-02: el precio de venta interno vigente de la empresa
     * del REQ (sin IGV), congelado en cada envio. Sin precio queda vacio.
     */
    public void congelarValores(UUID requestId, UUID companyId) {
        jdbc.update("""
                update requerimiento_item i
                   set unit_value_snapshot = (select p.sale_price from precio_venta_producto p
                                               where p.company_id = ? and p.product_id = i.product_id and p.active)
                 where i.request_id = ?""", companyId, requestId);
    }
}
