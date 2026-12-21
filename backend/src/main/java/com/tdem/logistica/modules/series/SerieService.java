package com.tdem.logistica.modules.series;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.entity.Almacen;
import com.tdem.logistica.modules.series.dto.BajaSerieRequest;
import com.tdem.logistica.modules.series.dto.SerieElegida;
import com.tdem.logistica.modules.series.dto.SerieInput;
import com.tdem.logistica.modules.stock.AlmacenCentral;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

/**
 * Trazabilidad por numero de serie (DEC-L125). Toda entrada o salida de un producto con serie
 * pasa por aqui: la recepcion registra las series (cantidad = series), la Nota de Inventario las
 * elige, la anulacion las devuelve al almacen y lo devuelto desde el destino queda en cuarentena.
 *
 * <p>Rige desde ahora: el stock anterior no lleva series. Lo que hay en el almacen sin serie es
 * el fisico menos las series EN_ALMACEN; al despachar, lo que no lleva serie elegida debe caber
 * ahi, asi nunca sale una unidad con serie sin decir cual.
 *
 * <p>En RANGO (formateria) cada fila es un tramo de folios y cuenta tantas unidades como folios;
 * si sale una parte, el tramo se divide y cada parte es su propia fila.
 */
@Service
@Transactional(readOnly = true)
public class SerieService {

    public static final String NINGUNA = "NINGUNA";
    public static final String UNIDAD = "UNIDAD";
    public static final String RANGO = "RANGO";

    static final String EN_ALMACEN = "EN_ALMACEN";
    static final String ENTREGADA = "ENTREGADA";
    static final String EN_CUARENTENA = "EN_CUARENTENA";
    static final String BAJA = "BAJA";

    /** Cantidad de una fila: 1 por unidad, los folios en un rango. */
    static final String CANTIDAD = "(case when s.range_start is null then 1 else s.range_end - s.range_start + 1 end)";

    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final AlmacenCentral almacenCentral;
    private final Auditoria auditoria;

    public SerieService(JdbcTemplate jdbc, EntityManager em, AlmacenCentral almacenCentral, Auditoria auditoria) {
        this.jdbc = jdbc;
        this.em = em;
        this.almacenCentral = almacenCentral;
        this.auditoria = auditoria;
    }

    /**
     * Lo que entra de una linea. {@code cecoEntrega} null = al almacen central; con CECO es una
     * entrega directa del proveedor y las series quedan entregadas ahi.
     */
    public record Entrada(UUID productId, UUID variantId, String modo, BigDecimal qty, List<SerieInput> series,
                          UUID receiptItemId, String marca, UUID cecoEntrega, UUID receiptId, UUID userId,
                          String etiqueta) {
    }

    /** Lo que sale en una linea de la Nota de Inventario. */
    public record Salida(UUID issueItemId, UUID issueId, UUID productId, UUID variantId, String modo, BigDecimal qty,
                         List<SerieElegida> elegidas, UUID warehouseId, UUID cecoId, UUID userId, String etiqueta) {
    }

    /** Fila de serie bloqueada. */
    private record Fila(UUID id, UUID productId, UUID variantId, String numero, String hasta, Long inicio, Long fin,
                        String estado, UUID cecoId, UUID receiptItemId, String marca) {
        long cantidad() {
            return inicio == null ? 1 : fin - inicio + 1;
        }
    }

    private record Tramo(long desde, long hasta, int ancho) {
        long cantidad() {
            return hasta - desde + 1;
        }

        String texto() {
            return NumeroSerie.texto(NumeroSerie.formato(desde, ancho),
                    NumeroSerie.formato(hasta, ancho));
        }
    }

    private record Nueva(UUID id, UUID productId, UUID variantId, String numero, String hasta, Long inicio, Long fin,
                         String estado, UUID cecoId, UUID receiptItemId, UUID padre, String marca, UUID userId) {
    }

    // ------------------------------------------------------------------ entrada

    /** Registra las series de lo recibido (almacen o entrega directa). Sin serie no hace nada. */
    @Transactional
    public void registrarEntrada(Entrada e) {
        List<SerieInput> series = e.series() == null ? List.of() : e.series();
        if (NINGUNA.equals(e.modo()) || e.modo() == null) {
            if (series.stream().anyMatch(s -> s != null && s.numero() != null && !s.numero().isBlank())) {
                throw ApiException.badRequest("\"" + e.etiqueta() + "\" no lleva número de serie.");
            }
            return;
        }
        if (e.qty().signum() <= 0) {
            return;
        }
        em.flush();
        bloquearProducto(e.productId());
        long qty = e.qty().longValueExact();
        String estado = e.cecoEntrega() == null ? EN_ALMACEN : ENTREGADA;
        String marca = recortar(e.marca(), 80);
        List<Nueva> nuevas = new ArrayList<>();
        if (UNIDAD.equals(e.modo())) {
            for (String numero : numerosUnidad(e.productId(), series, qty, e.etiqueta())) {
                nuevas.add(new Nueva(UUID.randomUUID(), e.productId(), e.variantId(), numero, null, null, null, estado,
                        e.cecoEntrega(), e.receiptItemId(), null, marca, e.userId()));
            }
        } else {
            for (Tramo t : tramosNuevos(e.productId(), series, qty, e.etiqueta())) {
                nuevas.add(new Nueva(UUID.randomUUID(), e.productId(), e.variantId(),
                        NumeroSerie.formato(t.desde(), t.ancho()), NumeroSerie.formato(t.hasta(), t.ancho()),
                        t.desde(), t.hasta(), estado, e.cecoEntrega(), e.receiptItemId(), null, marca, e.userId()));
            }
        }
        insertar(nuevas);
        movimientos(nuevas.stream().map(Nueva::id).toList(), e.cecoEntrega() == null ? "ENTRADA" : "ENTREGA_DIRECTA",
                "RECEPCION", e.receiptId(), e.cecoEntrega(), null, e.userId());
    }

    private List<String> numerosUnidad(UUID productId, List<SerieInput> series, long qty, String etiqueta) {
        List<String> numeros = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        for (SerieInput s : series) {
            String n = s == null ? null : NumeroSerie.unidad(s.numero());
            if (n == null) {
                continue;
            }
            if (!vistos.add(n)) {
                throw ApiException.badRequest("La serie " + n + " de \"" + etiqueta + "\" está repetida.");
            }
            numeros.add(n);
        }
        if (numeros.size() != qty) {
            throw ApiException.badRequest("\"" + etiqueta + "\" lleva número de serie: registra " + qty
                    + " (anotaste " + numeros.size() + ").");
        }
        List<Object> args = new ArrayList<>();
        args.add(productId);
        args.addAll(numeros);
        List<String> repetidas = jdbc.queryForList("select serial_number from serie where product_id = ? "
                + "and status <> 'BAJA' and serial_number in (" + marcas(numeros.size()) + ") limit 1",
                String.class, args.toArray());
        if (!repetidas.isEmpty()) {
            throw ApiException.badRequest("La serie " + repetidas.get(0) + " de \"" + etiqueta + "\" ya está registrada.");
        }
        return numeros;
    }

    private List<Tramo> tramosNuevos(UUID productId, List<SerieInput> series, long qty, String etiqueta) {
        List<Tramo> tramos = new ArrayList<>();
        for (SerieInput s : series) {
            if (s == null || s.numero() == null || s.numero().isBlank()) {
                continue;
            }
            long desde = NumeroSerie.folio(s.numero());
            boolean conHasta = s.hasta() != null && !s.hasta().isBlank();
            long hasta = conHasta ? NumeroSerie.folio(s.hasta()) : desde;
            if (hasta < desde) {
                throw ApiException.badRequest("En \"" + etiqueta + "\" el rango " + s.numero().trim() + "-"
                        + s.hasta().trim() + " termina antes de empezar.");
            }
            tramos.add(new Tramo(desde, hasta, NumeroSerie.ancho(s.numero(), conHasta ? s.hasta() : null)));
        }
        long folios = tramos.stream().mapToLong(Tramo::cantidad).sum();
        if (folios != qty) {
            throw ApiException.badRequest("\"" + etiqueta + "\" se controla por rango: los rangos suman " + folios
                    + " folio(s) y la cantidad recibida es " + qty + ".");
        }
        tramos.sort(Comparator.comparingLong(Tramo::desde));
        for (int i = 1; i < tramos.size(); i++) {
            if (tramos.get(i).desde() <= tramos.get(i - 1).hasta()) {
                throw ApiException.badRequest("En \"" + etiqueta + "\" los rangos " + tramos.get(i - 1).texto()
                        + " y " + tramos.get(i).texto() + " se cruzan.");
            }
        }
        for (Tramo t : tramos) {
            List<String> cruce = jdbc.query("""
                    select serial_number || '-' || serial_to from serie
                    where product_id = ? and status <> 'BAJA' and range_start <= ? and range_end >= ? limit 1""",
                    (rs, i) -> rs.getString(1), productId, t.hasta(), t.desde());
            if (!cruce.isEmpty()) {
                throw ApiException.badRequest("El rango " + t.texto() + " de \"" + etiqueta + "\" se cruza con "
                        + cruce.get(0) + ", ya registrado.");
            }
        }
        return tramos;
    }

    // ------------------------------------------------------------------ salida (Nota de Inventario)

    /**
     * Las series elegidas salen al CECO. Lo que no lleva serie elegida tiene que caber en lo que
     * hay sin serie en el almacen (fisico - series EN_ALMACEN). Llamar antes de registrar la
     * SALIDA en el kardex.
     */
    @Transactional
    public void despachar(Salida s) {
        List<SerieElegida> elegidas = s.elegidas() == null ? List.of() : s.elegidas();
        if (NINGUNA.equals(s.modo()) || s.modo() == null) {
            if (!elegidas.isEmpty()) {
                throw ApiException.badRequest("\"" + s.etiqueta() + "\" no lleva número de serie.");
            }
            return;
        }
        em.flush();
        bloquearProducto(s.productId());
        BigDecimal fisico = fisico(s.warehouseId(), s.productId(), s.variantId());
        long enAlmacen = cantidadEn(EN_ALMACEN, s.productId(), s.variantId());
        Map<UUID, Long> tomadas = tomar(elegidas, s.productId(), s.variantId(), EN_ALMACEN, null, s.userId(),
                s.etiqueta());
        long conSerie = tomadas.values().stream().mapToLong(Long::longValue).sum();
        long qty = s.qty().longValueExact();
        if (conSerie > qty) {
            throw ApiException.badRequest("Elegiste " + conSerie + " unidad(es) con serie de \"" + s.etiqueta()
                    + "\" para " + qty + " a despachar.");
        }
        long sinSerie = Math.max(0, fisico.longValue() - enAlmacen);
        if (qty - conSerie > sinSerie) {
            throw ApiException.badRequest("Elige " + (qty - conSerie - sinSerie) + " número(s) de serie más de \""
                    + s.etiqueta() + "\": en el almacén solo hay " + sinSerie + " unidad(es) sin serie.");
        }
        if (tomadas.isEmpty()) {
            return;
        }
        List<UUID> ids = new ArrayList<>(tomadas.keySet());
        cambiarEstado(ids, ENTREGADA, s.cecoId());
        jdbc.batchUpdate("insert into salida_item_serie (issue_item_id, serial_id) values (?, ?)", ids, ids.size(),
                (ps, id) -> {
                    ps.setObject(1, s.issueItemId());
                    ps.setObject(2, id);
                });
        movimientos(ids, "SALIDA", "SALIDA", s.issueId(), s.cecoId(), null, s.userId());
    }

    /** Anulacion de la Nota de Inventario (DEC-L088): sus series vuelven al almacen. */
    @Transactional
    public void anularSalida(UUID issueId, String nota, UUID userId) {
        List<UUID> ids = jdbc.queryForList("""
                select s.serial_id from serie s
                join salida_item_serie sis on sis.serial_id = s.serial_id
                join salida_item si on si.issue_item_id = sis.issue_item_id
                where si.issue_id = ? and s.status = 'ENTREGADA'
                for update of s""", UUID.class, issueId);
        if (ids.isEmpty()) {
            return;
        }
        cambiarEstado(ids, EN_ALMACEN, null);
        movimientos(ids, "ANULACION", "SALIDA", issueId, null, recortar(nota, 500), userId);
    }

    /**
     * Lo observado en destino que se devuelve (DEVOLVER): las series elegidas, de las que salieron
     * en esa linea, quedan en cuarentena. Si la linea llevo unidades sin serie, lo que no se elija
     * sale de ahi.
     */
    @Transactional
    public void devolver(UUID issueItemId, UUID productId, UUID variantId, String modo, BigDecimal qtyLinea,
                         BigDecimal qty, List<SerieElegida> elegidas, UUID resolutionId, UUID userId, String etiqueta) {
        List<SerieElegida> lista = elegidas == null ? List.of() : elegidas;
        if (NINGUNA.equals(modo) || modo == null) {
            if (!lista.isEmpty()) {
                throw ApiException.badRequest("\"" + etiqueta + "\" no lleva número de serie.");
            }
            return;
        }
        em.flush();
        bloquearProducto(productId);
        Long conSerieLinea = jdbc.queryForObject("select coalesce(sum(" + CANTIDAD + "), 0) from serie s "
                + "join salida_item_serie sis on sis.serial_id = s.serial_id where sis.issue_item_id = ?",
                Long.class, issueItemId);
        Map<UUID, Long> tomadas = tomar(lista, productId, variantId, ENTREGADA, issueItemId, userId, etiqueta);
        long elegido = tomadas.values().stream().mapToLong(Long::longValue).sum();
        long cantidad = qty.longValueExact();
        long sinSerieLinea = Math.max(0, qtyLinea.longValue() - (conSerieLinea == null ? 0 : conSerieLinea));
        if (elegido > cantidad) {
            throw ApiException.badRequest("Elegiste " + elegido + " unidad(es) con serie de \"" + etiqueta
                    + "\" para devolver " + cantidad + ".");
        }
        if (cantidad - elegido > sinSerieLinea) {
            throw ApiException.badRequest("Indica qué números de serie de \"" + etiqueta + "\" se devuelven.");
        }
        if (tomadas.isEmpty()) {
            return;
        }
        List<UUID> ids = new ArrayList<>(tomadas.keySet());
        cambiarEstado(ids, EN_CUARENTENA, null);
        movimientos(ids, "DEVOLUCION", "RESOLUCION", resolutionId, null, null, userId);
    }

    // ------------------------------------------------------------------ ajustes y baja

    /**
     * Baja de una serie (o de un tramo de un rango) con motivo. Si estaba en el almacen, sale del
     * stock con un AJUSTE en el kardex; si estaba en cuarentena, solo cambia de estado.
     */
    @Transactional
    public void darDeBaja(UUID serialId, BajaSerieRequest r, UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("Solo Logística puede dar de baja una serie.");
        }
        String motivo = r.motivo().trim();
        Fila f = bloquear(List.of(serialId)).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Serie no encontrada."));
        if (!EN_ALMACEN.equals(f.estado()) && !EN_CUARENTENA.equals(f.estado())) {
            throw ApiException.badRequest("Solo se da de baja una serie en el almacén o en cuarentena.");
        }
        bloquearProducto(f.productId());
        Map<UUID, Long> tomadas = tomar(List.of(new SerieElegida(serialId, r.desde(), r.hasta())), f.productId(),
                f.variantId(), f.estado(), null, principal.userId(), NumeroSerie.texto(f.numero(), f.hasta()));
        long cantidad = tomadas.values().stream().mapToLong(Long::longValue).sum();
        if (EN_ALMACEN.equals(f.estado())) {
            Almacen almacen = almacenCentral.bloquear();
            BigDecimal fisico = fisico(almacen.getWarehouseId(), f.productId(), f.variantId());
            if (fisico.compareTo(BigDecimal.valueOf(cantidad)) < 0) {
                throw ApiException.badRequest("La baja supera el stock físico (" + fisico.stripTrailingZeros()
                        .toPlainString() + ").");
            }
            UUID movId = UUID.randomUUID();
            jdbc.update("""
                    insert into movimiento_inventario (inventory_movement_id, company_id, warehouse_id, product_id,
                      variant_id, movement_type, qty, reference_type, reference_id, notes, created_by)
                    values (?, ?, ?, ?, ?, 'AJUSTE', ?, 'AJUSTE', ?, ?, ?)""",
                    movId, almacen.getEmpresa().getCompanyId(), almacen.getWarehouseId(), f.productId(), f.variantId(),
                    BigDecimal.valueOf(cantidad).negate(), movId,
                    recortar("Baja de la serie " + textoDe(serialId) + ": " + motivo, 500), principal.userId());
        }
        List<UUID> ids = new ArrayList<>(tomadas.keySet());
        cambiarEstado(ids, BAJA, null);
        movimientos(ids, "BAJA", null, null, null, recortar(motivo, 500), principal.userId());
        auditoria.registrar("SERIE", serialId, "BAJA", Map.of("estado", f.estado()),
                Map.of("estado", BAJA, "serie", textoDe(serialId), "motivo", motivo), principal.userId());
    }

    // ------------------------------------------------------------------ comun

    /**
     * Bloquea y valida las series elegidas; en un rango toma solo el tramo pedido y divide el resto
     * en filas propias con el mismo estado. Devuelve id -> unidades tomadas.
     */
    private Map<UUID, Long> tomar(List<SerieElegida> elegidas, UUID productId, UUID variantId, String estado,
                                  UUID issueItemId, UUID userId, String etiqueta) {
        Map<UUID, Long> out = new LinkedHashMap<>();
        if (elegidas.isEmpty()) {
            return out;
        }
        List<UUID> ids = elegidas.stream().map(SerieElegida::serialId).toList();
        if (new HashSet<>(ids).size() != ids.size()) {
            throw ApiException.badRequest("Una serie de \"" + etiqueta + "\" está elegida dos veces.");
        }
        Map<UUID, Fila> filas = new HashMap<>();
        bloquear(ids).forEach(f -> filas.put(f.id(), f));
        Set<UUID> deLaLinea = issueItemId == null ? Set.of() : new HashSet<>(jdbc.queryForList(
                "select serial_id from salida_item_serie where issue_item_id = ?", UUID.class, issueItemId));
        for (SerieElegida el : elegidas) {
            Fila f = filas.get(el.serialId());
            boolean valida = f != null && f.productId().equals(productId) && Objects.equals(f.variantId(), variantId)
                    && estado.equals(f.estado()) && (issueItemId == null || deLaLinea.contains(f.id()));
            if (!valida) {
                throw ApiException.badRequest("Una de las series elegidas de \"" + etiqueta + "\" ya no está disponible.");
            }
            out.put(f.id(), tomarTramo(f, el, userId, etiqueta));
        }
        return out;
    }

    private long tomarTramo(Fila f, SerieElegida el, UUID userId, String etiqueta) {
        boolean conTramo = (el.desde() != null && !el.desde().isBlank()) || (el.hasta() != null && !el.hasta().isBlank());
        if (f.inicio() == null) {
            if (conTramo) {
                throw ApiException.badRequest("La serie " + f.numero() + " de \"" + etiqueta + "\" no es un rango.");
            }
            return 1;
        }
        long desde = el.desde() == null || el.desde().isBlank() ? f.inicio() : NumeroSerie.folio(el.desde());
        long hasta = el.hasta() == null || el.hasta().isBlank()
                ? (el.desde() == null || el.desde().isBlank() ? f.fin() : desde) : NumeroSerie.folio(el.hasta());
        if (desde < f.inicio() || hasta > f.fin() || desde > hasta) {
            throw ApiException.badRequest("El tramo " + desde + "-" + hasta + " de \"" + etiqueta
                    + "\" no está dentro del rango " + NumeroSerie.texto(f.numero(), f.hasta()) + ".");
        }
        if (desde == f.inicio() && hasta == f.fin()) {
            return f.cantidad();
        }
        int ancho = NumeroSerie.ancho(f.numero(), f.hasta());
        List<Nueva> partes = new ArrayList<>();
        if (desde > f.inicio()) {
            partes.add(parte(f, f.inicio(), desde - 1, ancho, userId));
        }
        if (hasta < f.fin()) {
            partes.add(parte(f, hasta + 1, f.fin(), ancho, userId));
        }
        String original = NumeroSerie.texto(f.numero(), f.hasta());
        jdbc.update("update serie set serial_number = ?, serial_to = ?, range_start = ?, range_end = ? where serial_id = ?",
                NumeroSerie.formato(desde, ancho), NumeroSerie.formato(hasta, ancho), desde, hasta, f.id());
        insertar(partes);
        List<UUID> nuevas = partes.stream().map(Nueva::id).toList();
        // Las partes siguen en las Notas de Inventario en las que estaba el rango.
        for (UUID parte : nuevas) {
            jdbc.update("insert into salida_item_serie (issue_item_id, serial_id) "
                    + "select issue_item_id, ? from salida_item_serie where serial_id = ?", parte, f.id());
        }
        movimientos(nuevas, "DIVISION", "SERIE", f.id(), f.cecoId(), recortar("Parte del rango " + original, 500), userId);
        return hasta - desde + 1;
    }

    private static Nueva parte(Fila f, long desde, long hasta, int ancho, UUID userId) {
        return new Nueva(UUID.randomUUID(), f.productId(), f.variantId(), NumeroSerie.formato(desde, ancho),
                NumeroSerie.formato(hasta, ancho), desde, hasta, f.estado(), f.cecoId(), f.receiptItemId(), f.id(),
                f.marca(), userId);
    }

    private List<Fila> bloquear(List<UUID> ids) {
        return jdbc.query("""
                select serial_id, product_id, variant_id, serial_number, serial_to, range_start, range_end, status,
                       current_ceco_id, receipt_item_id, brand
                from serie where serial_id in (%s) for update""".formatted(marcas(ids.size())),
                (rs, i) -> fila(rs), ids.toArray());
    }

    private static Fila fila(ResultSet rs) throws SQLException {
        return new Fila(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                rs.getString(4), rs.getString(5), (Long) rs.getObject(6, Long.class), (Long) rs.getObject(7, Long.class),
                rs.getString(8), rs.getObject(9, UUID.class), rs.getObject(10, UUID.class), rs.getString(11));
    }

    private String textoDe(UUID serialId) {
        return jdbc.queryForObject("select coalesce(serial_number || '-' || serial_to, serial_number) from serie "
                + "where serial_id = ?", String.class, serialId);
    }

    /** Serializa altas y salidas de series del mismo producto (numeros y rangos sin cruces). */
    private void bloquearProducto(UUID productId) {
        jdbc.queryForList("select product_id from producto where product_id = ? for update", UUID.class, productId);
    }

    BigDecimal fisico(UUID warehouseId, UUID productId, UUID variantId) {
        return jdbc.queryForObject("""
                select coalesce(sum(qty), 0) from movimiento_inventario
                where warehouse_id = ? and product_id = ? and variant_id is not distinct from ?::uuid""",
                BigDecimal.class, warehouseId, productId, variantId);
    }

    long cantidadEn(String estado, UUID productId, UUID variantId) {
        Long n = jdbc.queryForObject("select coalesce(sum(" + CANTIDAD + "), 0) from serie s "
                + "where s.status = ? and s.product_id = ? and s.variant_id is not distinct from ?::uuid",
                Long.class, estado, productId, variantId);
        return n == null ? 0 : n;
    }

    private void cambiarEstado(List<UUID> ids, String estado, UUID cecoId) {
        List<Object> args = new ArrayList<>();
        args.add(estado);
        args.add(cecoId);
        args.addAll(ids);
        jdbc.update("update serie set status = ?, current_ceco_id = ?::uuid where serial_id in (" + marcas(ids.size()) + ")",
                args.toArray());
    }

    private void insertar(List<Nueva> nuevas) {
        if (nuevas.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                insert into serie (serial_id, product_id, variant_id, serial_number, serial_to, range_start, range_end,
                  status, current_ceco_id, receipt_item_id, parent_serial_id, brand, created_by)
                values (?, ?, ?::uuid, ?, ?, ?, ?, ?, ?::uuid, ?::uuid, ?::uuid, ?, ?)""", nuevas, 50, (ps, n) -> {
            ps.setObject(1, n.id());
            ps.setObject(2, n.productId());
            ps.setObject(3, n.variantId());
            ps.setString(4, n.numero());
            ps.setString(5, n.hasta());
            ps.setObject(6, n.inicio(), java.sql.Types.BIGINT);
            ps.setObject(7, n.fin(), java.sql.Types.BIGINT);
            ps.setString(8, n.estado());
            ps.setObject(9, n.cecoId());
            ps.setObject(10, n.receiptItemId());
            ps.setObject(11, n.padre());
            ps.setString(12, n.marca());
            ps.setObject(13, n.userId());
        });
    }

    private void movimientos(List<UUID> ids, String tipo, String referenceType, UUID referenceId, UUID cecoId,
                             String notas, UUID userId) {
        if (ids.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                insert into serie_movimiento (serial_movement_id, serial_id, movement_type, reference_type, reference_id,
                  ceco_id, notes, created_by)
                values (?, ?, ?, ?, ?::uuid, ?::uuid, ?, ?)""", ids, 50, (ps, id) -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, id);
            ps.setString(3, tipo);
            ps.setString(4, referenceType);
            ps.setObject(5, referenceId);
            ps.setObject(6, cecoId);
            ps.setString(7, notas);
            ps.setObject(8, userId);
        });
    }

    static String marcas(int n) {
        return String.join(", ", Collections.nCopies(n, "?"));
    }

    private static String recortar(String texto, int max) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        String t = texto.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
