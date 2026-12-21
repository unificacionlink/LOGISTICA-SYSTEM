package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.documentos.DocumentosService.Pdf;
import com.tdem.logistica.documentos.VistaPrevia;
import com.tdem.logistica.documentos.VistaPreviaService;
import com.tdem.logistica.modules.cajachica.CompraCajaChicaService;
import com.tdem.logistica.modules.cajachica.dto.RegistrarCompraCajaChicaRequest;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest;
import com.tdem.logistica.modules.compras.dto.CrearOrdenDirectaRequest.Linea;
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
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * DEC-L127: vista previa de un formato antes de guardarlo. Corre la operación real, arma el
 * PDF con la marca de agua y la revierte: no queda nada en la BD ni en el almacenamiento.
 */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class VistaPreviaTest {

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private VistaPreviaService vistaPrevia;
	@Autowired private CompraCajaChicaService cajaChica;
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
	void ordenDirectaSeVeConMarcaYNoQuedaGuardada() throws IOException {
		UsuarioPrincipal log = principal("logistica@logistica.test", "LOGISTICA");
		UUID prov = jdbc.queryForObject("insert into proveedor (ruc, legal_name) values (?, ?) returning supplier_id",
				UUID.class, "20100000091", "Proveedor vista previa");
		int ordenes = contar("orden_abastecimiento");
		int auditoria = contar("log_cambios");
		int habilitados = contar("proveedor_producto");

		Pdf pdf = vistaPrevia.ordenDirecta(orden(prov, List.of(
				new Linea(variante("AC01006-00"), null, new BigDecimal("2"), new BigDecimal("15"), null),
				new Linea(null, "Traslado de materiales a obra", BigDecimal.ONE, new BigDecimal("40"), null))), log);

		String texto = texto(pdf.contenido());
		assertTrue(conMarca(texto), texto);
		assertTrue(texto.contains("Traslado de materiales a obra"), texto);
		assertTrue(pdf.nombre().startsWith("VISTA_PREVIA_"), pdf.nombre());
		assertEquals(ordenes, contar("orden_abastecimiento"), "la orden no queda guardada");
		assertEquals(habilitados, contar("proveedor_producto"), "el proveedor no queda habilitado");
		assertEquals(auditoria, contar("log_cambios"));
		assertFalse(VistaPrevia.enCurso(), "la marca de vista previa no queda pegada al hilo");

		// Las validaciones son las mismas que al guardar.
		assertThrows(ApiException.class, () -> vistaPrevia.ordenDirecta(orden(prov, List.of(
				new Linea(null, " ", BigDecimal.ONE, BigDecimal.TEN, null))), log));
		assertThrows(ApiException.class, () -> vistaPrevia.ordenDirecta(orden(prov, List.of(
				new Linea(null, "Servicio", BigDecimal.ONE, BigDecimal.TEN, null))),
				principal("solicitante@logistica.test", "SOLICITANTE")));
		assertEquals(ordenes, contar("orden_abastecimiento"));
	}

	@Test
	void cajaChicaNuevaYEditadaSinSubirLaFacturaNiGuardar() {
		UsuarioPrincipal solicitante = principal("solicitante@logistica.test", "SOLICITANTE");
		UUID adm = jdbc.queryForObject("""
				select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
				 where e.code = 'TDEMSRL' and c.code = 'ADM'""", UUID.class);
		LocalDate hoy = LocalDate.now(ZoneId.of("America/Lima"));
		int compras = contar("caja_chica_compra");

		Pdf nueva = vistaPrevia.ordenCajaChica(null, compra(adm, hoy, "B001", "501", "Cinta aislante"), solicitante);
		String texto = texto(nueva.contenido());
		assertTrue(conMarca(texto) && texto.contains("Cinta aislante"), texto);
		assertEquals(compras, contar("caja_chica_compra"), "la compra no queda registrada");
		verify(storage, never()).subir(anyString(), any(), anyString());

		// Fuera de la vista previa no se puede registrar sin factura.
		assertThrows(IllegalStateException.class,
				() -> cajaChica.registrarParaVistaPrevia(compra(adm, hoy, "B001", "502", "Cinta"), solicitante));

		// Editada: se ve con los datos nuevos y la compra sigue como estaba.
		UUID id = jdbc.queryForObject("""
				insert into caja_chica_compra (purchase_id, purchase_code, company_id, ceco_id, purchase_user_id,
				  purchase_date, supplier_name, document_type, document_series, document_number, total, evidence_url)
				select gen_random_uuid(), 'CC-VP-1', c.company_id, c.ceco_id, ?, ?, 'Ferretería El Puerto', 'BOLETA',
				       'B001', '503', 10, 'https://x/f.pdf'
				  from ceco c where c.ceco_id = ? returning purchase_id""",
				UUID.class, solicitante.userId(), hoy, adm);
		Pdf editada = vistaPrevia.ordenCajaChica(id, compra(adm, hoy, "B001", "503", "Guantes de nitrilo"), solicitante);
		assertTrue(texto(editada.contenido()).contains("Guantes de nitrilo"));
		assertEquals(0, jdbc.queryForObject("select edit_count from caja_chica_compra where purchase_id = ?",
				Integer.class, id), "la edición no queda guardada");
	}

	// ------------------------------------------------------------------

	private static CrearOrdenDirectaRequest orden(UUID prov, List<Linea> lineas) {
		return new CrearOrdenDirectaRequest(prov, "PEN", "CONTADO", "ALMACEN_CLIENTE", null,
				3, "CALENDARIO", "MAS_IGV", null, null, null, lineas, null, null);
	}

	private static RegistrarCompraCajaChicaRequest compra(UUID ceco, LocalDate fecha, String serie, String numero,
			String descripcion) {
		return new RegistrarCompraCajaChicaRequest(ceco, fecha, null, "Ferretería El Puerto", "BOLETA", serie, numero,
				null, null, List.of(new RegistrarCompraCajaChicaRequest.Linea(null, descripcion, BigDecimal.ONE,
						new BigDecimal("25"))));
	}

	private int contar(String tabla) {
		return jdbc.queryForObject("select count(*) from " + tabla, Integer.class);
	}

	private UUID variante(String codigo) {
		return jdbc.queryForObject("select variant_id from producto_variante where internal_variant_code = ?",
				UUID.class, codigo);
	}

	private UsuarioPrincipal principal(String correo, String rol) {
		return new UsuarioPrincipal(jdbc.queryForObject("select user_id from usuario where corporate_email = ?",
				UUID.class, correo), List.of(rol));
	}

	/** La marca va en diagonal: el extractor la parte en trozos, así que se busca sin espacios. */
	private static boolean conMarca(String texto) {
		return texto.replaceAll("\\s", "").contains("VISTAPREVIA");
	}

	private static String texto(byte[] pdf) {
		try (var doc = Loader.loadPDF(pdf)) {
			return new PDFTextStripper().getText(doc);
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}
}
