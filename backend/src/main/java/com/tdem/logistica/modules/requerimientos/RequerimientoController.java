package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.modules.requerimientos.dto.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/requerimientos")
public class RequerimientoController {

    private static final DateTimeFormatter DD_MM_YYYY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final RequerimientoService service;
    private final BandejaService bandeja;
    private final ResumenSolicitanteService resumen;
    private final DevolucionRequerimientoService devolucion;
    private final CorteNumeracionService numeracion;
    private final RetiroRequerimientoService retiro;

    public RequerimientoController(RequerimientoService service, BandejaService bandeja,
                                   ResumenSolicitanteService resumen, DevolucionRequerimientoService devolucion,
                                   CorteNumeracionService numeracion, RetiroRequerimientoService retiro) {
        this.retiro = retiro;
        this.devolucion = devolucion;
        this.numeracion = numeracion;
        this.service = service;
        this.bandeja = bandeja;
        this.resumen = resumen;
    }

    @GetMapping
    public ApiResponse<List<RequerimientoDto>> listar(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.listar(principal));
    }

    /** Bandeja operativa (DEC-L048): vistas, conteos, busqueda y pagina calculados en el servidor. */
    /** Tablero Kanban de Logistica (DEC-L067). */
    @GetMapping("/tablero")
    public ApiResponse<TableroDto> tablero(@RequestParam(required = false) String empresa,
                                           @RequestParam(required = false) String q,
                                           @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(bandeja.tablero(empresa, q, principal));
    }

    /** "Mis requerimientos" del Inicio (DEC-L076): siempre los de quien consulta. */
    @GetMapping("/mi-resumen")
    public ApiResponse<ResumenSolicitanteDto> miResumen(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(resumen.resumen(principal));
    }

    @GetMapping("/bandeja")
    public ApiResponse<BandejaDto> bandeja(
            @RequestParam(required = false) String vista,
            @RequestParam(required = false) String empresa,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String orden,
            @RequestParam(defaultValue = "0") int pagina,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(bandeja.bandeja(vista, empresa, q, orden, pagina, principal));
    }

    /** Avance por producto: listo, en compra, recibido, despachado y entregado (DEC-L048). */
    @GetMapping("/{id}/avance")
    public ApiResponse<AvanceRequerimientoDto> avance(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(bandeja.avance(id, principal));
    }

    /** Tiempo de atencion por prioridad (DEC-L068). */
    @GetMapping("/sla")
    public ApiResponse<SlaDto> sla() {
        return ApiResponse.ok(service.sla());
    }

    @GetMapping("/catalogo")
    public ApiResponse<CatalogoFormularioDto> catalogo(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.obtenerDatosFormulario(principal));
    }

    @GetMapping("/stock-disponible")
    public ApiResponse<java.util.Map<UUID, java.math.BigDecimal>> stockDisponible(
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.stockDisponible(principal));
    }

    @GetMapping("/{id}")
    public ApiResponse<RequerimientoDetalleDto> obtener(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.obtener(id, principal));
    }

    @PostMapping
    public ApiResponse<RequerimientoDto> crear(
            @Valid @RequestBody CrearRequerimientoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RequerimientoDto creado = service.crear(request, principal);
        return ApiResponse.ok(creado, "Requerimiento " + creado.code() + " creado en BORRADOR.");
    }

    @PutMapping("/{id}")
    public ApiResponse<RequerimientoDto> actualizar(
            @PathVariable UUID id,
            @Valid @RequestBody CrearRequerimientoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RequerimientoDto actualizado = service.actualizar(id, request, principal);
        return ApiResponse.ok(actualizado, "Requerimiento " + actualizado.code() + " actualizado.");
    }

    /** Justificacion de la excepcion presupuestal (DEC-L038); opcional. */
    public record EnviarRequest(@Size(max = 1000) String justificacionPresupuestal) {
    }

    public record DevolverRequest(@jakarta.validation.constraints.NotBlank(message = "Indica el motivo.")
                                  @jakarta.validation.constraints.Size(max = 500) String motivo) {
    }

    public record FijarNumeracionRequest(
            @jakarta.validation.constraints.NotNull(message = "Indica el número.")
            @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(999999) Integer numero,
            @jakarta.validation.constraints.NotBlank(message = "Indica el motivo.") @Size(max = 500) String motivo) {
    }

    /** DEC-L109: numeracion de requerimientos por empresa (corte con el sistema anterior). */
    @GetMapping("/numeracion")
    public ApiResponse<List<CorteNumeracionService.EmpresaNumeracion>> numeracion(
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(numeracion.estado(principal));
    }

    @PutMapping("/numeracion/{empresa}")
    public ApiResponse<CorteNumeracionService.EmpresaNumeracion> fijarNumeracion(
            @PathVariable String empresa, @Valid @RequestBody FijarNumeracionRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(numeracion.fijar(empresa, request.numero(), request.motivo(), principal),
                "Numeración actualizada.");
    }

    /** DEC-L106: Logistica devuelve un REQ aprobado para corregirlo; vuelve a aprobacion al reenviarlo. */
    @PostMapping("/{id}/devolver")
    public ApiResponse<com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto> devolver(
            @PathVariable UUID id, @jakarta.validation.Valid @RequestBody DevolverRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(devolucion.devolver(id, request.motivo(), principal), "Requerimiento devuelto para corregir.");
    }

    /** DEC-L135: el solicitante lo retira de la aprobacion para corregirlo. */
    @PostMapping("/{id}/retirar")
    public ApiResponse<RequerimientoDetalleDto> retirar(@PathVariable UUID id,
                                                        @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(retiro.retirar(id, principal), "Requerimiento retirado: corrígelo y reenvíalo.");
    }

    @PostMapping("/{id}/enviar")
    public ApiResponse<RequerimientoDto> enviar(
            @PathVariable UUID id, @Valid @RequestBody(required = false) EnviarRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RequerimientoDto enviado = service.enviar(id, request == null ? null : request.justificacionPresupuestal(),
                principal);
        return ApiResponse.ok(enviado, "Requerimiento " + enviado.code() + " enviado a aprobacion.");
    }

    @PutMapping("/{id}/programacion")
    public ApiResponse<RequerimientoDto> programarEntrega(
            @PathVariable UUID id,
            @Valid @RequestBody ProgramarEntregaRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RequerimientoDto r = service.programarEntrega(id, request.fecha(), principal);
        return ApiResponse.ok(r, "Entrega programada para el " + r.scheduledDeliveryDate().format(DD_MM_YYYY) + ".");
    }

    @PostMapping(value = "/productos/{productId}/imagen", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<String> subirImagenProducto(
            @PathVariable UUID productId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        String url = service.subirImagenProducto(productId, file, principal);
        return ApiResponse.ok(url, "Imagen del producto actualizada.");
    }
}
