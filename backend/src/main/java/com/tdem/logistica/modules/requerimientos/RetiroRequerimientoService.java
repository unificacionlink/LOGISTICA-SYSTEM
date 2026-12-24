package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.EntidadAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoRequerimiento;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.entity.Aprobacion;
import com.tdem.logistica.entity.Requerimiento;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto;
import com.tdem.logistica.repository.AprobacionRepository;
import com.tdem.logistica.repository.RequerimientoRepository;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * DEC-L135: el solicitante retira su requerimiento de la aprobacion para corregirlo,
 * mientras nadie lo haya decidido. Sale de la bandeja del aprobador, queda OBSERVADO
 * (editable) y al reenviarlo conserva su numero y crea otra aprobacion PENDIENTE.
 */
@Service
public class RetiroRequerimientoService {

    /** Marca de la aprobacion retirada: no la observo el aprobador (Tracking y detalle la distinguen). */
    public static final String COMENTARIO = "RETIRADO_POR_SOLICITANTE";

    private final RequerimientoRepository requerimientos;
    private final AprobacionRepository aprobaciones;
    private final RequerimientoService requerimientoService;
    private final Auditoria auditoria;

    public RetiroRequerimientoService(RequerimientoRepository requerimientos, AprobacionRepository aprobaciones,
                                      RequerimientoService requerimientoService, Auditoria auditoria) {
        this.requerimientos = requerimientos;
        this.aprobaciones = aprobaciones;
        this.requerimientoService = requerimientoService;
        this.auditoria = auditoria;
    }

    @Transactional
    public RequerimientoDetalleDto retirar(UUID id, UsuarioPrincipal principal) {
        // Antes de leerlo: el retiro y la decision del aprobador a la vez no se cruzan.
        requerimientos.bloquear(id);
        Requerimiento r = requerimientos.findById(id)
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));
        if (r.getRequester() == null || !r.getRequester().getUserId().equals(principal.userId())) {
            throw ApiException.forbidden("Solo quien lo pidió puede retirarlo para corregirlo.");
        }
        if (!EstadoRequerimiento.PENDIENTE_APROBACION.equals(r.getStatus())) {
            throw ApiException.badRequest("Ya no está pendiente de aprobación: actualiza la pantalla para ver su estado.");
        }
        for (Aprobacion a : aprobaciones.findPendientesPorEntidad(EntidadAprobacion.REQUERIMIENTO, id)) {
            a.setStatus(EstadoAprobacion.OBSERVADO);
            a.setDecidedBy(principal.userId());
            a.setDecidedAt(OffsetDateTime.now());
            a.setDecisionReason("Retirado por el solicitante para corregirlo");
            a.setComment(COMENTARIO);
            aprobaciones.save(a);
        }
        r.setStatus(EstadoRequerimiento.OBSERVADO);
        requerimientos.save(r);
        auditoria.registrar("REQUERIMIENTO", id, "RETIRAR",
                Map.of("estado", EstadoRequerimiento.PENDIENTE_APROBACION),
                Map.of("estado", EstadoRequerimiento.OBSERVADO), principal.userId());
        return requerimientoService.obtener(id, principal);
    }
}
