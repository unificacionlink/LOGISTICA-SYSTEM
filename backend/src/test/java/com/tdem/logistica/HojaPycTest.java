package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.presupuestos.ClienteHojaPyc;
import com.tdem.logistica.modules.presupuestos.DespachadorHojaPyc;
import com.tdem.logistica.modules.presupuestos.PresupuestoService;
import com.tdem.logistica.modules.presupuestos.dto.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L123: presupuesto aprobado a la hoja de Google de PyC por bandeja de salida. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class HojaPycTest {

	/** Hoja falsa: guarda lo recibido o falla a pedido. */
	static class HojaFalsa implements ClienteHojaPyc {
		final List<Map<String, Object>> recibidos = new CopyOnWriteArrayList<>();
		volatile boolean configurada = true;
		volatile boolean fallar;

		@Override
		public boolean configurado() {
			return configurada;
		}

		@Override
		public void enviar(Map<String, Object> datos) {
			if (fallar) {
				throw new HojaNoActualizada("La hoja respondio 500");
			}
			recibidos.add(datos);
		}
	}

	@TestConfiguration
	static class Config {
		@Bean
		@Primary
		HojaFalsa hojaFalsa() {
			return new HojaFalsa();
		}
	}

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private PresupuestoService service;
	@Autowired private DespachadorHojaPyc despachador;
	@Autowired private HojaFalsa hoja;

	@DynamicPropertySource
	static void bd(DynamicPropertyRegistry registry) throws IOException, SQLException {
		pg = BdRrhhSimulada.iniciar();
		registry.add("spring.datasource.url", () -> BdRrhhSimulada.jdbcUrl(pg));
		registry.add("spring.datasource.username", () -> BdRrhhSimulada.USUARIO_APP);
		registry.add("spring.datasource.password", () -> BdRrhhSimulada.PASSWORD_APP);
		registry.add("app.jwt.secret", () -> "clave-de-prueba-solo-para-tests-0123456789-abcdefghijklmnop");
		// El despachador solo corre cuando el test lo llama.
		registry.add("app.hoja-pyc.intervalo-ms", () -> "3600000");
	}

	@AfterAll
	static void detener() throws IOException {
		if (pg != null) {
			pg.close();
		}
	}

	@BeforeEach
	void limpiar() {
		jdbc.update("delete from envio_hoja_pyc");
		hoja.recibidos.clear();
		hoja.configurada = true;
		hoja.fallar = false;
	}

	@Test
	@SuppressWarnings("unchecked")
	void aprobarMandaLaVersionALaPestanaDelCecoYPeriodo() {
		UUID id = aprobado(2041, 1);
		assertEquals(1, pendientes(), "aprobar encola un envio");

		assertEquals(1, despachador.enviarPendientes());
		assertEquals("ENVIADO", jdbc.queryForObject("select status from envio_hoja_pyc", String.class));
		Map<String, Object> datos = hoja.recibidos.get(0);
		String cecoCode = jdbc.queryForObject("""
				select c.code from presupuesto b join periodo_presupuestal pp on pp.budget_period_id = b.budget_period_id
				join ceco c on c.ceco_id = pp.ceco_id where b.budget_id = ?""", String.class, id);
		assertEquals(cecoCode.replaceAll("[\\[\\]*?/\\\\:]", "-") + " 2041-S1", datos.get("pestana"));
		assertEquals("APROBADO", datos.get("estado"));

		List<String> columnas = (List<String>) datos.get("columnas");
		assertEquals(15, columnas.size());
		assertEquals("Enero", columnas.get(5));
		assertEquals("Junio", columnas.get(10));
		List<List<Object>> filas = (List<List<Object>>) datos.get("filas");
		assertEquals(1, filas.size());
		List<Object> fila = filas.get(0);
		assertEquals("AC01002", fila.get(0));
		assertEquals(0, ((BigDecimal) fila.get(4)).compareTo(BigDecimal.valueOf(2)), "stock inicial");
		assertEquals(0, ((BigDecimal) fila.get(11)).compareTo(BigDecimal.valueOf(6)), "total 4 + 2");
		assertEquals(0, ((BigDecimal) fila.get(12)).compareTo(BigDecimal.valueOf(4)), "por cubrir 6 - 2");
		assertEquals(0, ((BigDecimal) fila.get(14)).compareTo(new BigDecimal("60.00")), "importe 6 x 10");

		assertEquals(0, despachador.enviarPendientes(), "ya no queda nada pendiente");
	}

	@Test
	void fallaSeReintentaYSinConfiguracionEspera() {
		aprobado(2042, 1);
		hoja.fallar = true;
		assertEquals(0, despachador.enviarPendientes());
		assertEquals(1, pendientes(), "sigue pendiente para reintentar");
		assertEquals(1, jdbc.queryForObject("select attempts from envio_hoja_pyc", Integer.class));
		assertTrue(jdbc.queryForObject("select next_attempt_at > now() from envio_hoja_pyc", Boolean.class));

		// Sin hoja configurada nada se pierde: espera hasta que se configure.
		jdbc.update("update envio_hoja_pyc set next_attempt_at = now()");
		hoja.fallar = false;
		hoja.configurada = false;
		assertEquals(0, despachador.enviarPendientes());
		assertEquals(1, pendientes());
		hoja.configurada = true;
		assertEquals(1, despachador.enviarPendientes());
	}

	@Test
	void anularYReenviarEncolanSoloConVersionYConPermiso() {
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal aprobador = principal("aprobador@logistica.test", "APROBADOR");
		UUID id = aprobado(2043, 2);
		jdbc.update("delete from envio_hoja_pyc");

		assertThrows(ApiException.class, () -> service.reenviarHojaPyc(id, solicitante));
		assertThrows(ApiException.class, () -> service.reenviarHojaPyc(id, aprobador));
		service.reenviarHojaPyc(id, pyc);
		assertEquals(1, pendientes());

		service.anular(id, "Proyecto cancelado", aprobador);
		assertEquals(List.of("APROBADO", "ANULADO"), jdbc.queryForList(
				"select event_type from envio_hoja_pyc order by created_at", String.class));
		despachador.enviarPendientes();
		assertEquals("ANULADO", hoja.recibidos.get(hoja.recibidos.size() - 1).get("estado"));

		// Un borrador anulado nunca llego a la hoja: no se manda nada.
		UUID ceco = ceco();
		PeriodoDto periodo = service.crearPeriodo(new CrearPeriodoRequest(ceco, 2044, 1), pyc);
		UUID borrador = service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante).id();
		jdbc.update("delete from envio_hoja_pyc");
		service.anular(borrador, "No va", solicitante);
		assertEquals(0, pendientes());
		assertThrows(ApiException.class, () -> service.reenviarHojaPyc(borrador, pyc));
	}

	// ------------------------------------------------------------------

	/** Presupuesto aprobado del primer CECO de TDEM: AC01002, 4 en el mes 1 y 2 en el mes 6, stock 2, precio 10. */
	private UUID aprobado(int anio, int semestre) {
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal aprobador = principal("aprobador@logistica.test", "APROBADOR");
		UUID ceco = ceco();
		jdbc.update("update ceco set approver_user_id = ? where ceco_id = ?", aprobador.userId(), ceco);
		UUID producto = jdbc.queryForObject("select product_id from producto where sku_base = 'AC01002'", UUID.class);
		jdbc.update("""
				insert into precio_venta_producto (company_id, product_id, sale_price, created_by)
				select (select company_id from empresa where code = 'TDEMSRL'), ?, 10, ?
				where not exists (select 1 from precio_venta_producto
				                  where product_id = ? and active
				                    and company_id = (select company_id from empresa where code = 'TDEMSRL'))""",
				producto, pyc.userId(), producto);

		PeriodoDto periodo = service.crearPeriodo(new CrearPeriodoRequest(ceco, anio, semestre), pyc);
		UUID id = service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante).id();
		List<BigDecimal> meses = List.of(BigDecimal.valueOf(4), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
				BigDecimal.ZERO, BigDecimal.valueOf(2));
		service.guardarLineas(id, List.of(new LineaRequest(producto, meses, BigDecimal.valueOf(2))), solicitante);
		service.emitir(id, solicitante);
		service.decidir(id, "APROBADO", null, aprobador);
		return id;
	}

	private int pendientes() {
		return jdbc.queryForObject("select count(*) from envio_hoja_pyc where status = 'PENDIENTE'", Integer.class);
	}

	private UUID ceco() {
		return jdbc.queryForList("""
				select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
				where e.code = 'TDEMSRL' and c.active order by c.code""", UUID.class).get(0);
	}

	private UsuarioPrincipal principal(String correo, String rol) {
		return new UsuarioPrincipal(
				jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo),
				List.of(rol));
	}
}
