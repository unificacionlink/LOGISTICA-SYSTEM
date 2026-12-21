package com.tdem.logistica.modules.series;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.modules.series.dto.*;
import com.tdem.logistica.modules.stock.AlmacenCentral;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * Consultas de series (DEC-L125): buscador con su historial, las disponibles para despachar y
 * las que salieron en cada linea de una Nota de Inventario.
 */
@Service
@Transactional(readOnly = true)
public class ConsultaSeriesService {

    private static final Set<String> ESTADOS = Set.of(SerieService.EN_ALMACEN, SerieService.ENTREGADA,
            SerieService.EN_CUARENTENA, SerieService.BAJA);
    private static final int TOPE = 300;

    private final JdbcTemplate jdbc;
    private final AlmacenCentral almacenCentral;

    public ConsultaSeriesService(JdbcTemplate jdbc, AlmacenCentral almacenCentral) {
        this.jdbc = jdbc;
        this.almacenCentral = almacenCentral;
    }

    /** Lo que hay en el almacen de un producto con serie: las series y cuanto queda sin serie. */
    public record Disponibles(List<SerieDisponibleDto> series, BigDecimal sinSerie) {
    }

    static void exigirLectura(UsuarioPrincipal p) {
        if (!p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN, Roles.GERENCIA, Roles.PYC)) {
            throw ApiException.forbidden("No tienes acceso a las series.");
        }
    }

    private static final String SELECT = """
            select s.serial_id, coalesce(s.serial_number || '-' || s.serial_to, s.serial_number), s.status,
                   %s, coalesce(v.internal_variant_code, p.sku_base), p.name, v.attribute_value, c.code, c.name,
                   coalesce(s.brand, p.brand), o.order_code, pr.legal_name, s.created_at
            from serie s
            join producto p on p.product_id = s.product_id
            left join producto_variante v on v.variant_id = s.variant_id
            left join ceco c on c.ceco_id = s.current_ceco_id
            left join recepcion_item ri on ri.receipt_item_id = s.receipt_item_id
            left join orden_item oi on oi.order_item_id = ri.order_item_id
            left join orden_abastecimiento o on o.order_id = oi.order_id
            left join proveedor pr on pr.supplier_id = o.supplier_id
            """.formatted(SerieService.CANTIDAD);

    private static SerieDto serie(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SerieDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                rs.getString(11), rs.getString(12), rs.getTimestamp(13).toInstant());
    }

    /**
     * Busca por numero de serie (o un folio dentro de un rango), SKU, producto, CECO u OC.
     * Sin texto, las ultimas registradas.
     */
    public List<SerieDto> buscar(String q, String estado, UsuarioPrincipal principal) {
        exigirLectura(principal);
        String texto = q == null ? "" : q.trim().toUpperCase(Locale.ROOT);
        if (estado != null && !estado.isBlank() && !ESTADOS.contains(estado)) {
            throw ApiException.badRequest("Estado de serie inválido.");
        }
        StringBuilder sql = new StringBuilder(SELECT).append(" where true");
        List<Object> args = new ArrayList<>();
        if (estado != null && !estado.isBlank()) {
            sql.append(" and s.status = ?");
            args.add(estado);
        }
        if (!texto.isEmpty()) {
            String like = "%" + texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            sql.append(" and (upper(s.serial_number) like ? or upper(coalesce(v.internal_variant_code, p.sku_base)) like ?"
                    + " or upper(p.name) like ? or upper(coalesce(c.code, '')) like ? or upper(coalesce(o.order_code, '')) like ?");
            Collections.addAll(args, like, like, like, like, like);
            if (texto.chars().allMatch(Character::isDigit) && texto.length() <= NumeroSerie.MAX_DIGITOS) {
                sql.append(" or (s.range_start <= ? and s.range_end >= ?)");
                long folio = Long.parseLong(texto);
                Collections.addAll(args, folio, folio);
            }
            sql.append(")");
        }
        sql.append(" order by s.created_at desc, s.serial_number limit ").append(TOPE);
        return jdbc.query(sql.toString(), (rs, i) -> serie(rs), args.toArray());
    }

    /** La serie y su historial; si salio de dividir un rango, tambien el de ese rango hasta entonces. */
    public SerieDetalleDto detalle(UUID serialId, UsuarioPrincipal principal) {
        exigirLectura(principal);
        SerieDto serie = jdbc.query(SELECT + " where s.serial_id = ?", (rs, i) -> serie(rs), serialId).stream()
                .findFirst().orElseThrow(() -> ApiException.notFound("Serie no encontrada."));
        List<SerieDetalleDto.Movimiento> movimientos = jdbc.query("""
                with recursive linaje as (
                  select serial_id, parent_serial_id, null::timestamptz as hasta from serie where serial_id = ?
                  union all
                  select p.serial_id, p.parent_serial_id, h.created_at
                  from linaje l join serie h on h.serial_id = l.serial_id join serie p on p.serial_id = l.parent_serial_id
                )
                select m.created_at, m.movement_type,
                       case m.reference_type
                         when 'RECEPCION' then (select o.order_code from recepcion r
                                                join orden_abastecimiento o on o.order_id = r.order_id
                                                where r.receipt_id = m.reference_id)
                         when 'SALIDA' then (select n.inventory_note_code from nota_inventario n where n.issue_id = m.reference_id)
                         when 'RESOLUCION' then (select n.inventory_note_code from resolucion_destino rd
                                                 join envio e on e.shipment_id = rd.shipment_id
                                                 join nota_inventario n on n.inventory_note_id = e.inventory_note_id
                                                 where rd.resolution_id = m.reference_id)
                         when 'SERIE' then (select coalesce(x.serial_number || '-' || x.serial_to, x.serial_number)
                                            from serie x where x.serial_id = m.reference_id)
                       end,
                       case when m.reference_type = 'SALIDA' then (select r.request_code from salida sa
                                                join requerimiento r on r.request_id = sa.request_id
                                                where sa.issue_id = m.reference_id) end,
                       c.code, u.display_name, m.notes
                from linaje l
                join serie_movimiento m on m.serial_id = l.serial_id and (l.hasta is null or m.created_at <= l.hasta)
                left join ceco c on c.ceco_id = m.ceco_id
                join usuario u on u.user_id = m.created_by
                order by m.created_at, m.serial_movement_id""", (rs, i) -> new SerieDetalleDto.Movimiento(
                rs.getTimestamp(1).toInstant(), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7)), serialId);
        return new SerieDetalleDto(serie, movimientos);
    }

    /**
     * Para despachar: por "productId|variantId" de cada producto con serie, las series en el
     * almacen y lo que queda sin serie (fisico - series EN_ALMACEN). Dos consultas en total.
     */
    public Map<String, Disponibles> disponibles(Collection<UUID> productIds) {
        Map<String, Disponibles> out = new HashMap<>();
        if (productIds.isEmpty()) {
            return out;
        }
        List<Object> ids = new ArrayList<>(new LinkedHashSet<>(productIds));
        Map<String, List<SerieDisponibleDto>> series = new HashMap<>();
        Map<String, Long> conSerie = new HashMap<>();
        jdbc.query("""
                select s.product_id, s.variant_id, s.serial_id, s.serial_number, s.serial_to, %s, coalesce(s.brand, p.brand)
                from serie s join producto p on p.product_id = s.product_id
                where s.status = 'EN_ALMACEN' and s.product_id in (%s)
                order by s.range_start nulls first, s.serial_number""".formatted(SerieService.CANTIDAD,
                SerieService.marcas(ids.size())), rs -> {
            String clave = clave(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
            String hasta = rs.getString(5);
            BigDecimal cantidad = rs.getBigDecimal(6);
            series.computeIfAbsent(clave, k -> new ArrayList<>()).add(new SerieDisponibleDto(rs.getObject(3, UUID.class),
                    NumeroSerie.texto(rs.getString(4), hasta), hasta == null ? null : rs.getString(4), hasta, cantidad,
                    rs.getString(7)));
            conSerie.merge(clave, cantidad.longValue(), Long::sum);
        }, ids.toArray());
        List<Object> args = new ArrayList<>();
        args.add(almacenCentral.obtener().getWarehouseId());
        args.addAll(ids);
        jdbc.query("""
                select m.product_id, m.variant_id, coalesce(sum(m.qty), 0)
                from movimiento_inventario m join producto p on p.product_id = m.product_id
                where m.warehouse_id = ? and m.product_id in (%s) and p.serial_mode <> 'NINGUNA'
                group by m.product_id, m.variant_id""".formatted(SerieService.marcas(ids.size())), rs -> {
            String clave = clave(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
            BigDecimal sin = rs.getBigDecimal(3).subtract(BigDecimal.valueOf(conSerie.getOrDefault(clave, 0L)))
                    .max(BigDecimal.ZERO);
            out.put(clave, new Disponibles(series.getOrDefault(clave, List.of()), sin));
        }, args.toArray());
        series.forEach((clave, lista) -> out.putIfAbsent(clave, new Disponibles(lista, BigDecimal.ZERO)));
        return out;
    }

    public static String clave(UUID productId, UUID variantId) {
        return productId + "|" + variantId;
    }

    /** Las series de cada linea de Nota de Inventario, en una consulta. */
    public Map<UUID, List<SerieNotaDto>> deLineas(Collection<UUID> issueItemIds) {
        Map<UUID, List<SerieNotaDto>> out = new HashMap<>();
        if (issueItemIds.isEmpty()) {
            return out;
        }
        List<Object> ids = new ArrayList<>(issueItemIds);
        jdbc.query("""
                select sis.issue_item_id, s.serial_id, coalesce(s.serial_number || '-' || s.serial_to, s.serial_number),
                       s.status, %s
                from salida_item_serie sis join serie s on s.serial_id = sis.serial_id
                where sis.issue_item_id in (%s)
                order by s.range_start nulls first, s.serial_number""".formatted(SerieService.CANTIDAD,
                SerieService.marcas(ids.size())), rs -> {
            out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(new SerieNotaDto(
                    rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getBigDecimal(5)));
        }, ids.toArray());
        return out;
    }

    /**
     * Series registradas en cada linea de recepcion (para mostrar la recepcion). Los rangos que se
     * dividieron al despachar se vuelven a juntar.
     */
    public Map<UUID, List<String>> deRecepciones(Collection<UUID> receiptItemIds) {
        Map<UUID, List<String>> out = new HashMap<>();
        if (receiptItemIds.isEmpty()) {
            return out;
        }
        List<Object> ids = new ArrayList<>(receiptItemIds);
        Map<UUID, List<Object[]>> filas = new LinkedHashMap<>();
        jdbc.query("""
                select s.receipt_item_id, s.serial_number, s.serial_to, s.range_start, s.range_end
                from serie s where s.receipt_item_id in (%s)
                order by s.range_start nulls first, s.serial_number""".formatted(SerieService.marcas(ids.size())),
                rs -> {
                    filas.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(new Object[]{
                            rs.getString(2), rs.getString(3), rs.getObject(4, Long.class), rs.getObject(5, Long.class)});
                }, ids.toArray());
        filas.forEach((id, lista) -> out.put(id, juntar(lista)));
        return out;
    }

    private static List<String> juntar(List<Object[]> filas) {
        List<String> out = new ArrayList<>();
        String desde = null;
        String hasta = null;
        Long fin = null;
        for (Object[] f : filas) {
            if (f[2] == null) {
                out.add((String) f[0]);
                continue;
            }
            if (fin != null && (Long) f[2] == fin + 1) {
                hasta = (String) f[1];
                fin = (Long) f[3];
                continue;
            }
            if (desde != null) {
                out.add(NumeroSerie.texto(desde, hasta));
            }
            desde = (String) f[0];
            hasta = (String) f[1];
            fin = (Long) f[3];
        }
        if (desde != null) {
            out.add(NumeroSerie.texto(desde, hasta));
        }
        return out;
    }
}
