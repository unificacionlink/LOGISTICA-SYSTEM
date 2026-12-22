package com.tdem.logistica.modules.compras;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.common.MotivoRequest;
import com.tdem.logistica.modules.compras.dto.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/compras")
public class ComprasController {

    private final ComprasService service;
    private final AbastecimientoService abastecimiento;
    private final ComparativoService comparativo;
    private final EnlaceCotizacionService enlaces;
    private final OrdenCompraService ordenes;
    private final OrdenDirectaService directas;
    private final PuntosEntregaService puntos;
    private final DocumentosOrdenService documentosOrden;

    public ComprasController(ComprasService service, AbastecimientoService abastecimiento,
                             ComparativoService comparativo, EnlaceCotizacionService enlaces,
                             OrdenCompraService ordenes, OrdenDirectaService directas,
                             PuntosEntregaService puntos, DocumentosOrdenService documentosOrden) {
        this.puntos = puntos;
        this.documentosOrden = documentosOrden;
        this.ordenes = ordenes;
        this.directas = directas;
        this.service = service;
        this.abastecimiento = abastecimiento;
        this.comparativo = comparativo;
        this.enlaces = enlaces;
    }

    // ---------------------------------------------------------------- Lugares de entrega (DEC-L089)

    @GetMapping("/puntos-entrega")
    public ApiResponse<List<PuntoEntregaDto>> puntosEntrega(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(puntos.listar(principal));
    }

    @PostMapping("/puntos-entrega")
    public ApiResponse<PuntoEntregaDto> crearPuntoEntrega(@Valid @RequestBody CrearPuntoEntregaRequest request,
                                                         @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(puntos.crear(request, principal), "Dirección agregada.");
    }

    /** DEC-L089: pagos, guias, recepciones y notas de inventario relacionados con la OC. */
    @GetMapping("/ordenes/{id}/documentos")
    public ApiResponse<List<DocumentoOrdenDto>> documentosOrden(@PathVariable UUID id,
                                                                @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(documentosOrden.listar(id, principal));
    }

    // ---------------------------------------------------------------- Enlace del proveedor (DEC-L052)

    @GetMapping("/rfq/{id}/enlace")
    public ApiResponse<EnlaceCotizacionDto> enlace(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(enlaces.vigente(id, principal));
    }

    @PostMapping("/rfq/{id}/enlace")
    public ApiResponse<EnlaceCotizacionDto> generarEnlace(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(enlaces.generar(id, principal), "Enlace generado.");
    }

    @DeleteMapping("/rfq/{id}/enlace")
    public ApiResponse<Void> anularEnlace(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        enlaces.anular(id, principal);
        return ApiResponse.ok(null, "Enlace anulado.");
    }

    // ---------------------------------------------------------------- Comparativo (DEC-L047)

    @GetMapping("/comparativo")
    public ApiResponse<ComparativoDto> comparativo(
            @RequestParam("ids") List<UUID> ids, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(comparativo.obtener(ids, principal));
    }

    @PostMapping(value = "/comparativo/ocr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<OcrComparativoDto> leerCotizacion(
            @RequestParam("ids") List<UUID> ids,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "supplierId", required = false) UUID supplierId,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        OcrComparativoDto ocr = comparativo.leer(ids, file, supplierId, principal);
        return ApiResponse.ok(ocr, ocr.precios().isEmpty()
                ? "No se reconocieron precios: ingresalos a mano."
                : ocr.precios().size() + " precio(s) leido(s): revisalos antes de guardar.");
    }

    @PostMapping("/comparativo/cotizaciones")
    public ApiResponse<ComparativoDto> registrarEnComparativo(
            @Valid @RequestBody RegistrarComparativoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(comparativo.registrar(request, principal), "Cotizacion guardada.");
    }

    @PostMapping("/comparativo/adjudicar")
    public ApiResponse<ComparativoDto> adjudicarComparativo(
            @Valid @RequestBody AdjudicarComparativoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(comparativo.adjudicar(request, principal), "Productos adjudicados.");
    }

    // ---------------------------------------------------------------- Lote 16 (DEC-L039)

    @GetMapping("/necesidades")
    public ApiResponse<List<NecesidadDto>> necesidades(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.listarNecesidades(principal));
    }

    @PostMapping("/necesidades/{id}/ruta")
    public ApiResponse<NecesidadDto> decidirRuta(
            @PathVariable UUID id,
            @Valid @RequestBody DecidirRutaRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        NecesidadDto n = abastecimiento.decidirRuta(id, request.ruta(), principal);
        String mensaje = "STOCK".equalsIgnoreCase(request.ruta().trim())
                ? (n.qty().signum() > 0
                    ? "Reservado del almacen; faltan " + n.qty().stripTrailingZeros().toPlainString() + " por decidir."
                    : "Reservado del almacen: listo para despachar.")
                : "COMPRA".equals(n.status())
                    ? "Agregado al consolidado " + n.consolidationCode() + "."
                    : "Caja chica del proyecto autorizada: se aviso al solicitante.";
        return ApiResponse.ok(n, mensaje);
    }

    public record DividirNecesidadRequest(@jakarta.validation.constraints.NotNull(message = "Indica cuantas unidades separar.")
                                          java.math.BigDecimal cantidad) {
    }

    /** DEC-L054: separa unidades de una necesidad para darle otra ruta. */
    @PostMapping("/necesidades/{id}/dividir")
    public ApiResponse<List<NecesidadDto>> dividirNecesidad(
            @PathVariable UUID id,
            @Valid @RequestBody DividirNecesidadRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        List<NecesidadDto> partes = abastecimiento.dividir(id, request.cantidad(), principal);
        return ApiResponse.ok(partes, "Necesidad dividida: elige la ruta de cada parte.");
    }

    @GetMapping("/consolidados")
    public ApiResponse<List<ConsolidadoDto>> consolidados(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.listarConsolidados(principal));
    }

    @GetMapping("/consolidados/{id}")
    public ApiResponse<ConsolidadoDetalleDto> consolidado(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.obtenerConsolidado(id, principal));
    }

    /** A quienes se les puede pedir cotizacion de los consolidados elegidos (DEC-L082). */
    @PostMapping("/consolidados/candidatos")
    public ApiResponse<List<CandidatoRfqDto>> candidatosRfq(
            @Valid @RequestBody CandidatosRfqRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.candidatos(request.consolidationIds(), principal));
    }

    /** DEC-L129: stock y reposicion sugerida de los consolidados elegidos. */
    @PostMapping("/consolidados/reposicion")
    public ApiResponse<List<ReposicionDto>> reposicion(
            @Valid @RequestBody CandidatosRfqRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.reposicion(request.consolidationIds(), principal));
    }

    @PostMapping("/consolidados/solicitudes")
    public ApiResponse<List<RfqDto>> prepararSolicitudes(
            @Valid @RequestBody PrepararSolicitudesRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        List<RfqDto> rfqs = abastecimiento.prepararSolicitudes(request.consolidationIds(), request.supplierIds(),
                request.reposicion(), principal);
        return ApiResponse.ok(rfqs, rfqs.size() == 1 ? "1 solicitud de cotizacion preparada."
                : rfqs.size() + " solicitudes de cotizacion preparadas.");
    }

    @PostMapping("/consolidados/{id}/adjudicar")
    public ApiResponse<ConsolidadoDetalleDto> adjudicar(
            @PathVariable UUID id,
            @Valid @RequestBody AdjudicarRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.adjudicar(id, request.quotationItemId(), principal), "Producto adjudicado.");
    }

    @PostMapping("/consolidados/{id}/anular")
    public ApiResponse<ConsolidadoDetalleDto> anularConsolidado(
            @PathVariable UUID id,
            @RequestBody(required = false) MotivoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.anularConsolidado(id, request != null ? request.motivo() : null, principal),
                "Consolidado anulado: sus faltantes vuelven a decidir ruta.");
    }

    @GetMapping("/por-emitir")
    public ApiResponse<List<PorEmitirDto>> porEmitir(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.listarPorEmitir(principal));
    }

    @PostMapping("/cotizaciones/{id}/emitir-oc")
    public ApiResponse<OrdenDto> emitirOrden(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        OrdenDto orden = abastecimiento.emitirOrden(id, principal);
        return ApiResponse.ok(orden, "Orden de compra " + orden.orderCode() + " emitida: queda por aprobar.");
    }

    @PostMapping("/rfq/{id}/enviar")
    public ApiResponse<RfqDto> confirmarEnvio(
            @PathVariable UUID id,
            @Valid @RequestBody ConfirmarEnvioRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RfqDto rfq = abastecimiento.confirmarEnvio(id, request.canal(), principal);
        return ApiResponse.ok(rfq, "Envio de " + rfq.rfqCode() + " confirmado.");
    }

    @GetMapping("/proveedores-producto")
    public ApiResponse<List<ProveedorProductoDto>> cobertura(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.listarCobertura(principal));
    }

    @PutMapping("/productos/{productId}/proveedores")
    public ApiResponse<List<ProveedorProductoDto>> reemplazarCobertura(
            @PathVariable UUID productId,
            @RequestBody ProveedoresProductoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(abastecimiento.reemplazarCobertura(productId, request.supplierIds(), principal),
                "Proveedores del producto actualizados.");
    }

    // ---------------------------------------------------------------- RFQ, cotizaciones y OC

    @GetMapping("/rfqs-abiertas")
    public ApiResponse<List<RfqDto>> rfqsAbiertas(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.listarRfqsAbiertas(principal));
    }

    @GetMapping("/requerimientos/{id}")
    public ApiResponse<ComprasDetalleDto> detalleCompra(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.obtenerDetalleCompra(id, principal));
    }

    @GetMapping("/rfq/{id}")
    public ApiResponse<RfqDetalleDto> obtenerRfq(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.obtenerRfq(id, principal));
    }

    @PostMapping("/rfq/{id}/cerrar")
    public ApiResponse<RfqDto> cerrarRfq(
            @PathVariable UUID id,
            @RequestBody(required = false) MotivoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        RfqDto rfq = service.cerrarRfq(id, request != null ? request.motivo() : null, principal);
        return ApiResponse.ok(rfq, "RFQ " + rfq.rfqCode() + " cerrada.");
    }

    @PostMapping(value = "/documentos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<DocumentoDto> subirDocumento(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "tipo", defaultValue = "COTIZACION") String tipo,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.subirDocumento(file, tipo, principal), "Documento adjuntado.");
    }

    @PostMapping(value = "/rfq/{id}/cotizaciones/ocr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<OcrCotizacionDto> extraerOcr(
            @PathVariable UUID id,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.extraerOcr(id, file, principal), "Datos extraidos, revisalos antes de guardar.");
    }

    @PostMapping("/rfq/{id}/cotizaciones")
    public ApiResponse<CotizacionDto> registrarCotizacion(
            @PathVariable UUID id,
            @Valid @RequestBody RegistrarCotizacionRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        CotizacionDto cotizacion = service.registrarCotizacion(id, request, principal);
        return ApiResponse.ok(cotizacion, "Cotizacion registrada.");
    }

    @PostMapping("/cotizaciones/{id}/descartar")
    public ApiResponse<CotizacionDto> descartarCotizacion(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.descartarCotizacion(id, principal), "Cotizacion descartada.");
    }

    @GetMapping("/ordenes")
    public ApiResponse<List<OrdenDto>> ordenes(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.listarOrdenes(principal));
    }

    // ---------------------------------------------------------------- Aprobacion, pago y liberacion (DEC-L061)

    @GetMapping("/ordenes/por-aprobar")
    public ApiResponse<List<OrdenDto>> ordenesPorAprobar(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(ordenes.listarPorAprobar(principal));
    }

    @PostMapping("/ordenes/{id}/decision")
    public ApiResponse<OrdenDto> decidirOrden(
            @PathVariable UUID id,
            @Valid @RequestBody DecidirOrdenRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        OrdenDto orden = ordenes.decidir(id, request, principal);
        return ApiResponse.ok(orden, "ANULADA".equals(orden.status())
                ? "Orden de compra " + orden.orderCode() + " rechazada."
                : "Orden de compra " + orden.orderCode() + " aprobada.");
    }

    @PostMapping("/ordenes/directa")
    public ApiResponse<OrdenDto> crearOrdenDirecta(
            @Valid @RequestBody CrearOrdenDirectaRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        OrdenDto orden = directas.crear(request, principal);
        return ApiResponse.ok(orden, "Orden de compra " + orden.orderCode() + " emitida.");
    }

    @PutMapping("/ordenes/{id}/condiciones")
    public ApiResponse<OrdenDto> editarCondicionesOrden(
            @PathVariable UUID id,
            @Valid @RequestBody CondicionesOrdenRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(ordenes.editarCondiciones(id, request, principal), "Condiciones de la orden guardadas.");
    }

    @PostMapping("/ordenes/{id}/pago")
    public ApiResponse<OrdenDto> registrarPago(
            @PathVariable UUID id,
            @Valid @RequestBody RegistrarPagoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(ordenes.registrarPago(id, request, principal), "Pago registrado.");
    }

    @PostMapping("/ordenes/{id}/liberar")
    public ApiResponse<OrdenDto> liberarOrden(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) LiberarOrdenRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        OrdenDto orden = ordenes.liberar(id, request, principal);
        return ApiResponse.ok(orden, "Orden de compra " + orden.orderCode() + " liberada para recepción.");
    }

    @GetMapping("/ordenes/{id}")
    public ApiResponse<OrdenDetalleDto> obtenerOrden(
            @PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.obtenerOrden(id, principal));
    }

    @PostMapping("/ordenes/{id}/anular")
    public ApiResponse<OrdenDto> anularOrden(
            @PathVariable UUID id,
            @RequestBody(required = false) MotivoRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal) {
        OrdenDto orden = service.anularOrden(id, request != null ? request.motivo() : null, principal);
        return ApiResponse.ok(orden, "Orden de compra " + orden.orderCode() + " anulada.");
    }

    @GetMapping("/monedas")
    public ApiResponse<List<MonedaDto>> monedas(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.listarMonedas(principal));
    }
}
