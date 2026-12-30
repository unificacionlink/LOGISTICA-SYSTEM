package com.tdem.logistica.security;

import com.tdem.logistica.common.ApiException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** DEC-L140: bloqueo temporal del ingreso. */
class IntentosIngresoTest {

    private static final String ANA = "ana@tdem.test";
    private final AtomicLong ahora = new AtomicLong(1_000_000);
    private final IntentosIngreso intentos = new IntentosIngreso(ahora::get);

    @Test
    void bloqueaAlQuintoFalloYSeLiberaALosQuinceMinutos() {
        fallar(ANA, "1.1.1.1", 5);
        ApiException e = assertThrows(ApiException.class, () -> intentos.registrar(" ANA@tdem.test ", "1.1.1.1"));
        assertEquals(429, e.getStatus().value());
        assertEquals("Demasiados intentos fallidos. Vuelve a intentar en 15 minutos.", e.getMessage());
        assertDoesNotThrow(() -> intentos.registrar(ANA, "2.2.2.2"), "desde otra IP no queda bloqueada");
        assertDoesNotThrow(() -> intentos.registrar("beto@tdem.test", "1.1.1.1"), "ni los demas de su oficina");

        ahora.addAndGet(IntentosIngreso.ESPERA.toMillis());
        assertDoesNotThrow(() -> intentos.registrar(ANA, "1.1.1.1"));
    }

    @Test
    void acertarOLaContrasenaNuevaBorranLosFallos() {
        fallar(ANA, "1.1.1.1", 4);
        intentos.registrar(ANA, "1.1.1.1");
        intentos.acierto(ANA, "1.1.1.1");
        fallar(ANA, "1.1.1.1", 5);
        assertThrows(ApiException.class, () -> intentos.registrar(ANA, "1.1.1.1"));
        intentos.desbloquear(ANA);
        assertDoesNotThrow(() -> intentos.registrar(ANA, "1.1.1.1"));
    }

    @Test
    void losIngresosCorrectosDeUnaOficinaNoGastanElTopeDeLaIp() {
        for (int i = 0; i < 200; i++) {
            intentos.registrar("u" + i + "@tdem.test", "1.1.1.1");
            intentos.acierto("u" + i + "@tdem.test", "1.1.1.1");
        }
        assertDoesNotThrow(() -> intentos.registrar(ANA, "1.1.1.1"));
    }

    @Test
    void frenaMuchosCorreosDesdeUnaIpYMuchasIpContraUnCorreo() {
        for (int i = 0; i < IntentosIngreso.MAX_IP; i++) {
            intentos.registrar("u" + i + "@tdem.test", "1.1.1.1");
        }
        assertThrows(ApiException.class, () -> intentos.registrar("otro@tdem.test", "1.1.1.1"));
        for (int i = 0; i < IntentosIngreso.MAX_CORREO; i++) {
            intentos.registrar(ANA, "3.3.3." + i);
        }
        assertThrows(ApiException.class, () -> intentos.registrar(ANA, "4.4.4.4"));
    }

    private void fallar(String correo, String ip, int veces) {
        for (int i = 0; i < veces; i++) {
            intentos.registrar(correo, ip);
        }
    }
}
