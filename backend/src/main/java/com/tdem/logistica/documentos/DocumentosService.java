package com.tdem.logistica.documentos;

import com.tdem.logistica.common.PreciosReservados;
import com.tdem.logistica.config.UrlPublica;
import com.tdem.logistica.entity.Empresa;
import com.tdem.logistica.modules.compras.VerificacionOcService;
import com.tdem.logistica.modules.compras.dto.VerificacionOcDto;
import com.tdem.logistica.modules.identidad.FirmaUsuarioService;
import com.tdem.logistica.entity.Usuario;
import com.tdem.logistica.modules.almacen.DespachoService;
import com.tdem.logistica.modules.compras.ComprasService;
import com.tdem.logistica.modules.compras.EnlaceCotizacionService;
import com.tdem.logistica.modules.maestro.MaestroService;
import com.tdem.logistica.modules.requerimientos.DireccionEntrega;
import com.tdem.logistica.modules.requerimientos.RequerimientoService;
import com.tdem.logistica.modules.requerimientos.SlaAtencion;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDto;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoItemDto;
import com.tdem.logistica.modules.tracking.TrackingService;
import com.tdem.logistica.modules.identidad.EmpresaAdminService.TipoImagen;
import com.tdem.logistica.repository.EmpresaRepository;
import com.tdem.logistica.repository.UsuarioRepository;
import com.tdem.logistica.security.UsuarioPrincipal;
import com.tdem.logistica.storage.StorageClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * RF-038/082/083: PDFs corporativos. La autorizacion es la misma de la
 * pantalla de cada documento: se obtiene el DTO por el servicio del modulo
 * (que valida rol/ownership) y recien entonces se dibuja.
 */
@Service
@Transactional(readOnly = true)
public class DocumentosService {

    public record Pdf(String nombre, byte[] contenido) {
    }

    private final RequerimientoService requerimientoService;
    private final TrackingService trackingService;
    private final ComprasService comprasService;
    private final DespachoService despachoService;
    private final UsuarioRepository usuarioRepository;
    private final EnlaceCotizacionService enlaces;
    private final EmpresaRepository empresaRepository;
    private final StorageClient storage;
    private final JdbcTemplate jdbc;
    private final VerificacionOcService verificaciones;
    private final FirmaUsuarioService firmas;
    private final UrlPublica url;
    private final com.tdem.logistica.modules.cajachica.CompraCajaChicaService cajaChica;

    private static final Logger log = LoggerFactory.getLogger(DocumentosService.class);

    public DocumentosService(RequerimientoService requerimientoService, TrackingService trackingService,
                             ComprasService comprasService, DespachoService despachoService,
                             UsuarioRepository usuarioRepository, EnlaceCotizacionService enlaces,
                             EmpresaRepository empresaRepository, StorageClient storage, JdbcTemplate jdbc,
                             VerificacionOcService verificaciones, FirmaUsuarioService firmas, UrlPublica url,
                             com.tdem.logistica.modules.cajachica.CompraCajaChicaService cajaChica) {
        this.cajaChica = cajaChica;
        this.verificaciones = verificaciones;
        this.firmas = firmas;
        this.url = url;
        this.enlaces = enlaces;
        this.empresaRepository = empresaRepository;
        this.storage = storage;
        this.jdbc = jdbc;
        this.requerimientoService = requerimientoService;
        this.trackingService = trackingService;
        this.comprasService = comprasService;
        this.despachoService = despachoService;
        this.usuarioRepository = usuarioRepository;
    }

    /** F-LOG-02 v3 (DEC-L105); obtener valida antes quien puede ver el REQ. */
    public Pdf requerimiento(UUID id, UsuarioPrincipal principal) {
        var d = requerimientoService.obtener(id, principal);
        return new Pdf(d.requerimiento().code() + ".pdf", PdfRequerimiento.generar(datosRequerimiento(d, PreciosReservados.ve(principal))));
    }

    private record ExtrasReq(String telefono, String aprobador, java.time.OffsetDateTime aprobadoEn, String direccion,
                             String modalidad) {
    }

    private PdfRequerimiento.Datos datosRequerimiento(RequerimientoDetalleDto d, boolean conPrecios) {
        RequerimientoDto r = d.requerimiento();
        Empresa e = empresaRepository.findByCode(r.empresaCode()).orElseThrow();
        ExtrasReq x = jdbc.queryForObject("""
                select u.phone,
                       ap.display_name, a.decided_at,
                       """ + DireccionEntrega.SQL_REQ + """
                       ,
                       (select en.delivery_mode from envio en where en.request_id = r.request_id
                         order by en.created_at limit 1)
                  from requerimiento r
                  left join usuario u on u.user_id = r.requester_user_id
                  left join lateral (select a.decided_by, a.decided_at from aprobacion a
                                      where a.entity_type = 'REQUERIMIENTO' and a.entity_id = r.request_id
                                        and a.status = 'APROBADO'
                                      order by a.decided_at desc limit 1) a on true
                  left join usuario ap on ap.user_id = a.decided_by
                 where r.request_id = ?""",
                (rs, n) -> new ExtrasReq(rs.getString(1), rs.getString(2),
                        rs.getObject(3, java.time.OffsetDateTime.class), rs.getString(4), rs.getString(5)),
                r.id());
        // Para el total (el valor por producto no se imprime, DEC-L132): el congelado al enviar; en borrador, el vigente.
        java.util.Map<UUID, java.math.BigDecimal> valores = new java.util.HashMap<>();
        jdbc.query("""
                select i.request_item_id, coalesce(i.unit_value_snapshot, p.sale_price)
                  from requerimiento_item i
                  left join precio_venta_producto p on p.company_id = ? and p.product_id = i.product_id and p.active
                 where i.request_id = ?""",
                rs -> {
                    valores.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2));
                }, e.getCompanyId(), r.id());

        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        boolean conValor = false;
        java.util.Map<String, java.math.BigDecimal> importes = new java.util.HashMap<>();
        List<PdfRequerimiento.Linea> lineas = new ArrayList<>();
        // Solo lo que escribio el solicitante (DEC-L115): el proposito, la fecha requerida
        // y las notas que pone el sistema alteran el formato que se presenta en auditoria.
        List<String> especificaciones = new ArrayList<>();
        if (r.justification() != null && !r.justification().isBlank()) {
            especificaciones.add("Justificación: " + r.justification().trim());
        }
        for (RequerimientoItemDto i : d.items()) {
            String codigo = i.codigoVariante() != null && !i.codigoVariante().isBlank() ? i.codigoVariante() : i.skuBase();
            String descripcion = i.atributo() != null && !i.atributo().isBlank()
                    ? i.nombreProducto() + " (" + i.atributo() + ")" : i.nombreProducto();
            java.math.BigDecimal valor = valores.get(i.id());
            if (valor != null) {
                conValor = true;
                total = total.add(valor.multiply(i.cantidad()));
                importes.merge(i.skuBase(), valor.multiply(i.cantidad()), java.math.BigDecimal::add);
            }
            lineas.add(new PdfRequerimiento.Linea(codigo, descripcion, cantidad(i.cantidad()), i.unidadMedida()));
            String nota = String.join(" / ", java.util.stream.Stream.of(i.requisitoTecnico(), i.observacion())
                    .filter(t -> t != null && !t.isBlank() && !MaestroService.esNotaDeAlta(t))
                    .map(String::trim).toList());
            if (!nota.isEmpty()) {
                especificaciones.add(codigo + ": " + nota);
            }
        }
        // DEC-L132: quien no ve precios recibe el total protegido, o ninguno si con el se despeja un precio.
        java.math.BigDecimal totalVisible = conPrecios ? (conValor ? total : null)
                : PreciosReservados.totalProtegido(importes.values(),
                        !java.util.Set.of("BORRADOR", "OBSERVADO").contains(r.status()));
        return new PdfRequerimiento.Datos(nombreCorto(e.getCode()), logo(e), r.code(), r.requesterNombre(),
                x.telefono(), x.aprobador(), x.direccion(), r.cecoNombre(),
                SlaAtencion.etiqueta(r.priority()).toUpperCase(java.util.Locale.ROOT),
                fecha(r.submittedAt() != null ? r.submittedAt() : r.createdAt()),
                Etiquetas.legible(r.status()).toUpperCase(java.util.Locale.ROOT),
                fecha(x.aprobadoEn()), lineas, totalVisible == null ? "" : cantidad(totalVisible),
                String.valueOf(lineas.size()), Etiquetas.modalidad(x.modalidad()), especificaciones);
    }

    private static String fecha(java.time.OffsetDateTime t) {
        return t == null ? "" : t.atZoneSameInstant(java.time.ZoneId.of("America/Lima"))
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    private static String fecha(java.time.LocalDate f) {
        return f == null ? "" : f.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public Pdf tracking(UUID requestId, UsuarioPrincipal principal) {
        var t = trackingService.obtener(requestId, principal);
        return new Pdf("TRACKING_" + t.requerimiento().code() + ".pdf", DocumentosPdf.tracking(t, pie(principal)));
    }

    /** @param tokenEnlace token recien generado (DEC-L052): si es el vigente, el PDF lleva el enlace y su QR. */
    public Pdf rfq(UUID id, String tokenEnlace, UsuarioPrincipal principal) {
        var d = comprasService.obtenerRfq(id, principal);
        String url = tokenEnlace != null ? enlaces.urlSiVigente(id, tokenEnlace, principal) : null;
        return new Pdf(d.rfq().rfqCode() + ".pdf", DocumentosPdf.rfq(d, pie(principal), url));
    }

    /** Formato F-LOG-09 (DEC-L079); obtenerOrden valida antes quien puede verla. */
    public Pdf orden(UUID id, UsuarioPrincipal principal) {
        var d = comprasService.obtenerOrden(id, principal);
        return new Pdf(d.orden().orderCode() + ".pdf", DocumentosPdf.orden(d, extrasOrden(id, d)));
    }

    private DocumentosPdf.ExtrasOrden extrasOrden(UUID orderId, com.tdem.logistica.modules.compras.dto.OrdenDetalleDto d) {
        Empresa e = empresaRepository.findByCode(d.empresaCode()).orElseThrow();
        String[] contacto = jdbc.query("""
                select p.contact_name, coalesce(nullif(p.phone, ''), p.whatsapp_phone)
                  from orden_abastecimiento o join proveedor p on p.supplier_id = o.supplier_id
                 where o.order_id = ?""",
                rs -> rs.next() ? new String[]{rs.getString(1), rs.getString(2)} : new String[2], orderId);
        List<String> deposito = new ArrayList<>();
        List<String> detraccion = new ArrayList<>();
        jdbc.query("""
                select c.bank_name, c.account_type, c.currency_code, c.account_number, c.cci
                  from proveedor_cuenta_bancaria c
                  join orden_abastecimiento o on o.supplier_id = c.supplier_id
                 where o.order_id = ?
                 order by c.is_primary desc, c.bank_name""",
                rs -> {
                    String tipo = rs.getString(2);
                    String cci = rs.getString(5);
                    String texto = rs.getString(1) + " · " + etiquetaCuenta(tipo) + " " + rs.getString(3)
                            + " · N° " + rs.getString(4) + (cci != null && !cci.isBlank() ? " · CCI " + cci : "");
                    ("DETRACCION".equals(tipo) ? detraccion : deposito).add(texto);
                }, orderId);
        // DEC-L127: una vista previa nunca lleva firmas.
        boolean aprobada = d.orden().approvedAt() != null && !"ANULADA".equals(d.orden().status())
                && !VistaPrevia.enCurso();
        return new DocumentosPdf.ExtrasOrden(nombreCorto(e.getCode()), e.getRuc(), e.getAddress(), e.getPhone(),
                logo(e), contacto[0], contacto[1], deposito, detraccion,
                aprobada ? imagenPrivada(e, TipoImagen.FIRMA_GERENCIA) : null,
                aprobada ? imagenPrivada(e, TipoImagen.FIRMA_LOGISTICA) : null);
    }

    private static String etiquetaCuenta(String tipo) {
        return switch (tipo) {
            case "AHORROS" -> "Cta. ahorros";
            case "CORRIENTE" -> "Cta. corriente";
            case "DETRACCION" -> "Cta. detracción";
            default -> "Cuenta";
        };
    }

    /** "TDEMSRL" -> "TDEM", "GOYDELSAC" -> "GOYDEL": como la nombra el formato. */
    static String nombreCorto(String code) {
        return com.tdem.logistica.modules.requerimientos.NumeracionRequerimiento.nombreCorto(code);
    }

    /** El logo subido en Administracion; TDEM tiene ademas el del formato incluido en la aplicacion. */
    private byte[] logo(Empresa e) {
        byte[] subido = imagenPrivada(e, TipoImagen.LOGO);
        if (subido != null || !"TDEMSRL".equals(e.getCode())) {
            return subido;
        }
        try (InputStream in = DocumentosService.class.getResourceAsStream("/documentos/logo-tdem.png")) {
            return in != null ? in.readAllBytes() : null;
        } catch (IOException ex) {
            return null;
        }
    }

    /** Una imagen que no se puede leer no impide el PDF: sale sin ella. */
    private byte[] imagenPrivada(Empresa e, TipoImagen tipo) {
        String clave = com.tdem.logistica.modules.identidad.EmpresaAdminService.clave(e, tipo);
        if (clave == null) {
            return null;
        }
        try {
            return storage.leerPrivado(clave);
        } catch (RuntimeException ex) {
            log.warn("No se pudo leer la imagen {} de {}: {}", tipo, e.getCode(), ex.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------- OC de caja chica (DEC-L108)

    /**
     * Sustento de una compra por caja chica en el formato de la OC (F-LOG-09): la empresa del
     * CECO, el proveedor del comprobante, lo comprado y la firma de quien lo compro. Los
     * montos son los pagados (con IGV); se desglosa el IGV solo si es factura.
     */
    public Pdf ordenCajaChica(UUID id, UsuarioPrincipal principal) {
        com.tdem.logistica.modules.cajachica.dto.CompraCajaChicaDto c = cajaChica.ver(id, principal);
        Empresa e = empresaRepository.findByCode(c.empresaCode()).orElseThrow();
        List<PdfOrdenCompra.Linea> lineas = c.lineas().stream()
                .map(l -> new PdfOrdenCompra.Linea(l.sku() == null ? "-" : l.sku(), l.descripcion(), "UND",
                        l.cantidad() == null ? "" : l.cantidad().stripTrailingZeros().toPlainString(),
                        monto(l.precioUnitario()), monto(l.total())))
                .toList();
        boolean factura = "FACTURA".equals(c.tipoComprobante());
        java.math.BigDecimal total = c.total();
        java.math.BigDecimal valor = factura
                ? total.divide(new java.math.BigDecimal("1.18"), 2, java.math.RoundingMode.HALF_UP) : total;
        Usuario quien = usuarioRepository.findById(c.solicitanteId()).orElse(null);
        // DEC-L118: hasta S/ 50 puede no haber comprobante (su numero es el codigo de la compra).
        String comprobante = "SIN_COMPROBANTE".equals(c.tipoComprobante()) ? "Sin comprobante"
                : Etiquetas.legible(c.tipoComprobante()) + " " + guion(c.serie()) + "-" + guion(c.numero());
        boolean anulada = "ANULADA".equals(c.estado());
        String fecha = c.fecha() == null ? "" : c.fecha().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        byte[] contenido = PdfOrdenCompra.generar(new PdfOrdenCompra.Datos(
                c.codigo(), anulada ? "ANULADA" : "EMITIDA", !anulada,
                nombreCorto(e.getCode()), e.getRuc(), e.getAddress(), e.getPhone(), logo(e),
                c.proveedorNombre(), c.proveedorRuc(), fecha, "Entregado", null, null,
                c.cecoCode() + " " + c.cecoNombre(), "Caja chica (contado)", "PEN", lineas,
                monto(valor), factura ? "18%" : "NO AFECTO", monto(total.subtract(valor)), monto(total),
                "Los precios unitarios incluyen IGV.", List.of(), List.of(),
                anulada ? "Anulada: " + guion(c.motivoAnulacion()) : c.nota(), null, null, null,
                new PdfOrdenCompra.CajaChica(comprobante, c.cecoCode() + " " + c.cecoNombre(), c.solicitante(),
                        quien != null ? quien.getCargo() : null,
                        anulada || VistaPrevia.enCurso() ? null : firmas.leer(c.solicitanteId()))));
        return new Pdf("OC_" + c.codigo() + ".pdf", contenido);
    }

    private static String monto(java.math.BigDecimal n) {
        return n == null ? "" : String.format(java.util.Locale.US, "%,.2f", n);
    }

    private static String guion(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    // ---------------------------------------------------------------- F-LOG-08 (DEC-L102)

    public Pdf verificacionOc(UUID orderId, UsuarioPrincipal principal) {
        return verificacion(verificaciones.obtener(orderId, principal));
    }

    /** Quien ve la Nota de Inventario descarga el F-LOG-08 de las OC que despacha. */
    public Pdf verificacionDeNota(UUID noteId, UUID orderId, UsuarioPrincipal principal) {
        despachoService.obtenerNota(noteId, principal);
        boolean relacionada = verificaciones.deNota(noteId).stream().anyMatch(v -> v.orderId().equals(orderId));
        if (!relacionada) {
            throw com.tdem.logistica.common.ApiException.notFound("Esa verificación no corresponde a la nota.");
        }
        return verificacion(verificaciones.armar(orderId, false));
    }

    /** Arma el PDF desde lo que ve la pantalla, ya autorizado. */
    Pdf verificacion(VerificacionOcDto v) {
        if (!v.registrada()) {
            throw com.tdem.logistica.common.ApiException.badRequest("La orden de compra aún no tiene su verificación.");
        }
        VerificacionOcService.Cabecera c = verificaciones.cabecera(v.orderId());
        Empresa e = empresaRepository.findByCode(c.empresaCode()).orElseThrow();
        List<PdfVerificacionOc.Linea> lineas = v.items().stream()
                .map(i -> new PdfVerificacionOc.Linea(i.descripcion(), i.um(), cantidad(i.cantidad()),
                        cantidad(i.recibida()), i.funcionalidad(), i.estandares(), i.especificaciones(),
                        i.observacion()))
                .toList();
        String fecha = v.verificadaEn().atZone(java.time.ZoneId.of("America/Lima"))
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        byte[] contenido = PdfVerificacionOc.generar(new PdfVerificacionOc.Datos(
                nombreCorto(e.getCode()), logo(e), c.codigo(), c.proveedor(), c.proveedorTelefono(), c.proveedorRuc(),
                c.codigo(), c.lugarEntrega(), fecha, url.de("/compras/ordenes/" + v.orderId()), lineas,
                v.conclusion(), firma(v.verificadaPor()), firma(v.especialista())));
        return new Pdf("F-LOG-08_" + c.codigo() + ".pdf", contenido);
    }

    private PdfVerificacionOc.Firma firma(VerificacionOcDto.Persona p) {
        return p == null ? null : new PdfVerificacionOc.Firma(p.nombre(), p.cargo(),
                VistaPrevia.enCurso() ? null : firmas.leer(p.id()));
    }

    private static String cantidad(java.math.BigDecimal n) {
        return n == null ? "" : n.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    // ---------------------------------------------------------------- F-LOG-10 (DEC-L110)

    /** Formato F-LOG-10; obtenerNota valida antes quien puede verla. */
    public Pdf notaInventario(UUID id, UsuarioPrincipal principal) {
        var d = despachoService.obtenerNota(id, principal);
        return new Pdf(d.nota().inventoryNoteCode() + ".pdf", PdfNotaInventario.generar(datosNota(d)));
    }

    private PdfNotaInventario.Datos datosNota(com.tdem.logistica.modules.almacen.dto.NotaInventarioDetalleDto d) {
        var n = d.nota();
        Empresa e = empresaRepository.findByCode(n.empresaCode()).orElseThrow();
        // Unidad de cada linea y direccion de entrega: el punto de la nota, la del REQ o el del CECO destino.
        java.util.Map<UUID, String> unidades = new java.util.HashMap<>();
        jdbc.query("""
                select si.issue_item_id, u.code
                  from nota_inventario n
                  join salida_item si on si.issue_id = n.issue_id
                  join producto p on p.product_id = si.product_id
                  join unidad_medida u on u.uom_id = p.base_uom_id
                 where n.inventory_note_id = ?""",
                rs -> {
                    unidades.put(rs.getObject(1, UUID.class), rs.getString(2));
                }, n.inventoryNoteId());
        String direccion = jdbc.query("""
                select coalesce(
                         (select concat_ws(', ', p.address, nullif(p.district, ''), nullif(p.province, ''),
                                           nullif(p.department, ''))
                            from punto_entrega p where p.delivery_point_id = n.delivery_point_id),
                         nullif(r.delivery_address_snapshot, ''),
                         (select concat_ws(', ', p.address, nullif(p.district, ''), nullif(p.province, ''),
                                           nullif(p.department, ''))
                            from punto_entrega p
                           where p.ceco_id = coalesce(n.destination_ceco_id, r.ceco_id) and p.active
                           order by (p.point_type = 'CECO') desc, p.created_at limit 1))
                  from nota_inventario n
                  join requerimiento r on r.request_id = n.request_id
                 where n.inventory_note_id = ?""",
                rs -> rs.next() ? rs.getString(1) : null, n.inventoryNoteId());

        // DEC-L086: a GOYDEL o METRIN es venta de TDEM, valorizada a su precio de venta.
        boolean venta = n.empresaVentaCode() != null;
        java.math.BigDecimal suma = java.math.BigDecimal.ZERO;
        List<PdfNotaInventario.Linea> lineas = new ArrayList<>();
        for (var i : d.items()) {
            java.math.BigDecimal unitario = venta ? i.saleUnitPrice() : i.purchaseCostReference();
            java.math.BigDecimal subtotal = unitario != null && i.qty() != null ? unitario.multiply(i.qty()) : null;
            if (subtotal != null) {
                suma = suma.add(subtotal);
            }
            String codigo = i.codigoVariante() != null && !i.codigoVariante().isBlank() ? i.codigoVariante() : i.skuBase();
            String descripcion = i.atributo() != null && !i.atributo().isBlank()
                    ? i.nombreProducto() + " (" + i.atributo() + ")" : i.nombreProducto();
            lineas.add(new PdfNotaInventario.Linea(codigo, descripcion, seriesNota(i.series()), unidades.get(i.issueItemId()),
                    cantidad(i.qty()), monto(unitario), monto(subtotal)));
        }
        java.math.BigDecimal total = venta ? n.totalSaleValue() : n.totalValueSnapshot();
        if (total == null && suma.signum() > 0) {
            total = suma;
        }

        String tipo = Etiquetas.legible(n.movementType()).toUpperCase(java.util.Locale.ROOT)
                + (venta ? " · VENTA A " + nombreCorto(n.empresaVentaCode()) : "");
        List<String> comentarios = new ArrayList<>();
        if (n.comments() != null && !n.comments().isBlank()) {
            comentarios.add(n.comments().trim());
        }
        boolean anulada = "ANULADA".equals(n.status());
        if (anulada) {
            comentarios.add("Anulada: " + guion(n.annulmentReason()));
        }
        // La firma solo en una nota emitida y vigente.
        boolean firmada = n.issuedAt() != null && !anulada && !VistaPrevia.enCurso();
        return new PdfNotaInventario.Datos(nombreCorto(e.getCode()), logo(e), n.inventoryNoteCode(), anulada,
                tipo, fecha(n.pickingDate()), Etiquetas.legible(n.itemState()).toUpperCase(java.util.Locale.ROOT),
                n.pickingUserName(), n.solicitante(), n.almacenOrigen(), direccion, n.requestCode(),
                DocumentosPdf.ceco(n.cecoCodigo(), n.cecoNombre()), lineas,
                total == null ? "" : "PEN " + monto(total), cantidad(n.totalItemQty()),
                n.packageCount() == null ? "" : n.packageCount().toString(), String.join("\n", comentarios),
                firmada ? imagenPrivada(e, TipoImagen.FIRMA_LOGISTICA) : null);
    }

    /** Trazabilidad del impreso: quien y cuando lo genero. */
    private String pie(UsuarioPrincipal principal) {
        String nombre = usuarioRepository.findById(principal.userId())
                .map(Usuario::getDisplayName)
                .orElse("usuario");
        return "Generado el " + DocumentosPdf.fechaHora(Instant.now()) + " por " + nombre
                + " · ERP Logístico Corporativo";
    }

    /** DEC-L125: las series de la linea en la columna "N° de serie" (tope para que la fila quepa en la hoja). */
    static String seriesNota(List<com.tdem.logistica.modules.series.dto.SerieNotaDto> series) {
        if (series == null || series.isEmpty()) {
            return "";
        }
        int tope = 40;
        String lista = series.stream().limit(tope).map(com.tdem.logistica.modules.series.dto.SerieNotaDto::numero)
                .collect(java.util.stream.Collectors.joining(", "));
        return series.size() > tope ? lista + " y " + (series.size() - tope) + " más" : lista;
    }
}
