package com.tdem.logistica.modules.compras.dto;

import jakarta.validation.constraints.NotEmpty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code supplierIds}: a quienes pedir la cotizacion (DEC-L082). Sin ellos se
 * pide a todos los proveedores habilitados de cada producto, como antes.
 * {@code reposicion}: unidades para reponer stock por consolidado (DEC-L129);
 * el servicio exige enteros sin negativos.
 */
public record PrepararSolicitudesRequest(
        @NotEmpty(message = "Selecciona al menos un consolidado.") List<UUID> consolidationIds,
        List<UUID> supplierIds,
        Map<UUID, BigDecimal> reposicion) {
}
