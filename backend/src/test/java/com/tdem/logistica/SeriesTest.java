package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.documentos.DocumentosService;
import com.tdem.logistica.modules.almacen.DespachoService;
import com.tdem.logistica.modules.almacen.EntregaDirectaService;
import com.tdem.logistica.modules.almacen.PreparacionNotaService;
import com.tdem.logistica.modules.almacen.RecepcionDestinoService;
import com.tdem.logistica.modules.almacen.RecepcionService;
import com.tdem.logistica.modules.almacen.dto.*;
import com.tdem.logistica.modules.compras.OrdenDirectaService;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest;
import com.tdem.logistica.modules.compras.dto.OrdenDto;
import com.tdem.logistica.modules.series.ConsultaSeriesService;
import com.tdem.logistica.modules.series.SerieService;
import com.tdem.logistica.modules.series.dto.*;
import com.tdem.logistica.modules.stock.StockService;
import com.tdem.logistica.modules.stock.dto.AjusteStockRequest;
import com.tdem.logistica.security.UsuarioPrincipal;
import com.tdem.logistica.storage.StorageClient;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DEC-L125: trazabilidad por numero de serie. Rige desde ahora: lo que habia en el almacen sale
 * sin serie; lo que entra lleva sus series y al despachar se eligen. La formateria va por rango
 * del talonario y el rango se divide al despachar una parte.
 */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class SeriesTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private OrdenDirectaService directas;
	@Autowired private RecepcionService recepcion;
	@Autowired private EntregaDirectaService entregas;
	@Autowired private DespachoService despacho;
	@Autowired private PreparacionNotaService preparacion;
	@Autowired private RecepcionDestinoService destino;
	@Autowired private ConsultaSeriesService consultas;
	@Autowired private SerieService series;
	@Autowired private StockService stock;
	@Autowired private DocumentosService documentos;
	@MockitoBean private StorageClient storage;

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
	void porUnidadEntraConSusSeriesYSaleEligiendolas() throws IOException {
		UsuarioPrincipal log = logistica();
		modo("AC01003", "UNIDAD");
		ajuste("AC01003-00", 2);  // stock anterior a las series: sale sin serie
		UUID oc = ordenDirecta("20100000201", "AC01003-00", 3, false);
		UUID linea = lineaPorRecibir(oc);

		ApiException faltan = assertThrows(ApiException.class, () -> recibir(oc, linea, 3, null, "SN-1", "SN-2"));
		assertTrue(faltan.getMessage().contains("registra 3"), faltan.getMessage());
		ApiException repetida = assertThrows(ApiException.class, () -> recibir(oc, linea, 3, null, "SN-1", "sn-1", "SN-2"));
		assertTrue(repetida.getMessage().contains("repetida"), repetida.getMessage());

		RecepcionOrdenDto ro = recibir(oc, linea, 3, "HP", " sn-1 ", "SN-2", "SN-3");
		RecepcionItemDto recibido = ro.recepciones().get(0).items().get(0);
		assertEquals(List.of("SN-1", "SN-2", "SN-3"), recibido.series(), "en mayusculas y sin espacios");
		assertEquals("HP", recibido.marca());
		assertEquals(3, cuenta("select count(*) from serie s join producto p on p.product_id = s.product_id "
				+ "where p.sku_base = 'AC01003' and s.status = 'EN_ALMACEN' and s.brand = 'HP'"));

		UUID otra = ordenDirecta("20100000202", "AC01003-00", 1, false);
		ApiException ya = assertThrows(ApiException.class, () -> recibir(otra, lineaPorRecibir(otra), 1, null, "SN-2"));
		assertTrue(ya.getMessage().contains("ya está registrada"), ya.getMessage());

		var saldo = saldo("AC01003-00");
		assertEquals(0, saldo.fisico().compareTo(new BigDecimal("5")));
		assertEquals(0, saldo.conSerie().compareTo(new BigDecimal("3")));
		assertEquals("UNIDAD", saldo.modoSerie());

		// REQ de 4: hay 2 sin serie, asi que al menos 2 deben salir con serie.
		UUID req = requerimientoReservado("REQ-SER-U", "AC01003-00", 4);
		UUID item = itemDe(req);
		ItemPorDespacharDto porDespachar = despacho.obtenerDespacho(req, log).items().get(0);
		assertEquals("UNIDAD", porDespachar.modoSerie());
		assertEquals(0, porDespachar.sinSerie().compareTo(new BigDecimal("2")));
		assertEquals(3, porDespachar.seriesDisponibles().size());
		UUID sn1 = serie("SN-1");
		UUID sn2 = serie("SN-2");
		ApiException pocas = assertThrows(ApiException.class, () -> nota(req, item, 4, elegir(sn1)));
		assertTrue(pocas.getMessage().contains("Elige 1"), pocas.getMessage());

		NotaInventarioDetalleDto ni = nota(req, item, 4, elegir(sn1, sn2));
		NotaItemDto lineaNi = ni.items().get(0);
		assertEquals(List.of("SN-1", "SN-2"), lineaNi.series().stream().map(SerieNotaDto::numero).toList());
		assertEquals("ENTREGADA", estado(sn1));
		assertEquals(cecoAdm(), jdbc.queryForObject("select current_ceco_id from serie where serial_id = ?", UUID.class, sn1));
		try (var doc = Loader.loadPDF(documentos.notaInventario(ni.nota().inventoryNoteId(), log).contenido())) {
			String texto = new PDFTextStripper().getText(doc);
			assertTrue(texto.contains("SN-1, SN-2"), texto);
		}

		// Anular la NI devuelve las series al almacen.
		despacho.anularNota(ni.nota().inventoryNoteId(), "Error de digitación", log);
		assertEquals("EN_ALMACEN", estado(sn1));
		assertNull(jdbc.queryForObject("select current_ceco_id from serie where serial_id = ?", UUID.class, sn1));

		// Buscar e historial.
		List<SerieDto> halladas = consultas.buscar("sn-2", null, gerencia());
		assertEquals(1, halladas.size());
		assertEquals("Proveedor 20100000201", halladas.get(0).proveedor());
		SerieDetalleDto historial = consultas.detalle(sn2, gerencia());
		assertEquals(List.of("ENTRADA", "SALIDA", "ANULACION"),
				historial.movimientos().stream().map(SerieDetalleDto.Movimiento::tipo).toList());
		assertEquals(ni.nota().inventoryNoteCode(), historial.movimientos().get(1).documento());
		assertEquals("REQ-SER-U", historial.movimientos().get(1).requerimiento());
		assertThrows(ApiException.class, () -> consultas.buscar("SN", null,
				new UsuarioPrincipal(UUID.randomUUID(), List.of("SOLICITANTE"))));

		// Un ajuste no retira unidades con serie; la baja de la serie si.
		ApiException ajuste = assertThrows(ApiException.class, () -> stock.registrarAjuste(
				new AjusteStockRequest(variante("AC01003-00"), new BigDecimal("-3"), "conteo"), log));
		assertTrue(ajuste.getMessage().contains("con serie"), ajuste.getMessage());
		stock.registrarAjuste(new AjusteStockRequest(variante("AC01003-00"), new BigDecimal("-2"), "conteo"), log);
		UUID sn3 = serie("SN-3");
		series.darDeBaja(sn3, new BajaSerieRequest("Equipo dañado sin reparación", null, null), log);
		assertEquals("BAJA", estado(sn3));
		assertEquals(0, saldo("AC01003-00").fisico().compareTo(new BigDecimal("2")));
		assertEquals(0, saldo("AC01003-00").conSerie().compareTo(new BigDecimal("2")));
	}

	@Test
	void formateriaPorRangoSeDivideAlDespachar() {
		UsuarioPrincipal log = logistica();
		modo("AC01004", "RANGO");
		UUID oc = ordenDirecta("20100000203", "AC01004-00", 1000, false);
		UUID linea = lineaPorRecibir(oc);
		ApiException suma = assertThrows(ApiException.class, () -> recibirRangos(oc, linea, 1000, "0001", "0999"));
		assertTrue(suma.getMessage().contains("suman 999"), suma.getMessage());
		ApiException cruce = assertThrows(ApiException.class,
				() -> recibirRangos(oc, linea, 1000, "0001", "0600", "0500", "0899"));
		assertTrue(cruce.getMessage().contains("se cruzan"), cruce.getMessage());
		recibirRangos(oc, linea, 1000, "0001", "1000");

		UUID otra = ordenDirecta("20100000204", "AC01004-00", 500, false);
		ApiException registrado = assertThrows(ApiException.class,
				() -> recibirRangos(otra, lineaPorRecibir(otra), 500, "0900", "1399"));
		assertTrue(registrado.getMessage().contains("ya registrado"), registrado.getMessage());

		UUID req = requerimientoReservado("REQ-SER-R", "AC01004-00", 200);
		UUID rango = serie("0001");
		NotaInventarioDetalleDto ni = nota(req, itemDe(req), 200,
				List.of(new SerieElegida(rango, "1", "200")));
		assertEquals(List.of("0001-0200"), ni.items().get(0).series().stream().map(SerieNotaDto::numero).toList());
		UUID resto = serie("0201");
		assertEquals("EN_ALMACEN", estado(resto));
		assertEquals("ENTREGADA", estado(rango));
		assertEquals(List.of("0001-1000"), recepcion.obtenerRecepcionOrden(oc, log).recepciones().get(0).items().get(0)
				.series(), "la recepcion muestra el rango como entro");

		// Un folio se encuentra dentro de su rango; el resto conserva el historial del rango.
		assertEquals("0001-0200", consultas.buscar("150", "ENTREGADA", log).get(0).numero());
		assertEquals(List.of("ENTRADA", "DIVISION"), consultas.detalle(resto, log).movimientos().stream()
				.map(SerieDetalleDto.Movimiento::tipo).toList());
		assertEquals(0, saldo("AC01004-00").conSerie().compareTo(new BigDecimal("800")));
	}

	@Test
	void devueltoDesdeElDestinoQuedaEnCuarentena() {
		UsuarioPrincipal log = logistica();
		modo("AC01005", "UNIDAD");
		UUID oc = ordenDirecta("20100000205", "AC01005-00", 2, false);
		recibir(oc, lineaPorRecibir(oc), 2, null, "LAP-01", "LAP-02");
		UUID req = requerimientoReservado("REQ-SER-D", "AC01005-00", 2);
		UUID lap1 = serie("LAP-01");
		NotaInventarioDetalleDto ni = nota(req, itemDe(req), 2, elegir(lap1, serie("LAP-02")));
		UUID noteId = ni.nota().inventoryNoteId();
		preparacion.confirmarPicking(noteId, log);
		preparacion.embalar(noteId, 1, "https://drive.test/embalaje.jpg", log);
		UUID envio = despacho.registrarEnvio(noteId, new RegistrarEnvioRequest("PROPIO", null, null, null, null,
				null, null, null, null, null, "https://ticket.test/envio"), log).nota().envio().shipmentId();
		UUID item = ni.items().get(0).issueItemId();
		destino.registrar(envio, new RecepcionDestinoRequest(UUID.randomUUID(),
				List.of(new RecepcionDestinoRequest.Linea(item, new BigDecimal("2"))), "NO_CONFORME", "Pantalla rota",
				"https://drive.test/conformidad.pdf"), null, log);

		ApiException cual = assertThrows(ApiException.class, () -> destino.resolver(envio,
				new ResolverObservadoRequest(item, BigDecimal.ONE, "DEVOLVER", "https://drive.test/ev.jpg"), log));
		assertTrue(cual.getMessage().contains("qué números de serie"), cual.getMessage());
		destino.resolver(envio, new ResolverObservadoRequest(item, BigDecimal.ONE, "DEVOLVER",
				"https://drive.test/ev.jpg", elegir(lap1)), log);
		assertEquals("EN_CUARENTENA", estado(lap1));
		assertEquals("ENTREGADA", estado(serie("LAP-02")));
	}

	@Test
	void entregaDirectaDejaLasSeriesEnElCeco() {
		UsuarioPrincipal log = logistica();
		modo("AC01007", "UNIDAD");
		UUID oc = ordenDirecta("20100000206", "AC01007-00", 2, true);
		EntregaDirectaDto e = entregas.obtener(oc, log);
		EntregaDirectaDto.Linea l = e.destinos().get(0).lineas().get(0);
		assertEquals("UNIDAD", l.modoSerie());
		ApiException sinSeries = assertThrows(ApiException.class, () -> entregaDirecta(oc, l, "G-1", List.of()));
		assertTrue(sinSeries.getMessage().contains("registra 2"), sinSeries.getMessage());
		entregaDirecta(oc, l, "G-2", List.of(new SerieInput("TAL-9", null), new SerieInput("TAL-10", null)));
		assertEquals("ENTREGADA", estado(serie("TAL-9")));
		assertEquals(cecoAdm(), jdbc.queryForObject("select current_ceco_id from serie where serial_id = ?", UUID.class,
				serie("TAL-10")));
		assertEquals(List.of("ENTREGA_DIRECTA"), consultas.detalle(serie("TAL-9"), log).movimientos().stream()
				.map(SerieDetalleDto.Movimiento::tipo).toList());
		assertEquals(0, saldo("AC01007-00").conSerie().signum(), "no pasa por el almacen");
	}

	// ------------------------------------------------------------------

	private EntregaDirectaDto entregaDirecta(UUID oc, EntregaDirectaDto.Linea l, String guia, List<SerieInput> lista) {
		return entregas.registrar(oc, new RegistrarEntregaDirectaRequest(cecoAdm(),
				new GuiaInput("T001", guia, LocalDate.now()), "https://drive.test/constancia.pdf", null,
				List.of(new RegistrarEntregaDirectaRequest.Linea(l.orderItemId(), l.needId(), l.requestItemId(),
						new BigDecimal("2"), null, lista, null))), null, logistica());
	}

	private RecepcionOrdenDto recibir(UUID oc, UUID linea, int qty, String marca, String... numeros) {
		List<SerieInput> lista = java.util.Arrays.stream(numeros).map(n -> new SerieInput(n, null)).toList();
		return recepcion.registrar(oc, new RegistrarRecepcionRequest(List.of(new RecepcionItemInput(linea,
				BigDecimal.valueOf(qty), "CONFORME", null, null, lista, marca)), null, null), logistica());
	}

	private RecepcionOrdenDto recibirRangos(UUID oc, UUID linea, int qty, String... limites) {
		List<SerieInput> lista = new java.util.ArrayList<>();
		for (int i = 0; i < limites.length; i += 2) {
			lista.add(new SerieInput(limites[i], limites[i + 1]));
		}
		return recepcion.registrar(oc, new RegistrarRecepcionRequest(List.of(new RecepcionItemInput(linea,
				BigDecimal.valueOf(qty), "CONFORME", null, null, lista, null)), null, null), logistica());
	}

	private NotaInventarioDetalleDto nota(UUID req, UUID item, int qty, List<SerieElegida> elegidas) {
		return despacho.crearNotaInventario(req, new CrearNotaRequest(List.of(new DespachoItemInput(item,
				BigDecimal.valueOf(qty), elegidas)), null, null, null), logistica());
	}

	private static List<SerieElegida> elegir(UUID... ids) {
		return java.util.Arrays.stream(ids).map(id -> new SerieElegida(id, null, null)).toList();
	}

	private UUID ordenDirecta(String ruc, String codigoVariante, int qty, boolean entregaDirecta) {
		UUID prov = jdbc.queryForObject("insert into proveedor (ruc, legal_name) values (?, ?) returning supplier_id",
				UUID.class, ruc, "Proveedor " + ruc);
		OrdenDto oc = directas.crear(new CrearOrdenDirectaRequest(prov, "PEN", "CONTADO", "ALMACEN_CLIENTE", null,
				3, "CALENDARIO", "MAS_IGV", null, entregaDirecta ? cecoAdm() : null, null,
				List.of(new CrearOrdenDirectaRequest.Linea(variante(codigoVariante), null, BigDecimal.valueOf(qty),
						BigDecimal.ONE, null)), entregaDirecta ? Boolean.TRUE : null, null), logistica());
		return oc.orderId();
	}

	private UUID lineaPorRecibir(UUID oc) {
		return recepcion.obtenerRecepcionOrden(oc, logistica()).items().get(0).orderItemId();
	}

	/** REQ en atencion con la cantidad reservada del stock del almacen central. */
	private UUID requerimientoReservado(String codigo, String codigoVariante, int qty) {
		UUID req = jdbc.queryForObject("""
				insert into requerimiento (request_code, company_id, ceco_id, requester_user_id, requester_type,
				  purpose, justification, status, priority)
				select ?, company_id, ceco_id, ?, 'INTERNO', 'CONSUMO', 'prueba', 'EN_ATENCION', 'APROVISIONAMIENTO'
				  from ceco where ceco_id = ? returning request_id""", UUID.class, codigo,
				usuario("solicitante@logistica.test"), cecoAdm());
		UUID item = jdbc.queryForObject("""
				insert into requerimiento_item (request_id, product_id, variant_id, uom_id, qty_requested)
				select ?, v.product_id, v.variant_id, p.base_uom_id, ?
				  from producto_variante v join producto p on p.product_id = v.product_id
				 where v.internal_variant_code = ? returning request_item_id""", UUID.class, req, qty, codigoVariante);
		jdbc.update("""
				insert into reserva_stock (request_item_id, warehouse_id, product_id, variant_id, qty_reserved, status,
				  reserved_at, origin)
				select ?, a.warehouse_id, v.product_id, v.variant_id, ?, 'RESERVADA', now(), 'VERIFICACION_STOCK'
				  from almacen a, producto_variante v where a.is_group_central and v.internal_variant_code = ?""",
				item, qty, codigoVariante);
		return req;
	}

	private void ajuste(String codigoVariante, int qty) {
		stock.registrarAjuste(new AjusteStockRequest(variante(codigoVariante), BigDecimal.valueOf(qty), "inventario previo"),
				logistica());
	}

	private com.tdem.logistica.modules.stock.dto.SaldoStockDto saldo(String codigoVariante) {
		return stock.listarSaldos(logistica()).stream().filter(s -> s.codigoVariante().equals(codigoVariante))
				.findFirst().orElseThrow();
	}

	private void modo(String sku, String modo) {
		jdbc.update("update producto set serial_mode = ?, serial_control = true where sku_base = ?", modo, sku);
	}

	private UUID itemDe(UUID req) {
		return jdbc.queryForObject("select request_item_id from requerimiento_item where request_id = ?", UUID.class, req);
	}

	private UUID serie(String numero) {
		return jdbc.queryForObject("select serial_id from serie where serial_number = ? and status <> 'BAJA'",
				UUID.class, numero);
	}

	private String estado(UUID serialId) {
		return jdbc.queryForObject("select status from serie where serial_id = ?", String.class, serialId);
	}

	private int cuenta(String sql) {
		return jdbc.queryForObject(sql, Integer.class);
	}

	private UUID variante(String codigo) {
		return jdbc.queryForObject("select variant_id from producto_variante where internal_variant_code = ?",
				UUID.class, codigo);
	}

	private UUID cecoAdm() {
		return jdbc.queryForObject("""
				select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
				 where e.code = 'TDEMSRL' and c.code = 'ADM'""", UUID.class);
	}

	private UsuarioPrincipal logistica() {
		return new UsuarioPrincipal(usuario("logistica@logistica.test"), List.of("LOGISTICA"));
	}

	private UsuarioPrincipal gerencia() {
		return new UsuarioPrincipal(usuario("gerencia@logistica.test"), List.of("GERENCIA"));
	}

	private UUID usuario(String correo) {
		return jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo);
	}
}
