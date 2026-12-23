package com.tdem.logistica.modules.maestro;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.modules.compras.ImpuestoOrden;
import com.tdem.logistica.modules.maestro.PrecioPlazoService.OrigenMargen;
import com.tdem.logistica.modules.maestro.dto.MargenProductoDto;
import com.tdem.logistica.modules.maestro.dto.MargenesVentaDto;
import com.tdem.logistica.modules.stock.AlmacenCentral;
import com.tdem.logistica.modules.stock.dto.EmpresaDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.util.*;

/**
 * Margen de ganancia de TDEM por SKU (DEC-L128). TDEM, la empresa central (DEC-L086),
 * vende a GOYDEL y METRIN: el precio de venta a esas empresas sale del ultimo costo
 * de compra (OC aprobada, sin IGV, en soles) y del margen del producto. Un SKU sin OC
 * aprobada usa el promedio de los precios de ultima compra de la hoja de Logistica (DEC-L130):
 * <ul>
 *   <li>COMPRA: venta = costo x (1 + %).</li>
 *   <li>VENTA: venta = costo / (1 - %).</li>
 * </ul>
 * Lo fijan PYC y LOGISTICA (como el precio de venta, DEC-L035); lo ven tambien
 * GERENCIA y ADMIN. Al aprobarse una OC se recalcula el precio de sus productos
 * con margen. Lo ya presupuestado o despachado no cambia (queda congelado).
 */
@Service
@Transactional(readOnly = true)
public class MargenVentaService {

    public static final String COMPRA = "COMPRA";
    public static final String VENTA = "VENTA";

    /** Ultimo costo de compra por SKU: OC aprobada y no anulada, sin IGV. */
    private static final String ULTIMO_COSTO = """
            select distinct on (oi.product_id) oi.product_id,
                   case when o.tax_mode = 'IGV_INCLUIDO' then oi.unit_cost / (1 + :tasa) else oi.unit_cost end as costo,
                   o.currency_code, o.order_id, o.order_code, o.approved_at
            from orden_item oi join orden_abastecimiento o on o.order_id = oi.order_id
            where oi.product_id is not null and o.status <> 'ANULADA' and o.approved_at is not null""";

    /** Costo de referencia por SKU (DEC-L130): promedio de los precios de ultima compra de la hoja. */
    private static final String COSTO_REFERENCIA = """
            select product_id, avg(unit_cost) as costo,
                   count(distinct coalesce(cast(supplier_id as varchar), supplier_ruc, cast(reference_cost_id as varchar)))
                     as proveedores
            from costo_compra_referencia""";

    public static final String ORIGEN_OC = "OC";
    public static final String ORIGEN_REFERENCIA = "REFERENCIA";

    private final NamedParameterJdbcTemplate jdbc;
    private final Auditoria auditoria;
    private final PrecioPlazoService precios;
    private final AlmacenCentral almacenCentral;

    public MargenVentaService(NamedParameterJdbcTemplate jdbc, Auditoria auditoria, PrecioPlazoService precios,
                              AlmacenCentral almacenCentral) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.precios = precios;
        this.almacenCentral = almacenCentral;
    }

    // ---------------------------------------------------------------- lectura

    public MargenesVentaDto listar(UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.PYC, Roles.GERENCIA, Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("Sin permiso para ver los margenes de venta.");
        }
        List<EmpresaDto> compradoras = compradoras();
        return new MargenesVentaDto(compradoras, puedeEditar(principal), productos(null, compradoras));
    }

    private List<MargenProductoDto> productos(UUID soloProducto, List<EmpresaDto> compradoras) {
        MapSqlParameterSource p = new MapSqlParameterSource("tasa", ImpuestoOrden.TASA)
                .addValue("producto", soloProducto);
        List<MargenProductoDto> filas = jdbc.query("with costo as (" + ULTIMO_COSTO + """
                  order by oi.product_id, o.approved_at desc, o.order_id desc),
                referencia as (""" + COSTO_REFERENCIA + """
                  group by product_id)
                select p.product_id, p.sku_base, p.name, f.name, u.code,
                       c.costo, c.currency_code, c.order_code, c.approved_at, m.margin_pct, m.margin_base,
                       c.order_id is not null as con_orden, r.costo, r.proveedores
                from producto p
                join familia_producto f on f.family_id = p.family_id
                join unidad_medida u on u.uom_id = p.base_uom_id
                left join costo c on c.product_id = p.product_id
                left join referencia r on r.product_id = p.product_id
                left join margen_producto m on m.product_id = p.product_id and m.active
                where p.active and (cast(:producto as uuid) is null or p.product_id = :producto)
                order by p.sku_base""", p, (rs, i) -> {
            boolean conOrden = rs.getBoolean(12);
            BigDecimal referencia = rs.getBigDecimal(13);
            String moneda = conOrden ? rs.getString(7) : referencia != null ? "PEN" : null;
            BigDecimal costo = conOrden ? rs.getBigDecimal(6) : referencia;
            Timestamp fecha = rs.getTimestamp(9);
            String origen = conOrden ? ORIGEN_OC : referencia != null ? ORIGEN_REFERENCIA : null;
            return new MargenProductoDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                    rs.getString(4), rs.getString(5),
                    "PEN".equals(moneda) && costo != null ? costo.setScale(4, RoundingMode.HALF_UP) : null, moneda,
                    rs.getString(8), fecha != null ? fecha.toInstant() : null, rs.getBigDecimal(10),
                    rs.getString(11), origen, conOrden || rs.getObject(14) == null ? null : rs.getInt(14),
                    new HashMap<>());
        });
        if (filas.isEmpty() || compradoras.isEmpty()) {
            return filas;
        }
        Map<UUID, MargenProductoDto> porId = new HashMap<>();
        filas.forEach(f -> porId.put(f.productId(), f));
        jdbc.query("""
                select product_id, company_id, sale_price from precio_venta_producto
                where active and company_id in (:empresas)
                  and (cast(:producto as uuid) is null or product_id = :producto)""",
                new MapSqlParameterSource("empresas", compradoras.stream().map(EmpresaDto::companyId).toList())
                        .addValue("producto", soloProducto),
                rs -> {
                    MargenProductoDto f = porId.get(rs.getObject(1, UUID.class));
                    if (f != null) {
                        f.precios().put(rs.getObject(2, UUID.class), rs.getBigDecimal(3));
                    }
                });
        return filas;
    }

    // ---------------------------------------------------------------- escritura

    @Transactional
    public MargenProductoDto fijar(UUID productId, BigDecimal porcentaje, String base, UsuarioPrincipal principal) {
        exigirEditor(principal);
        String b = base == null ? "" : base.trim().toUpperCase();
        if (!COMPRA.equals(b) && !VENTA.equals(b)) {
            throw ApiException.badRequest("El margen es sobre la compra o sobre la venta.");
        }
        if (porcentaje == null || porcentaje.signum() < 0 || porcentaje.compareTo(new BigDecimal("1000")) > 0) {
            throw ApiException.badRequest("Ingresa un margen entre 0 y 1000 %.");
        }
        if (VENTA.equals(b) && porcentaje.compareTo(new BigDecimal("100")) >= 0) {
            throw ApiException.badRequest("Sobre el precio de venta, el margen debe ser menor que 100 %.");
        }
        BigDecimal pct = porcentaje.setScale(2, RoundingMode.HALF_UP);
        bloquear(List.of(productId));
        List<Map<String, Object>> actual = jdbc.queryForList("""
                select margin_id, margin_pct, margin_base from margen_producto where product_id = :p and active""",
                Map.of("p", productId));
        UUID marginId;
        if (!actual.isEmpty() && pct.compareTo((BigDecimal) actual.get(0).get("margin_pct")) == 0
                && b.equals(actual.get(0).get("margin_base"))) {
            marginId = (UUID) actual.get(0).get("margin_id");
        } else {
            jdbc.update("update margen_producto set active = false where product_id = :p and active",
                    Map.of("p", productId));
            marginId = jdbc.queryForObject("""
                    insert into margen_producto (product_id, margin_pct, margin_base, created_by)
                    values (:p, :pct, :base, :u) returning margin_id""",
                    new MapSqlParameterSource("p", productId).addValue("pct", pct).addValue("base", b)
                            .addValue("u", principal.userId()), UUID.class);
            Map<String, Object> antes = new HashMap<>();
            antes.put("margen", actual.isEmpty() ? null : actual.get(0).get("margin_pct"));
            antes.put("base", actual.isEmpty() ? null : actual.get(0).get("margin_base"));
            auditoria.registrar("PRODUCTO", productId, "MARGEN_VENTA", antes, Map.of("margen", pct, "base", b),
                    principal.userId());
        }
        aplicar(List.of(new Margen(productId, marginId, pct, b)), principal.userId());
        return productos(productId, compradoras()).getFirst();
    }

    /** Quita el margen: el precio vigente se queda y desde ahora se registra a mano. */
    @Transactional
    public MargenProductoDto quitar(UUID productId, UsuarioPrincipal principal) {
        exigirEditor(principal);
        bloquear(List.of(productId));
        List<Map<String, Object>> actual = jdbc.queryForList("""
                select margin_pct, margin_base from margen_producto where product_id = :p and active""",
                Map.of("p", productId));
        if (!actual.isEmpty()) {
            jdbc.update("update margen_producto set active = false where product_id = :p and active",
                    Map.of("p", productId));
            auditoria.registrar("PRODUCTO", productId, "QUITAR_MARGEN_VENTA",
                    Map.of("margen", actual.get(0).get("margin_pct"), "base", actual.get(0).get("margin_base")),
                    Map.of(), principal.userId());
        }
        return productos(productId, compradoras()).getFirst();
    }

    /**
     * Al aprobarse una OC (DEC-L128): recalcula el precio de venta de sus productos
     * con margen con el ultimo costo de compra. Quien llama ya escribio la aprobacion.
     */
    @Transactional
    public void recalcularPorOrden(UUID orderId, UUID userId) {
        List<Margen> margenes = jdbc.query("""
                select m.product_id, m.margin_id, m.margin_pct, m.margin_base from margen_producto m
                where m.active and m.product_id in (select product_id from orden_item where order_id = :o)
                order by m.product_id""", Map.of("o", orderId),
                (rs, i) -> new Margen(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getBigDecimal(3),
                        rs.getString(4)));
        if (margenes.isEmpty()) {
            return;
        }
        bloquear(margenes.stream().map(Margen::productId).toList());
        aplicar(margenes, userId);
    }

    // ---------------------------------------------------------------- calculo

    private record Margen(UUID productId, UUID marginId, BigDecimal pct, String base) {
    }

    private record Costo(BigDecimal valor, String moneda, UUID orderId) {
    }

    /** Escribe el precio con margen en cada empresa compradora; sin costo en soles no cambia nada. */
    private void aplicar(List<Margen> margenes, UUID userId) {
        List<EmpresaDto> compradoras = compradoras();
        Map<UUID, Costo> costos = ultimoCosto(margenes.stream().map(Margen::productId).toList());
        for (Margen m : margenes) {
            Costo c = costos.get(m.productId());
            if (c == null || !"PEN".equals(c.moneda()) || c.valor().signum() <= 0) {
                continue;
            }
            BigDecimal venta = precioConMargen(c.valor(), m.pct(), m.base());
            OrigenMargen origen = new OrigenMargen(m.marginId(), c.valor().setScale(4, RoundingMode.HALF_UP),
                    c.orderId());
            for (EmpresaDto e : compradoras) {
                precios.escribirPrecio(e.companyId(), m.productId(), venta, userId, origen);
            }
        }
    }

    /** Precio de venta redondeado a centimos. */
    public static BigDecimal precioConMargen(BigDecimal costo, BigDecimal pct, String base) {
        BigDecimal f = pct.movePointLeft(2);
        BigDecimal venta = COMPRA.equals(base)
                ? costo.multiply(BigDecimal.ONE.add(f))
                : costo.divide(BigDecimal.ONE.subtract(f), 10, RoundingMode.HALF_UP);
        return venta.setScale(2, RoundingMode.HALF_UP);
    }

    /** Ultimo costo de cada SKU: la ultima OC aprobada; sin OC, el promedio de la hoja (DEC-L130). */
    private Map<UUID, Costo> ultimoCosto(List<UUID> productIds) {
        Map<UUID, Costo> out = new HashMap<>();
        jdbc.query(ULTIMO_COSTO + """
                 and oi.product_id in (:productos)
                order by oi.product_id, o.approved_at desc, o.order_id desc""",
                new MapSqlParameterSource("tasa", ImpuestoOrden.TASA).addValue("productos", productIds),
                rs -> {
                    out.put(rs.getObject(1, UUID.class),
                            new Costo(rs.getBigDecimal(2), rs.getString(3), rs.getObject(4, UUID.class)));
                });
        List<UUID> sinOrden = productIds.stream().filter(id -> !out.containsKey(id)).toList();
        if (!sinOrden.isEmpty()) {
            jdbc.query(COSTO_REFERENCIA + " where product_id in (:productos) group by product_id",
                    new MapSqlParameterSource("productos", sinOrden),
                    rs -> {
                        out.put(rs.getObject(1, UUID.class), new Costo(rs.getBigDecimal(2), "PEN", null));
                    });
        }
        return out;
    }

    /** Empresas a las que TDEM vende: todas las activas menos la central. */
    private List<EmpresaDto> compradoras() {
        UUID central = almacenCentral.buscar().map(a -> a.getEmpresa().getCompanyId()).orElse(null);
        return jdbc.query("""
                select company_id, code from empresa
                where active and (cast(:central as uuid) is null or company_id <> :central) order by code""",
                new MapSqlParameterSource("central", central),
                (rs, i) -> new EmpresaDto(rs.getObject(1, UUID.class), rs.getString(2)));
    }

    /** Bloquea los SKU activos en orden (sin interbloqueos); un SKU inactivo no admite margen. */
    private void bloquear(List<UUID> productIds) {
        List<UUID> activos = jdbc.queryForList("""
                select product_id from producto where product_id in (:p) and active
                order by product_id for update""", Map.of("p", productIds), UUID.class);
        if (activos.size() != new HashSet<>(productIds).size() && productIds.size() == 1) {
            throw ApiException.badRequest("Selecciona un SKU activo del catalogo.");
        }
    }

    private static boolean puedeEditar(UsuarioPrincipal principal) {
        return principal.tieneAlgunRol(Roles.PYC, Roles.LOGISTICA);
    }

    private static void exigirEditor(UsuarioPrincipal principal) {
        if (!puedeEditar(principal)) {
            throw ApiException.forbidden("Solo PYC y Logistica fijan margenes de venta.");
        }
    }
}
