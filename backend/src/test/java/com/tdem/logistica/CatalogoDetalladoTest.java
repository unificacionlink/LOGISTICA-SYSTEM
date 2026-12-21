package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.maestro.FichaProductoService;
import com.tdem.logistica.modules.maestro.MaestroService;
import com.tdem.logistica.modules.maestro.dto.*;
import com.tdem.logistica.modules.requerimientos.RequerimientoService;
import com.tdem.logistica.modules.requerimientos.dto.VarianteCatalogoDto;
import com.tdem.logistica.modules.stock.StockService;
import com.tdem.logistica.modules.stock.dto.SaldoStockDto;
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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L124: marca, modelo, tipo, criticidad, estado del codigo, modo de serie y stock maximo. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class CatalogoDetalladoTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private MaestroService maestro;
	@Autowired private FichaProductoService fichas;
	@Autowired private RequerimientoService requerimientos;
	@Autowired private StockService stock;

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
	void altaConDetalleYFichaEditable() {
		UsuarioPrincipal logistica = principal("logistica@logistica.test", "LOGISTICA");
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		ClasificacionDto c = maestro.clasificacion();
		UUID ep01 = c.tipos().stream().filter(t -> t.code().equals("EP")).findFirst().orElseThrow()
				.familias().stream().filter(f -> f.code().equals("01")).findFirst().orElseThrow().id();
		UUID und = c.unidades().stream().filter(u -> u.code().equals("UND")).findFirst().orElseThrow().id();

		ProductoCreadoDto p = maestro.crearProducto(new CrearProductoRequest(ep01, "Megohmetro digital de prueba", und,
				null, "  unit ", "ut501b", "ACTIVO_MENOR", true, "UNIDAD"), logistica);
		FichaProductoDto f = fichas.ficha(p.productId(), logistica);
		assertEquals("UNIT", f.marca(), "marca normalizada en mayusculas");
		assertEquals("UT501B", f.modelo());
		assertEquals("ACTIVO_MENOR", f.tipoCosto());
		assertTrue(f.critico());
		assertEquals("UNIDAD", f.modoSerie());
		assertEquals("ACTIVO", f.estado());
		Map<String, Object> legado = jdbc.queryForMap(
				"select is_asset, serial_control, active from producto where product_id = ?", p.productId());
		assertEquals(Boolean.TRUE, legado.get("is_asset"), "is_asset sigue al tipo");
		assertEquals(Boolean.TRUE, legado.get("serial_control"), "serial_control sigue al modo de serie");

		// El detalle llega al buscador de requerimientos.
		VarianteCatalogoDto v = catalogo(solicitante).stream()
				.filter(x -> x.productId().equals(p.productId())).findFirst().orElseThrow();
		assertEquals("UNIT", v.marca());
		assertTrue(v.critico());
		assertEquals("UNIDAD", v.modoSerie());

		// Solo Logistica edita la ficha.
		assertThrows(ApiException.class, () -> fichas.ficha(p.productId(), solicitante));

		// Borrar la marca, pasar a gasto y sin serie.
		fichas.editar(p.productId(), cambios("", null, "GASTO", false, null, "NINGUNA", null), logistica);
		f = fichas.ficha(p.productId(), logistica);
		assertNull(f.marca());
		assertEquals("UT501B", f.modelo(), "lo que no se envia no cambia");
		assertEquals("GASTO", f.tipoCosto());
		assertFalse(f.critico());
		assertEquals(Boolean.FALSE, jdbc.queryForObject(
				"select serial_control from producto where product_id = ?", Boolean.class, p.productId()));
		assertEquals(1, jdbc.queryForObject("""
				select count(*) from log_cambios where entidad_id = ? and accion = 'EDITAR_FICHA'""",
				Integer.class, p.productId()), "el cambio de tipo, criticidad y serie se audita");

		// Descontinuar exige motivo, saca el producto del catalogo y lo lista como inactivo.
		assertThrows(ApiException.class, () -> fichas.editar(p.productId(),
				cambios(null, null, null, null, "DESCONTINUADO", null, null), logistica));
		fichas.editar(p.productId(), cambios(null, null, null, null, "DESCONTINUADO", null, "Ya no se fabrica"), logistica);
		assertEquals(Boolean.FALSE, jdbc.queryForObject("select active from producto where product_id = ?",
				Boolean.class, p.productId()));
		assertTrue(catalogo(solicitante).stream().noneMatch(x -> x.productId().equals(p.productId())));
		assertTrue(fichas.inactivos(logistica).stream()
				.anyMatch(x -> x.productId().equals(p.productId()) && x.estado().equals("DESCONTINUADO")));

		// Reactivar lo devuelve al catalogo.
		fichas.editar(p.productId(), cambios(null, null, null, null, "ACTIVO", null, null), logistica);
		assertTrue(catalogo(solicitante).stream().anyMatch(x -> x.productId().equals(p.productId())));

		// Inactivar por la via anterior (activo = false) tambien deja el estado.
		maestro.editarProducto(p.productId(), null, null, false, logistica);
		assertEquals("INACTIVO", jdbc.queryForObject("select catalog_status from producto where product_id = ?",
				String.class, p.productId()));
	}

	@Test
	void stockMinimoYMaximo() {
		UsuarioPrincipal logistica = principal("logistica@logistica.test", "LOGISTICA");
		UUID variante = jdbc.queryForObject("""
				select v.variant_id from producto_variante v join producto p on p.product_id = v.product_id
				where p.sku_base = 'AC01004' and v.active limit 1""", UUID.class);

		SaldoStockDto s = stock.fijarMinMax(variante, new BigDecimal("5"), new BigDecimal("20"), logistica);
		assertEquals(0, s.minimo().compareTo(new BigDecimal("5")));
		assertEquals(0, s.maximo().compareTo(new BigDecimal("20")));

		assertThrows(ApiException.class, () -> stock.fijarMinMax(variante, new BigDecimal("30"), new BigDecimal("20"), logistica),
				"el maximo no puede ser menor que el minimo");

		// Fijar solo el minimo (carga por Excel) conserva el maximo.
		s = stock.fijarMinimo(variante, new BigDecimal("8"), logistica);
		assertEquals(0, s.maximo().compareTo(new BigDecimal("20")));

		// Solo maximo: la fila queda sin minimo.
		s = stock.fijarMinMax(variante, null, new BigDecimal("12"), logistica);
		assertNull(s.minimo());
		assertEquals(0, s.maximo().compareTo(new BigDecimal("12")));

		// Sin ninguno, la fila se borra.
		s = stock.fijarMinMax(variante, null, null, logistica);
		assertNull(s.minimo());
		assertNull(s.maximo());
		assertEquals(0, jdbc.queryForObject("select count(*) from stock_minimo where variant_id = ?", Integer.class, variante));
	}

	private static EditarProductoRequest cambios(String marca, String modelo, String tipo, Boolean critico,
												 String estado, String serie, String motivo) {
		return new EditarProductoRequest(null, null, null, marca, modelo, tipo, critico, estado, serie, motivo);
	}

	private List<VarianteCatalogoDto> catalogo(UsuarioPrincipal p) {
		return requerimientos.obtenerDatosFormulario(p).variantes();
	}

	private UsuarioPrincipal principal(String correo, String rol) {
		UUID id = jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo);
		return new UsuarioPrincipal(id, List.of(rol));
	}
}
