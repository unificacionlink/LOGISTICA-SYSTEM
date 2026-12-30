package com.tdem.logistica;

import com.tdem.logistica.modules.identidad.AdminService;
import com.tdem.logistica.security.UsuarioPrincipal;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DEC-L090: un usuario, una sesion. Ingresar en otro dispositivo deja sin
 * efecto la sesion anterior ("Tu sesion se abrio en otro dispositivo") y cerrar
 * sesion invalida el token aunque alguien lo haya copiado.
 */
@SpringBootTest
@ActiveProfiles("seed-test-data")
class SesionUnicaTest {

	private static EmbeddedPostgres pg;

	@Autowired
	private WebApplicationContext contexto;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private AdminService adminService;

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
	void elSegundoIngresoCierraLaPrimeraSesion() throws Exception {
		MockMvc mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();

		Cookie primera = ingresar(mvc);
		mvc.perform(get("/api/auth/me").cookie(primera))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.result.sesion").isNotEmpty());

		Cookie segunda = ingresar(mvc);
		assertNotEquals(primera.getValue(), segunda.getValue());

		mvc.perform(get("/api/auth/me").cookie(primera))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("SESION_REEMPLAZADA"))
				.andExpect(jsonPath("$.message").value("Tu sesión se abrió en otro dispositivo."));
		mvc.perform(get("/api/requerimientos/bandeja").cookie(primera)).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/me").cookie(segunda)).andExpect(status().isOk());

		// Cerrar sesion: el token de esa sesion ya no sirve.
		mvc.perform(post("/api/auth/logout").cookie(segunda)).andExpect(status().isOk());
		mvc.perform(get("/api/auth/me").cookie(segunda)).andExpect(status().isUnauthorized());
	}

	/** DEC-L139: recordar alarga la sesion; sin marcarla, la cookie muere con el navegador. */
	@Test
	void recordarSesionDuraCatorceDias() throws Exception {
		MockMvc mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();

		assertEquals(-1, ingresar(mvc).getMaxAge(), "sin recordar: cookie de sesion");
		Cookie recordada = ingresar(mvc, "gerencia@logistica.test", CLAVE, true);
		assertEquals(14 * 24 * 3600, recordada.getMaxAge());
		assertTrue(recordada.isHttpOnly());
		assertTrue(recordada.getSecure());
		assertEquals("Lax", recordada.getAttribute("SameSite"));
		mvc.perform(get("/api/auth/me").cookie(recordada)).andExpect(status().isOk());
	}

	/** DEC-L139: con la contrasena cambiada, un token anterior (copiado o recordado) ya no sirve. */
	@Test
	void cambiarOReemplazarLaContrasenaCierraLasSesionesAbiertas() throws Exception {
		MockMvc mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
		String correo = "aprobador@logistica.test";

		Cookie anterior = ingresar(mvc, correo, CLAVE, true);
		Cookie nueva = mvc.perform(post("/api/auth/cambiar-password").cookie(anterior)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"actual\":\"" + CLAVE + "\",\"nueva\":\"OtraClave2026\"}"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getCookie("auth_token");
		assertNotNull(nueva);
		assertEquals(14 * 24 * 3600, nueva.getMaxAge(), "sigue recordada");
		mvc.perform(get("/api/auth/me").cookie(anterior)).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/me").cookie(nueva)).andExpect(status().isOk());

		UUID id = jdbc.queryForObject("select user_id from usuario where corporate_email = ?", UUID.class, correo);
		UUID admin = jdbc.queryForObject(
				"select user_id from usuario where corporate_email = 'admin@logistica.test'", UUID.class);
		adminService.passwordTemporal(id, new UsuarioPrincipal(admin, List.of("ADMIN")));
		mvc.perform(get("/api/auth/me").cookie(nueva)).andExpect(status().isUnauthorized());
	}

	/** DEC-L140: al quinto fallo se bloquea, aunque despues la contrasena sea la correcta; ADMIN lo desbloquea con una nueva. */
	@Test
	void variosFallosBloqueanElIngreso() throws Exception {
		MockMvc mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
		for (int i = 0; i < 5; i++) {
			intentar(mvc, "pyc@logistica.test", "Incorrecta1").andExpect(status().isUnauthorized());
		}
		intentar(mvc, "pyc@logistica.test", CLAVE)
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("LIMITE"));
		intentar(mvc, "logistica@logistica.test", CLAVE).andExpect(status().isOk());

		UUID id = jdbc.queryForObject(
				"select user_id from usuario where corporate_email = 'pyc@logistica.test'", UUID.class);
		UUID admin = jdbc.queryForObject(
				"select user_id from usuario where corporate_email = 'admin@logistica.test'", UUID.class);
		String nueva = adminService.passwordTemporal(id, new UsuarioPrincipal(admin, List.of("ADMIN"))).password();
		intentar(mvc, "pyc@logistica.test", nueva).andExpect(status().isOk());
	}

	private static ResultActions intentar(MockMvc mvc, String correo, String clave) throws Exception {
		return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"correo\":\"" + correo + "\",\"password\":\"" + clave + "\"}"));
	}

	private static final String CLAVE = "Logistica2026!";

	private static Cookie ingresar(MockMvc mvc) throws Exception {
		return ingresar(mvc, "solicitante@logistica.test", CLAVE, null);
	}

	private static Cookie ingresar(MockMvc mvc, String correo, String clave, Boolean recordar) throws Exception {
		Cookie cookie = mvc.perform(post("/api/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"correo\":\"" + correo + "\",\"password\":\"" + clave + "\""
								+ (recordar == null ? "" : ",\"recordar\":" + recordar) + "}"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getCookie("auth_token");
		assertNotNull(cookie);
		return cookie;
	}
}
