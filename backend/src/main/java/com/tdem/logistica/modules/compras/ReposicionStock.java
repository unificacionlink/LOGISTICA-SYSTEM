package com.tdem.logistica.modules.compras;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.entity.Consolidacion;
import com.tdem.logistica.modules.compras.dto.ReposicionDto;
import com.tdem.logistica.modules.stock.AlmacenCentral;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DEC-L129: reposicion de stock al pedir cotizacion. El sistema sugiere y
 * Logistica decide: la compra de un consolidado puede llevar, ademas de lo que
 * piden los requerimientos, unidades para volver el almacen central a su
 * maximo (o a su minimo si no tiene maximo). Nunca se compra sola.
 */
@Component
public class ReposicionStock {

    /** Tope por linea: el mismo que admite la columna (numeric 14,3). */
    private static final BigDecimal TOPE = new BigDecimal("99999999999");

    private final NamedParameterJdbcTemplate named;
    private final AlmacenCentral almacenCentral;

    public ReposicionStock(NamedParameterJdbcTemplate named, AlmacenCentral almacenCentral) {
        this.named = named;
        this.almacenCentral = almacenCentral;
    }

    /**
     * Una consulta para todos: disponible (fisico - reservado), minimo y maximo
     * del almacen central, y lo que ya viene para stock libre de ese producto:
     * reposicion de otros consolidados aun sin OC, la parte de stock de las OC
     * por consolidado que falta recibir y las OC directas pendientes.
     */
    public Map<UUID, ReposicionDto> calcular(Collection<Consolidacion> consolidados) {
        Map<UUID, ReposicionDto> out = new HashMap<>();
        List<UUID> variantes = consolidados.stream()
                .filter(c -> c.getVariante() != null)
                .map(c -> c.getVariante().getVariantId()).distinct().toList();
        Map<UUID, BigDecimal[]> stock = new HashMap<>();
        if (!variantes.isEmpty()) {
            named.query("""
                    with fis as (
                      select variant_id, sum(qty) q from movimiento_inventario
                       where warehouse_id = :almacen and variant_id in (:v) group by variant_id),
                    res as (
                      select variant_id, sum(qty_reserved) q from reserva_stock
                       where warehouse_id = :almacen and status = 'RESERVADA' and variant_id in (:v) group by variant_id),
                    sin_oc as (
                      select variant_id, sum(restock_qty) q from consolidacion
                       where status in ('EN_COTIZACION', 'ADJUDICADA') and variant_id in (:v) group by variant_id),
                    pedido as (
                      select oi.consolidation_id, oi.variant_id, oi.request_item_id,
                             sum(oi.qty_ordered) pedido, coalesce(sum(rec.q), 0) recibido
                        from orden_item oi join orden_abastecimiento o on o.order_id = oi.order_id
                        left join (select order_item_id, sum(qty_received) q from recepcion_item
                                    group by order_item_id) rec on rec.order_item_id = oi.order_item_id
                       where o.status not in ('ANULADA', 'CERRADA', 'RECEPCION_COMPLETA')
                         and oi.variant_id in (:v)
                       group by oi.consolidation_id, oi.variant_id, oi.request_item_id),
                    en_oc as (
                      select p.variant_id,
                             sum(case when p.consolidation_id is null
                                      then greatest(p.pedido - p.recibido, 0)
                                      else greatest(greatest(p.pedido - c.total_qty, 0)
                                                    - greatest(p.recibido - c.total_qty, 0), 0) end) q
                        from pedido p left join consolidacion c on c.consolidation_id = p.consolidation_id
                       where p.consolidation_id is not null or p.request_item_id is null
                       group by p.variant_id)
                    select v.variant_id,
                           greatest(coalesce(fis.q, 0) - coalesce(res.q, 0), 0),
                           sm.min_qty, sm.max_qty,
                           coalesce(sin_oc.q, 0) + coalesce(en_oc.q, 0)
                      from producto_variante v
                      left join fis on fis.variant_id = v.variant_id
                      left join res on res.variant_id = v.variant_id
                      left join stock_minimo sm on sm.warehouse_id = :almacen and sm.variant_id = v.variant_id
                      left join sin_oc on sin_oc.variant_id = v.variant_id
                      left join en_oc on en_oc.variant_id = v.variant_id
                     where v.variant_id in (:v)""",
                    new MapSqlParameterSource("almacen", almacenCentral.obtener().getWarehouseId())
                            .addValue("v", variantes),
                    rs -> {
                        stock.put(rs.getObject(1, UUID.class), new BigDecimal[] {
                                rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5)});
                    });
        }
        for (Consolidacion c : consolidados) {
            BigDecimal[] s = c.getVariante() != null ? stock.get(c.getVariante().getVariantId()) : null;
            BigDecimal disponible = s != null ? s[0] : BigDecimal.ZERO;
            BigDecimal minimo = s != null ? s[1] : null;
            BigDecimal maximo = s != null ? s[2] : null;
            BigDecimal enCamino = s != null ? s[3] : BigDecimal.ZERO;
            out.put(c.getConsolidationId(), new ReposicionDto(c.getConsolidationId(), c.getTotalQty(),
                    disponible, minimo, maximo, enCamino, sugerida(disponible, minimo, maximo, enCamino),
                    c.getRestockQty()));
        }
        return out;
    }

    /** Objetivo: el maximo si es mayor que el minimo; si no, el minimo. Sin minimo ni maximo, nada. */
    static BigDecimal sugerida(BigDecimal disponible, BigDecimal minimo, BigDecimal maximo, BigDecimal enCamino) {
        BigDecimal objetivo = maximo != null && (minimo == null || maximo.compareTo(minimo) > 0) ? maximo : minimo;
        if (objetivo == null || objetivo.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return objetivo.subtract(disponible).subtract(enCamino).max(BigDecimal.ZERO);
    }

    /** Lo que Logistica decidio para un consolidado: entero, sin negativos ni mas de lo que cabe. */
    static BigDecimal validar(BigDecimal cantidad, String producto) {
        if (cantidad == null || cantidad.signum() == 0) {
            return BigDecimal.ZERO;
        }
        if (cantidad.signum() < 0 || cantidad.stripTrailingZeros().scale() > 0 || cantidad.compareTo(TOPE) > 0) {
            throw ApiException.badRequest("La reposicion de " + producto + " debe ser un numero entero de unidades.");
        }
        return cantidad;
    }
}
