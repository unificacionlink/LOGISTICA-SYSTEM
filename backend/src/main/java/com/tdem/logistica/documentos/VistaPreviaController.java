package com.tdem.logistica.documentos;

import com.tdem.logistica.modules.almacen.dto.CrearNotaRequest;
import com.tdem.logistica.modules.cajachica.dto.RegistrarCompraCajaChicaRequest;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest;
import com.tdem.logistica.modules.compras.dto.GuardarVerificacionRequest;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Vista previa de un formato con lo que hay en el formulario, sin guardarlo (DEC-L127). Cada
 * ruta es la de guardar + {@code /vista-previa}, con el mismo cuerpo (JSON; caja chica sin la
 * factura). POST porque lleva cuerpo, pero no cambia nada: {@code CambiosEnVivoFilter} no avisa.
 */
@RestController
public class VistaPreviaController {

    private final VistaPreviaService service;

    public VistaPreviaController(VistaPreviaService service) {
        this.service = service;
    }

    @PostMapping("/api/almacen/requerimientos/{id}/notas/vista-previa")
    public ResponseEntity<byte[]> notaInventario(@PathVariable UUID id, @Valid @RequestBody CrearNotaRequest request,
                                                 @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.notaInventario(id, request, principal));
    }

    @PostMapping("/api/compras/ordenes/directa/vista-previa")
    public ResponseEntity<byte[]> ordenDirecta(@Valid @RequestBody CrearOrdenDirectaRequest request,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.ordenDirecta(request, principal));
    }

    @PostMapping("/api/compras/cotizaciones/{id}/emitir-oc/vista-previa")
    public ResponseEntity<byte[]> ordenDeCotizacion(@PathVariable UUID id,
                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.ordenDeCotizacion(id, principal));
    }

    @PostMapping("/api/compras/ordenes/{id}/verificacion/vista-previa")
    public ResponseEntity<byte[]> verificacion(@PathVariable UUID id, @Valid @RequestBody GuardarVerificacionRequest request,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.verificacion(id, request, principal));
    }

    @PostMapping("/api/caja-chica/compras/vista-previa")
    public ResponseEntity<byte[]> cajaChica(@Valid @RequestBody RegistrarCompraCajaChicaRequest request,
                                            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.ordenCajaChica(null, request, principal));
    }

    @PostMapping("/api/caja-chica/compras/{id}/editar/vista-previa")
    public ResponseEntity<byte[]> cajaChicaEditada(@PathVariable UUID id,
                                                   @Valid @RequestBody RegistrarCompraCajaChicaRequest request,
                                                   @AuthenticationPrincipal UsuarioPrincipal principal) {
        return pdf(service.ordenCajaChica(id, request, principal));
    }

    private static ResponseEntity<byte[]> pdf(DocumentosService.Pdf pdf) {
        return Descargas.archivo(pdf.contenido(), pdf.nombre(), Descargas.PDF);
    }
}
