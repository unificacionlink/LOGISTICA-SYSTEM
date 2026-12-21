package com.tdem.logistica.documentos;

import com.tdem.logistica.documentos.DocumentosService.Pdf;
import com.tdem.logistica.modules.almacen.DespachoService;
import com.tdem.logistica.modules.almacen.dto.CrearNotaRequest;
import com.tdem.logistica.modules.cajachica.CompraCajaChicaService;
import com.tdem.logistica.modules.cajachica.dto.RegistrarCompraCajaChicaRequest;
import com.tdem.logistica.modules.compras.AbastecimientoService;
import com.tdem.logistica.modules.compras.OrdenDirectaService;
import com.tdem.logistica.modules.compras.VerificacionOcService;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest;
import com.tdem.logistica.modules.compras.dto.GuardarVerificacionRequest;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Vista previa de un formato antes de guardarlo (DEC-L127). Corre la misma operacion que al
 * guardar (validaciones, permisos, numeracion, precios) dentro de una transaccion marcada para
 * revertirse, arma el PDF con el mismo {@link DocumentosService} y la deshace: lo que se ve es
 * lo que saldria, y no queda nada guardado. Sin firmas y con la marca de agua.
 *
 * <p>Nada de lo que hacen estas operaciones escapa al rollback: no hay secuencias, los avisos
 * en vivo y las notificaciones salen despues del commit, los correos se encolan en la BD y la
 * factura de caja chica no se sube ({@code registrarParaVistaPrevia}).
 */
@Service
public class VistaPreviaService {

    private final DocumentosService documentos;
    private final DespachoService despacho;
    private final OrdenDirectaService directas;
    private final AbastecimientoService abastecimiento;
    private final VerificacionOcService verificaciones;
    private final CompraCajaChicaService cajaChica;
    private final EntityManager em;

    public VistaPreviaService(DocumentosService documentos, DespachoService despacho, OrdenDirectaService directas,
                              AbastecimientoService abastecimiento, VerificacionOcService verificaciones,
                              CompraCajaChicaService cajaChica, EntityManager em) {
        this.documentos = documentos;
        this.despacho = despacho;
        this.directas = directas;
        this.abastecimiento = abastecimiento;
        this.verificaciones = verificaciones;
        this.cajaChica = cajaChica;
        this.em = em;
    }

    /** F-LOG-10 de la Nota de Inventario que se va a emitir. */
    @Transactional
    public Pdf notaInventario(UUID requestId, CrearNotaRequest r, UsuarioPrincipal principal) {
        return generar(() -> {
            var nota = despacho.crearNotaInventario(requestId, r, principal);
            em.flush();
            return documentos.notaInventario(nota.nota().inventoryNoteId(), principal);
        });
    }

    /** F-LOG-09 de la orden de compra directa que se va a crear. */
    @Transactional
    public Pdf ordenDirecta(CrearOrdenDirectaRequest r, UsuarioPrincipal principal) {
        return generar(() -> {
            var orden = directas.crear(r, principal);
            em.flush();
            return documentos.orden(orden.orderId(), principal);
        });
    }

    /** F-LOG-09 de la orden que saldría de esta cotización. */
    @Transactional
    public Pdf ordenDeCotizacion(UUID quotationId, UsuarioPrincipal principal) {
        return generar(() -> {
            var orden = abastecimiento.emitirOrden(quotationId, principal);
            em.flush();
            return documentos.orden(orden.orderId(), principal);
        });
    }

    /** F-LOG-08 con lo que se está verificando. */
    @Transactional
    public Pdf verificacion(UUID orderId, GuardarVerificacionRequest r, UsuarioPrincipal principal) {
        return generar(() -> {
            verificaciones.guardar(orderId, r, principal);
            em.flush();
            return documentos.verificacionOc(orderId, principal);
        });
    }

    /** OC de sustento de una compra por caja chica: nueva o corregida (la factura no hace falta). */
    @Transactional
    public Pdf ordenCajaChica(UUID purchaseId, RegistrarCompraCajaChicaRequest r, UsuarioPrincipal principal) {
        return generar(() -> {
            var compra = purchaseId == null
                    ? cajaChica.registrarParaVistaPrevia(r, principal)
                    : cajaChica.editar(purchaseId, r, null, principal);
            em.flush();
            return documentos.ordenCajaChica(compra.id(), principal);
        });
    }

    /** Primero se marca el rollback: pase lo que pase, nada queda guardado. */
    private static Pdf generar(Supplier<Pdf> armar) {
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        Pdf pdf = VistaPrevia.durante(armar);
        return new Pdf("VISTA_PREVIA_" + pdf.nombre(), VistaPrevia.marcar(pdf.contenido()));
    }
}
