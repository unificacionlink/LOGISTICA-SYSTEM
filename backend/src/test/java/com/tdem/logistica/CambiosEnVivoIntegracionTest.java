package com.tdem.logistica;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DEC-L121 de punta a punta: PyC habilita un periodo por HTTP y el solicitante, conectado
 * por WebSocket con su propia sesion, recibe el aviso en el hilo de presupuestos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("seed-test-data")
class CambiosEnVivoIntegracionTest {

    private static EmbeddedPostgres pg;
    private static final String PASSWORD = "Logistica2026!";

    @LocalServerPort private int puerto;
    @Autowired private JdbcTemplate jdbc;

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
    void laEscrituraDeUnUsuarioLlegaAlInstanteAOtro() throws Exception {
        String cookieSolicitante = ingresar("solicitante@logistica.test");
        String cookiePyc = ingresar("pyc@logistica.test");

        // El solicitante escucha el hilo de presupuestos con su propia sesion.
        WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
        stomp.setMessageConverter(new MappingJackson2MessageConverter());
        WebSocketHttpHeaders handshake = new WebSocketHttpHeaders();
        handshake.add("Cookie", cookieSolicitante);
        StompSession sesion = stomp.connectAsync("ws://localhost:" + puerto + "/ws", handshake,
                new StompSessionHandlerAdapter() { }).get(10, TimeUnit.SECONDS);
        BlockingQueue<Map<String, Object>> recibidos = new LinkedBlockingQueue<>();
        sesion.subscribe("/topic/cambios/presupuestos", new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                recibidos.add((Map<String, Object>) payload);
            }
        });
        Thread.sleep(300); // la suscripcion llega al broker

        UUID ceco = jdbc.queryForList("""
                select c.ceco_id from ceco c join empresa e on e.company_id = c.company_id
                where e.code = 'TDEMSRL' and c.active order by c.code""", UUID.class).get(1);
        HttpResponse<String> res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + puerto + "/api/presupuestos/periodos"))
                .header("Content-Type", "application/json")
                .header("Cookie", cookiePyc)
                .header("X-Pestana", "pestana-pyc")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"cecoId\":\"" + ceco + "\",\"anio\":2045,\"semestre\":1}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());

        Map<String, Object> aviso = recibidos.poll(5, TimeUnit.SECONDS);
        assertNotNull(aviso, "el aviso en vivo no llego");
        assertEquals("presupuestos", aviso.get("hilo"));
        assertEquals("pestana-pyc", aviso.get("pestana"));
        assertNotNull(aviso.get("actor"));
        assertFalse(aviso.containsKey("cecoId"), "el aviso no lleva datos");
        sesion.disconnect();
        stomp.stop();
    }

    private String ingresar(String correo) throws Exception {
        HttpResponse<String> res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + puerto + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"correo\":\"" + correo + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode(), res.body());
        String setCookie = res.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("auth_token=")).findFirst().orElseThrow();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }
}
