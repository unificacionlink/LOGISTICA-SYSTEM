package com.tdem.logistica;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.auth.AuthService;
import com.tdem.logistica.modules.identidad.AdminService;
import com.tdem.logistica.modules.identidad.CredencialesService.Ingreso;
import com.tdem.logistica.modules.identidad.dto.AdminDatosDto;
import com.tdem.logistica.modules.notificaciones.DespachadorCorreos;
import com.tdem.logistica.modules.notificaciones.EnvioCorreo;
import com.tdem.logistica.security.UsuarioPrincipal;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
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
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L136: credenciales por correo y quien ya ingreso. */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class CredencialesTest {

	private static final String INICIAL = "Logistica2026!";
	private static final Pattern PASSWORD = Pattern.compile("Contraseña temporal</td><td[^>]*>([^<]+)</td>");

	static class EnvioFalso implements EnvioCorreo {
		final List<Mensaje> enviados = new CopyOnWriteArrayList<>();
		volatile boolean configurado = true;
		volatile boolean fallar;

		@Override
		public boolean configurado() {
			return configurado;
		}

		@Override
		public String enviar(Mensaje m) {
			if (fallar) {
				throw new CorreoNoEnviado("Resend respondio 503");
			}
			enviados.add(m);
			return "re_" + m.id();
		}
	}

	@TestConfiguration
	static class Config {
		@Bean
		@Primary
		EnvioFalso envioFalso() {
			return new EnvioFalso();
		}
	}

	private static EmbeddedPostgres pg;

	@Autowired private JdbcTemplate jdbc;
	@Autowired private AdminService admin;
	@Autowired private AuthService auth;
	@Autowired private DespachadorCorreos despachador;
	@Autowired private EnvioFalso envio;

	@DynamicPropertySource
	static void bd(DynamicPropertyRegistry registry) throws IOException, SQLException {
		pg = BdRrhhSimulada.iniciar();
		registry.add("spring.datasource.url", () -> BdRrhhSimulada.jdbcUrl(pg));
		registry.add("spring.datasource.username", () -> BdRrhhSimulada.USUARIO_APP);
		registry.add("spring.datasource.password", () -> BdRrhhSimulada.PASSWORD_APP);
		registry.add("app.jwt.secret", () -> "clave-de-prueba-solo-para-tests-0123456789-abcdefghijklmnop");
		registry.add("app.correo.intervalo-ms", () -> "3600000");
	}

	@AfterAll
	static void detener() throws IOException {
		if (pg != null) {
			pg.close();
		}
	}

	@Test
	void enviaCredencialesYMuestraQuienIngreso() {
		UsuarioPrincipal adminP = new UsuarioPrincipal(id("admin"), List.of("ADMIN"));
		UsuarioPrincipal logistica = new UsuarioPrincipal(id("logistica"), List.of("LOGISTICA"));
		UUID ana = id("solicitante");
		UUID beto = id("aprobador");
		UUID caro = id("pyc");
		jdbc.update("update usuario set must_change_password = true where user_id in (?, ?)", ana, beto);

		// --- Solo ADMIN; sin correo configurado no se cambia ninguna contrasena ---
		assertThrows(ApiException.class, () -> admin.enviarCredenciales(ana, logistica));
		assertThrows(ApiException.class, () -> admin.enviarCredenciales(List.of(ana), logistica));
		envio.configurado = false;
		String hash = hash(ana);
		assertThrows(ApiException.class, () -> admin.enviarCredenciales(List.of(ana), adminP));
		assertEquals(hash, hash(ana));
		envio.configurado = true;

		// --- A varios: quien ya usa su propia contrasena se omite y la conserva ---
		AdminService.EnvioCredenciales r = admin.enviarCredenciales(List.of(ana, beto, caro), adminP);
		assertEquals(2, r.enviados());
		assertFalse(ingreso(r.datos(), ana).haIngresado());
		assertEquals("PENDIENTE", ingreso(r.datos(), ana).correoEstado());
		assertTrue(ingreso(r.datos(), caro).haIngresado());
		auth.login(correo("pyc"), INICIAL, false);
		assertThrows(ApiException.class, () -> auth.login(correo("solicitante"), INICIAL, false), "la anterior ya no sirve");

		// --- Reenviar antes de que salga: solo sale el ultimo ---
		admin.enviarCredenciales(ana, adminP);
		assertEquals(2, despachador.enviarPendientes());
		String password = passwordDe("solicitante");
		assertEquals(0, contar("select count(*) from correo_saliente where event_type = 'CREDENCIALES' and html <> ''"),
				"la contrasena no queda guardada");
		assertEquals("ENVIADO", ingreso(admin.datos(adminP), ana).correoEstado());
		assertEquals(3, contar("select count(*) from log_cambios where accion = 'ENVIAR_CREDENCIALES'"));

		// --- Con lo recibido ingresa, y ADMIN lo ve ---
		assertTrue(auth.login(correo("solicitante"), password, false).usuario().debeCambiarPassword());
		Ingreso deAna = ingreso(admin.datos(adminP), ana);
		assertTrue(deAna.haIngresado());
		assertNotNull(deAna.ultimoIngreso());
		assertThrows(ApiException.class, () -> admin.enviarCredenciales(List.of(ana), adminP), "ya ingreso");

		// --- Una contrasena temporal a mano descarta el correo en cola ---
		admin.enviarCredenciales(beto, adminP);
		admin.passwordTemporal(beto, adminP);
		assertEquals(0, despachador.enviarPendientes());

		// --- Cambiar el correo (DEC-L137): lo que estaba en cola iba a la direccion anterior ---
		admin.enviarCredenciales(beto, adminP);
		assertThrows(ApiException.class, () -> admin.cambiarCorreo(beto, "nuevo@logistica.test", logistica));
		assertThrows(ApiException.class, () -> admin.cambiarCorreo(beto, correo("pyc"), adminP), "ya lo usa otro");
		assertNull(ingreso(admin.cambiarCorreo(beto, " Nuevo@Logistica.test ", adminP), beto).correoEstado());
		assertEquals(0, despachador.enviarPendientes());
		assertEquals("nuevo@logistica.test", jdbc.queryForObject(
				"select corporate_email from usuario where user_id = ?", String.class, beto));

		// --- Si no se pudo enviar tras los reintentos, se ve y tampoco queda la contrasena ---
		envio.fallar = true;
		admin.enviarCredenciales(beto, adminP);
		for (int i = 0; i < 5; i++) {
			jdbc.update("update correo_saliente set next_attempt_at = now() where status = 'PENDIENTE'");
			despachador.enviarPendientes();
		}
		assertEquals("ERROR", ingreso(admin.datos(adminP), beto).correoEstado());
		assertEquals(0, contar("select count(*) from correo_saliente where event_type = 'CREDENCIALES' and html <> ''"));
	}

	private String passwordDe(String usuario) {
		List<EnvioCorreo.Mensaje> suyos = envio.enviados.stream().filter(m -> m.para().equals(correo(usuario))).toList();
		assertEquals(1, suyos.size());
		assertTrue(suyos.get(0).html().contains("/login"));
		Matcher m = PASSWORD.matcher(suyos.get(0).html());
		assertTrue(m.find());
		return m.group(1);
	}

	private static Ingreso ingreso(AdminDatosDto datos, UUID id) {
		return datos.usuarios().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow().ingreso();
	}

	private static String correo(String usuario) {
		return usuario + "@logistica.test";
	}

	private UUID id(String usuario) {
		return jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo(usuario));
	}

	private String hash(UUID id) {
		return jdbc.queryForObject("select password_hash from usuario where user_id = ?", String.class, id);
	}

	private int contar(String sql) {
		return jdbc.queryForObject(sql, Integer.class);
	}
}
