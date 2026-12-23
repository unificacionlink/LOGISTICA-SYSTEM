package com.tdem.logistica.common;

import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.security.UsuarioPrincipal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Objects;

/**
 * Quien ve precios y que total puede ver el resto (DEC-L132). Un total exacto, uno que se
 * recalcula al cambiar cantidades o uno de pocos productos permite despejar un precio: por eso
 * SOLICITANTE y APROBADOR solo reciben el total redondeado de un documento ya enviado, con
 * varios productos y sin uno que pese mas de la mitad. Si no se cumple, no hay total (null).
 */
public final class PreciosReservados {

    static final int MINIMO_PRODUCTOS = 5;
    private static final BigDecimal PASO = new BigDecimal("100");

    private PreciosReservados() {
    }

    public static boolean ve(UsuarioPrincipal p) {
        return p.tieneAlgunRol(Roles.PYC, Roles.GERENCIA, Roles.LOGISTICA, Roles.ADMIN);
    }

    /** {@code importes}: uno por producto (null = sin precio). {@code enviado}: quien pide ya no puede editar las cantidades. */
    public static BigDecimal totalProtegido(Collection<BigDecimal> importes, boolean enviado) {
        var conValor = importes.stream().filter(Objects::nonNull).filter(i -> i.signum() > 0).toList();
        return totalProtegido(conValor.stream().reduce(BigDecimal.ZERO, BigDecimal::add), conValor.size(),
                conValor.stream().max(BigDecimal::compareTo).orElse(BigDecimal.ZERO), enviado);
    }

    /** Lo mismo con el total, cuantos productos suman y el importe mayor ya calculados (listados en SQL). */
    public static BigDecimal totalProtegido(BigDecimal total, int productos, BigDecimal mayor, boolean enviado) {
        if (!enviado || total == null || mayor == null || productos < MINIMO_PRODUCTOS
                || mayor.multiply(BigDecimal.TWO).compareTo(total) > 0) {
            return null;
        }
        return total.divide(PASO, 0, RoundingMode.CEILING).multiply(PASO);
    }
}
