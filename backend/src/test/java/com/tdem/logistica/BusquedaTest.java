package com.tdem.logistica;

import com.tdem.logistica.modules.busqueda.BusquedaService;
import com.tdem.logistica.modules.busqueda.dto.ResultadoBusquedaDto;
import com.tdem.logistica.modules.identidad.AdminService;
import com.tdem.logistica.modules.requerimientos.RequerimientoService;
import com.tdem.logistica.modules.requerimientos.dto.CrearRequerimientoRequest;
import com.tdem.logistica.modules.requerimientos.dto.ItemRequerimientoRequest;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L131: la busqueda rapida solo trae lo que el rol puede abrir. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class BusquedaTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private BusquedaService busqueda;
	@Autowired private RequerimientoService requerimientos;
	@Autowired private AdminService admin;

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
	void cadaRolEncuentraSoloLoQuePuedeAbrir() {
		UUID cecoA = ceco("BUS-A");
		UUID cecoB = ceco("BUS-B");
		UUID solicitanteId = usuario("solicitante@logistica.test");
		UUID aprobadorId = usuario("aprobador@logistica.test");
		UsuarioPrincipal solicitante = new UsuarioPrincipal(solicitanteId, List.of("SOLICITANTE"));
		UsuarioPrincipal aprobador = new UsuarioPrincipal(aprobadorId, List.of("APROBADOR"));
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));
		UsuarioPrincipal adminP = new UsuarioPrincipal(usuario("admin@logistica.test"), List.of("ADMIN"));

		admin.asignarCecos(solicitanteId, List.of(cecoA), adminP);
		jdbc.update("update ceco set backup_approver_user_id = ? where ceco_id = ?", aprobadorId, cecoB);

		// Tres REQ de Logistica: enviado en el CECO A, enviado en el B y un borrador en el A.
		req(cecoA, "REQ-9901-TDEM", "PENDIENTE_APROBACION", logistica);
		req(cecoB, "REQ-9902-TDEM", "PENDIENTE_APROBACION", logistica);
		req(cecoA, "REQ-9903-TDEM", "BORRADOR", logistica);

		assertEquals(Set.of("REQ-9901-TDEM"), codigos(busqueda.buscar("req 99", solicitante)),
				"el solicitante ve los enviados de sus CECOs, nunca un borrador ajeno");
		assertEquals(Set.of("REQ-9902-TDEM"), codigos(busqueda.buscar("REQ-99", aprobador)),
				"el aprobador ve los CECOs que suple");
		assertEquals(Set.of("REQ-9901-TDEM", "REQ-9902-TDEM", "REQ-9903-TDEM"),
				codigos(busqueda.buscar("req-99", logistica)), "Logistica ve todo y su propio borrador");
		assertEquals(Set.of("REQ-9901-TDEM", "REQ-9902-TDEM"), codigos(busqueda.buscar("req-99", adminP)),
				"el borrador de otro no aparece ni para ADMIN");

		// Sin tildes ni mayusculas, por varias palabras: "bús-a 9901".
		assertEquals(Set.of("REQ-9901-TDEM"), codigos(busqueda.buscar("BÚS-A 9901", logistica)));

		// Productos: solo quien abre el catalogo.
		assertTrue(tipos(busqueda.buscar("ac01001", logistica)).contains("PRODUCTO"));
		assertFalse(tipos(busqueda.buscar("ac01001", solicitante)).contains("PRODUCTO"));
		assertTrue(Set.of("REQUERIMIENTO", "PRESUPUESTO").containsAll(tipos(busqueda.buscar("a", solicitante)))
				&& Set.of("REQUERIMIENTO", "PRESUPUESTO").containsAll(tipos(busqueda.buscar("tdem", solicitante))),
				"el solicitante no busca ordenes, notas, proveedores ni productos");

		// Muy corto o solo comodines: nada.
		assertTrue(busqueda.buscar(" r ", logistica).isEmpty());
		assertTrue(busqueda.buscar("%_", logistica).isEmpty(), "los comodines se buscan como texto");
	}

	// ------------------------------------------------------------------

	private void req(UUID ceco, String codigo, String estado, UsuarioPrincipal quien) {
		UUID id = requerimientos.crear(solicitud(ceco), quien).id();
		jdbc.update("update requerimiento set request_code = ?, status = ? where request_id = ?", codigo, estado, id);
	}

	private Set<String> codigos(List<ResultadoBusquedaDto> resultados) {
		return resultados.stream().filter(r -> r.tipo().equals("REQUERIMIENTO"))
				.map(ResultadoBusquedaDto::titulo).filter(t -> t.startsWith("REQ-99"))
				.collect(java.util.stream.Collectors.toSet());
	}

	private Set<String> tipos(List<ResultadoBusquedaDto> resultados) {
		return resultados.stream().map(ResultadoBusquedaDto::tipo).collect(java.util.stream.Collectors.toSet());
	}

	private UUID ceco(String code) {
		return jdbc.queryForObject("""
				insert into ceco (company_id, code, name, active)
				select company_id, ?, ?, true from empresa where code = 'TDEMSRL'
				returning ceco_id""", UUID.class, code, "Centro " + code);
	}

	private CrearRequerimientoRequest solicitud(UUID ceco) {
		UUID variante = jdbc.queryForObject(
				"select variant_id from producto_variante where internal_variant_code = 'AC01001-00'", UUID.class);
		return new CrearRequerimientoRequest(ceco, "APROVISIONAMIENTO", "CONSUMO", "  ",
				LocalDate.now(ZoneId.of("America/Lima")).plusDays(10),
				List.of(new ItemRequerimientoRequest(variante, BigDecimal.ONE, null, null)));
	}

	private UUID usuario(String correo) {
		return jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo);
	}
}
