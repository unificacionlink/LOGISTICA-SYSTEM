package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.presupuestos.PresupuestoService;
import com.tdem.logistica.modules.presupuestos.dto.*;
import com.tdem.logistica.modules.requerimientos.RequerimientoService;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Lote 14 (DEC-L036): periodos, presupuesto SKU x 6 meses, emision, aprobacion y versiones. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class PresupuestosTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private PresupuestoService service;
	@org.springframework.beans.factory.annotation.Autowired private com.tdem.logistica.modules.maestro.PrecioPlazoService precios;
	@Autowired private RequerimientoService requerimientos;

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
	void cicloCompletoConPreciosCongeladosYRevision() {
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal aprobador = principal("aprobador@logistica.test", "APROBADOR");
		UsuarioPrincipal gerencia = principal("gerencia@logistica.test", "GERENCIA");
		UsuarioPrincipal logistica = principal("logistica@logistica.test", "LOGISTICA");
		UUID ceco = ceco("TDEMSRL", 0);
		UUID tdem = empresa("TDEMSRL");
		UUID ac1 = producto("AC01001");
		UUID ac3 = producto("AC01003");
		precio(tdem, ac1, "15");

		// --- Periodo: solo PYC lo habilita, una vez por CECO + semestre ---
		assertThrows(ApiException.class, () -> service.crearPeriodo(new CrearPeriodoRequest(ceco, 2027, 1), solicitante));
		assertThrows(ApiException.class, () -> service.crearPeriodo(new CrearPeriodoRequest(ceco, 2027, 1), logistica));
		PeriodoDto periodo = service.crearPeriodo(new CrearPeriodoRequest(ceco, 2027, 1), pyc);
		assertThrows(ApiException.class, () -> service.crearPeriodo(new CrearPeriodoRequest(ceco, 2027, 1), pyc));
		assertTrue(service.listarPeriodos(solicitante).puedeCrear());
		assertFalse(service.listarPeriodos(logistica).puedeCrear());
		assertFalse(service.listarPeriodos(pyc).cecosConfigurables().isEmpty());

		// --- Borrador: uno por periodo; Logistica solo consulta ---
		PresupuestoDetalleDto b = service.crear(new CrearPresupuestoRequest(periodo.periodId(), "Obra 2027"), solicitante);
		assertEquals("BORRADOR", b.estado());
		assertTrue(b.codigo().startsWith("PRE-"));
		assertThrows(ApiException.class, () -> service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), pyc));
		assertThrows(ApiException.class, () -> service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), logistica));
		UUID id = b.id();

		// --- Programacion SKU x 6 meses ---
		assertThrows(ApiException.class, () -> service.guardarLineas(id, List.of(linea(ac1, 0, 0, 0, 0, 0, 0)), solicitante));
		assertThrows(ApiException.class, () -> service.guardarLineas(id,
				List.of(linea(ac1, 1, 0, 0, 0, 0, 0), linea(ac1, 2, 0, 0, 0, 0, 0)), solicitante));
		assertThrows(ApiException.class, () -> service.guardarLineas(id, List.of(linea(ac1, 1, 0, 0, 0, 0, 0)), logistica));
		b = service.guardarLineas(id, List.of(linea(ac1, 10, 0, 0, 0, 0, 5), linea(ac3, 0, 2, 0, 0, 0, 0)), solicitante);
		assertEquals(2, b.lineas().size());
		// DEC-L128/L132: el solicitante no ve precios por partida, ni un total del que se despeje uno; PyC ve todo.
		assertEquals(1, b.lineasSinPrecio());
		assertNull(b.total());
		assertEquals(0, new BigDecimal("225").compareTo(service.obtener(id, pyc).total()));
		assertFalse(b.conPrecios());
		assertTrue(b.lineas().stream().allMatch(l -> l.precio() == null && l.importe() == null));
		assertTrue(service.catalogo(id, solicitante).stream().allMatch(p -> p.precio() == null));
		assertEquals(1, service.obtener(id, pyc).lineasSinPrecio());
		assertTrue(service.obtener(id, pyc).conPrecios());
		assertTrue(b.permisos().emitir());
		assertFalse(service.obtener(id, logistica).permisos().editar());

		// --- Emitir: exige aprobador del CECO; el precio puede faltar (DEC-L133) ---
		jdbc.update("update ceco set approver_user_id = null where ceco_id = ?", ceco);
		assertThrows(ApiException.class, () -> service.emitir(id, solicitante), "sin aprobador del CECO");
		jdbc.update("update ceco set approver_user_id = ? where ceco_id = ?", aprobador.userId(), ceco);
		b = service.emitir(id, solicitante);
		assertEquals("EMITIDO", b.estado());
		assertEquals("Aprobador de Prueba", b.aprobador());
		assertFalse(b.permisos().editar());

		// --- Deciden el aprobador asignado y Gerencia del CECO; nunca el solicitante ni PYC ---
		assertThrows(ApiException.class, () -> service.decidir(id, "APROBADO", null, solicitante));
		assertThrows(ApiException.class, () -> service.decidir(id, "APROBADO", null, pyc));
		assertTrue(service.obtener(id, gerencia).permisos().decidir());
		assertTrue(service.listar(null, null, null, aprobador).getFirst().porDecidir());
		assertThrows(ApiException.class, () -> service.decidir(id, "OBSERVADO", " ", aprobador));
		b = service.decidir(id, "OBSERVADO", "Falta mano de obra", aprobador);
		assertEquals("OBSERVADO", b.estado());
		assertEquals("Falta mano de obra", b.motivoDecision());

		// --- Observado: solo su solicitante lo corrige y lo vuelve a emitir (DEC-L122) ---
		assertFalse(service.obtener(id, pyc).permisos().editar());
		assertThrows(ApiException.class, () -> service.guardarLineas(id, List.of(linea(ac1, 1, 0, 0, 0, 0, 0)), pyc));
		assertThrows(ApiException.class, () -> service.emitir(id, aprobador));
		service.guardarLineas(id, List.of(linea(ac1, 10, 0, 0, 0, 0, 5), linea(ac3, 0, 3, 0, 0, 0, 0)), solicitante);
		service.emitir(id, solicitante);
		b = service.decidir(id, "APROBADO", null, aprobador);
		assertEquals("APROBADO", b.estado());
		assertEquals(1, b.versionVigente());
		// --- Aprobado sin el precio de AC01003: lo toma al registrarse y queda congelado (DEC-L133) ---
		assertEquals(1, service.obtener(id, pyc).lineasSinPrecio());
		precios.registrarPrecio(ac3, empresa("GOYDELSAC"), new BigDecimal("99"), logistica);
		assertEquals(1, service.obtener(id, pyc).lineasSinPrecio(), "el precio de otra empresa no se usa");
		precios.registrarPrecio(ac3, tdem, new BigDecimal("40"), logistica);
		assertEquals(0, service.obtener(id, pyc).lineasSinPrecio());
		precios.registrarPrecio(ac3, tdem, new BigDecimal("50"), logistica);
		assertNull(b.total(), "con dos productos el total daria los precios (DEC-L132)");
		assertTrue(b.lineas().stream().allMatch(l -> l.precio() == null && l.importe() == null && !l.precioCongelado()));
		assertEquals(0, new BigDecimal("345.00").compareTo(service.obtener(id, pyc).total()), "15 x 15 + 3 x 40");
		assertTrue(service.obtener(id, pyc).lineas().stream().allMatch(LineaPresupuestoDto::precioCongelado));
		assertNull(service.listar(null, null, null, aprobador).stream()
				.filter(p -> p.id().equals(id)).findFirst().orElseThrow().total());
		assertEquals("SIN_COMPRA", jdbc.queryForObject("""
				select purchase_status from presupuesto_version_linea vl
				join presupuesto_version v on v.budget_version_id = vl.budget_version_id
				where v.budget_id = ? and vl.product_id = ?""", String.class, id, ac1));

		// --- El precio congelado no cambia aunque cambie el de venta ---
		jdbc.update("update precio_venta_producto set sale_price = 20 where company_id = ? and product_id = ?", tdem, ac1);
		assertEquals(0, new BigDecimal("345.00").compareTo(service.obtener(id, pyc).total()));

		// --- Revision (DEC-L122): solo el decisor la abre, observandolo con motivo ---
		assertFalse(service.obtener(id, solicitante).permisos().modificar());
		assertTrue(service.obtener(id, aprobador).permisos().modificar());
		assertThrows(ApiException.class, () -> service.modificar(id, "Ajustar", logistica));
		assertThrows(ApiException.class, () -> service.modificar(id, "Ajustar", solicitante));
		assertThrows(ApiException.class, () -> service.modificar(id, "Ajustar", pyc));
		assertThrows(ApiException.class, () -> service.modificar(id, " ", aprobador));
		b = service.modificar(id, "Sube la cantidad de julio", aprobador);
		assertEquals("MODIFICADO", b.estado());
		assertEquals("Sube la cantidad de julio", b.motivoDecision());
		assertTrue(service.obtener(id, solicitante).permisos().editar());
		assertFalse(service.obtener(id, aprobador).permisos().editar());
		assertFalse(service.obtener(id, pyc).permisos().editar());
		// Sigue rigiendo la version 1 hasta aprobar la 2.
		assertEquals(1, b.versionVigente());
		assertEquals(0, new BigDecimal("450.00").compareTo(service.obtener(id, gerencia).total()),
				"precio vigente 20 mientras se edita");
		service.emitir(id, solicitante);
		assertEquals(2, service.decidir(id, "APROBADO", null, gerencia).versionVigente());

		// --- Anular: el decisor con motivo; libera el periodo ---
		assertThrows(ApiException.class, () -> service.anular(id, "No va", solicitante));
		assertEquals("ANULADO", service.anular(id, "Proyecto cancelado", aprobador).estado());
		PresupuestoDetalleDto otro = service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante);
		assertNotEquals(b.codigo(), otro.codigo());
		// El redactor puede anular su propio borrador.
		assertEquals("ANULADO", service.anular(otro.id(), "Duplicado", solicitante).estado());

		// --- Periodo cerrado: solo consulta ---
		service.cerrarPeriodo(periodo.periodId(), true, pyc);
		assertThrows(ApiException.class, () -> service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante));
		assertTrue(service.cerrarPeriodo(periodo.periodId(), false, pyc).presupuestoId() == null);

		List<HistorialPresupuestoDto> historial = service.obtener(id, solicitante).historial();
		assertEquals(List.of("CREAR", "EMITIR", "OBSERVAR", "EMITIR", "APROBAR", "MODIFICAR", "EMITIR", "APROBAR", "ANULAR"),
				historial.stream().map(HistorialPresupuestoDto::accion).toList());
	}

	@Test
	void ambitoYVisibilidad() {
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UsuarioPrincipal aprobador = principal("aprobador@logistica.test", "APROBADOR");
		UsuarioPrincipal admin = principal("admin@logistica.test", "ADMIN");
		UUID ceco = ceco("TDEMSRL", 1);
		UUID ajeno = jdbc.queryForObject("""
				insert into ceco (company_id, code, name) select company_id, 'G-PRUEBA', 'CECO AJENO' from empresa
				where code = 'GOYDELSAC' returning ceco_id""", UUID.class);

		// DEC-L077: PYC trabaja sobre todos los CECOs de las 3 empresas, sin asignarselos.
		PeriodoDto deOtraEmpresa = service.crearPeriodo(new CrearPeriodoRequest(ajeno, 2028, 2), pyc);
		var vistaPyc = service.listarPeriodos(pyc);
		assertTrue(vistaPyc.cecosConfigurables().stream().anyMatch(c -> c.cecoId().equals(ajeno)));
		assertTrue(vistaPyc.periodos().stream().anyMatch(p -> p.periodId().equals(deOtraEmpresa.periodId())));
		PeriodoDto periodo = service.crearPeriodo(new CrearPeriodoRequest(ceco, 2028, 2), pyc);

		// El APROBADOR sin el CECO ni asignacion no lo ve ni redacta.
		assertTrue(service.listarPeriodos(aprobador).periodos().stream().noneMatch(p -> p.periodId().equals(periodo.periodId())));
		assertThrows(ApiException.class, () -> service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), aprobador));

		PresupuestoDetalleDto b = service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante);
		assertThrows(ApiException.class, () -> service.obtener(b.id(), aprobador));
		assertTrue(service.listar(null, null, null, aprobador).stream().noneMatch(r -> r.id().equals(b.id())));

		// Admin ve todo pero no redacta ni decide; tampoco habilita periodos.
		assertTrue(service.listar(2028, 2, null, admin).stream().anyMatch(r -> r.id().equals(b.id())));
		assertFalse(service.obtener(b.id(), admin).permisos().editar());
		assertThrows(ApiException.class, () -> service.guardarLineas(b.id(), List.of(), admin));
		assertThrows(ApiException.class, () -> service.crearPeriodo(new CrearPeriodoRequest(ceco, 2029, 1), admin));

		// Asignado como aprobador del CECO, ya lo ve.
		jdbc.update("update ceco set approver_user_id = ? where ceco_id = ?", aprobador.userId(), ceco);
		assertEquals(b.id(), service.obtener(b.id(), aprobador).id());
	}

	/** DEC-L049: al aprobar queda un REQ en borrador por mes programado; Excel de la programacion. */
	@Test
	void aprobarGeneraBorradoresPorMesYExcel() throws IOException {
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UsuarioPrincipal pyc = principal("pyc@logistica.test", "PYC");
		UsuarioPrincipal aprobador = principal("aprobador@logistica.test", "APROBADOR");
		UsuarioPrincipal gerencia = principal("gerencia@logistica.test", "GERENCIA");
		UUID ceco = ceco("TDEMSRL", 0);
		UUID tdem = empresa("TDEMSRL");
		jdbc.update("update ceco set approver_user_id = ? where ceco_id = ?", aprobador.userId(), ceco);
		UUID simple = producto("AC01002");
		UUID tallas = jdbc.queryForObject("""
				select p.product_id from producto p
				where (select count(*) from producto_variante v where v.product_id = p.product_id and v.active) > 1
				order by p.sku_base limit 1""", UUID.class);
		precio(tdem, simple, "10");
		precio(tdem, tallas, "30");

		PeriodoDto periodo = service.crearPeriodo(new CrearPeriodoRequest(ceco, 2040, 2), pyc);
		UUID id = service.crear(new CrearPresupuestoRequest(periodo.periodId(), null), solicitante).id();
		// DEC-L120: el stock inicial del proyecto se guarda por partida y se congela al aprobar.
		var conStock = new LineaRequest(simple, linea(simple, 4, 0, 0, 0, 0, 2).meses(), BigDecimal.valueOf(5));
		service.guardarLineas(id, List.of(conStock, linea(tallas, 0, 3, 0, 0, 0, 0)), solicitante);
		service.emitir(id, solicitante);
		PresupuestoDetalleDto b = service.decidir(id, "APROBADO", null, aprobador);
		assertEquals(0, b.lineas().stream().filter(l -> l.productId().equals(simple)).findFirst().orElseThrow()
				.stockInicial().compareTo(BigDecimal.valueOf(5)));
		assertEquals(0, jdbc.queryForObject("select initial_stock from presupuesto_version_linea "
				+ "where budget_version_id = (select current_version_id from presupuesto where budget_id = ?) "
				+ "and product_id = ?", BigDecimal.class, id, simple).compareTo(BigDecimal.valueOf(5)));

		// Julio, Agosto y Diciembre: los meses con cantidades.
		assertEquals(List.of(1, 2, 6), b.requerimientos().stream().map(RequerimientoGeneradoDto::mes).toList());
		assertTrue(b.requerimientos().stream().allMatch(r -> "BORRADOR".equals(r.estado())));
		UUID julio = b.requerimientos().get(0).id();
		UUID agosto = b.requerimientos().get(1).id();
		var reqJulio = requerimientos.obtener(julio, solicitante);
		assertEquals(solicitante.userId(), reqJulio.requerimiento().requesterUserId());
		assertEquals(LocalDate.of(2040, 7, 1), reqJulio.requerimiento().requiredDate());
		assertEquals("CONSUMO", reqJulio.requerimiento().purpose());
		assertEquals(1, reqJulio.items().size());
		assertEquals(0, reqJulio.items().getFirst().cantidad().compareTo(BigDecimal.valueOf(4)));
		assertNotNull(reqJulio.items().getFirst().codigoVariante(), "una sola variante: va con ella");
		assertNull(requerimientos.obtener(agosto, solicitante).items().getFirst().codigoVariante(),
				"con tallas/colores se elige al editar");
		// DEC-L120: quien ve el presupuesto abre sus borradores (solo lectura); fuera de su ambito, no.
		assertEquals(julio, requerimientos.obtener(julio, aprobador).requerimiento().id());
		assertEquals(julio, requerimientos.obtener(julio, pyc).requerimiento().id());
		assertThrows(ApiException.class, () -> requerimientos.enviar(julio, aprobador), "leer no autoriza enviar");
		jdbc.update("update ceco set approver_user_id = null where ceco_id = ?", ceco);
		jdbc.update("update presupuesto set approver_user_id = null where budget_id = ?", id);
		assertThrows(ApiException.class, () -> requerimientos.obtener(julio, aprobador));
		jdbc.update("update ceco set approver_user_id = ? where ceco_id = ?", aprobador.userId(), ceco);
		jdbc.update("update presupuesto set approver_user_id = ? where budget_id = ?", aprobador.userId(), id);

		// El solicitante edita su borrador generado (y lo envia abajo); el aprobador solo lo lee.
		UUID varSimple = jdbc.queryForObject(
				"select variant_id from producto_variante where product_id = ? and active", UUID.class, simple);
		var edicion = new com.tdem.logistica.modules.requerimientos.dto.CrearRequerimientoRequest(ceco,
				"APROVISIONAMIENTO", "CONSUMO", "Editado por el solicitante", null,
				List.of(new com.tdem.logistica.modules.requerimientos.dto.ItemRequerimientoRequest(
						varSimple, BigDecimal.valueOf(4), null, null)));
		assertEquals("BORRADOR", requerimientos.actualizar(julio, edicion, solicitante).status());
		assertThrows(ApiException.class, () -> requerimientos.actualizar(julio, edicion, aprobador));

		// Sin talla/color no se envia; el de julio si.
		assertThrows(ApiException.class, () -> requerimientos.enviar(agosto, solicitante));
		assertEquals("PENDIENTE_APROBACION", requerimientos.enviar(julio, solicitante).status());

		// Re-aprobar: rehace los borradores, no toca el enviado ni duplica.
		service.modificar(id, "Ajustar cantidades", gerencia);
		service.guardarLineas(id, List.of(linea(simple, 9, 0, 0, 0, 0, 2), linea(tallas, 0, 1, 0, 0, 0, 0)), solicitante);
		service.emitir(id, solicitante);
		b = service.decidir(id, "APROBADO", null, gerencia);
		assertEquals(3, b.requerimientos().size());
		assertEquals(0, requerimientos.obtener(julio, solicitante).items().getFirst().cantidad()
				.compareTo(BigDecimal.valueOf(4)), "ya enviado: no cambia");
		assertEquals(0, requerimientos.obtener(agosto, solicitante).items().getFirst().cantidad()
				.compareTo(BigDecimal.ONE));
		assertTrue(requerimientos.obtener(agosto, solicitante).requerimiento().justification().contains(" v2 "));

		// Excel: metadatos, cabecera con los meses del semestre y una fila por SKU.
		PresupuestoService.Archivo excel = service.excel(id, solicitante);
		assertTrue(excel.nombre().endsWith(".xlsx"));
		try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(excel.contenido()))) {
			var hoja = wb.getSheet("Presupuesto");
			var cab = hoja.getRow(9);
			assertEquals("SKU", cab.getCell(0).getStringCellValue());
			assertEquals("Stock inicial", cab.getCell(4).getStringCellValue());
			assertEquals("Julio", cab.getCell(5).getStringCellValue());
			assertEquals("Diciembre", cab.getCell(10).getStringCellValue());
			var fila = java.util.stream.IntStream.rangeClosed(10, hoja.getLastRowNum()).mapToObj(hoja::getRow)
					.filter(r -> r.getCell(0) != null && "AC01002".equals(r.getCell(0).getStringCellValue()))
					.findFirst().orElseThrow();
			assertEquals(11.0, fila.getCell(11).getNumericCellValue(), "9 + 2");
			assertEquals(0.0, fila.getCell(4).getNumericCellValue(), "la v2 se guardo sin stock inicial");
			assertEquals(11.0, fila.getCell(12).getNumericCellValue(), "por cubrir: 11 - 0");
		}
	}

	// ------------------------------------------------------------------

	private static LineaRequest linea(UUID productId, int... meses) {
		return new LineaRequest(productId, java.util.Arrays.stream(meses).mapToObj(BigDecimal::valueOf).toList());
	}

	private void precio(UUID empresa, UUID producto, String valor) {
		jdbc.update("""
				insert into precio_venta_producto (company_id, product_id, sale_price, created_by)
				values (?, ?, ?, (select user_id from usuario where corporate_email = 'pyc@logistica.test'))""",
				empresa, producto, new BigDecimal(valor));
	}

	private UUID ceco(String empresa, int indice) {
		return jdbc.queryForList("""
				select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
				where e.code = ? and c.active order by c.code""", UUID.class, empresa).get(indice);
	}

	private UUID empresa(String code) {
		return jdbc.queryForObject("select company_id from empresa where code = ?", UUID.class, code);
	}

	private UUID producto(String sku) {
		return jdbc.queryForObject("select product_id from producto where sku_base = ?", UUID.class, sku);
	}

	private UsuarioPrincipal principal(String correo, String rol) {
		return new UsuarioPrincipal(
				jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo),
				List.of(rol));
	}
}
