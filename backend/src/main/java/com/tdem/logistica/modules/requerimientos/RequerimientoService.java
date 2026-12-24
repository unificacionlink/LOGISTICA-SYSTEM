package com.tdem.logistica.modules.requerimientos;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.PreciosReservados;
import com.tdem.logistica.modules.presupuestos.dto.ControlPresupuestalDto;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.common.AppConstants.EntidadAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoAprobacion;
import com.tdem.logistica.common.AppConstants.EstadoRequerimiento;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.entity.*;
import com.tdem.logistica.modules.aprobaciones.AmbitoAprobacion;
import com.tdem.logistica.modules.presupuestos.ControlPresupuestalService;
import com.tdem.logistica.modules.presupuestos.PresupuestoService;
import com.tdem.logistica.modules.stock.StockService;
import com.tdem.logistica.modules.aprobaciones.dto.AprobacionPendienteDto;
import com.tdem.logistica.modules.requerimientos.dto.*;
import com.tdem.logistica.realtime.RealtimeNotifier;
import com.tdem.logistica.modules.notificaciones.AvisosCorreo;
import com.tdem.logistica.repository.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import com.tdem.logistica.storage.BorradoDiferido;
import com.tdem.logistica.storage.StorageClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Logica de negocio de Requerimientos. Reemplaza getSessionUser()+tieneAcceso()
 * (Next.js) y las RLS policies de Postgres (DEC-L008): toda la autorizacion
 * por rol/ownership se valida aqui, al inicio de cada metodo.
 */
@Service
@Transactional(readOnly = true)
public class RequerimientoService {

    private static final ZoneId ZONA = ZoneId.of("America/Lima");
    private static final Set<String> ESTADOS_PROGRAMABLES = Set.of(
            EstadoRequerimiento.VERIFICACION_STOCK, EstadoRequerimiento.EN_ATENCION, EstadoRequerimiento.ATENCION_PARCIAL);

    // Sin image/svg+xml a proposito: un SVG puede llevar <script> embebido y
    // ejecutarlo si la URL de Supabase Storage se abre directo en el navegador.
    private static final Map<String, String> EXTENSIONES_IMAGEN_PERMITIDAS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif");

    private final RequerimientoRepository requerimientoRepository;
    private final RequerimientoItemRepository requerimientoItemRepository;
    private final ProductoVarianteRepository productoVarianteRepository;
    private final ProductoRepository productoRepository;
    private final FamiliaProductoRepository familiaProductoRepository;
    private final ProductoImagenRepository productoImagenRepository;
    private final DocumentoRepository documentoRepository;
    private final CecoRepository cecoRepository;
    private final UsuarioRepository usuarioRepository;
    private final AprobacionRepository aprobacionRepository;
    private final RealtimeNotifier realtimeNotifier;
    private final StorageClient storageClient;
    private final Auditoria auditoria;
    private final AmbitoAprobacion ambitoAprobacion;
    private final ControlPresupuestalService controlPresupuestal;
    private final StockService stockService;
    private final AvisosCorreo avisosCorreo;
    private final NumeracionRequerimiento numeracion;
    private final SolicitudesAltaRequerimiento solicitudesAlta;
    private final PresupuestoService presupuestos;

    public RequerimientoService(
            RequerimientoRepository requerimientoRepository,
            RequerimientoItemRepository requerimientoItemRepository,
            ProductoVarianteRepository productoVarianteRepository,
            ProductoRepository productoRepository,
            FamiliaProductoRepository familiaProductoRepository,
            ProductoImagenRepository productoImagenRepository,
            DocumentoRepository documentoRepository,
            CecoRepository cecoRepository,
            UsuarioRepository usuarioRepository,
            AprobacionRepository aprobacionRepository,
            RealtimeNotifier realtimeNotifier,
            StorageClient storageClient,
            Auditoria auditoria,
            AmbitoAprobacion ambitoAprobacion,
            ControlPresupuestalService controlPresupuestal,
            StockService stockService,
            AvisosCorreo avisosCorreo,
            NumeracionRequerimiento numeracion,
            SolicitudesAltaRequerimiento solicitudesAlta,
            PresupuestoService presupuestos) {
        this.presupuestos = presupuestos;
        this.numeracion = numeracion;
        this.solicitudesAlta = solicitudesAlta;
        this.stockService = stockService;
        this.avisosCorreo = avisosCorreo;
        this.ambitoAprobacion = ambitoAprobacion;
        this.controlPresupuestal = controlPresupuestal;
        this.realtimeNotifier = realtimeNotifier;
        this.requerimientoRepository = requerimientoRepository;
        this.requerimientoItemRepository = requerimientoItemRepository;
        this.productoVarianteRepository = productoVarianteRepository;
        this.productoRepository = productoRepository;
        this.familiaProductoRepository = familiaProductoRepository;
        this.productoImagenRepository = productoImagenRepository;
        this.documentoRepository = documentoRepository;
        this.cecoRepository = cecoRepository;
        this.usuarioRepository = usuarioRepository;
        this.aprobacionRepository = aprobacionRepository;
        this.storageClient = storageClient;
        this.auditoria = auditoria;
    }

    private boolean esLogisticaOAdmin(UsuarioPrincipal p) {
        return p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN);
    }

    public List<RequerimientoDto> listar(UsuarioPrincipal principal) {
        boolean todos = esLogisticaOAdmin(principal);
        List<Requerimiento> filas = todos
                ? requerimientoRepository.findAllConDetalle()
                : requerimientoRepository.findByRequester(principal.userId());
        Map<String, Object[]> resumen = new HashMap<>();
        for (Object[] f : todos ? requerimientoItemRepository.resumenTodos()
                : requerimientoItemRepository.resumenDeSolicitante(principal.userId())) {
            resumen.put((String) f[0], f);
        }
        return filas.stream().map(r -> {
            Object[] f = resumen.get(r.getRequestId().toString());
            RequerimientoDto dto = RequerimientoMapper.toDto(r);
            return f == null ? dto.conResumen(0, null) : dto.conResumen(((Number) f[1]).intValue(), (String) f[2]);
        }).toList();
    }

    /**
     * Quien puede ver un REQ (detalle y Tracking): su dueno, LOGISTICA/ADMIN y,
     * ya enviado, el aprobador que le toca o le toco decidirlo (DEC-L030).
     */
    public void exigirAcceso(Requerimiento r, UsuarioPrincipal principal) {
        boolean esDueno = r.getRequester() != null && r.getRequester().getUserId().equals(principal.userId());
        if (!esDueno && !esLogisticaOAdmin(principal) && !ambitoAprobacion.puedeVerComoAprobador(r, principal)) {
            throw ApiException.forbidden("No tienes permiso para ver este requerimiento.");
        }
    }

    /**
     * Solo para consultar (detalle, avance, Tracking, PDF): ademas de {@link #exigirAcceso},
     * el SOLICITANTE ve los REQ ya enviados de los CECOs que tiene asignados, para no pedir
     * dos veces lo mismo (DEC-L116). El borrador generado por un presupuesto lo consulta
     * quien ve ese presupuesto (DEC-L120). Nunca usar para autorizar una accion.
     */
    public void exigirLectura(Requerimiento r, UsuarioPrincipal principal) {
        if (esCompaneroDeCeco(r, principal)) {
            return;
        }
        if (EstadoRequerimiento.BORRADOR.equals(r.getStatus()) && r.getBudgetId() != null
                && presupuestos.puedeVerPresupuesto(r.getBudgetId(), principal)) {
            return;
        }
        exigirAcceso(r, principal);
    }

    private boolean esCompaneroDeCeco(Requerimiento r, UsuarioPrincipal principal) {
        return principal.tieneAlgunRol(Roles.SOLICITANTE)
                && r.getCeco() != null
                && !EstadoRequerimiento.BORRADOR.equals(r.getStatus())
                && cecoRepository.findIdsAsignados(principal.userId()).contains(r.getCeco().getCecoId());
    }

    public RequerimientoDetalleDto obtener(UUID id, UsuarioPrincipal principal) {
        // CECO, empresa y solicitante en la misma consulta: con la BD lejos, cada ida y vuelta cuesta.
        Requerimiento r = requerimientoRepository.findByIdsConDetalle(List.of(id)).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));
        exigirLectura(r, principal);

        List<RequerimientoItemDto> items = requerimientoItemRepository.findByRequerimiento(id).stream()
                .map(RequerimientoMapper::toDto)
                .toList();
        // Pendiente y observacion vigente salen de la misma lectura de aprobaciones.
        // pendingApprovalId solo viaja si este usuario puede decidirla (DEC-L030).
        List<Aprobacion> aprobaciones = aprobacionRepository.findPorEntidad(EntidadAprobacion.REQUERIMIENTO, id);
        UUID pendingApprovalId = aprobaciones.stream()
                .filter(a -> EstadoAprobacion.PENDIENTE.equals(a.getStatus()))
                .reduce((primera, ultima) -> ultima)
                .filter(a -> AmbitoAprobacion.esDecisor(principal) && ambitoAprobacion.puedeDecidir(a, r, principal))
                .map(Aprobacion::getApprovalId)
                .orElse(null);
        ObservacionDto observacion = null;
        if (EstadoRequerimiento.OBSERVADO.equals(r.getStatus())) {
            observacion = aprobaciones.stream()
                    .filter(a -> EstadoAprobacion.OBSERVADO.equals(a.getStatus()))
                    .reduce((primera, ultima) -> ultima)
                    // DEC-L135: retirado por el solicitante, nadie lo observo.
                    .filter(a -> !RetiroRequerimientoService.COMENTARIO.equals(a.getComment()))
                    .map(a -> new ObservacionDto(a.getDecisionReason(),
                            a.getDecidedBy() == null ? null : usuarioRepository.findById(a.getDecidedBy())
                                    .map(Usuario::getDisplayName).orElse(null),
                            a.getDecidedAt()))
                    .orElse(null);
        }
        ControlPresupuestalDto control = controlPresupuestal.ultimo(id);
        if (control != null && !PreciosReservados.ve(principal)) {
            control = control.sinMonto();
        }
        return new RequerimientoDetalleDto(RequerimientoMapper.toDto(r), items, pendingApprovalId, observacion,
                control, solicitudesAlta.deRequerimiento(id));
    }

    public CatalogoFormularioDto obtenerDatosFormulario(UsuarioPrincipal principal) {
        exigirLecturaCatalogo(principal);

        Map<UUID, String> imagenesPorProducto = productoImagenRepository.findPrincipalesActivas().stream()
                .collect(Collectors.toMap(
                        pi -> pi.getProducto().getProductId(),
                        pi -> pi.getDocumento().getFileUrl(),
                        (a, b) -> a));

        List<VarianteCatalogoDto> variantes = productoVarianteRepository.findCatalogoActivo().stream()
                .map(v -> RequerimientoMapper.toDto(v, imagenesPorProducto.get(v.getProducto().getProductId())))
                .toList();
        List<FamiliaDto> familias = familiaProductoRepository.findActivasConTipo().stream()
                .map(RequerimientoMapper::toDto)
                .toList();
        List<CecoDto> cecos = cecosPermitidos(principal).stream()
                .map(RequerimientoMapper::toDto)
                .toList();
        return new CatalogoFormularioDto(variantes, familias, cecos);
    }

    /**
     * Disponible del almacen central (DEC-L045/L050) por variante, solo las que
     * tienen stock: quien pide ve que hay antes de pedir. Va aparte del catalogo
     * para que el catalogo se pueda guardar en la pestana y el stock llegue fresco.
     * Solo LOGISTICA/ADMIN reciben la cantidad; el resto, 1 = "con stock"
     * (DEC-L059): el saldo del almacen no se expone a quien pide.
     */
    public Map<UUID, BigDecimal> stockDisponible(UsuarioPrincipal principal) {
        exigirLecturaCatalogo(principal);
        boolean conCantidad = principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN);
        Map<UUID, BigDecimal> out = new java.util.HashMap<>();
        stockService.disponiblesCentral().forEach((variante, q) -> {
            if (q.signum() > 0) {
                out.put(variante, conCantidad ? q : BigDecimal.ONE);
            }
        });
        return out;
    }

    private static void exigirLecturaCatalogo(UsuarioPrincipal principal) {
        // PYC y GERENCIA leen el catalogo para registrar precios de venta (DEC-L035); no crean REQ.
        if (!principal.tieneAlgunRol(Roles.SOLICITANTE, Roles.LOGISTICA, Roles.ADMIN, Roles.PYC, Roles.GERENCIA)) {
            throw ApiException.forbidden("No tienes permiso para ver el catalogo.");
        }
    }

    /**
     * CECOs para los que el usuario puede pedir (DEC-L029): el SOLICITANTE solo los
     * que ADMIN le asigno en {@code usuario_ceco}, de cualquier empresa; LOGISTICA/ADMIN
     * cualquiera activo. La empresa del REQ sale del CECO elegido.
     */
    private List<Ceco> cecosPermitidos(UsuarioPrincipal principal) {
        if (esLogisticaOAdmin(principal)) {
            return cecoRepository.findActivosConEmpresa();
        }
        List<UUID> ids = cecoRepository.findIdsAsignados(principal.userId());
        return ids.isEmpty() ? List.of() : cecoRepository.findActivosPorIds(ids);
    }

    private Ceco cecoPermitido(UUID cecoId, UsuarioPrincipal principal) {
        return cecosPermitidos(principal).stream()
                .filter(c -> c.getCecoId().equals(cecoId))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("No tienes asignado ese centro de costo."));
    }

    /** Sube/reemplaza la foto principal de un producto (aplica a todas sus variantes). */
    @Transactional
    public String subirImagenProducto(UUID productId, MultipartFile file, UsuarioPrincipal principal) {
        if (!esLogisticaOAdmin(principal)) {
            throw ApiException.forbidden("No tienes permiso para gestionar imagenes de productos.");
        }
        if (file.isEmpty()) {
            throw ApiException.badRequest("Selecciona un archivo de imagen.");
        }
        String contentType = file.getContentType();
        String extension = contentType != null ? EXTENSIONES_IMAGEN_PERMITIDAS.get(contentType) : null;
        if (extension == null) {
            throw ApiException.badRequest("Formato de imagen no soportado (usa JPG, PNG, WEBP o GIF).");
        }
        Producto producto = productoRepository.findById(productId)
                .orElseThrow(() -> ApiException.notFound("Producto no encontrado."));

        // La extension sale del content-type validado arriba (no del nombre de
        // archivo del cliente), para que un filename manipulado no pueda inyectar
        // segmentos de ruta (../) en el path de Supabase Storage.
        String nombreOriginal = file.getOriginalFilename();
        String path = producto.getProductId() + "/" + UUID.randomUUID() + extension;

        byte[] contenido;
        try {
            contenido = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el archivo subido.", e);
        }
        String url = storageClient.subir(path, contenido, contentType);

        // DEC-L044: la foto anterior se borra (registro y archivo), no se guarda
        // historial. Solo hay una principal por producto (uq_producto_imagen_principal):
        // se borra y se hace flush ANTES de insertar la nueva, porque Hibernate
        // ejecuta los INSERT antes que los DELETE.
        List<ProductoImagen> anteriores = productoImagenRepository.findPrincipalesActivasPorProducto(productId);
        List<String> urlsAnteriores = anteriores.stream().map(pi -> pi.getDocumento().getFileUrl()).toList();
        List<Documento> documentosAnteriores = anteriores.stream().map(ProductoImagen::getDocumento).toList();
        productoImagenRepository.deleteAll(anteriores);
        productoImagenRepository.flush();
        documentoRepository.deleteAll(documentosAnteriores);
        documentoRepository.flush();
        // Archivo anterior: se borra si la BD confirma. Si algo falla, se borra el nuevo.
        BorradoDiferido.programar(storageClient, urlsAnteriores, List.of(url));

        Documento documento = new Documento();
        documento.setDocumentId(UUID.randomUUID());
        documento.setDocumentType("IMAGEN_PRODUCTO");
        documento.setFileName(nombreOriginal != null ? nombreOriginal : path);
        documento.setFileUrl(url);
        documento.setMimeType(contentType);
        documento.setUploadedBy(principal.userId());
        documento.setUploadedAt(Instant.now());
        documento.setStatus("ACTIVO");
        documentoRepository.insertar(documento);

        ProductoImagen imagen = new ProductoImagen();
        imagen.setProductImageId(UUID.randomUUID());
        imagen.setProducto(producto);
        imagen.setDocumento(documento);
        imagen.setPrimary(true);
        imagen.setDisplayOrder(0);
        imagen.setActive(true);
        imagen.setCreatedAt(Instant.now());
        imagen.setCreatedBy(principal.userId());
        productoImagenRepository.insertar(imagen);

        return url;
    }

    /** DEC-L054: las unidades por caja chica no pueden superar lo pedido. */
    private static BigDecimal cajaChicaValida(CrearRequerimientoRequest request, ItemRequerimientoRequest itemReq,
                                              ProductoVariante variante) {
        BigDecimal cc = request.cantidadCajaChica(itemReq);
        if (cc.compareTo(itemReq.qtyRequested()) > 0) {
            throw ApiException.badRequest("Las unidades por caja chica de " + variante.getInternalVariantCode()
                    + " superan la cantidad pedida.");
        }
        return cc;
    }

    @Transactional
    public RequerimientoDto crear(CrearRequerimientoRequest request, UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.SOLICITANTE, Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("No tienes permiso para crear requerimientos.");
        }
        Usuario usuario = usuarioRepository.findById(principal.userId())
                .orElseThrow(() -> ApiException.unauthorized("Sesion invalida."));
        Ceco ceco = cecoPermitido(request.cecoId(), principal);

        String prioridad = SlaAtencion.normalizar(request.priority());

        List<UUID> variantIds = request.items().stream().map(ItemRequerimientoRequest::variantId).toList();
        List<ProductoVariante> variantes = productoVarianteRepository.findActivasPorId(variantIds);
        Map<UUID, ProductoVariante> porId = variantes.stream()
                .collect(Collectors.toMap(ProductoVariante::getVariantId, v -> v));
        for (UUID id : variantIds) {
            if (!porId.containsKey(id)) {
                throw ApiException.badRequest("Uno o mas productos seleccionados ya no estan disponibles.");
            }
        }

        Requerimiento r = new Requerimiento();
        r.setRequestId(UUID.randomUUID());
        r.setRequestCode(generarRequestCode(ceco.getEmpresa().getCode()));
        r.setEmpresa(ceco.getEmpresa());
        r.setCeco(ceco);
        r.setRequester(usuario);
        r.setRequesterType("INTERNO");
        r.setPriority(prioridad);
        r.setPurpose(request.purpose());
        r.setJustification(textoOpcional(request.justification()));
        r.setStatus(EstadoRequerimiento.BORRADOR);
        // DEC-L068: la fecha no la escribe el solicitante; sale de la prioridad.
        r.setRequiredDate(fechaTentativa(prioridad, null));
        r.setPettyCashSuggested(request.sugiereCajaChica());
        r.setPettyCashSuggestionNote(request.notaCajaChica());
        requerimientoRepository.insertar(r);

        for (ItemRequerimientoRequest itemReq : request.items()) {
            ProductoVariante variante = porId.get(itemReq.variantId());
            RequerimientoItem item = new RequerimientoItem();
            item.setRequestItemId(UUID.randomUUID());
            item.setRequerimiento(r);
            item.setProducto(variante.getProducto());
            item.setVariante(variante);
            item.setUom(variante.getProducto().getBaseUom());
            item.setQtyRequested(itemReq.qtyRequested());
            item.setTechnicalRequirement(itemReq.technicalRequirement());
            item.setObservation(itemReq.observation());
            item.setPettyCashQty(cajaChicaValida(request, itemReq, variante));
            requerimientoItemRepository.insertar(item);
        }
        if (request.solicitudes() != null) {
            requerimientoRepository.flush();
            solicitudesAlta.vincular(r.getRequestId(), request.solicitudes(), principal);  // DEC-L107
        }

        return RequerimientoMapper.toDto(r);
    }

    @Transactional
    public RequerimientoDto actualizar(UUID id, CrearRequerimientoRequest request, UsuarioPrincipal principal) {
        Requerimiento r = requerimientoRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));

        boolean esDueno = r.getRequester() != null && r.getRequester().getUserId().equals(principal.userId());
        if (!esDueno && !esLogisticaOAdmin(principal)) {
            throw ApiException.forbidden("No tienes permiso para editar este requerimiento.");
        }
        if (!EstadoRequerimiento.EDITABLES.contains(r.getStatus())) {
            throw ApiException.badRequest("Solo se puede editar un requerimiento en borrador u observado.");
        }

        // Se conserva el CECO actual aunque ADMIN se lo haya quitado despues; para cambiarlo,
        // el nuevo debe estar asignado. La empresa no cambia: va en el codigo del REQ.
        Ceco ceco = request.cecoId().equals(r.getCeco().getCecoId())
                ? r.getCeco()
                : cecoPermitido(request.cecoId(), principal);
        if (!ceco.getEmpresa().getCompanyId().equals(r.getEmpresa().getCompanyId())) {
            throw ApiException.badRequest("El centro de costo es de otra empresa: crea un requerimiento nuevo para ella.");
        }

        String prioridad = SlaAtencion.normalizar(request.priority());

        List<UUID> variantIds = request.items().stream().map(ItemRequerimientoRequest::variantId).toList();
        List<ProductoVariante> variantes = productoVarianteRepository.findActivasPorId(variantIds);
        Map<UUID, ProductoVariante> porId = variantes.stream()
                .collect(Collectors.toMap(ProductoVariante::getVariantId, v -> v));
        for (UUID variantId : variantIds) {
            if (!porId.containsKey(variantId)) {
                throw ApiException.badRequest("Uno o mas productos seleccionados ya no estan disponibles.");
            }
        }

        r.setCeco(ceco);
        r.setPriority(prioridad);
        r.setPurpose(request.purpose());
        r.setJustification(textoOpcional(request.justification()));
        r.setRequiredDate(fechaTentativa(prioridad, r.getBudgetMonth() == null ? null : r.getRequiredDate()));
        r.setPettyCashSuggested(request.sugiereCajaChica());
        r.setPettyCashSuggestionNote(request.notaCajaChica());
        requerimientoRepository.save(r);

        // Reemplazo completo de items: seguro porque solo se edita en BORRADOR u
        // OBSERVADO, estados en los que todavia no puede existir ninguna
        // ReservaStock/RfqItem/OrdenItem apuntando a estos request_item_id (esos
        // recien se crean al aprobar).
        requerimientoItemRepository.deleteAll(requerimientoItemRepository.findByRequerimiento(id));
        for (ItemRequerimientoRequest itemReq : request.items()) {
            ProductoVariante variante = porId.get(itemReq.variantId());
            RequerimientoItem item = new RequerimientoItem();
            item.setRequestItemId(UUID.randomUUID());
            item.setRequerimiento(r);
            item.setProducto(variante.getProducto());
            item.setVariante(variante);
            item.setUom(variante.getProducto().getBaseUom());
            item.setQtyRequested(itemReq.qtyRequested());
            item.setTechnicalRequirement(itemReq.technicalRequirement());
            item.setObservation(itemReq.observation());
            item.setPettyCashQty(cajaChicaValida(request, itemReq, variante));
            requerimientoItemRepository.insertar(item);
        }
        if (request.solicitudes() != null) {
            requerimientoRepository.flush();
            solicitudesAlta.vincular(r.getRequestId(), request.solicitudes(), principal);  // DEC-L107
        }

        return RequerimientoMapper.toDto(r);
    }

    // Llamada interna (sin proxy): la transaccion de escritura debe abrirse aqui.
    @Transactional
    public RequerimientoDto enviar(UUID id, UsuarioPrincipal principal) {
        return enviar(id, null, principal);
    }

    /**
     * Envia a aprobacion. Si el periodo del CECO tiene control presupuestal y el
     * REQ se sale del presupuesto, exige {@code justificacionPresupuestal}
     * (DEC-L038, REQ-02).
     */
    @Transactional
    public RequerimientoDto enviar(UUID id, String justificacionPresupuestal, UsuarioPrincipal principal) {
        Requerimiento r = requerimientoRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));

        boolean esDueno = r.getRequester() != null && r.getRequester().getUserId().equals(principal.userId());
        if (!esDueno && !esLogisticaOAdmin(principal)) {
            throw ApiException.forbidden("No tienes permiso para enviar este requerimiento.");
        }
        if (!EstadoRequerimiento.EDITABLES.contains(r.getStatus())) {
            throw ApiException.badRequest("Solo se puede enviar un requerimiento en borrador u observado.");
        }
        // Los borradores que salen de un presupuesto (DEC-L049) traen sin variante los
        // productos con tallas/colores: hay que elegirla antes de enviar.
        List<String> sinVariante = requerimientoItemRepository.findByRequerimiento(id).stream()
                .filter(i -> i.getVariante() == null).map(i -> i.getProducto().getSkuBase()).toList();
        if (!sinVariante.isEmpty()) {
            throw ApiException.badRequest("Edita el requerimiento y elige la talla/color de "
                    + String.join(", ", sinVariante) + ".");
        }
        // DEC-L068: el tiempo de atencion corre desde hoy. Antes del control
        // presupuestal: la fecha ubica al REQ en su semestre.
        r.setRequiredDate(fechaTentativa(r.getPriority(), r.getBudgetMonth() == null ? null : r.getRequiredDate()));
        r.setSubmittedAt(OffsetDateTime.now());
        numeracion.asignar(r);
        requerimientoRepository.saveAndFlush(r);
        numeracion.congelarValores(r.getRequestId(), r.getEmpresa().getCompanyId());
        controlPresupuestal.verificar(r.getRequestId(), justificacionPresupuestal, principal.userId());

        r.setStatus(EstadoRequerimiento.PENDIENTE_APROBACION);
        requerimientoRepository.save(r);

        Aprobacion aprobacion = new Aprobacion();
        aprobacion.setApprovalId(UUID.randomUUID());
        aprobacion.setEntityType(EntidadAprobacion.REQUERIMIENTO);
        aprobacion.setEntityId(r.getRequestId());
        aprobacion.setStatus(EstadoAprobacion.PENDIENTE);
        aprobacion.setAssignedTo(aprobadorAsignado(r));
        aprobacionRepository.insertar(aprobacion);

        RequerimientoDto dto = RequerimientoMapper.toDto(r);
        AprobacionPendienteDto pendiente = new AprobacionPendienteDto(aprobacion.getApprovalId(), dto);
        if (aprobacion.getAssignedTo() != null) {
            realtimeNotifier.aprobacionAsignada(aprobacion.getAssignedTo(), pendiente);
        } else {
            realtimeNotifier.nuevaAprobacionPendiente(pendiente);
        }
        avisosCorreo.aprobacionPendiente(r.getRequestId(), aprobacion.getAssignedTo(), principal.userId());
        avisosCorreo.reqEnviadoALogistica(r.getRequestId(), principal.userId());
        return dto;
    }

    /**
     * Fecha tentativa de atencion (DEC-L068): hoy + los dias habiles de la prioridad.
     * Un borrador de presupuesto (DEC-L049) no se adelanta a su mes programado:
     * {@code minima} es la fecha que trae de ese mes.
     */
    private static LocalDate fechaTentativa(String prioridad, LocalDate minima) {
        LocalDate fecha = SlaAtencion.fechaTentativa(prioridad, LocalDate.now(ZONA));
        return minima != null && minima.isAfter(fecha) ? minima : fecha;
    }

    /** Plazos por prioridad con la fecha tentativa si se envia hoy (boton "Tiempo de atencion"). */
    public SlaDto sla() {
        LocalDate hoy = LocalDate.now(ZONA);
        return new SlaDto(hoy, SlaAtencion.PLAZOS.stream()
                .map(p -> new SlaDto.Plazo(p.prioridad(), p.etiqueta(), p.diasHabiles(),
                        SlaAtencion.fechaTentativa(p.prioridad(), hoy)))
                .toList());
    }

    /**
     * DEC-L030: el aprobador del CECO al momento de enviar. Si es el propio
     * solicitante o ya no esta activo, queda sin asignar (decide cualquier
     * GERENCIA distinta del solicitante, o ADMIN; DEC-L117).
     */
    private UUID aprobadorAsignado(Requerimiento r) {
        UUID aprobador = r.getCeco().getApproverUserId();
        if (aprobador == null || (r.getRequester() != null && aprobador.equals(r.getRequester().getUserId()))) {
            return null;
        }
        return usuarioRepository.findById(aprobador).filter(Usuario::isActive).map(Usuario::getUserId).orElse(null);
    }

    /**
     * RF-068: Logistica fija la fecha comprometida de entrega. No reemplaza la
     * fecha requerida por el solicitante; se puede reprogramar mientras el REQ
     * siga en atencion y cada cambio queda auditado.
     */
    @Transactional
    public RequerimientoDto programarEntrega(UUID id, LocalDate fecha, UsuarioPrincipal principal) {
        if (!esLogisticaOAdmin(principal)) {
            throw ApiException.forbidden("No tienes permiso para programar entregas.");
        }
        Requerimiento r = requerimientoRepository.findByIdsConDetalle(List.of(id)).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Requerimiento no encontrado."));
        if (!ESTADOS_PROGRAMABLES.contains(r.getStatus())) {
            throw ApiException.badRequest("Solo se programa la entrega de un requerimiento aprobado y en atencion.");
        }
        if (fecha.isBefore(LocalDate.now(ZONA))) {
            throw ApiException.badRequest("La fecha programada no puede ser anterior a hoy.");
        }
        LocalDate anterior = r.getScheduledDeliveryDate();
        if (fecha.equals(anterior)) {
            return RequerimientoMapper.toDto(r);
        }
        r.setScheduledDeliveryDate(fecha);
        requerimientoRepository.save(r);

        Map<String, Object> antes = new HashMap<>();
        antes.put("fecha", anterior != null ? anterior.toString() : null);
        auditoria.registrar("REQUERIMIENTO", id, "PROGRAMAR_ENTREGA", antes,
                Map.of("fecha", fecha.toString()), principal.userId());
        return RequerimientoMapper.toDto(r);
    }

    /**
     * Codigo provisional de un borrador (tambien los que genera un presupuesto); el
     * correlativo REQ-0730-TDEM se asigna al enviarlo (DEC-L105).
     */
    public static String generarRequestCode(String empresaCode) {
        return NumeracionRequerimiento.provisional(empresaCode);
    }

    private static String textoOpcional(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
