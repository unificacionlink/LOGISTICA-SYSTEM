package com.tdem.logistica.modules.notificaciones;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * OC que espera a PyC o a Gerencia por su monto (DEC-L119, sobre DEC-L118): correo,
 * campana y recordatorio de las 8:00, como el requerimiento por aprobar. Hasta
 * S/ 3,000 no se avisa: la confirma la propia Logistica.
 *
 * <p>Destinatarios: PyC para su tramo (si no hay ninguna cuenta PyC activa, Gerencia,
 * que tambien lo decide) y Gerencia para el suyo. Nunca quien hizo la accion.
 */
@Component
public class AvisosOrden {

    public static final String NIVEL_PYC = "PYC";
    public static final String NIVEL_GERENCIA = "GERENCIA";

    /** Lo que se cuenta de la OC; {@code totalSoles} null = en otra moneda sin tipo de cambio. */
    public record OrdenPorAprobar(UUID orderId, String codigo, String proveedor, String moneda, BigDecimal total,
                                  BigDecimal totalSoles, String emitidaPor, String nivel) {
    }

    private record Destinatario(UUID userId, String correo, String nombre) {
    }

    private final JdbcTemplate jdbc;
    private final AvisosCorreo correo;
    private final AvisosPlataforma plataforma;

    public AvisosOrden(JdbcTemplate jdbc, AvisosCorreo correo, AvisosPlataforma plataforma) {
        this.jdbc = jdbc;
        this.correo = correo;
        this.plataforma = plataforma;
    }

    /** La OC quedo esperando un tramo que no es de Logistica: correo y campana. */
    public void porAprobar(OrdenPorAprobar o, UUID actor) {
        if (!esperaAOtro(o.nivel())) {
            return;
        }
        for (Destinatario d : destinatarios(o.nivel())) {
            if (d.userId().equals(actor)) {
                continue;
            }
            correo.encolar("OC_POR_APROBAR", "ORDEN_COMPRA", o.orderId(), d.userId(), d.correo(),
                    "Orden de compra por aprobar: " + o.codigo(),
                    html(o, d.nombre(), parrafo(o)), "OC|" + o.orderId() + "|" + o.nivel() + "|" + d.userId());
            plataforma.avisarA(d.userId(), null, AvisosPlataforma.OC_POR_APROBAR,
                    "Orden de compra por aprobar: " + o.codigo(),
                    o.proveedor() + " · " + monto(o.moneda(), o.total()) + ". " + quienAprueba(o) + ".");
        }
    }

    /** Recordatorio diario (8:00); una vez por dia y persona. */
    public void recordatorio(UUID approvalId, OrdenPorAprobar o, LocalDate hoy) {
        if (!esperaAOtro(o.nivel())) {
            return;
        }
        for (Destinatario d : destinatarios(o.nivel())) {
            correo.encolar("RECORDATORIO_OC", "ORDEN_COMPRA", o.orderId(), d.userId(), d.correo(),
                    "Recordatorio: " + o.codigo() + " sigue por aprobar",
                    html(o, d.nombre(), "Esta orden de compra sigue pendiente de aprobación."),
                    "RECORDATORIO_OC|" + approvalId + "|" + d.userId() + "|" + hoy);
        }
    }

    private static boolean esperaAOtro(String nivel) {
        return NIVEL_PYC.equals(nivel) || NIVEL_GERENCIA.equals(nivel);
    }

    private List<Destinatario> destinatarios(String nivel) {
        List<Destinatario> pyc = NIVEL_PYC.equals(nivel) ? conRol("PYC") : List.of();
        return pyc.isEmpty() ? conRol("GERENCIA") : pyc;
    }

    private List<Destinatario> conRol(String rol) {
        return jdbc.query("""
                select distinct u.user_id, u.corporate_email, u.display_name
                  from usuario u
                  join usuario_rol ur on ur.user_id = u.user_id
                  join rol ro on ro.role_id = ur.role_id and ro.active
                 where u.active and u.password_hash is not null and ro.code = ?
                 order by u.display_name""",
                (rs, n) -> new Destinatario(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), rol);
    }

    private static String parrafo(OrdenPorAprobar o) {
        if (o.totalSoles() == null) {
            return "Una orden de compra en " + o.moneda() + " sin tipo de cambio espera la aprobación de Gerencia.";
        }
        return NIVEL_PYC.equals(o.nivel())
                ? "Una orden de compra de más de S/ 3,000 (hasta S/ 5,000) espera la aprobación de PyC."
                : "Una orden de compra de más de S/ 5,000 espera la aprobación de Gerencia.";
    }

    private static String quienAprueba(OrdenPorAprobar o) {
        return NIVEL_PYC.equals(o.nivel()) ? "La aprueba PyC" : "La aprueba Gerencia";
    }

    private String html(OrdenPorAprobar o, String nombre, String parrafo) {
        Map<String, String> datos = new LinkedHashMap<>();
        datos.put("Orden", o.codigo());
        datos.put("Proveedor", o.proveedor());
        datos.put("Total (con IGV)", monto(o.moneda(), o.total()));
        if (!"PEN".equals(o.moneda()) && o.totalSoles() != null) {
            datos.put("En soles", monto("PEN", o.totalSoles()));
        }
        datos.put("Emitida por", o.emitidaPor());
        return correo.plantilla("Orden de compra por aprobar", nombre, parrafo, datos, "/aprobaciones");
    }

    static String monto(String moneda, BigDecimal valor) {
        if (valor == null) {
            return "—";
        }
        DecimalFormat f = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return ("PEN".equals(moneda) ? "S/" : moneda) + " " + f.format(valor);
    }
}
