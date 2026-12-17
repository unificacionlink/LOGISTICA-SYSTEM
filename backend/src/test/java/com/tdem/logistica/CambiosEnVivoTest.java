package com.tdem.logistica;

import com.tdem.logistica.realtime.CambiosEnVivoFilter;
import com.tdem.logistica.realtime.RealtimeNotifier;
import com.tdem.logistica.realtime.RealtimeNotifier.AvisoCambio;
import com.tdem.logistica.security.StompChannelInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DEC-L121: cada escritura exitosa avisa en el hilo de su modulo; nada mas. */
class CambiosEnVivoTest {

    /** Guarda los avisos en vez de mandarlos por el broker. */
    private static final class Capturador extends RealtimeNotifier {
        final List<String> hilos = new ArrayList<>();
        final List<AvisoCambio> avisos = new ArrayList<>();

        Capturador() {
            super(null);
        }

        @Override
        public void cambio(String hilo, AvisoCambio aviso) {
            hilos.add(hilo);
            avisos.add(aviso);
        }
    }

    private static Capturador ejecutar(String metodo, String ruta, int estado, String pestana) throws Exception {
        Capturador c = new Capturador();
        MockHttpServletRequest req = new MockHttpServletRequest(metodo, ruta);
        if (pestana != null) {
            req.addHeader(CambiosEnVivoFilter.CABECERA_PESTANA, pestana);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        res.setStatus(estado);
        new CambiosEnVivoFilter(c).doFilter(req, res, new MockFilterChain());
        return c;
    }

    @Test
    void escrituraExitosaAvisaEnSuHilo() throws Exception {
        UUID id = UUID.randomUUID();
        Capturador c = ejecutar("POST", "/api/presupuestos/" + id + "/decidir", 200, "pestana-1");
        assertEquals(List.of("presupuestos"), c.hilos);
        assertEquals(id, c.avisos.getFirst().entidad());
        assertEquals("pestana-1", c.avisos.getFirst().pestana());

        // El proveedor cotiza por su enlace publico: es el hilo de Compras.
        assertEquals(List.of("compras"), ejecutar("POST", "/api/publico/cotizacion/abc", 200, null).hilos);
        assertEquals(List.of("caja-chica"), ejecutar("DELETE", "/api/caja-chica/compras/" + id, 204, null).hilos);
    }

    @Test
    void lecturasFallosYModulosPersonalesNoAvisan() throws Exception {
        assertTrue(ejecutar("GET", "/api/requerimientos/bandeja", 200, null).hilos.isEmpty());
        assertTrue(ejecutar("POST", "/api/requerimientos", 400, null).hilos.isEmpty());
        assertTrue(ejecutar("POST", "/api/auth/login", 200, null).hilos.isEmpty());
        assertTrue(ejecutar("POST", "/api/notificaciones/x/leida", 200, null).hilos.isEmpty());
        assertTrue(ejecutar("POST", "/api/registro/errores", 200, null).hilos.isEmpty());
        // Una cabecera de pestana invalida no viaja.
        assertNull(ejecutar("PUT", "/api/stock/minimos", 200, "<script>").avisos.getFirst().pestana());
    }

    @Test
    void soloSeSuscribeAHilosConocidos() {
        StompChannelInterceptor interceptor = new StompChannelInterceptor();
        assertNotNull(interceptor.preSend(suscribir("/topic/cambios/requerimientos"), null));
        assertThrows(SecurityException.class, () -> interceptor.preSend(suscribir("/topic/cambios/otro"), null));
    }

    private static Message<byte[]> suscribir(String destino) {
        StompHeaderAccessor a = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        a.setDestination(destino);
        a.setSessionAttributes(new java.util.HashMap<>());
        return MessageBuilder.createMessage(new byte[0], a.getMessageHeaders());
    }
}
