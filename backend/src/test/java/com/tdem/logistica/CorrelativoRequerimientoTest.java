package com.tdem.logistica;

import com.tdem.logistica.documentos.DocumentosService;
import com.tdem.logistica.modules.aprobaciones.AprobacionService;
import com.tdem.logistica.modules.aprobaciones.dto.DecidirAprobacionRequest;
import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.maestro.MaestroService;
import com.tdem.logistica.modules.maestro.dto.AprobarSolicitudRequest;
import com.tdem.logistica.modules.maestro.dto.CrearSolicitudRequest;
import com.tdem.logistica.modules.maestro.dto.SolicitudProductoDto;
import com.tdem.logistica.modules.requerimientos.BandejaService;
import com.tdem.logistica.modules.requerimientos.CorteNumeracionService;
import com.tdem.logistica.modules.requerimientos.DevolucionRequerimientoService;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDetalleDto;
import com.tdem.logistica.modules.requerimientos.RequerimientoService;
import com.tdem.logistica.modules.requerimientos.RetiroRequerimientoService;
import com.tdem.logistica.modules.tracking.TrackingService;
import com.tdem.logistica.modules.requerimientos.dto.BandejaDto;
import com.tdem.logistica.modules.requerimientos.dto.CrearRequerimientoRequest;
import com.tdem.logistica.modules.requerimientos.dto.ItemRequerimientoRequest;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L105: correlativo REQ-0730-TDEM, orden de la bandeja y PDF F-LOG-02 v3. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class CorrelativoRequerimientoTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private RequerimientoService requerimientos;
	@Autowired private AprobacionService aprobaciones;
	@Autowired private BandejaService bandeja;
	@Autowired private DocumentosService documentos;
	@Autowired private DevolucionRequerimientoService devolucion;
	@Autowired private RetiroRequerimientoService retiro;
	@Autowired private TrackingService tracking;
	@Autowired private MaestroService maestro;
	@Autowired private CorteNumeracionService corte;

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
	void numeraAlEnviarContinuandoLaNumeracionAnterior() throws IOException {
		UsuarioPrincipal solicitante = new UsuarioPrincipal(usuario("solicitante@logistica.test"), List.of("SOLICITANTE"));
		UsuarioPrincipal aprobador = new UsuarioPrincipal(usuario("aprobador@logistica.test"), List.of("APROBADOR"));
		// DEC-L117: el APROBADOR solo decide los CECOs que tiene asignados.
		jdbc.update("update ceco set approver_user_id = ? where approver_user_id is null", aprobador.userId());
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));
		jdbc.update("update empresa set request_number_start = 730 where code = 'TDEMSRL'");
		jdbc.update("update usuario set phone = '966017325' where corporate_email = 'solicitante@logistica.test'");
		UUID producto = jdbc.queryForObject(
				"select product_id from producto_variante where internal_variant_code = 'AC01001-00'", UUID.class);
		jdbc.update("""
				insert into precio_venta_producto (company_id, product_id, sale_price, created_by)
				select company_id, ?, 164.976, ? from empresa where code = 'TDEMSRL'""", producto, logistica.userId());

		// --- El borrador no consume numero ---
		RequerimientoDto primero = requerimientos.crear(solicitud(2), solicitante);
		assertTrue(primero.code().startsWith("BOR-TDEM-"), primero.code());
		RequerimientoDto segundo = requerimientos.crear(solicitud(1), solicitante);

		// --- Se numera en el orden de envio, desde el inicio de la empresa ---
		assertEquals("REQ-0730-TDEM", requerimientos.enviar(segundo.id(), solicitante).code());
		assertEquals("REQ-0731-TDEM", requerimientos.enviar(primero.id(), solicitante).code());
		assertEquals(0, new BigDecimal("164.976").compareTo(jdbc.queryForObject(
				"select unit_value_snapshot from requerimiento_item where request_id = ?", BigDecimal.class,
				primero.id())), "el valor unitario se congela al enviar");

		// --- Observado y reenviado: conserva su numero ---
		UUID pendiente = requerimientos.obtener(primero.id(), aprobador).pendingApprovalId();
		aprobaciones.decidir(pendiente, new DecidirAprobacionRequest("OBSERVADO", null, "Corregir cantidad"), aprobador);
		requerimientos.actualizar(primero.id(), solicitud(3), solicitante);
		assertEquals("REQ-0731-TDEM", requerimientos.enviar(primero.id(), solicitante).code());
		aprobaciones.decidir(requerimientos.obtener(primero.id(), aprobador).pendingApprovalId(),
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador);

		// --- Bandeja: por numero (el mas reciente arriba) y se busca por el numero ---
		BandejaDto lista = bandeja.bandeja("proceso", null, null, null, 0, solicitante);
		List<String> codigos = lista.filas().stream().map(BandejaDto.Fila::code)
				.filter(c -> c.startsWith("REQ-073")).toList();
		assertEquals(List.of("REQ-0731-TDEM", "REQ-0730-TDEM"), codigos, "el mas reciente arriba");
		BandejaDto pendientes = bandeja.bandeja("pendientes", null, "730", null, 0, solicitante);
		assertTrue(pendientes.filas().stream().allMatch(f -> f.code().contains("730")), pendientes.toString());
		BandejaDto gestor = bandeja.bandeja("atencion", null, null, null, 0, logistica);
		List<Integer> numeros = gestor.filas().stream().map(BandejaDto.Fila::numero)
				.filter(n -> n != null).toList();
		assertEquals(numeros.stream().sorted((a, b) -> b - a).toList(), numeros, "orden por numero descendente");

		// --- PDF F-LOG-02 v3 ---
		DocumentosService.Pdf pdf = documentos.requerimiento(primero.id(), solicitante);
		assertEquals("REQ-0731-TDEM.pdf", pdf.nombre());
		String texto = texto(pdf.contenido());
		// DEC-L132: el valor por producto no se imprime, solo el total.
		assertFalse(texto.toUpperCase().contains("VALOR UNITARIO"), texto);
		assertFalse(texto.contains("164.9"), texto);
		assertTrue(texto.contains("ATENCIÓN DE REQUERIMIENTO") && texto.contains("F-LOG-02")
				&& texto.contains("19/06/2025"), texto);
		assertTrue(texto.contains("966017325") && texto.contains("3.00"), texto);
		assertFalse(texto.contains("494.93"), "un solo producto: el total daria su precio");
		assertTrue(texto(documentos.requerimiento(primero.id(), logistica).contenido()).contains("494.93"));
		assertTrue(texto.contains("EN ATENCIÓN") && texto.contains("IMPLEMENTACIÓN")
				&& texto.contains("TERRESTRE NORMAL"), texto);
		// DEC-L115: sin proposito ni fecha requerida en las especificaciones adicionales.
		assertFalse(texto.contains("Propósito:") || texto.contains("Fecha requerida"), texto);
	}

	/** DEC-L106: Logistica devuelve un REQ aprobado para corregirlo y vuelve a aprobacion. */
	@Test
	void logisticaDevuelveUnAprobadoParaCorregirlo() {
		UsuarioPrincipal solicitante = new UsuarioPrincipal(usuario("solicitante@logistica.test"), List.of("SOLICITANTE"));
		UsuarioPrincipal aprobador = new UsuarioPrincipal(usuario("aprobador@logistica.test"), List.of("APROBADOR"));
		// DEC-L117: el APROBADOR solo decide los CECOs que tiene asignados.
		jdbc.update("update ceco set approver_user_id = ? where approver_user_id is null", aprobador.userId());
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));

		RequerimientoDto req = requerimientos.crear(solicitud(4), solicitante);
		String codigo = requerimientos.enviar(req.id(), solicitante).code();
		aprobaciones.decidir(requerimientos.obtener(req.id(), aprobador).pendingApprovalId(),
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador);
		BigDecimal pedido = jdbc.queryForObject("""
				select coalesce(sum(n.qty), 0) from necesidad_compra n
				  join requerimiento_item i on i.request_item_id = n.request_item_id where i.request_id = ?""",
				BigDecimal.class, req.id());
		assertTrue(pedido.signum() > 0, "sin stock: el faltante va a compra");
		UUID consolidado = jdbc.queryForObject("""
				select n.consolidation_id from necesidad_compra n
				  join requerimiento_item i on i.request_item_id = n.request_item_id where i.request_id = ? limit 1""",
				UUID.class, req.id());

		// --- Solo Logistica, con motivo ---
		assertThrows(ApiException.class, () -> devolucion.devolver(req.id(), "Cantidad", solicitante));
		assertThrows(ApiException.class, () -> devolucion.devolver(req.id(), "  ", logistica));

		// --- Con la compra en cotizacion no se puede ---
		jdbc.update("update consolidacion set status = 'EN_COTIZACION' where consolidation_id = ?", consolidado);
		ApiException bloqueado = assertThrows(ApiException.class,
				() -> devolucion.devolver(req.id(), "Cantidad equivocada", logistica));
		assertTrue(bloqueado.getMessage().contains("cotización"), bloqueado.getMessage());
		jdbc.update("update consolidacion set status = 'ABIERTA' where consolidation_id = ?", consolidado);

		// --- Devuelto: sin reservas ni necesidades, OBSERVADO con el motivo ---
		RequerimientoDetalleDto devuelto = devolucion.devolver(req.id(), "Pidieron la camisa de GOYDEL", logistica);
		assertEquals("OBSERVADO", devuelto.requerimiento().status());
		assertEquals(codigo, devuelto.requerimiento().code(), "conserva su numero");
		assertEquals("Pidieron la camisa de GOYDEL", devuelto.observacion().motivo());
		assertEquals(0, jdbc.queryForObject("""
				select count(*) from necesidad_compra n
				  join requerimiento_item i on i.request_item_id = n.request_item_id where i.request_id = ?""",
				Integer.class, req.id()));
		assertEquals(0, jdbc.queryForObject("""
				select count(*) from reserva_stock s
				  join requerimiento_item i on i.request_item_id = s.request_item_id where i.request_id = ?""",
				Integer.class, req.id()));
		BigDecimal resto = jdbc.queryForObject(
				"select total_qty from consolidacion where consolidation_id = ?", BigDecimal.class, consolidado);
		assertTrue(resto.signum() >= 0, "el consolidado descuenta lo del REQ");
		assertEquals(1, jdbc.queryForObject("""
				select count(*) from log_cambios where entidad = 'REQUERIMIENTO' and entidad_id = ? and accion = 'DEVOLVER'""",
				Integer.class, req.id()));

		// --- Se corrige, se reenvia y se vuelve a aprobar ---
		requerimientos.actualizar(req.id(), solicitud(2), solicitante);
		requerimientos.enviar(req.id(), solicitante);
		assertEquals("EN_ATENCION", aprobaciones.decidir(requerimientos.obtener(req.id(), aprobador).pendingApprovalId(),
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador).status());
		assertEquals(0, new BigDecimal("2").compareTo(requerimientos.obtener(req.id(), solicitante).items().get(0).cantidad()));
	}

	/** DEC-L135: el solicitante retira su REQ pendiente, lo corrige y lo reenvia. */
	@Test
	void solicitanteRetiraSuPendienteParaCorregirlo() {
		UsuarioPrincipal solicitante = new UsuarioPrincipal(usuario("solicitante@logistica.test"), List.of("SOLICITANTE"));
		UsuarioPrincipal aprobador = new UsuarioPrincipal(usuario("aprobador@logistica.test"), List.of("APROBADOR"));
		jdbc.update("update ceco set approver_user_id = ? where approver_user_id is null", aprobador.userId());
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));

		RequerimientoDto req = requerimientos.crear(solicitud(4), solicitante);
		assertThrows(ApiException.class, () -> retiro.retirar(req.id(), solicitante), "un borrador no se retira");
		String codigo = requerimientos.enviar(req.id(), solicitante).code();
		UUID aprobacion = requerimientos.obtener(req.id(), aprobador).pendingApprovalId();

		// --- Solo su dueno ---
		assertThrows(ApiException.class, () -> retiro.retirar(req.id(), aprobador));
		assertThrows(ApiException.class, () -> retiro.retirar(req.id(), logistica));

		RequerimientoDetalleDto retirado = retiro.retirar(req.id(), solicitante);
		assertEquals("OBSERVADO", retirado.requerimiento().status());
		assertNull(retirado.observacion(), "nadie lo observo");
		assertTrue(aprobaciones.listarPendientes(aprobador).stream()
				.noneMatch(a -> a.requerimiento().id().equals(req.id())), "sale de la bandeja del aprobador");
		ApiException tarde = assertThrows(ApiException.class, () -> aprobaciones.decidir(aprobacion,
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador));
		assertTrue(tarde.getMessage().contains("retiró"), tarde.getMessage());
		assertTrue(tracking.obtener(req.id(), solicitante).eventos().stream()
				.anyMatch(e -> e.toString().contains("Retirado por el solicitante")));
		assertEquals(1, jdbc.queryForObject("""
				select count(*) from log_cambios where entidad = 'REQUERIMIENTO' and entidad_id = ? and accion = 'RETIRAR'""",
				Integer.class, req.id()));

		// --- Corregido y reenviado: mismo numero; aprobado ya no se retira ---
		requerimientos.actualizar(req.id(), solicitud(2), solicitante);
		assertEquals(codigo, requerimientos.enviar(req.id(), solicitante).code());
		aprobaciones.decidir(requerimientos.obtener(req.id(), aprobador).pendingApprovalId(),
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador);
		assertThrows(ApiException.class, () -> retiro.retirar(req.id(), solicitante));
		assertEquals(0, new BigDecimal("2").compareTo(requerimientos.obtener(req.id(), solicitante).items().get(0).cantidad()));
	}

	/** DEC-L107: la solicitud de alta queda en el REQ y, al aprobarse, su SKU entra como item. */
	@Test
	void solicitudDeAltaEntraAlRequerimientoAlAprobarse() throws IOException {
		UsuarioPrincipal solicitante = new UsuarioPrincipal(usuario("solicitante@logistica.test"), List.of("SOLICITANTE"));
		UsuarioPrincipal aprobador = new UsuarioPrincipal(usuario("aprobador@logistica.test"), List.of("APROBADOR"));
		// DEC-L117: el APROBADOR solo decide los CECOs que tiene asignados.
		jdbc.update("update ceco set approver_user_id = ? where approver_user_id is null", aprobador.userId());
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));
		UUID familia = jdbc.queryForObject("""
				select f.family_id from familia_producto f join tipo_producto t on t.product_type_id = f.product_type_id
				 where f.active order by t.code, f.code limit 1""", UUID.class);
		UUID und = jdbc.queryForObject("select uom_id from unidad_medida where code = 'UND'", UUID.class);

		SolicitudProductoDto smp = maestro.crearSolicitud(new CrearSolicitudRequest(familia, "Camisa manga larga",
				und, "TALLA", "S", null, "Oficina"), solicitante);
		assertEquals(1, jdbc.queryForObject("""
				select count(*) from notificacion n join usuario u on u.user_id = n.user_id
				 where u.corporate_email = 'logistica@logistica.test' and n.kind = 'PRODUCTO_SOLICITADO'""",
				Integer.class), "Logistica recibe el aviso");

		// --- Se vincula al guardar el REQ, con su cantidad ---
		CrearRequerimientoRequest base = solicitud(1);
		RequerimientoDto req = requerimientos.crear(new CrearRequerimientoRequest(base.cecoId(), base.priority(),
				base.purpose(), base.justification(), base.requiredDate(), base.items(), null, null,
				List.of(new CrearRequerimientoRequest.SolicitudAlta(smp.id(), new BigDecimal("3")))), solicitante);
		RequerimientoDetalleDto conPendiente = requerimientos.obtener(req.id(), solicitante);
		assertEquals(1, conPendiente.solicitudesAlta().size());
		assertEquals(smp.codigo(), conPendiente.solicitudesAlta().get(0).codigo());

		// --- Se envia y aprueba sin el producto nuevo ---
		requerimientos.enviar(req.id(), solicitante);
		aprobaciones.decidir(requerimientos.obtener(req.id(), aprobador).pendingApprovalId(),
				new DecidirAprobacionRequest("APROBADO", null, null), aprobador);

		// --- Logistica corrige la talla y crea el SKU: entra al REQ aprobado y va a compra ---
		SolicitudProductoDto aprobada = maestro.aprobarSolicitud(smp.id(),
				new AprobarSolicitudRequest(familia, "Camisa manga larga", und, "TALLA", "M"), logistica);
		assertEquals("APROBADO", aprobada.estado());
		RequerimientoDetalleDto despues = requerimientos.obtener(req.id(), solicitante);
		assertTrue(despues.solicitudesAlta().isEmpty());
		assertEquals(2, despues.items().size());
		var nuevo = despues.items().stream().filter(i -> i.codigoVariante().endsWith("-M")).findFirst().orElseThrow();
		assertEquals(0, new BigDecimal("3").compareTo(nuevo.cantidad()));
		assertEquals(0, new BigDecimal("3").compareTo(jdbc.queryForObject(
				"select coalesce(sum(qty), 0) from necesidad_compra where request_item_id = ?", BigDecimal.class,
				nuevo.id())), "sin stock: va a compra");
		assertFalse(texto(documentos.requerimiento(req.id(), solicitante).contenido()).contains("Alta de producto"),
				"la nota del sistema no va al F-LOG-02 (DEC-L115)");
		assertEquals(1, jdbc.queryForObject("""
				select count(*) from notificacion n join usuario u on u.user_id = n.user_id
				 where u.corporate_email = 'solicitante@logistica.test' and n.kind = 'PRODUCTO_APROBADO'""",
				Integer.class));
	}

	/** DEC-L109: Logistica fija desde la pantalla el numero con que sigue cada empresa (corte). */
	@Test
	void logisticaHaceElCorteYLuegoSoloPuedeSubir() {
		UsuarioPrincipal solicitante = new UsuarioPrincipal(usuario("solicitante@logistica.test"), List.of("SOLICITANTE"));
		UsuarioPrincipal logistica = new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));
		jdbc.update("""
				insert into ceco (company_id, code, name) select company_id, 'CORTE', 'Proyecto corte' from empresa
				 where code = 'METRIN' on conflict (company_id, code) do nothing""");
		UUID ceco = jdbc.queryForObject("""
				select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
				 where e.code = 'METRIN' and c.code = 'CORTE'""", UUID.class);

		// --- Antes del corte: numeracion provisional desde 1 ---
		RequerimientoDto a = requerimientos.crear(solicitud(ceco, 1), logistica);
		RequerimientoDto b = requerimientos.crear(solicitud(ceco, 2), logistica);
		assertEquals("REQ-0001-METRIN", requerimientos.enviar(a.id(), logistica).code());
		assertEquals("REQ-0002-METRIN", requerimientos.enviar(b.id(), logistica).code());
		CorteNumeracionService.EmpresaNumeracion antes = metrin(logistica);
		assertFalse(antes.corteHecho());
		assertEquals(3, antes.proximo());

		assertThrows(ApiException.class, () -> corte.estado(solicitante), "solo Logistica");
		assertThrows(ApiException.class, () -> corte.fijar("METRIN", 1500, "Corte", solicitante));
		assertThrows(ApiException.class, () -> corte.fijar("METRIN", 1500, " ", logistica), "pide motivo");

		// --- Corte: lo enviado se renumera desde el numero que se escribe, en el mismo orden ---
		CorteNumeracionService.EmpresaNumeracion hecho = corte.fijar("METRIN", 1500, "Corte con el sistema anterior",
				logistica);
		assertTrue(hecho.corteHecho());
		assertEquals(1502, hecho.proximo());
		assertEquals("REQ-1500-METRIN", requerimientos.obtener(a.id(), logistica).requerimiento().code());
		assertEquals("REQ-1501-METRIN", requerimientos.obtener(b.id(), logistica).requerimiento().code());
		RequerimientoDto c = requerimientos.crear(solicitud(ceco, 1), logistica);
		assertEquals("REQ-1502-METRIN", requerimientos.enviar(c.id(), logistica).code());

		// --- Despues del corte solo sube: nunca a un numero ya usado ---
		assertThrows(ApiException.class, () -> corte.fijar("METRIN", 1502, "Volver atras", logistica));
		assertEquals(20000, corte.fijar("METRIN", 20000, "Salto acordado con Logistica", logistica).proximo());
		RequerimientoDto d = requerimientos.crear(solicitud(ceco, 1), logistica);
		assertEquals("REQ-20000-METRIN", requerimientos.enviar(d.id(), logistica).code(), "mas de 4 digitos");
		assertEquals("REQ-1500-METRIN", requerimientos.obtener(a.id(), logistica).requerimiento().code(),
				"un salto no renumera");
		assertEquals(2, jdbc.queryForObject("""
				select count(*) from log_cambios where entidad = 'empresa'
				   and accion in ('CORTE_NUMERACION_REQ', 'SALTO_NUMERACION_REQ')""", Integer.class));
	}

	private CorteNumeracionService.EmpresaNumeracion metrin(UsuarioPrincipal principal) {
		return corte.estado(principal).stream().filter(e -> e.empresa().equals("METRIN")).findFirst().orElseThrow();
	}

	// ------------------------------------------------------------------

	private CrearRequerimientoRequest solicitud(UUID ceco, int cantidad) {
		UUID variante = jdbc.queryForObject(
				"select variant_id from producto_variante where internal_variant_code = 'AC01001-00'", UUID.class);
		return new CrearRequerimientoRequest(ceco, "IMPLEMENTACION", "CONSUMO", "Reposicion de materiales de oficina",
				LocalDate.now(ZoneId.of("America/Lima")),
				List.of(new ItemRequerimientoRequest(variante, new BigDecimal(cantidad), null, null)));
	}

	private CrearRequerimientoRequest solicitud(int cantidad) {
		UUID empresa = jdbc.queryForObject("select company_id from empresa where code = 'TDEMSRL'", UUID.class);
		UUID ceco = jdbc.queryForObject("select ceco_id from ceco where company_id = ? and code = 'ADM'", UUID.class, empresa);
		UUID variante = jdbc.queryForObject(
				"select variant_id from producto_variante where internal_variant_code = 'AC01001-00'", UUID.class);
		return new CrearRequerimientoRequest(ceco, "IMPLEMENTACION", "CONSUMO", "Reposicion de materiales de oficina",
				LocalDate.now(ZoneId.of("America/Lima")),
				List.of(new ItemRequerimientoRequest(variante, new BigDecimal(cantidad), null, null)));
	}

	private static String texto(byte[] pdf) throws IOException {
		try (var doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		}
	}

	private UUID usuario(String correo) {
		return jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo);
	}
}
