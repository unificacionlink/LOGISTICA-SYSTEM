package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.compras.OrdenDirectaService;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest.Linea;
import com.tdem.logistica.modules.maestro.MargenVentaService;
import com.tdem.logistica.modules.maestro.PrecioPlazoService;
import com.tdem.logistica.modules.maestro.dto.MargenProductoDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DEC-L128: margen de TDEM por SKU. El precio de venta a GOYDEL y METRIN sale del
 * ultimo costo de compra y se recalcula al aprobarse una OC; el de TDEM no se toca.
 */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class MargenVentaTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private MargenVentaService margenes;
	@Autowired private PrecioPlazoService precios;
	@Autowired private OrdenDirectaService ordenesDirectas;

	@DynamicPropertySource
	static void bd(DynamicPropertyRegistry registry) throws IOException, SQLException {
		pg = BdRrhhSimulada.iniciar();
		registry.add("spring.datasource.url", () -> BdRrhhSimulada.jdbcUrl(pg));
		registry.add("spring.datasource.username", () -> BdRrhhSimulada.USUARIO_APP);
		registry.add("spring.datasource.password", () -> BdRrhhSimulada.PASSWORD_APP);
		registry.add("app.jwt.secret", () -> "clave-de-prueba-solo-para-tests-0123456789-abcdefghijklmnop");
	}

	@AfterAll
	static void detener() throws IOException {
		if (pg != null) {
			pg.close();
		}
	}

	@Test
	void elPrecioDeGoydelYMetrinSaleDelCostoYDelMargen() {
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal log = principal("logistica@logistica.test", "LOGISTICA");
		UUID producto = jdbc.queryForObject("select product_id from producto where sku_base = 'AC01006'", UUID.class);
		UUID tdem = empresa("TDEMSRL");
		UUID goydel = empresa("GOYDELSAC");
		UUID metrin = empresa("METRIN");
		precios.registrarPrecio(producto, tdem, new BigDecimal("9.90"), log);

		// Sin compra todavia: el margen se guarda y el precio espera al primer costo.
		MargenProductoDto sinCompra = margenes.fijar(producto, new BigDecimal("25"), "COMPRA", pyc);
		assertNull(sinCompra.costo());
		assertNull(precio(goydel, producto));

		// OC directa aprobada (hasta S/ 3,000 sale aprobada): costo 15 sin IGV -> 15 x 1.25.
		UUID prov = jdbc.queryForObject("insert into proveedor (ruc, legal_name) values (?, ?) returning supplier_id",
				UUID.class, "20100000092", "Proveedor margen");
		ordenesDirectas.crear(orden(prov, "MAS_IGV", "15"), log);
		assertEquals(0, new BigDecimal("18.75").compareTo(precio(goydel, producto)));
		assertEquals(0, new BigDecimal("18.75").compareTo(precio(metrin, producto)));
		assertEquals(0, new BigDecimal("9.90").compareTo(precio(tdem, producto)), "el precio de TDEM no cambia");

		// Sobre la venta: 15 / (1 - 0.40) = 25. El precio guarda de donde salio.
		MargenProductoDto venta = margenes.fijar(producto, new BigDecimal("40"), "VENTA", pyc);
		assertEquals(0, new BigDecimal("25.00").compareTo(venta.precios().get(goydel)));
		assertEquals(0, new BigDecimal("15").compareTo(jdbc.queryForObject("""
				select purchase_cost from precio_venta_producto where company_id = ? and product_id = ? and active""",
				BigDecimal.class, goydel, producto)));

		// Compra nueva con IGV incluido: 23.60 / 1.18 = 20 -> 20 / 0.6 = 33.33.
		ordenesDirectas.crear(orden(prov, "IGV_INCLUIDO", "23.60"), log);
		assertEquals(0, new BigDecimal("33.33").compareTo(precio(goydel, producto)));

		// Con margen, el precio de GOYDEL/METRIN no se escribe a mano; el de TDEM si.
		assertThrows(ApiException.class, () -> precios.registrarPrecio(producto, goydel, BigDecimal.TEN, log));
		precios.registrarPrecio(producto, tdem, new BigDecimal("11"), log);

		// Validaciones y permisos.
		assertThrows(ApiException.class, () -> margenes.fijar(producto, new BigDecimal("100"), "VENTA", pyc));
		assertThrows(ApiException.class, () -> margenes.fijar(producto, BigDecimal.TEN, "COMPRA",
				principal("solicitante@logistica.test", "SOLICITANTE")));
		assertThrows(ApiException.class, () -> margenes.listar(principal("aprobador@logistica.test", "APROBADOR")));

		// Sin margen: el precio vigente se queda y vuelve a registrarse a mano.
		margenes.quitar(producto, pyc);
		assertEquals(0, new BigDecimal("33.33").compareTo(precio(goydel, producto)));
		precios.registrarPrecio(producto, goydel, new BigDecimal("30"), log);
		assertEquals(0, new BigDecimal("30").compareTo(precio(goydel, producto)));
	}

	@Test
	void calculoSobreCompraYSobreVenta() {
		assertEquals(new BigDecimal("125.00"), MargenVentaService.precioConMargen(new BigDecimal("100"),
				new BigDecimal("25"), "COMPRA"));
		assertEquals(new BigDecimal("125.00"), MargenVentaService.precioConMargen(new BigDecimal("100"),
				new BigDecimal("20"), "VENTA"));
		assertEquals(new BigDecimal("100.00"), MargenVentaService.precioConMargen(new BigDecimal("100"),
				BigDecimal.ZERO, "VENTA"));
	}

	// ------------------------------------------------------------------

	private CrearOrdenDirectaRequest orden(UUID prov, String igv, String costo) {
		UUID variante = jdbc.queryForObject(
				"select variant_id from producto_variante where internal_variant_code = 'AC01006-00'", UUID.class);
		return new CrearOrdenDirectaRequest(prov, "PEN", "CONTADO", "ALMACEN_CLIENTE", null,
				3, "CALENDARIO", igv, null, null, null,
				List.of(new Linea(variante, null, new BigDecimal("2"), new BigDecimal(costo), null)), null, null);
	}

	private BigDecimal precio(UUID empresa, UUID producto) {
		List<BigDecimal> p = jdbc.queryForList("""
				select sale_price from precio_venta_producto where company_id = ? and product_id = ? and active""",
				BigDecimal.class, empresa, producto);
		return p.isEmpty() ? null : p.get(0);
	}

	private UUID empresa(String codigo) {
		return jdbc.queryForObject("select company_id from empresa where code = ?", UUID.class, codigo);
	}

	private UsuarioPrincipal principal(String correo, String rol) {
		return new UsuarioPrincipal(jdbc.queryForObject("select user_id from usuario where corporate_email = ?",
				UUID.class, correo), List.of(rol));
	}
}
