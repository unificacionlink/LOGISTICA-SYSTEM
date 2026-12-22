package com.tdem.logistica.modules.maestro;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.modules.maestro.dto.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Maestro de productos y solicitudes de alta (Lote 8b, DEC-L025; RF-004). */
@RestController
@RequestMapping("/api/maestro")
public class MaestroController {

    private final MaestroService service;
    private final PrecioPlazoService preciosPlazos;
    private final FichaProductoService fichas;
    private final MargenVentaService margenes;

    public MaestroController(MaestroService service, PrecioPlazoService preciosPlazos, FichaProductoService fichas,
                             MargenVentaService margenes) {
        this.service = service;
        this.preciosPlazos = preciosPlazos;
        this.fichas = fichas;
        this.margenes = margenes;
    }

    // ---------------------------------------------------------------- margen de TDEM (DEC-L128)

    @GetMapping("/margenes")
    public ApiResponse<MargenesVentaDto> margenes(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(margenes.listar(principal));
    }

    @PutMapping("/productos/{id}/margen")
    public ApiResponse<MargenProductoDto> fijarMargen(@PathVariable UUID id, @Valid @RequestBody FijarMargenRequest request,
                                                     @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(margenes.fijar(id, request.porcentaje(), request.base(), principal), "Margen guardado.");
    }

    @DeleteMapping("/productos/{id}/margen")
    public ApiResponse<MargenProductoDto> quitarMargen(@PathVariable UUID id,
                                                      @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(margenes.quitar(id, principal), "Margen quitado: el precio se registra a mano.");
    }

    // ---------------------------------------------------------------- precios y plazos (DEC-L035)

    @GetMapping("/precios")
    public ApiResponse<PreciosVentaDto> precios(@RequestParam(required = false) UUID companyId,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(preciosPlazos.listarPrecios(companyId, principal));
    }

    @PutMapping("/productos/{id}/precio")
    public ApiResponse<PrecioVentaDto> registrarPrecio(@PathVariable UUID id, @Valid @RequestBody RegistrarPrecioRequest request,
                                                      @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(preciosPlazos.registrarPrecio(id, request.companyId(), request.precio(), principal),
                "Precio de venta registrado.");
    }

    @PutMapping("/productos/{id}/plazo")
    public ApiResponse<Integer> configurarPlazo(@PathVariable UUID id, @Valid @RequestBody PlazoAtencionRequest request,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        Integer dias = preciosPlazos.configurarPlazo(id, request.dias(), principal);
        return ApiResponse.ok(dias, dias == null ? "Plazo de atencion sin configurar." : "Plazo de atencion: " + dias + " dias.");
    }

    @GetMapping("/clasificacion")
    public ApiResponse<ClasificacionDto> clasificacion() {
        return ApiResponse.ok(service.clasificacion());
    }

    @PostMapping("/productos")
    public ApiResponse<ProductoCreadoDto> crearProducto(@Valid @RequestBody CrearProductoRequest request,
                                                       @AuthenticationPrincipal UsuarioPrincipal principal) {
        ProductoCreadoDto p = service.crearProducto(request, principal);
        return ApiResponse.ok(p, "Producto creado: " + p.skuBase() + ".");
    }

    /** Productos fuera del catalogo (inactivos o descontinuados), para reactivarlos (DEC-L124). */
    @GetMapping("/productos/inactivos")
    public ApiResponse<List<ProductoInactivoDto>> inactivos(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(fichas.inactivos(principal));
    }

    @GetMapping("/productos/{id}")
    public ApiResponse<FichaProductoDto> ficha(@PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(fichas.ficha(id, principal));
    }

    @PatchMapping("/productos/{id}")
    public ApiResponse<ProductoCreadoDto> editarProducto(@PathVariable UUID id, @Valid @RequestBody EditarProductoRequest request,
                                                        @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(fichas.editar(id, request, principal), "Producto actualizado.");
    }

    @PostMapping("/productos/{id}/variantes")
    public ApiResponse<ProductoCreadoDto> agregarVariante(@PathVariable UUID id, @RequestBody VarianteInput request,
                                                         @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.agregarVariante(id, request, principal), "Variante agregada.");
    }

    @GetMapping("/solicitudes")
    public ApiResponse<List<SolicitudProductoDto>> solicitudes(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.listarSolicitudes(principal));
    }

    @PostMapping("/solicitudes")
    public ApiResponse<SolicitudProductoDto> crearSolicitud(@Valid @RequestBody CrearSolicitudRequest request,
                                                           @AuthenticationPrincipal UsuarioPrincipal principal) {
        SolicitudProductoDto s = service.crearSolicitud(request, principal);
        return ApiResponse.ok(s, "Solicitud " + s.codigo() + " enviada a Logistica.");
    }

    @PostMapping("/solicitudes/{id}/aprobar")
    public ApiResponse<SolicitudProductoDto> aprobar(@PathVariable UUID id, @Valid @RequestBody AprobarSolicitudRequest request,
                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        SolicitudProductoDto s = service.aprobarSolicitud(id, request, principal);
        return ApiResponse.ok(s, "Producto creado: " + s.skuGenerado()
                + (s.requerimiento() != null ? ", agregado a " + s.requerimiento() : "") + ".");
    }

    @PostMapping("/solicitudes/{id}/rechazar")
    public ApiResponse<SolicitudProductoDto> rechazar(@PathVariable UUID id, @Valid @RequestBody RechazarSolicitudRequest request,
                                                     @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.rechazarSolicitud(id, request.motivo(), principal), "Solicitud rechazada.");
    }
}
