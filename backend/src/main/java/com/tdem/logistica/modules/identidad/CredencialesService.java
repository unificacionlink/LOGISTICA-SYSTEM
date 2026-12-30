package com.tdem.logistica.modules.identidad;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.entity.Usuario;
import com.tdem.logistica.modules.identidad.dto.PasswordTemporalDto;
import com.tdem.logistica.modules.notificaciones.AvisosCorreo;
import com.tdem.logistica.repository.UsuarioRepository;
import com.tdem.logistica.security.AccesoVigente;
import com.tdem.logistica.security.IntentosIngreso;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * Contrasenas temporales y su envio por correo (DEC-L136). La contrasena se
 * guarda solo como hash, asi que enviar credenciales siempre genera una nueva y
 * la anterior deja de funcionar.
 */
@Service
@Transactional(readOnly = true)
public class CredencialesService {

    // Sin caracteres ambiguos (0/O, 1/l/I) para dictarla sin errores.
    private static final char[] ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final AvisosCorreo avisos;
    private final Auditoria auditoria;
    private final JdbcTemplate jdbc;
    private final AccesoVigente accesoVigente;
    private final IntentosIngreso intentos;

    public CredencialesService(UsuarioRepository usuarioRepository, PasswordEncoder passwordEncoder,
                               AvisosCorreo avisos, Auditoria auditoria, JdbcTemplate jdbc,
                               AccesoVigente accesoVigente, IntentosIngreso intentos) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.avisos = avisos;
        this.auditoria = auditoria;
        this.jdbc = jdbc;
        this.accesoVigente = accesoVigente;
        this.intentos = intentos;
    }

    /** Ingresos y ultimo correo de credenciales (a su direccion actual) de un usuario, para la lista de ADMIN. */
    public record Ingreso(boolean haIngresado, Instant ultimoIngreso, String correoEstado, Instant correoEn) {
        static final Ingreso NINGUNO = new Ingreso(false, null, null, null);
    }

    /**
     * Ya ingreso quien tiene un ingreso anotado, abrio una sesion o ya usa una
     * contrasena propia (cuentas anteriores al registro de ingresos).
     */
    public Map<UUID, Ingreso> ingresos() {
        Map<UUID, Ingreso> porUsuario = new HashMap<>();
        jdbc.query("""
                select u.user_id,
                       u.last_login_at is not null or u.session_id is not null
                         or (u.password_hash is not null and not u.must_change_password),
                       u.last_login_at, c.status, coalesce(c.sent_at, c.created_at)
                  from usuario u
                  left join lateral (
                       select status, sent_at, created_at from correo_saliente
                        where recipient_user_id = u.user_id and event_type = 'CREDENCIALES' and status <> 'OMITIDO'
                           and lower(to_email) = lower(u.corporate_email)
                        order by created_at desc limit 1) c on true""",
                rs -> {
                    var ultimo = rs.getTimestamp(3);
                    var correo = rs.getTimestamp(5);
                    porUsuario.put(rs.getObject(1, UUID.class), new Ingreso(rs.getBoolean(2),
                            ultimo != null ? ultimo.toInstant() : null, rs.getString(4),
                            correo != null ? correo.toInstant() : null));
                });
        return porUsuario;
    }

    /** Contrasena temporal nueva, con cambio obligatorio al ingresar. Anula el correo que siguiera en cola con la anterior. */
    @Transactional
    public PasswordTemporalDto nueva(Usuario u) {
        avisos.anularCredenciales(List.of(u.getUserId()));
        return new PasswordTemporalDto(u.getCorporateEmail(), generar(u));
    }

    /** El usuario cambio de correo: lo que siguiera en cola iba a la direccion anterior (DEC-L137). */
    @Transactional
    public void descartarEnCola(UUID userId) {
        avisos.anularCredenciales(List.of(userId));
    }

    /** Credenciales nuevas por correo a un usuario, haya ingresado o no. */
    @Transactional
    public void enviar(UUID userId, UsuarioPrincipal principal) {
        AdminService.exigirAdmin(principal);
        Usuario u = usuarioRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("Usuario no encontrado."));
        if (!u.isActive()) {
            throw ApiException.badRequest("El usuario esta inactivo.");
        }
        encolar(List.of(u), principal);
    }

    /**
     * Envio a varios que aun no ingresan. Quien ya ingreso (o dejo de estar activo)
     * mientras ADMIN elegia se omite: no se le cambia la contrasena.
     * Devuelve a cuantos se les envia.
     */
    @Transactional
    public int enviarPendientes(Collection<UUID> userIds, UsuarioPrincipal principal) {
        AdminService.exigirAdmin(principal);
        Map<UUID, Ingreso> ingresos = ingresos();
        List<Usuario> pendientes = usuarioRepository.findAllById(new LinkedHashSet<>(userIds)).stream()
                .filter(u -> u.isActive() && u.getPasswordHash() != null
                        && !ingresos.getOrDefault(u.getUserId(), Ingreso.NINGUNO).haIngresado())
                .toList();
        if (pendientes.isEmpty()) {
            throw ApiException.badRequest("Los usuarios elegidos ya ingresaron.");
        }
        encolar(pendientes, principal);
        return pendientes.size();
    }

    private void encolar(List<Usuario> usuarios, UsuarioPrincipal principal) {
        avisos.exigirConfigurado();
        avisos.anularCredenciales(usuarios.stream().map(Usuario::getUserId).toList());
        avisos.credenciales(usuarios.stream()
                .map(u -> new AvisosCorreo.Credencial(u.getUserId(), u.getCorporateEmail(), u.getDisplayName(), generar(u)))
                .toList());
        for (Usuario u : usuarios) {
            auditoria.registrar("USUARIO", u.getUserId(), "ENVIAR_CREDENCIALES", null,
                    Map.of("correo", u.getCorporateEmail()), principal.userId());
        }
    }

    private String generar(Usuario u) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append(ALFABETO[RANDOM.nextInt(ALFABETO.length)]);
        }
        // Garantiza letras y digitos (misma regla que el cambio de contrasena).
        sb.setCharAt(RANDOM.nextInt(5), (char) ('2' + RANDOM.nextInt(8)));
        sb.setCharAt(5 + RANDOM.nextInt(5), (char) ('a' + RANDOM.nextInt(8)));
        String password = sb.toString();
        u.setPasswordHash(passwordEncoder.encode(password));
        u.setMustChangePassword(true);
        usuarioRepository.save(u);
        // La contrasena anterior ya no vale: tampoco las sesiones que abrio (DEC-L139).
        accesoVigente.cerrarSesiones(u.getUserId());
        intentos.desbloquear(u.getCorporateEmail());
        return password;
    }
}
