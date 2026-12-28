package com.tdem.logistica.modules.notificaciones;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.modules.requerimientos.EtiquetaCeco;
import com.tdem.logistica.modules.requerimientos.SlaAtencion;
import com.tdem.logistica.config.UrlPublica;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unico punto que encola correos (DEC-L066), como {@code RealtimeNotifier} lo es
 * del WebSocket. Escribe en {@code correo_saliente} dentro de la transaccion de
 * la accion: si la accion se revierte, no sale correo. {@link DespachadorCorreos}
 * los envia despues.
 *
 * <p>Destinatarios: solo cuentas activas con acceso, y nunca quien hizo la accion.
 */
@Component
public class AvisosCorreo {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcTemplate jdbc;
    private final UrlPublica url;
    private final EnvioCorreo envio;

    public AvisosCorreo(JdbcTemplate jdbc, UrlPublica url, EnvioCorreo envio) {
        this.envio = envio;
        this.jdbc = jdbc;
        this.url = url;
    }

    private record Req(UUID id, String codigo, UUID cecoId, String ceco, String prioridad, String justificacion,
                       LocalDate fechaRequerida, UUID solicitanteId) {
    }

    private record Destinatario(UUID userId, String correo, String nombre) {
    }

    // ---------------------------------------------------------------- aprobacion

    /** REQ enviado: a quien puede decidirlo (regla de AmbitoAprobacion, sin ADMIN, que es respaldo). */
    public void aprobacionPendiente(UUID requestId, UUID asignado, UUID actor) {
        Req r = req(requestId);
        if (r == null) {
            return;
        }
        for (Destinatario d : aprobadores(r, asignado)) {
            if (!d.userId().equals(actor)) {
                encolar("APROBACION_PENDIENTE", r.id(), d, "Requerimiento por aprobar: " + r.codigo(),
                        correoAprobacion(r, d, "Tienes un requerimiento pendiente de aprobación."), null);
            }
        }
    }

    /** Recordatorio diario (8:00) de lo que sigue pendiente; una vez por dia y persona. */
    public void recordatorioAprobacion(UUID approvalId, UUID requestId, UUID asignado, LocalDate hoy) {
        Req r = req(requestId);
        if (r == null) {
            return;
        }
        for (Destinatario d : aprobadores(r, asignado)) {
            encolar("RECORDATORIO_APROBACION", r.id(), d, "Recordatorio: " + r.codigo() + " sigue por aprobar",
                    correoAprobacion(r, d, "Este requerimiento sigue pendiente de aprobación."),
                    "RECORDATORIO|" + approvalId + "|" + d.userId() + "|" + hoy);
        }
    }

    private String correoAprobacion(Req r, Destinatario d, String parrafo) {
        Map<String, String> datos = datosReq(r);
        datos.put("Solicitante", nombre(r.solicitanteId()));
        datos.put("Justificación", r.justificacion());
        return PlantillasCorreo.correo("Requerimiento por aprobar", d.nombre(), parrafo, datos,
                url.de("/aprobaciones"), "Revisar en la plataforma");
    }

    // ---------------------------------------------------------------- logistica (DEC-L101)

    /** REQ enviado a aprobacion: a todo usuario LOGISTICA, para que se anticipe. */
    public void reqEnviadoALogistica(UUID requestId, UUID actor) {
        avisarLogistica("REQ_ENVIADO", requestId, actor, "Requerimiento emitido: ",
                "Se emitió un requerimiento y está pendiente de aprobación.");
    }

    /** REQ aprobado: a todo usuario LOGISTICA, que ya debe atenderlo. */
    public void reqAprobadoALogistica(UUID requestId, UUID actor) {
        avisarLogistica("REQ_APROBADO", requestId, actor, "Requerimiento aprobado: ",
                "Se aprobó un requerimiento y ya está para atención de Logística.");
    }

    /** El boton abre ese requerimiento en la bandeja (?req=), no la lista entera. */
    private void avisarLogistica(String evento, UUID requestId, UUID actor, String asunto, String parrafo) {
        Req r = req(requestId);
        if (r == null) {
            return;
        }
        for (Destinatario d : conRol("LOGISTICA")) {
            if (d.userId().equals(actor)) {
                continue;
            }
            Map<String, String> datos = datosReq(r);
            datos.put("Solicitante", nombre(r.solicitanteId()));
            datos.put("Justificación", r.justificacion());
            encolar(evento, r.id(), d, asunto + r.codigo(),
                    PlantillasCorreo.correo(asunto + r.codigo(), d.nombre(), parrafo, datos,
                            url.de("/requerimientos?req=" + r.id()), "Ver en la plataforma"), null);
        }
    }

    private List<Destinatario> conRol(String rol) {
        return jdbc.query("""
                select distinct u.user_id, u.corporate_email, u.display_name
                  from usuario u
                  join usuario_rol ur on ur.user_id = u.user_id
                  join rol ro on ro.role_id = ur.role_id and ro.active
                 where u.active and u.password_hash is not null and ro.code = ?
                 order by u.display_name""",
                (rs, n) -> new Destinatario(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), rol);
    }

    // Decision, despacho y recepcion ya no van por correo al solicitante: son
    // avisos de su campana en la plataforma (DEC-L076, AvisosPlataforma).

    // ---------------------------------------------------------------- credenciales (DEC-L136)

    /** Cuenta con su contrasena temporal recien generada. */
    public record Credencial(UUID userId, String correo, String nombre, String password) {
        @Override
        public String toString() {
            return "Credencial[" + userId + "]";
        }
    }

    /** Sin proveedor de correo no se cambia ninguna contrasena: nadie la recibiria. */
    public void exigirConfigurado() {
        if (!envio.configurado()) {
            throw ApiException.badRequest("El correo no esta configurado en el servidor: no se envio nada.");
        }
    }

    /** Un correo por cuenta. {@link DespachadorCorreos} borra el contenido apenas sale: lleva la contrasena. */
    public void credenciales(List<Credencial> cuentas) {
        jdbc.batchUpdate("""
                insert into correo_saliente (event_type, entity_type, entity_id, recipient_user_id, to_email,
                                             subject, html)
                values ('CREDENCIALES', 'USUARIO', ?, ?, ?, 'Tu acceso a Logística TDEM', ?)""",
                cuentas.stream().map(c -> {
                    Map<String, String> datos = new LinkedHashMap<>();
                    datos.put("Usuario", c.correo());
                    datos.put("Contraseña temporal", c.password());
                    String html = PlantillasCorreo.correo("Tu acceso a la plataforma", c.nombre(),
                            "Ya puedes ingresar a la plataforma de Logística con estos datos. Al ingresar te pedirá "
                                    + "crear tu propia contraseña. Si recibiste otra antes, ya no funciona.",
                            datos, url.de("/login"), "Ingresar");
                    return new Object[]{c.userId(), c.userId(), c.correo(), html};
                }).toList());
    }

    /** Descarta los correos de credenciales aun en cola: su contrasena ya no sirve. */
    public void anularCredenciales(List<UUID> userIds) {
        jdbc.batchUpdate("""
                update correo_saliente set status = 'OMITIDO', html = '', last_error = 'Reemplazado por otras credenciales.'
                 where recipient_user_id = ? and event_type = 'CREDENCIALES' and status = 'PENDIENTE'""",
                userIds.stream().map(id -> new Object[]{id}).toList());
    }

    // ---------------------------------------------------------------- utilidades

    private void encolar(String evento, UUID requestId, Destinatario d, String asunto, String html, String dedupe) {
        encolar(evento, "REQUERIMIENTO", requestId, d.userId(), d.correo(), asunto, html, dedupe);
    }

    /** Para otros avisos del modulo (AvisosOrden, DEC-L119). */
    void encolar(String evento, String entidad, UUID entityId, UUID userId, String correo, String asunto, String html,
                 String dedupe) {
        jdbc.update("""
                insert into correo_saliente (event_type, entity_type, entity_id, recipient_user_id, to_email,
                                             subject, html, dedupe_key)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (dedupe_key) do nothing""",
                evento, entidad, entityId, userId, correo, recortar(asunto, 300), html, dedupe);
    }

    /** Correo con la plantilla corporativa y el boton a {@code ruta} de la plataforma. */
    String plantilla(String titulo, String nombre, String parrafo, Map<String, String> datos, String ruta) {
        return PlantillasCorreo.correo(titulo, nombre, parrafo, datos, url.de(ruta), "Revisar en la plataforma");
    }

    private Req req(UUID requestId) {
        return jdbc.query("""
                select r.request_id, r.request_code, r.ceco_id, c.code, c.name,
                       r.priority, r.justification, r.required_date, r.requester_user_id, e.code
                  from requerimiento r
                  join ceco c on c.ceco_id = r.ceco_id
                  join empresa e on e.company_id = c.company_id
                 where r.request_id = ?""",
                (rs, n) -> new Req(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        EtiquetaCeco.de(rs.getString(4), rs.getString(5), rs.getString(10)),
                        rs.getString(6), rs.getString(7), rs.getObject(8, LocalDate.class),
                        rs.getObject(9, UUID.class)),
                requestId).stream().findFirst().orElse(null);
    }

    /**
     * Con aprobador asignado: ese usuario, el suplente del CECO (DEC-L087) y la GERENCIA que tenga el CECO.
     * Sin asignado: toda GERENCIA (DEC-L117: un APROBADOR solo recibe lo de sus CECOs). Nunca el solicitante.
     */
    private List<Destinatario> aprobadores(Req r, UUID asignado) {
        return jdbc.query("""
                select distinct u.user_id, u.corporate_email, u.display_name
                  from usuario u
                  join usuario_rol ur on ur.user_id = u.user_id
                  join rol ro on ro.role_id = ur.role_id and ro.active
                 where u.active and u.password_hash is not null
                   and ro.code in ('APROBADOR', 'GERENCIA')
                   and ((cast(? as uuid) is null and ro.code = 'GERENCIA')
                        or u.user_id = cast(? as uuid)
                        or u.user_id = (select backup_approver_user_id from ceco where ceco_id = ?)
                        or (ro.code = 'GERENCIA' and exists (
                              select 1 from usuario_ceco uc where uc.user_id = u.user_id and uc.ceco_id = ?)))
                 order by u.display_name""",
                (rs, n) -> new Destinatario(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
                asignado, asignado, r.cecoId(), r.cecoId()).stream()
                .filter(d -> !d.userId().equals(r.solicitanteId()))
                .toList();
    }

    /** El solicitante, si tiene acceso y no es quien hizo la accion. */
    private String nombre(UUID userId) {
        if (userId == null) {
            return null;
        }
        return jdbc.query("select display_name from usuario where user_id = ?", (rs, n) -> rs.getString(1), userId)
                .stream().findFirst().orElse(null);
    }

    private static Map<String, String> datosReq(Req r) {
        Map<String, String> datos = new LinkedHashMap<>();
        datos.put("Requerimiento", r.codigo());
        datos.put("CECO", r.ceco());
        datos.put("Prioridad", SlaAtencion.etiqueta(r.prioridad()));
        datos.put("Fecha requerida", r.fechaRequerida() != null ? r.fechaRequerida().format(FECHA) : null);
        return datos;
    }

    private static String recortar(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
