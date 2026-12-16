package com.tdem.logistica.modules.compras;

import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.entity.OrdenAbastecimiento;
import com.tdem.logistica.security.UsuarioPrincipal;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Quien aprueba una OC segun su monto (DEC-L118, PD-04): el total con IGV en soles
 * (una OC en otra moneda se convierte con su tipo de cambio).
 * <ul>
 *   <li>Hasta S/ 3,000: Logistica (tambien quien la emitio; la directa sale aprobada).</li>
 *   <li>Hasta S/ 5,000: PyC.</li>
 *   <li>Mas de S/ 5,000, o en otra moneda sin tipo de cambio: Gerencia.</li>
 * </ul>
 * Gerencia decide tambien los tramos menores y ADMIN todo (DEC-L100). El nivel se
 * calcula al leer: si Logistica cambia el IGV o el tipo de cambio, cambia quien aprueba.
 */
public final class AprobacionPorMonto {

    public static final BigDecimal TOPE_LOGISTICA = new BigDecimal("3000.00");
    public static final BigDecimal TOPE_PYC = new BigDecimal("5000.00");

    public static final String LOGISTICA = "LOGISTICA";
    public static final String PYC = "PYC";
    public static final String GERENCIA = "GERENCIA";

    private static final String SOLES = "PEN";

    private AprobacionPorMonto() {
    }

    /** Total con IGV en soles; null si la OC esta en otra moneda y no tiene tipo de cambio. */
    public static BigDecimal totalEnSoles(OrdenAbastecimiento o) {
        return totalEnSoles(o.getTotal(), o.getMoneda().getCurrencyCode(), o.getExchangeRate());
    }

    /** Lo mismo desde las columnas (recordatorio de las 8:00, que lee por SQL). */
    public static BigDecimal totalEnSoles(BigDecimal total, String moneda, BigDecimal tipoCambio) {
        BigDecimal t = total != null ? total : BigDecimal.ZERO;
        if (SOLES.equals(moneda)) {
            return t;
        }
        return tipoCambio == null || tipoCambio.signum() <= 0 ? null
                : t.multiply(tipoCambio).setScale(2, RoundingMode.HALF_UP);
    }

    /** LOGISTICA, PYC o GERENCIA. */
    public static String nivel(OrdenAbastecimiento o) {
        return nivel(totalEnSoles(o));
    }

    /** El tramo de un total en soles (null = sin tipo de cambio: Gerencia). */
    public static String nivel(BigDecimal soles) {
        if (soles == null || soles.compareTo(TOPE_PYC) > 0) {
            return GERENCIA;
        }
        return soles.compareTo(TOPE_LOGISTICA) > 0 ? PYC : LOGISTICA;
    }

    /** Si este usuario puede aprobar o rechazar la OC por su monto. */
    public static boolean puedeDecidir(UsuarioPrincipal p, OrdenAbastecimiento o) {
        if (p.tieneAlgunRol(Roles.ADMIN)) {
            return true;
        }
        boolean laEmitio = o.getCreatedBy().getUserId().equals(p.userId());
        return switch (nivel(o)) {
            case LOGISTICA -> p.tieneAlgunRol(Roles.LOGISTICA, Roles.GERENCIA);
            case PYC -> !laEmitio && p.tieneAlgunRol(Roles.PYC, Roles.GERENCIA);
            default -> !laEmitio && p.tieneAlgunRol(Roles.GERENCIA);
        };
    }

    /** Mensaje para quien no puede decidirla. */
    public static String quienAprueba(OrdenAbastecimiento o) {
        return switch (nivel(o)) {
            case LOGISTICA -> "Esta orden la aprueba Logística.";
            case PYC -> "Esta orden (más de S/ 3,000) la aprueba PyC o Gerencia.";
            default -> totalEnSoles(o) == null
                    ? "Esta orden en moneda extranjera no tiene tipo de cambio: la aprueba Gerencia."
                    : "Esta orden (más de S/ 5,000) la aprueba Gerencia.";
        };
    }
}
