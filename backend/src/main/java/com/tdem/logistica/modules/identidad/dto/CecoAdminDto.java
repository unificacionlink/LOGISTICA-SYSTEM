package com.tdem.logistica.modules.identidad.dto;

import java.util.UUID;

/**
 * {@code aprobadorId}: aprobador asignado del CECO (DEC-L030), o null.
 * {@code direccion}: direccion de entrega del CECO (su punto de entrega tipo CECO, DEC-L112), o null.
 * {@code cerrado}: lo cerro un ADMIN (DEC-L134); inactivo sin cerrar = RR.HH. ya no lo envia.
 */
public record CecoAdminDto(UUID id, String empresaCode, String code, String nombre, boolean activo, UUID aprobadorId,
                           /* DEC-L087 */ UUID suplenteId, String direccion, boolean cerrado) {
}
