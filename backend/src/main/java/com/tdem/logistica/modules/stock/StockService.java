package com.tdem.logistica.modules.stock;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.entity.*;
import com.tdem.logistica.modules.stock.dto.*;
import com.tdem.logistica.repository.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;

/**
 * Stock del almacen central del grupo (DEC-L045: lo maneja TDEM y atiende a
 * las tres empresas). El saldo disponible (kardex - reservas activas) se
 * calcula aqui, no con una funcion SQL (mismo patron que DEC-L008).
 *
 * DEC-L018: al aprobarse un requerimiento {@link #reservarDisponible} aparta
 * solo lo que hay; el faltante lo toma Compras (DEC-L039).
 */
@Service
@Transactional(readOnly = true)
public class StockService {

    /** Todos los SKU activos (o con saldo) con su fisico, reservado y minimo, en una sola consulta. */
    private static final String SQL_SALDOS = """
            with fis as (
                select variant_id, sum(qty) q, max(created_at) ult
                  from movimiento_inventario where warehouse_id = ? group by variant_id),
            res as (
                select variant_id, sum(qty_reserved) q
                  from reserva_stock where warehouse_id = ? and status = 'RESERVADA' group by variant_id),
            cua as (
                -- Devuelto desde destino y recibido en cuarentena (ALM-03): no es disponible.
                select si.variant_id, sum(r.qty) q
                  from resolucion_destino r join salida_item si on si.issue_item_id = r.issue_item_id
                 where r.status = 'RECIBIDA_OBSERVADA' group by si.variant_id),
            ser as (
                -- DEC-L125: unidades con serie en el almacen (un rango cuenta sus folios).
                select s.variant_id, sum(case when s.range_start is null then 1 else s.range_end - s.range_start + 1 end) q
                  from serie s where s.status = 'EN_ALMACEN' group by s.variant_id)
            select v.variant_id, p.product_id, p.sku_base, p.name, v.attribute_value, v.internal_variant_code,
                   t.product_type_id, t.name, f.family_id, f.name, u.code,
                   coalesce(fis.q, 0), coalesce(res.q, 0), sm.min_qty, fis.ult, coalesce(cua.q, 0), sm.max_qty,
                   p.serial_mode, coalesce(ser.q, 0)
              from producto_variante v
              join producto p on p.product_id = v.product_id
              join familia_producto f on f.family_id = p.family_id
              join tipo_producto t on t.product_type_id = f.product_type_id
              join unidad_medida u on u.uom_id = p.base_uom_id
              left join fis on fis.variant_id = v.variant_id
              left join res on res.variant_id = v.variant_id
              left join cua on cua.variant_id = v.variant_id
              left join ser on ser.variant_id = v.variant_id
              left join stock_minimo sm on sm.warehouse_id = ? and sm.variant_id = v.variant_id
             where ((v.active and p.active) or coalesce(fis.q, 0) <> 0 or coalesce(res.q, 0) <> 0
                    or coalesce(cua.q, 0) <> 0)
            """;

    private static final RowMapper<SaldoStockDto> SALDO = (rs, n) -> {
        BigDecimal fisico = rs.getBigDecimal(12);
        BigDecimal reservado = rs.getBigDecimal(13);
        Timestamp ult = rs.getTimestamp(15);
        return new SaldoStockDto(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getObject(7, UUID.class), rs.getString(8),
                rs.getObject(9, UUID.class), rs.getString(10), rs.getString(11), fisico, reservado,
                fisico.subtract(reservado), rs.getBigDecimal(14), ult != null ? ult.toInstant() : null,
                rs.getBigDecimal(16), rs.getBigDecimal(17), rs.getString(18), rs.getBigDecimal(19));
    };

    private final RequerimientoItemRepository requerimientoItemRepository;
    private final MovimientoInventarioRepository movimientoInventarioRepository;
    private final ReservaStockRepository reservaStockRepository;
    private final ProductoVarianteRepository productoVarianteRepository;
    private final UsuarioRepository usuarioRepository;
    private final AlmacenCentral almacenCentral;
    private final JdbcTemplate jdbc;

    public StockService(
            RequerimientoItemRepository requerimientoItemRepository,
            MovimientoInventarioRepository movimientoInventarioRepository,
            ReservaStockRepository reservaStockRepository,
            ProductoVarianteRepository productoVarianteRepository,
            UsuarioRepository usuarioRepository,
            AlmacenCentral almacenCentral,
            JdbcTemplate jdbc) {
        this.requerimientoItemRepository = requerimientoItemRepository;
        this.movimientoInventarioRepository = movimientoInventarioRepository;
        this.reservaStockRepository = reservaStockRepository;
        this.productoVarianteRepository = productoVarianteRepository;
        this.usuarioRepository = usuarioRepository;
        this.almacenCentral = almacenCentral;
        this.jdbc = jdbc;
    }

    /**
     * Disponible (fisico - reservado) por variante en el almacen central, en una
     * consulta. Una variante sin movimientos no aparece (= 0). Vacio si no hay
     * almacen central. Lo ve quien pide al armar su requerimiento.
     */
    public Map<UUID, BigDecimal> disponiblesCentral() {
        Map<UUID, BigDecimal> out = new HashMap<>();
        almacenCentral.buscar().ifPresent(a -> jdbc.query("""
                with fis as (
                    select variant_id, sum(qty) q
                      from movimiento_inventario where warehouse_id = ? group by variant_id),
                res as (
                    select variant_id, sum(qty_reserved) q
                      from reserva_stock where warehouse_id = ? and status = 'RESERVADA' group by variant_id)
                select fis.variant_id, fis.q - coalesce(res.q, 0)
                  from fis left join res on res.variant_id = fis.variant_id""",
                rs -> {
                    out.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2).max(BigDecimal.ZERO));
                }, a.getWarehouseId(), a.getWarehouseId()));
        return out;
    }

    static void exigirLogisticaOAdmin(UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("No tienes permiso para gestionar stock.");
        }
    }

    /**
     * Aparta, por item, min(saldo disponible, cantidad solicitada) del almacen
     * central del grupo, sea cual sea la empresa del requerimiento (DEC-L045).
     * Lo llama la aprobacion dentro de su transaccion. Bloquea la fila del
     * almacen: dos aprobaciones simultaneas no pueden apartar el mismo stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reservarDisponible(Requerimiento r) {
        reservarDisponible(r, null);
    }

    /**
     * Igual, solo para {@code soloItems} (null = todos): un item que se agrega a un REQ ya
     * aprobado, como el SKU de una solicitud de alta (DEC-L107).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reservarDisponible(Requerimiento r, java.util.Set<UUID> soloItems) {
        Almacen almacen = almacenCentral.bloquear();
        List<RequerimientoItem> items = requerimientoItemRepository.findByRequerimiento(r.getRequestId()).stream()
                .filter(i -> soloItems == null || soloItems.contains(i.getRequestItemId())).toList();
        // Saldo de todos los productos del REQ en una consulta (DEC-L074), no dos por item.
        Map<String, BigDecimal> saldo = saldosDelRequerimiento(almacen, r.getRequestId());
        List<ReservaStock> reservas = new ArrayList<>();
        for (RequerimientoItem item : items) {
            // DEC-L054: las unidades que el solicitante sugirio para la caja chica del
            // proyecto no apartan stock; Logistica decide en Necesidades si usa el almacen.
            BigDecimal normal = item.getQtyRequested().subtract(item.getPettyCashQty());
            if (normal.signum() <= 0) {
                continue;
            }
            UUID variantId = item.getVariante() != null ? item.getVariante().getVariantId() : null;
            String clave = claveSaldo(item.getProducto().getProductId(), variantId);
            BigDecimal aReservar = saldo.getOrDefault(clave, BigDecimal.ZERO).min(normal);
            if (aReservar.signum() <= 0) {
                continue;
            }
            // Dos items del mismo producto: el segundo ve lo que aparto el primero.
            saldo.merge(clave, aReservar.negate(), BigDecimal::add);
            ReservaStock reserva = new ReservaStock();
            reserva.setReservationId(UUID.randomUUID());
            reserva.setRequerimientoItem(item);
            reserva.setAlmacen(almacen);
            reserva.setProducto(item.getProducto());
            reserva.setVariante(item.getVariante());
            reserva.setQtyReserved(aReservar);
            reserva.setStatus("RESERVADA");
            reservas.add(reserva);
        }
        reservaStockRepository.insertarTodos(reservas);
    }

    private static String claveSaldo(UUID productId, UUID variantId) {
        return productId + "|" + (variantId != null ? variantId : "");
    }

    /**
     * Disponible (kardex - reservado activo) en el almacen de cada producto +
     * variante de los items del REQ, en una consulta. Mismo criterio que
     * {@link #saldoDisponible}: la variante nula solo cuenta movimientos sin variante.
     */
    private Map<String, BigDecimal> saldosDelRequerimiento(Almacen almacen, UUID requestId) {
        Map<String, BigDecimal> out = new HashMap<>();
        jdbc.query("""
                with clave as (
                    select distinct product_id, variant_id from requerimiento_item where request_id = ?),
                fis as (
                    select m.product_id, m.variant_id, sum(m.qty) q
                      from movimiento_inventario m
                      join clave c on c.product_id = m.product_id and c.variant_id is not distinct from m.variant_id
                     where m.warehouse_id = ? group by m.product_id, m.variant_id),
                res as (
                    select r.product_id, r.variant_id, sum(r.qty_reserved) q
                      from reserva_stock r
                      join clave c on c.product_id = r.product_id and c.variant_id is not distinct from r.variant_id
                     where r.warehouse_id = ? and r.status = 'RESERVADA' group by r.product_id, r.variant_id)
                select c.product_id, c.variant_id, coalesce(fis.q, 0) - coalesce(res.q, 0)
                  from clave c
                  left join fis on fis.product_id = c.product_id and fis.variant_id is not distinct from c.variant_id
                  left join res on res.product_id = c.product_id and res.variant_id is not distinct from c.variant_id""",
                rs -> {
                    out.put(claveSaldo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), rs.getBigDecimal(3));
                }, requestId, almacen.getWarehouseId(), almacen.getWarehouseId());
        return out;
    }

    /**
     * Aparta del almacen central para el item hasta {@code maximo} (Logistica
     * elige "Usar stock" en una necesidad, DEC-L054). Devuelve lo reservado.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal reservarParaItem(RequerimientoItem item, BigDecimal maximo) {
        Almacen almacen = almacenCentral.bloquear();
        UUID variantId = item.getVariante() != null ? item.getVariante().getVariantId() : null;
        BigDecimal aReservar = saldoDisponible(almacen, item.getProducto().getProductId(), variantId).min(maximo);
        if (aReservar.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        ReservaStock reserva = new ReservaStock();
        reserva.setReservationId(UUID.randomUUID());
        reserva.setRequerimientoItem(item);
        reserva.setAlmacen(almacen);
        reserva.setProducto(item.getProducto());
        reserva.setVariante(item.getVariante());
        reserva.setQtyReserved(aReservar);
        reserva.setStatus("RESERVADA");
        reservaStockRepository.insertar(reserva);
        return aReservar;
    }

    /** Disponible (fisico - reservado) del almacen central por variante, en una consulta. */
    public Map<UUID, BigDecimal> disponibles(Collection<UUID> variantIds) {
        Map<UUID, BigDecimal> out = new HashMap<>();
        if (variantIds.isEmpty()) {
            return out;
        }
        UUID almacen = almacenCentral.obtener().getWarehouseId();
        String marcas = String.join(",", Collections.nCopies(variantIds.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(almacen);
        args.add(almacen);
        args.addAll(variantIds);
        jdbc.query("""
                select v.variant_id,
                       coalesce((select sum(m.qty) from movimiento_inventario m
                                  where m.warehouse_id = ? and m.variant_id = v.variant_id), 0)
                     - coalesce((select sum(r.qty_reserved) from reserva_stock r
                                  where r.warehouse_id = ? and r.variant_id = v.variant_id and r.status = 'RESERVADA'), 0)
                  from producto_variante v where v.variant_id in (%s)""".formatted(marcas), rs -> {
            out.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2).max(BigDecimal.ZERO));
        }, args.toArray());
        return out;
    }

    /** Todo el catalogo con su stock: la pantalla filtra (con stock, sin stock, bajo minimo). */
    public List<SaldoStockDto> listarSaldos(UsuarioPrincipal principal) {
        exigirLogisticaOAdmin(principal);
        return saldos(almacenCentral.obtener().getWarehouseId());
    }

    /** Saldos del almacen, para la pantalla y la carga por Excel. */
    List<SaldoStockDto> saldos(UUID warehouseId) {
        return jdbc.query(SQL_SALDOS + " order by v.internal_variant_code", SALDO, warehouseId, warehouseId, warehouseId);
    }

    private SaldoStockDto saldo(UUID warehouseId, UUID variantId) {
        return jdbc.query(SQL_SALDOS + " and v.variant_id = ?", SALDO, warehouseId, warehouseId, warehouseId, variantId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Producto no encontrado."));
    }

    /** Kardex del SKU: cada entrada, salida y ajuste con su documento, motivo y usuario. */
    public KardexDto kardex(UUID variantId, UsuarioPrincipal principal) {
        exigirLogisticaOAdmin(principal);
        UUID almacen = almacenCentral.obtener().getWarehouseId();
        SaldoStockDto saldo = saldo(almacen, variantId);
        record Fila(Timestamp fecha, String tipo, String origen, BigDecimal qty, String referencia, String empresa,
                    String motivo, String usuario) {
        }
        List<Fila> filas = jdbc.query("""
                select m.created_at, m.movement_type, m.reference_type, m.qty,
                       case m.reference_type
                         when 'RECEPCION' then (select o.order_code || ' · recepcion ' || rc.receipt_number
                                                  from recepcion rc join orden_abastecimiento o on o.order_id = rc.order_id
                                                 where rc.receipt_id = m.reference_id)
                         when 'SALIDA' then (select ni.inventory_note_code from nota_inventario ni
                                              where ni.issue_id = m.reference_id)
                         when 'CAJA_CHICA' then (select cc.petty_cash_code from caja_chica_ref cc
                                                  where cc.petty_cash_ref_id = m.reference_id)
                         when 'CARGA_STOCK' then (select cs.code from carga_stock cs where cs.stock_load_id = m.reference_id)
                       end,
                       e.code, m.notes, u.display_name
                  from movimiento_inventario m
                  join empresa e on e.company_id = m.company_id
                  join usuario u on u.user_id = m.created_by
                 where m.warehouse_id = ? and m.variant_id = ?
                 order by m.created_at, (m.qty < 0), m.inventory_movement_id""",
                (rs, n) -> new Fila(rs.getTimestamp(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)),
                almacen, variantId);
        List<KardexDto.Movimiento> movimientos = new ArrayList<>(filas.size());
        BigDecimal acumulado = BigDecimal.ZERO;
        for (Fila f : filas) {
            acumulado = acumulado.add(f.qty());
            movimientos.add(new KardexDto.Movimiento(f.fecha().toInstant(), f.tipo(), f.origen(), f.qty(), acumulado,
                    f.referencia(), f.empresa(), f.motivo(), f.usuario()));
        }
        Collections.reverse(movimientos);
        return new KardexDto(saldo, movimientos);
    }

    /** Ajuste manual con signo y motivo; no deja el fisico en negativo. */
    @Transactional
    public SaldoStockDto registrarAjuste(AjusteStockRequest request, UsuarioPrincipal principal) {
        exigirLogisticaOAdmin(principal);
        if (request.qty().signum() == 0) {
            throw ApiException.badRequest("La cantidad no puede ser cero.");
        }
        if (request.qty().stripTrailingZeros().scale() > 3) {
            throw ApiException.badRequest("Usa como maximo 3 decimales.");
        }
        Usuario usuario = usuarioRepository.findById(principal.userId())
                .orElseThrow(() -> ApiException.unauthorized("Sesion invalida."));
        Almacen almacen = almacenCentral.bloquear();
        ProductoVariante variante = productoVarianteRepository.findActivasPorId(List.of(request.variantId())).stream()
                .findFirst().orElseThrow(() -> ApiException.badRequest("El producto seleccionado ya no esta disponible."));

        BigDecimal fisico = movimientoInventarioRepository.sumarKardex(almacen.getWarehouseId(),
                variante.getProducto().getProductId(), variante.getVariantId());
        if (fisico.add(request.qty()).signum() < 0) {
            throw ApiException.badRequest("La salida supera el stock fisico (" + fisico.stripTrailingZeros().toPlainString() + ").");
        }
        if (request.qty().signum() < 0) {
            // DEC-L125: un ajuste no retira unidades con serie; se dan de baja desde su serie.
            seriesEnAlmacen(almacen.getWarehouseId(), variante, fisico.add(request.qty()));
        }

        MovimientoInventario mov = new MovimientoInventario();
        UUID movId = UUID.randomUUID();
        mov.setInventoryMovementId(movId);
        mov.setEmpresa(almacen.getEmpresa());
        mov.setAlmacen(almacen);
        mov.setProducto(variante.getProducto());
        mov.setVariante(variante);
        mov.setMovementType("AJUSTE");
        mov.setQty(request.qty());
        mov.setReferenceType("AJUSTE");
        mov.setReferenceId(movId);
        mov.setNotes(request.motivo().trim());
        mov.setCreatedBy(usuario);
        movimientoInventarioRepository.saveAndFlush(mov);
        return saldo(almacen.getWarehouseId(), variante.getVariantId());
    }

    private void seriesEnAlmacen(UUID warehouseId, ProductoVariante variante, BigDecimal nuevoFisico) {
        Long conSerie = jdbc.queryForObject("""
                select coalesce(sum(case when range_start is null then 1 else range_end - range_start + 1 end), 0)
                from serie where status = 'EN_ALMACEN' and variant_id = ?""", Long.class, variante.getVariantId());
        if (conSerie != null && conSerie > 0 && nuevoFisico.compareTo(BigDecimal.valueOf(conSerie)) < 0) {
            throw ApiException.badRequest("Hay " + conSerie + " unidad(es) con serie en el almacen: para retirarlas, "
                    + "da de baja su serie desde Stock > Series.");
        }
    }

    /** Solo el minimo: conserva el maximo que hubiera. */
    @Transactional
    public SaldoStockDto fijarMinimo(UUID variantId, BigDecimal minimo, UsuarioPrincipal principal) {
        UUID almacen = exigirVarianteDelCentral(variantId, principal);
        guardarMinimo(almacen, variantId, minimo, principal.userId());
        return saldo(almacen, variantId);
    }

    /** Minimo y maximo del SKU en el almacen central (DEC-L124); null quita cada uno. */
    @Transactional
    public SaldoStockDto fijarMinMax(UUID variantId, BigDecimal minimo, BigDecimal maximo, UsuarioPrincipal principal) {
        if (minimo != null && maximo != null && maximo.compareTo(minimo) < 0) {
            throw ApiException.badRequest("El maximo no puede ser menor que el minimo.");
        }
        UUID almacen = exigirVarianteDelCentral(variantId, principal);
        guardarMinMax(almacen, variantId, minimo, maximo, principal.userId());
        return saldo(almacen, variantId);
    }

    private UUID exigirVarianteDelCentral(UUID variantId, UsuarioPrincipal principal) {
        exigirLogisticaOAdmin(principal);
        UUID almacen = almacenCentral.obtener().getWarehouseId();
        if (productoVarianteRepository.findActivasPorId(List.of(variantId)).isEmpty()) {
            throw ApiException.badRequest("El producto seleccionado ya no esta disponible.");
        }
        return almacen;
    }

    /** Fija el minimo y deja el maximo como estaba (la carga por Excel solo trae minimo). */
    void guardarMinimo(UUID warehouseId, UUID variantId, BigDecimal minimo, UUID userId) {
        BigDecimal maximo = jdbc.query("select max_qty from stock_minimo where warehouse_id = ? and variant_id = ?",
                rs -> rs.next() ? rs.getBigDecimal(1) : null, warehouseId, variantId);
        if (minimo != null && maximo != null && maximo.compareTo(minimo) < 0) {
            maximo = null;  // un minimo nuevo por encima del maximo lo deja sin efecto
        }
        guardarMinMax(warehouseId, variantId, minimo, maximo, userId);
    }

    private void guardarMinMax(UUID warehouseId, UUID variantId, BigDecimal minimo, BigDecimal maximo, UUID userId) {
        if (minimo == null && maximo == null) {
            jdbc.update("delete from stock_minimo where warehouse_id = ? and variant_id = ?", warehouseId, variantId);
            return;
        }
        jdbc.update("""
                insert into stock_minimo (warehouse_id, variant_id, min_qty, max_qty, updated_by, updated_at)
                values (?, ?, ?, ?, ?, now())
                on conflict (warehouse_id, variant_id)
                do update set min_qty = excluded.min_qty, max_qty = excluded.max_qty,
                              updated_by = excluded.updated_by, updated_at = now()""",
                warehouseId, variantId, minimo, maximo, userId);
    }

    private BigDecimal saldoDisponible(Almacen almacen, UUID productId, UUID variantId) {
        BigDecimal kardex = movimientoInventarioRepository.sumarKardex(almacen.getWarehouseId(), productId, variantId);
        BigDecimal reservado = reservaStockRepository.sumarReservadoActivo(almacen.getWarehouseId(), productId, variantId);
        return kardex.subtract(reservado);
    }
}
