package com.tdem.logistica.modules.presupuestos;

import com.tdem.logistica.modules.registro.RegistroPlataforma;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Manda a la hoja de PyC los presupuestos encolados (DEC-L123), fuera de las
 * peticiones; mismo esquema que {@code DespachadorCorreos}: toma un lote con
 * {@code skip locked}, lo aparta unos minutos y reintenta a los 1, 5, 15 y 60
 * minutos; al quinto fallo queda en ERROR y va al registro de errores del ADMIN.
 * Mientras no haya HOJA_PYC_URL, los envios esperan en PENDIENTE.
 * Va en orden de llegada: la version mas nueva de un CECO + periodo es la
 * ultima en escribir su pestana.
 */
@Component
public class DespachadorHojaPyc {

    static final int MAX_INTENTOS = 5;
    private static final int LOTE = 10;
    private static final int[] ESPERA_MINUTOS = {1, 5, 15, 60};
    private static final Logger log = LoggerFactory.getLogger(DespachadorHojaPyc.class);

    private final JdbcTemplate jdbc;
    private final HojaPyc hoja;
    private final ClienteHojaPyc cliente;
    private final RegistroPlataforma registro;
    private final ReentrantLock enCurso = new ReentrantLock();

    public DespachadorHojaPyc(JdbcTemplate jdbc, HojaPyc hoja, ClienteHojaPyc cliente, RegistroPlataforma registro) {
        this.jdbc = jdbc;
        this.hoja = hoja;
        this.cliente = cliente;
        this.registro = registro;
    }

    private record Pendiente(UUID id, UUID versionId, String evento, int intentos, Instant creado) {
    }

    @Scheduled(fixedDelayString = "${app.hoja-pyc.intervalo-ms:60000}",
            initialDelayString = "${app.hoja-pyc.intervalo-ms:60000}")
    public void programado() {
        try {
            enviarPendientes();
        } catch (RuntimeException e) {
            log.warn("Hoja de PyC: no se pudo procesar la bandeja de salida: {}", e.getMessage());
        }
    }

    /** Envia lo pendiente; devuelve cuantos llegaron a la hoja. */
    public int enviarPendientes() {
        if (!enCurso.tryLock()) {
            return 0;
        }
        try {
            // Sin hoja configurada lo encolado espera: al configurarla sale todo, tambien lo ya aprobado.
            if (!cliente.configurado()) {
                return 0;
            }
            int enviados = 0;
            List<Pendiente> lote;
            while (!(lote = apartar()).isEmpty()) {
                for (Pendiente p : lote) {
                    if (enviar(p)) {
                        enviados++;
                    }
                }
                if (lote.size() < LOTE) {
                    break;
                }
            }
            return enviados;
        } finally {
            enCurso.unlock();
        }
    }

    /** Aparta el lote 10 minutos: mientras se envia, ninguna otra vuelta lo toma. */
    private List<Pendiente> apartar() {
        return jdbc.query("""
                update envio_hoja_pyc set next_attempt_at = now() + interval '10 minutes'
                 where send_id in (
                       select send_id from envio_hoja_pyc
                        where status = 'PENDIENTE' and next_attempt_at <= now()
                        order by created_at
                        limit ?
                          for update skip locked)
                returning send_id, budget_version_id, event_type, attempts, created_at""",
                (rs, n) -> new Pendiente(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getInt(4), rs.getTimestamp(5).toInstant()),
                LOTE).stream()
                // RETURNING no respeta el orden de la subconsulta.
                .sorted(Comparator.comparing(Pendiente::creado))
                .toList();
    }

    private boolean enviar(Pendiente p) {
        try {
            cliente.enviar(hoja.datos(p.versionId(), p.evento()));
            jdbc.update("""
                    update envio_hoja_pyc set status = 'ENVIADO', sent_at = now(), attempts = attempts + 1,
                           last_error = null
                     where send_id = ?""", p.id());
            return true;
        } catch (RuntimeException e) {
            fallo(p, e.getMessage());
            return false;
        }
    }

    private void fallo(Pendiente p, String error) {
        int intentos = p.intentos() + 1;
        if (intentos >= MAX_INTENTOS) {
            jdbc.update("update envio_hoja_pyc set status = 'ERROR', attempts = ?, last_error = ? where send_id = ?",
                    intentos, error, p.id());
            registro.error(new RegistroPlataforma.Error(Instant.now(), "SERVIDOR", null, null,
                    "hoja-pyc/" + p.evento(), null, "HojaPycNoActualizada",
                    "No se pudo actualizar la hoja de PyC tras " + intentos + " intentos: " + error, null, null));
            log.warn("Envio {} a la hoja de PyC sin completar tras {} intentos: {}", p.id(), intentos, error);
            return;
        }
        int espera = ESPERA_MINUTOS[Math.min(intentos - 1, ESPERA_MINUTOS.length - 1)];
        jdbc.update("""
                update envio_hoja_pyc set attempts = ?, last_error = ?,
                       next_attempt_at = now() + make_interval(mins => ?)
                 where send_id = ?""", intentos, error, espera, p.id());
    }
}
