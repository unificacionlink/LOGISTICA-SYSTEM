package com.tdem.logistica.security;

import com.tdem.logistica.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Bloqueo temporal del ingreso tras varios fallos (DEC-L140). Tres topes:
 * correo + IP (el normal), IP sola (probar muchos correos) y correo solo
 * (probar desde muchas IP). El del correo solo es alto a proposito: con uno
 * bajo, cualquiera dejaria fuera a otro usuario sabiendo su correo; el de la IP
 * tambien, porque una oficina entera sale con la misma. Cuenta igual para
 * correos que no existen, para no revelar cuales si. En memoria (un solo
 * servicio en Render): un despliegue lo reinicia.
 */
@Component
public class IntentosIngreso {

    static final int MAX_CORREO_IP = 5;
    static final int MAX_IP = 50;
    static final int MAX_CORREO = 30;
    static final Duration ESPERA = Duration.ofMinutes(15);
    private static final int MAX_CLAVES = 10_000;

    /** vence: fin de la ventana de conteo, o del bloqueo si ya llego al tope. */
    private record Cuenta(int intentos, long vence) {
    }

    private record Clave(String correo, String ip) {
    }

    private final Map<Clave, Cuenta> cuentas = new HashMap<>();
    private final LongSupplier reloj;

    @Autowired
    public IntentosIngreso() {
        this(System::currentTimeMillis);
    }

    IntentosIngreso(LongSupplier reloj) {
        this.reloj = reloj;
    }

    /**
     * Antes de revisar la contrasena: rechaza si esta bloqueado y, si no, cuenta
     * el intento de una vez (si se contara al fallar, muchos intentos simultaneos
     * pasarian todos). El que acierta lo devuelve con {@link #acierto}.
     */
    public synchronized void registrar(String correo, String ip) {
        long ahora = reloj.getAsLong();
        if (cuentas.size() > MAX_CLAVES) {
            cuentas.values().removeIf(c -> c.vence() <= ahora);
        }
        String c = normalizar(correo);
        long hasta = Math.max(bloqueadoHasta(new Clave(c, ip), MAX_CORREO_IP, ahora),
                Math.max(bloqueadoHasta(new Clave(null, ip), MAX_IP, ahora),
                        bloqueadoHasta(new Clave(c, null), MAX_CORREO, ahora)));
        if (hasta > ahora) {
            long minutos = Math.ceilDiv(hasta - ahora, 60_000L);
            throw new ApiException("Demasiados intentos fallidos. Vuelve a intentar en " + minutos
                    + (minutos == 1 ? " minuto." : " minutos."), "LIMITE", HttpStatus.TOO_MANY_REQUESTS);
        }
        sumar(new Clave(c, ip), MAX_CORREO_IP, ahora);
        sumar(new Clave(null, ip), MAX_IP, ahora);
        sumar(new Clave(c, null), MAX_CORREO, ahora);
    }

    /** Ingreso correcto: olvida los fallos de ese correo en esa IP. */
    public synchronized void acierto(String correo, String ip) {
        String c = normalizar(correo);
        cuentas.remove(new Clave(c, ip));
        devolver(new Clave(null, ip));
        devolver(new Clave(c, null));
    }

    /** El intento no llego a revisarse (error del servidor): no cuenta como fallo. */
    public synchronized void anular(String correo, String ip) {
        String c = normalizar(correo);
        devolver(new Clave(c, ip));
        devolver(new Clave(null, ip));
        devolver(new Clave(c, null));
    }

    /** ADMIN le dio una contrasena nueva: puede ingresar ya, sin esperar. */
    public synchronized void desbloquear(String correo) {
        String c = normalizar(correo);
        cuentas.keySet().removeIf(k -> c.equals(k.correo()));
    }

    private long bloqueadoHasta(Clave k, int tope, long ahora) {
        Cuenta c = cuentas.get(k);
        return c != null && c.intentos() >= tope && c.vence() > ahora ? c.vence() : 0;
    }

    private void sumar(Clave k, int tope, long ahora) {
        Cuenta c = cuentas.get(k);
        long fin = ahora + ESPERA.toMillis();
        if (c == null || c.vence() <= ahora) {
            cuentas.put(k, new Cuenta(1, fin));
        } else {
            int n = c.intentos() + 1;
            cuentas.put(k, new Cuenta(n, n >= tope ? fin : c.vence()));
        }
    }

    private void devolver(Clave k) {
        cuentas.computeIfPresent(k, (clave, c) -> c.intentos() <= 1 ? null : new Cuenta(c.intentos() - 1, c.vence()));
    }

    /** En mayusculas, como compara la BD, para que otra escritura del mismo correo no de mas intentos. */
    private static String normalizar(String correo) {
        String c = correo.trim().toUpperCase(Locale.ROOT);
        return c.length() > 254 ? c.substring(0, 254) : c;
    }
}
