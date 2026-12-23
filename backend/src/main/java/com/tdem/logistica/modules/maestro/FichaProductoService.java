package com.tdem.logistica.modules.maestro;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.modules.maestro.dto.EditarProductoRequest;
import com.tdem.logistica.modules.maestro.dto.FichaProductoDto;
import com.tdem.logistica.modules.maestro.dto.ProductoCreadoDto;
import com.tdem.logistica.modules.maestro.dto.ProductoInactivoDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * Ficha del producto en el maestro (DEC-L124): marca, modelo, tipo de costo, criticidad, estado del
 * codigo y modo de serie. {@code producto.active} sigue siendo lo que leen los modulos y siempre
 * vale {@code catalog_status = 'ACTIVO'}; las columnas legadas {@code serial_control} e
 * {@code is_asset} se mantienen al dia con el modo de serie y el tipo de costo.
 */
@Service
@Transactional(readOnly = true)
public class FichaProductoService {

    private static final String ENTIDAD = "PRODUCTO";

    private final JdbcTemplate jdbc;
    private final MaestroService maestro;
    private final Auditoria auditoria;

    public FichaProductoService(JdbcTemplate jdbc, MaestroService maestro, Auditoria auditoria) {
        this.jdbc = jdbc;
        this.maestro = maestro;
        this.auditoria = auditoria;
    }

    private static void exigirGestor(UsuarioPrincipal p) {
        if (!p.tieneAlgunRol(Roles.LOGISTICA, Roles.ADMIN)) {
            throw ApiException.forbidden("Solo Logistica puede gestionar el maestro de productos.");
        }
    }

    public FichaProductoDto ficha(UUID productId, UsuarioPrincipal principal) {
        exigirGestor(principal);
        List<FichaProductoDto> fichas = jdbc.query("""
                select p.product_id, p.sku_base, p.name, p.base_uom_id, u.code, f.name, p.brand, p.model,
                       p.cost_class, p.is_critical, p.catalog_status, p.serial_mode,
                       (select coalesce(sum(m.qty), 0) from movimiento_inventario m where m.product_id = p.product_id)
                from producto p
                join unidad_medida u on u.uom_id = p.base_uom_id
                join familia_producto f on f.family_id = p.family_id
                where p.product_id = ?""", (rs, i) -> new FichaProductoDto(
                rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                rs.getBoolean(10), rs.getString(11), rs.getString(12), rs.getBigDecimal(13), List.of(), List.of()),
                productId);
        if (fichas.isEmpty()) {
            throw ApiException.notFound("Producto no encontrado.");
        }
        List<FichaProductoDto.Variante> variantes = jdbc.query("""
                select variant_id, internal_variant_code, attribute_value, legacy_code from producto_variante
                where product_id = ? and active order by internal_variant_code""",
                (rs, i) -> new FichaProductoDto.Variante(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getString(4)), productId);
        List<FichaProductoDto.PrecioProveedor> precios = jdbc.query("""
                select s.legal_name, coalesce(s.ruc, c.supplier_ruc), v.internal_variant_code, c.unit_cost
                from costo_compra_referencia c
                left join proveedor s on s.supplier_id = c.supplier_id
                left join producto_variante v on v.variant_id = c.variant_id
                where c.product_id = ?
                order by c.unit_cost, s.legal_name""",
                (rs, i) -> new FichaProductoDto.PrecioProveedor(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getBigDecimal(4)), productId);
        FichaProductoDto f = fichas.get(0);
        return new FichaProductoDto(f.productId(), f.skuBase(), f.nombre(), f.uomId(), f.unidad(), f.familia(),
                f.marca(), f.modelo(), f.tipoCosto(), f.critico(), f.estado(), f.modoSerie(), f.stockFisico(),
                variantes, precios);
    }

    /** Productos fuera del catalogo, para reactivarlos. */
    public List<ProductoInactivoDto> inactivos(UsuarioPrincipal principal) {
        exigirGestor(principal);
        return jdbc.query("""
                select p.product_id, p.sku_base, p.name, f.name, p.catalog_status from producto p
                join familia_producto f on f.family_id = p.family_id
                where p.catalog_status <> 'ACTIVO' order by p.sku_base""",
                (rs, i) -> new ProductoInactivoDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5)));
    }

    @Transactional
    public ProductoCreadoDto editar(UUID productId, EditarProductoRequest r, UsuarioPrincipal principal) {
        exigirGestor(principal);
        ProductoCreadoDto resultado = maestro.editarProducto(productId, r.nombre(), r.uomId(), null, principal);
        Map<String, Object> antes = jdbc.queryForMap("""
                select brand, model, cost_class, is_critical, catalog_status, serial_mode from producto
                where product_id = ? for update""", productId);

        String estado = r.estado() != null ? r.estado()
                : r.activo() == null ? null : (r.activo() ? "ACTIVO" : "INACTIVO");
        if ("DESCONTINUADO".equals(estado) && !"DESCONTINUADO".equals(antes.get("catalog_status"))
                && (r.motivo() == null || r.motivo().isBlank())) {
            throw ApiException.badRequest("Indica el motivo para descontinuar el producto.");
        }

        Map<String, Object> despues = new LinkedHashMap<>(antes);
        if (r.marca() != null) despues.put("brand", DetalleProducto.texto(r.marca()));
        if (r.modelo() != null) despues.put("model", DetalleProducto.texto(r.modelo()));
        if (r.tipoCosto() != null) despues.put("cost_class", r.tipoCosto());
        if (r.critico() != null) despues.put("is_critical", r.critico());
        if (estado != null) despues.put("catalog_status", estado);
        if (r.modoSerie() != null) despues.put("serial_mode", r.modoSerie());
        if (despues.equals(antes)) {
            return resultado;
        }
        if (!Objects.equals(antes.get("serial_mode"), despues.get("serial_mode"))
                && Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from serie where product_id = ?)",
                Boolean.class, productId))) {
            // DEC-L125: sus series se registraron con un modo; cambiarlo las dejaria sin sentido.
            throw ApiException.badRequest("Este producto ya tiene números de serie registrados: no se puede cambiar "
                    + "cómo lleva la serie.");
        }
        DetalleProducto.guardar(jdbc, productId, despues);
        if (cambioSensible(antes, despues)) {
            Map<String, Object> registro = new LinkedHashMap<>(despues);
            if (r.motivo() != null && !r.motivo().isBlank()) {
                registro.put("motivo", r.motivo().trim());
            }
            registro.put("stock_fisico", stockFisico(productId));
            auditoria.registrar(ENTIDAD, productId, "EDITAR_FICHA", sinNulos(antes), sinNulos(registro),
                    principal.userId());
        }
        return resultado;
    }

    /** Estado y modo de serie cambian lo que se puede pedir y como se mueve el stock: se auditan. */
    private static boolean cambioSensible(Map<String, Object> antes, Map<String, Object> despues) {
        return !Objects.equals(antes.get("catalog_status"), despues.get("catalog_status"))
                || !Objects.equals(antes.get("serial_mode"), despues.get("serial_mode"))
                || !Objects.equals(antes.get("cost_class"), despues.get("cost_class"))
                || !Objects.equals(antes.get("is_critical"), despues.get("is_critical"));
    }

    private BigDecimal stockFisico(UUID productId) {
        return jdbc.queryForObject("select coalesce(sum(qty), 0) from movimiento_inventario where product_id = ?",
                BigDecimal.class, productId);
    }

    private static Map<String, Object> sinNulos(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, v == null ? "" : v));
        return out;
    }

}
