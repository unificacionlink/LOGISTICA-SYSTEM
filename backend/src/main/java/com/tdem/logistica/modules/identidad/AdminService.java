package com.tdem.logistica.modules.identidad;

import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.common.Auditoria;
import com.tdem.logistica.common.CodigoCeco;
import com.tdem.logistica.common.AppConstants.Roles;
import com.tdem.logistica.entity.Ceco;
import com.tdem.logistica.entity.Empresa;
import com.tdem.logistica.entity.Rol;
import com.tdem.logistica.entity.Usuario;
import com.tdem.logistica.modules.identidad.dto.*;
import com.tdem.logistica.repository.CecoRepository;
import com.tdem.logistica.repository.EmpresaRepository;
import com.tdem.logistica.repository.RolRepository;
import com.tdem.logistica.repository.UsuarioRepository;
import com.tdem.logistica.repository.UsuarioRolRepository;
import com.tdem.logistica.security.AccesoVigente;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Administracion de identidad (solo ADMIN, DEC-L024). La identidad de las
 * empresas que cubre RRHH-SYSTEM la mantiene {@link PersonalSyncService};
 * aqui ADMIN asigna roles, da acceso (contrasena temporal) y, solo para
 * empresas sin padron en RRHH ({@code identidad_manual_empresa_habilitada}),
 * da de alta usuarios a mano (DEC-L002). Los CECO de todas las empresas se
 * administran aqui (DEC-L138).
 */
@Service
@Transactional(readOnly = true)
public class AdminService {

    private static final String FUENTE_MANUAL = "MANUAL";

    private final UsuarioRepository usuarioRepository;
    private final UsuarioRolRepository usuarioRolRepository;
    private final RolRepository rolRepository;
    private final EmpresaRepository empresaRepository;
    private final CecoRepository cecoRepository;
    private final PersonalSyncService syncService;
    private final CredencialesService credenciales;
    private final AccesoVigente accesoVigente;
    private final JdbcTemplate jdbc;
    private final Auditoria auditoria;
    private final PadronPersonalService padron;

    public AdminService(UsuarioRepository usuarioRepository, UsuarioRolRepository usuarioRolRepository,
                        RolRepository rolRepository, EmpresaRepository empresaRepository, CecoRepository cecoRepository,
                        PersonalSyncService syncService, CredencialesService credenciales, AccesoVigente accesoVigente,
                        JdbcTemplate jdbc, Auditoria auditoria, PadronPersonalService padron) {
        this.auditoria = auditoria;
        this.padron = padron;
        this.usuarioRepository = usuarioRepository;
        this.usuarioRolRepository = usuarioRolRepository;
        this.rolRepository = rolRepository;
        this.empresaRepository = empresaRepository;
        this.cecoRepository = cecoRepository;
        this.syncService = syncService;
        this.credenciales = credenciales;
        this.accesoVigente = accesoVigente;
        this.jdbc = jdbc;
    }

    static void exigirAdmin(UsuarioPrincipal principal) {
        if (!principal.tieneAlgunRol(Roles.ADMIN)) {
            throw ApiException.forbidden("Solo un administrador puede gestionar usuarios.");
        }
    }

    // ---------------------------------------------------------------- lectura

    public AdminDatosDto datos(UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Map<UUID, List<String>> roles = new HashMap<>();
        for (Object[] fila : usuarioRolRepository.findCodigosRolTodos()) {
            roles.computeIfAbsent((UUID) fila[0], k -> new ArrayList<>()).add((String) fila[1]);
        }
        Map<UUID, List<UUID>> cecos = new HashMap<>();
        jdbc.query("select user_id, ceco_id from usuario_ceco", rs -> {
            cecos.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(rs.getObject(2, UUID.class));
        });
        Set<UUID> manuales = empresasManuales();
        Set<UUID> conFirma = new HashSet<>(jdbc.queryForList(
                "select user_id from usuario where firma_key is not null", UUID.class));

        Map<UUID, CredencialesService.Ingreso> ingresos = credenciales.ingresos();
        List<UsuarioAdminDto> usuarios = usuarioRepository.findAllConEmpresa().stream()
                .map(u -> new UsuarioAdminDto(u.getUserId(), u.getDisplayName(), u.getCorporateEmail(),
                        u.getEmployeeExternalId(), u.getEmpresa() != null ? u.getEmpresa().getCode() : null,
                        u.getCargo(), ordenarRoles(roles.getOrDefault(u.getUserId(), List.of())),
                        cecos.getOrDefault(u.getUserId(), List.of()), u.getFuente(), u.isActive(),
                        u.getSourceSyncedAt(), u.getPasswordHash() != null, u.isMustChangePassword(),
                        conFirma.contains(u.getUserId()), u.getPhone(), u.isApruebaPropios(),
                        ingresos.getOrDefault(u.getUserId(), CredencialesService.Ingreso.NINGUNO)))
                .toList();
        List<EmpresaAdminDto> empresas = empresaRepository.findAllByActiveTrueOrderByCode().stream()
                .map(e -> new EmpresaAdminDto(e.getCompanyId(), e.getCode(), e.getLegalName(), manuales.contains(e.getCompanyId())))
                .toList();
        Map<UUID, String> direcciones = new HashMap<>();
        jdbc.query("""
                select distinct on (ceco_id) ceco_id, address from punto_entrega
                 where ceco_id is not null and active and point_type = 'CECO'
                 order by ceco_id, created_at""",
                rs -> {
                    direcciones.put(rs.getObject(1, UUID.class), rs.getString(2));
                });
        List<CecoAdminDto> cecosDto = cecoRepository.findAllConEmpresa().stream()
                .map(c -> new CecoAdminDto(c.getCecoId(), c.getEmpresa().getCode(), c.getCode(), c.getName(), c.isActive(),
                        c.getApproverUserId(), c.getBackupApproverUserId(), direcciones.get(c.getCecoId())))
                .toList();
        Timestamp ultima = jdbc.queryForObject(
                "select max(source_synced_at) from personal where fuente = 'RRHH_SYNC'", Timestamp.class);
        return new AdminDatosDto(usuarios, empresas, cecosDto, ordenarRoles(rolesActivos().keySet()),
                syncService.configurado(), ultima != null ? ultima.toInstant() : null, syncService.ultimoResultado());
    }

    // ---------------------------------------------------------------- escritura

    @Transactional
    public AdminDatosDto asignarRoles(UUID userId, List<String> codigos, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        if (u.getEmpresa() == null) {
            throw ApiException.badRequest("El usuario no tiene empresa asignada.");
        }
        Map<String, Rol> disponibles = rolesActivos();
        Set<String> nuevos = new LinkedHashSet<>(codigos);
        for (String c : nuevos) {
            if (!disponibles.containsKey(c)) {
                throw ApiException.badRequest("Rol invalido: " + c + ".");
            }
        }
        if (userId.equals(principal.userId()) && !nuevos.contains(Roles.ADMIN)) {
            throw ApiException.badRequest("No puedes quitarte el rol de administrador a ti mismo.");
        }
        jdbc.update("delete from usuario_rol where user_id = ?", userId);
        for (String c : nuevos) {
            jdbc.update("insert into usuario_rol (user_id, role_id, company_id) values (?, ?, ?)",
                    userId, disponibles.get(c).getRoleId(), u.getEmpresa().getCompanyId());
        }
        accesoVigente.invalidar(userId);
        return datos(principal);
    }

    /** Genera una contrasena temporal (se muestra una sola vez) y obliga a cambiarla al ingresar. */
    @Transactional
    public PasswordTemporalDto passwordTemporal(UUID userId, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        if (!u.isActive()) {
            throw ApiException.badRequest("El usuario esta inactivo.");
        }
        return credenciales.nueva(u);
    }

    /** Envia por correo credenciales nuevas a un usuario (DEC-L136). */
    @Transactional
    public AdminDatosDto enviarCredenciales(UUID userId, UsuarioPrincipal principal) {
        credenciales.enviar(userId, principal);
        return datos(principal);
    }

    /** Resultado del envio a varios: a cuantos salio y los datos de la pantalla. */
    public record EnvioCredenciales(int enviados, AdminDatosDto datos) {
    }

    /** Envia sus credenciales a los elegidos que aun no ingresan (DEC-L136). */
    @Transactional
    public EnvioCredenciales enviarCredenciales(List<UUID> userIds, UsuarioPrincipal principal) {
        int enviados = credenciales.enviarPendientes(userIds, principal);
        return new EnvioCredenciales(enviados, datos(principal));
    }

    /** Solo usuarios MANUAL: los de RRHH se activan/desactivan con el sync. */
    @Transactional
    public AdminDatosDto cambiarActivo(UUID userId, boolean activo, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        if (!FUENTE_MANUAL.equals(u.getFuente())) {
            throw ApiException.badRequest("Este usuario viene de RR.HH.: su estado lo controla la sincronizacion. "
                    + "Para quitarle acceso, quitale los roles.");
        }
        if (userId.equals(principal.userId()) && !activo) {
            throw ApiException.badRequest("No puedes desactivarte a ti mismo.");
        }
        u.setActive(activo);
        usuarioRepository.save(u);
        accesoVigente.invalidar(userId);
        return datos(principal);
    }

    @Transactional
    public AdminDatosDto crearUsuario(CrearUsuarioRequest r, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Empresa empresa = empresaManual(r.empresaCode());
        String correo = r.correo().trim().toLowerCase(Locale.ROOT);
        if (usuarioRepository.findByCorporateEmailIgnoreCase(correo).isPresent()) {
            throw ApiException.badRequest("Ya existe un usuario con el correo " + correo + ".");
        }
        String dni = r.dni() != null && !r.dni().isBlank() ? r.dni().trim() : null;
        if (dni != null && usuarioRepository.findByEmployeeExternalId(dni).isPresent()) {
            throw ApiException.badRequest("Ya existe un usuario con el DNI " + dni + ".");
        }
        Ceco ceco = null;
        if (r.cecoId() != null) {
            ceco = cecoRepository.findById(r.cecoId())
                    .filter(c -> c.getEmpresa().getCompanyId().equals(empresa.getCompanyId()))
                    .orElseThrow(() -> ApiException.badRequest("El CECO no pertenece a la empresa."));
        }
        Map<String, Rol> disponibles = rolesActivos();
        for (String c : r.roles()) {
            if (!disponibles.containsKey(c)) {
                throw ApiException.badRequest("Rol invalido: " + c + ".");
            }
        }
        Usuario u = new Usuario();
        u.setUserId(UUID.randomUUID());
        u.setCorporateEmail(correo);
        u.setDisplayName(r.nombre().trim());
        u.setEmployeeExternalId(dni);
        u.setCargo(r.cargo() != null && !r.cargo().isBlank() ? r.cargo().trim() : null);
        u.setEmpresa(empresa);
        u.setFuente(FUENTE_MANUAL);
        u.setActive(true);
        usuarioRepository.saveAndFlush(u);
        for (String c : new LinkedHashSet<>(r.roles())) {
            jdbc.update("insert into usuario_rol (user_id, role_id, company_id) values (?, ?, ?)",
                    u.getUserId(), disponibles.get(c).getRoleId(), empresa.getCompanyId());
        }
        if (ceco != null) {
            jdbc.update("insert into usuario_ceco (user_id, ceco_id) values (?, ?)", u.getUserId(), ceco.getCecoId());
        }
        if (dni != null) {
            // DEC-L041: la persona tambien queda en el padron de su empresa, vinculada a la cuenta.
            jdbc.update("""
                    insert into personal (company_id, dni, full_name, email, position, ceco_id, fuente, user_id)
                    values (?, ?, ?, ?, ?, ?, 'MANUAL', ?)
                    on conflict (company_id, dni) do update set user_id = excluded.user_id,
                           email = coalesce(personal.email, excluded.email)""",
                    empresa.getCompanyId(), dni, u.getDisplayName(), correo, u.getCargo(),
                    ceco != null ? ceco.getCecoId() : null, u.getUserId());
        }
        return datos(principal);
    }

    /** Datos de un usuario MANUAL (DEC-L028). Los de RR.HH. los mantiene el sync. */
    @Transactional
    public AdminDatosDto editarUsuario(UUID userId, EditarUsuarioRequest r, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        if (!FUENTE_MANUAL.equals(u.getFuente())) {
            throw ApiException.badRequest("Este usuario viene de RR.HH.: sus datos se corrigen alla.");
        }
        String correo = r.correo().trim().toLowerCase(Locale.ROOT);
        usuarioRepository.findByCorporateEmailIgnoreCase(correo)
                .filter(otro -> !otro.getUserId().equals(userId))
                .ifPresent(otro -> {
                    throw ApiException.badRequest("Ya existe un usuario con el correo " + correo + ".");
                });
        String dni = r.dni() != null && !r.dni().isBlank() ? r.dni().trim().toUpperCase(Locale.ROOT) : null;
        if (dni != null) {
            usuarioRepository.findByEmployeeExternalId(dni)
                    .filter(otro -> !otro.getUserId().equals(userId))
                    .ifPresent(otro -> {
                        throw ApiException.badRequest("Ya existe un usuario con el DNI " + dni + ".");
                    });
        }
        u.setDisplayName(r.nombre().trim());
        u.setCorporateEmail(correo);
        u.setEmployeeExternalId(dni);
        u.setCargo(r.cargo() != null && !r.cargo().isBlank() ? r.cargo().trim() : null);
        usuarioRepository.saveAndFlush(u);
        // Su ficha del padron (DEC-L041) muestra los mismos datos.
        jdbc.update("update personal set full_name = ?, position = ?, email = ? where user_id = ? and fuente = 'MANUAL'",
                u.getDisplayName(), u.getCargo(), correo, userId);
        return datos(principal);
    }

    /**
     * Correo de ingreso de cualquier usuario (DEC-L137); la contrasena no cambia. Si difiere
     * del de RR.HH. queda fijado y el sync lo respeta; volver a poner el de RR.HH. lo suelta.
     */
    @Transactional
    public AdminDatosDto cambiarCorreo(UUID userId, String nuevo, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        String correo = nuevo.trim().toLowerCase(Locale.ROOT);
        String anterior = u.getCorporateEmail();
        if (correo.equalsIgnoreCase(anterior)) {
            return datos(principal);
        }
        usuarioRepository.findByCorporateEmailIgnoreCase(correo).ifPresent(otro -> {
            throw ApiException.badRequest("El correo " + correo + " ya lo usa " + otro.getDisplayName() + ".");
        });
        u.setCorporateEmail(correo);
        u.setCorreoFijado(difiereDeRrhh(userId, correo));
        usuarioRepository.saveAndFlush(u);
        jdbc.update("update personal set email = ? where user_id = ? and fuente = 'MANUAL'", correo, userId);
        credenciales.descartarEnCola(userId);
        auditoria.registrar("USUARIO", userId, "CAMBIAR_CORREO", Map.of("correo", anterior),
                Map.of("correo", correo), principal.userId());
        return datos(principal);
    }

    /** Su ficha de RR.HH. trae otro correo: sin fijarlo, el sync lo pondria. */
    private boolean difiereDeRrhh(UUID userId, String correo) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from personal
                                where user_id = ? and fuente = 'RRHH_SYNC' and lower(coalesce(email, '')) <> ?)""",
                Boolean.class, userId, correo));
    }

    /** Telefono del usuario (F-LOG-02, DEC-L105), para cualquier usuario: RR.HH. no lo trae. */
    @Transactional
    public AdminDatosDto cambiarTelefono(UUID userId, String telefono, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        String limpio = telefono == null || telefono.isBlank() ? null : telefono.trim();
        if (limpio != null && !limpio.matches("[0-9+() -]{6,40}")) {
            throw ApiException.badRequest("Teléfono inválido: usa solo números, espacios, +, - o paréntesis.");
        }
        u.setPhone(limpio);
        usuarioRepository.save(u);
        return datos(principal);
    }

    /** Excepcion para decidir sus propios REQ donde es aprobador o suplente (DEC-L141). Se audita. */
    @Transactional
    public AdminDatosDto permitirAprobarPropios(UUID userId, boolean permitido, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Usuario u = usuario(userId);
        if (permitido) {
            List<String> roles = usuarioRolRepository.findCodigosRolPorUsuario(userId);
            if (!u.isActive() || (!roles.contains(Roles.APROBADOR) && !roles.contains(Roles.GERENCIA))) {
                throw ApiException.badRequest(u.getDisplayName() + " debe estar activo y tener rol Aprobador o Gerencia.");
            }
        }
        if (u.isApruebaPropios() != permitido) {
            u.setApruebaPropios(permitido);
            usuarioRepository.save(u);
            auditoria.registrar("USUARIO", userId, "APROBAR_PROPIOS", Map.of("permitido", !permitido),
                    Map.of("permitido", permitido), principal.userId());
        }
        return datos(principal);
    }

    /**
     * CECOs para los que el usuario puede pedir (DEC-L029), de cualquier empresa y para
     * cualquier usuario: es autorizacion de Logistica, no dato de personal. El sync de RR.HH.
     * y la carga Excel solo agregan el CECO de planilla, nunca quitan los asignados aqui.
     */
    @Transactional
    public AdminDatosDto asignarCecos(UUID userId, List<UUID> cecoIds, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        usuario(userId);
        Set<UUID> nuevos = new LinkedHashSet<>(cecoIds);
        Set<UUID> actuales = new HashSet<>(cecoRepository.findIdsAsignados(userId));
        Map<UUID, Ceco> existentes = cecoRepository.findAllById(nuevos).stream()
                .collect(Collectors.toMap(Ceco::getCecoId, c -> c));
        for (UUID id : nuevos) {
            Ceco c = existentes.get(id);
            if (c == null) {
                throw ApiException.badRequest("CECO no encontrado.");
            }
            // Uno ya asignado que luego se desactivo puede quedarse; no se asignan inactivos nuevos.
            if (!c.isActive() && !actuales.contains(id)) {
                throw ApiException.badRequest("El CECO " + c.getCode() + " esta inactivo.");
            }
        }
        jdbc.update("delete from usuario_ceco where user_id = ?", userId);
        for (UUID id : nuevos) {
            jdbc.update("insert into usuario_ceco (user_id, ceco_id) values (?, ?)", userId, id);
        }
        return datos(principal);
    }

    /** Crea un CECO en cualquiera de las empresas (DEC-L138): los administra este ERP, no RR.HH. */
    @Transactional
    public AdminDatosDto crearCeco(CrearCecoRequest r, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Empresa empresa = empresaRepository.findByCode(r.empresaCode()).filter(Empresa::isActive)
                .orElseThrow(() -> ApiException.badRequest("Empresa no encontrada."));
        String codigo = CodigoCeco.normalizar(r.code()); // DEC-L032
        cecoRepository.findByEmpresa_CompanyIdAndCode(empresa.getCompanyId(), codigo).ifPresent(existente -> {
            throw ApiException.badRequest("Ya existe el CECO " + codigo + " en " + empresa.getCode()
                    + (existente.isActive() ? "." : ", cerrado: reábrelo desde Cerrados."));
        });
        Ceco c = new Ceco();
        c.setCecoId(UUID.randomUUID());
        c.setEmpresa(empresa);
        c.setCode(codigo);
        c.setName(CodigoCeco.nombre(r.nombre())); // DEC-L033
        c.setActive(true);
        cecoRepository.insertar(c);
        auditoria.registrar("CECO", c.getCecoId(), "CREAR", null,
                Map.of("empresa", empresa.getCode(), "codigo", codigo, "nombre", c.getName()), principal.userId());
        return datos(principal);
    }

    /** Corrige el nombre de un CECO (DEC-L138); el sync de RR.HH. no lo pisa. Se audita. */
    @Transactional
    public AdminDatosDto renombrarCeco(UUID cecoId, String nombre, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Ceco c = cecoRepository.findById(cecoId).orElseThrow(() -> ApiException.notFound("CECO no encontrado."));
        String nuevo = CodigoCeco.nombre(nombre); // DEC-L033
        String anterior = c.getName();
        if (nuevo.isEmpty()) {
            throw ApiException.badRequest("Ingresa el nombre.");
        }
        if (!nuevo.equals(anterior)) {
            c.setName(nuevo);
            cecoRepository.save(c);
            auditoria.registrar("CECO", cecoId, "RENOMBRAR", Map.of("nombre", anterior), Map.of("nombre", nuevo),
                    principal.userId());
        }
        return datos(principal);
    }

    /**
     * Cierra un CECO terminado (DEC-L134): nadie pide para el. Lo que ya estaba en curso sigue su camino. Se audita con el motivo.
     */
    @Transactional
    public AdminDatosDto cerrarCeco(UUID cecoId, String motivo, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        if (motivo == null || motivo.isBlank()) {
            throw ApiException.badRequest("Indica el motivo del cierre.");
        }
        Ceco c = cecoRepository.findById(cecoId).orElseThrow(() -> ApiException.notFound("CECO no encontrado."));
        if (!c.isActive()) {
            throw ApiException.badRequest("El CECO " + c.getCode() + " ya esta cerrado.");
        }
        c.setActive(false);
        c.setClosedAt(Instant.now());
        c.setClosedBy(principal.userId());
        cecoRepository.save(c);
        auditoria.registrar("CECO", cecoId, "CERRAR", Map.of("activo", true),
                Map.of("activo", false, "motivo", motivo.trim()), principal.userId());
        return datos(principal);
    }

    /** Reabre un CECO cerrado, o inactivo desde antes de DEC-L138. */
    @Transactional
    public AdminDatosDto reabrirCeco(UUID cecoId, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Ceco c = cecoRepository.findById(cecoId).orElseThrow(() -> ApiException.notFound("CECO no encontrado."));
        if (c.isActive()) {
            throw ApiException.badRequest("El CECO " + c.getCode() + " no esta cerrado.");
        }
        c.setActive(true);
        c.setClosedAt(null);
        c.setClosedBy(null);
        cecoRepository.save(c);
        auditoria.registrar("CECO", cecoId, "REABRIR", Map.of("activo", false), Map.of("activo", true), principal.userId());
        return datos(principal);
    }

    /**
     * Direccion de entrega del CECO (DEC-L112): es su punto de entrega tipo CECO,
     * el que leen el Tracking, el F-LOG-02 y la lista de lugares de la OC. Se
     * crea, se corrige en el mismo punto o, vacia, se desactiva. Se audita.
     */
    @Transactional
    public AdminDatosDto fijarDireccionCeco(UUID cecoId, String direccion, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Ceco c = cecoRepository.findById(cecoId).filter(Ceco::isActive)
                .orElseThrow(() -> ApiException.notFound("CECO no encontrado."));
        String nueva = direccion == null ? "" : direccion.trim().replaceAll("\s+", " ");
        record Punto(UUID id, String direccion) {
        }
        Punto actual = jdbc.query("""
                select delivery_point_id, address from punto_entrega
                 where ceco_id = ? and active and point_type = 'CECO'
                 order by created_at limit 1""",
                rs -> rs.next() ? new Punto(rs.getObject(1, UUID.class), rs.getString(2)) : null, cecoId);
        String anterior = actual != null ? actual.direccion() : null;
        if (nueva.equals(anterior == null ? "" : anterior)) {
            return datos(principal);
        }
        String nombre = c.getCode() + " " + c.getName();
        nombre = nombre.length() <= 180 ? nombre : nombre.substring(0, 180);
        if (nueva.isEmpty()) {
            jdbc.update("update punto_entrega set active = false where delivery_point_id = ?", actual.id());
        } else if (actual != null) {
            jdbc.update("update punto_entrega set address = ?, name = ? where delivery_point_id = ?",
                    nueva, nombre, actual.id());
        } else {
            jdbc.update("""
                    insert into punto_entrega (delivery_point_id, company_id, ceco_id, point_type, name, address, created_by)
                    values (?, ?, ?, 'CECO', ?, ?, ?)""",
                    UUID.randomUUID(), c.getEmpresa().getCompanyId(), cecoId, nombre, nueva, principal.userId());
        }
        Map<String, Object> antes = new HashMap<>();
        antes.put("direccion", anterior);
        Map<String, Object> despues = new HashMap<>();
        despues.put("direccion", nueva.isEmpty() ? null : nueva);
        auditoria.registrar("CECO", cecoId, "FIJAR_DIRECCION", antes, despues, principal.userId());
        return datos(principal);
    }

    /**
     * DEC-L030/DEC-L037: CECOs que aprueba el usuario (APROBADOR o GERENCIA,
     * activo), como en Accesos / usuarios de la V38.7. El dato sigue en el CECO
     * (un aprobador por CECO): elegir un CECO que tenia otro aprobador se lo
     * reasigna; quitarlo lo deja sin aprobador. Lista vacia = no aprueba ninguno.
     */
    @Transactional
    public AdminDatosDto asignarCecosAprobados(UUID userId, List<UUID> cecoIds, UsuarioPrincipal principal) {
        return asignarCecosDecisor(userId, cecoIds, false, principal);
    }

    /** CECOs donde el usuario es suplente del aprobador (DEC-L087). */
    @Transactional
    public AdminDatosDto asignarCecosSuplente(UUID userId, List<UUID> cecoIds, UsuarioPrincipal principal) {
        return asignarCecosDecisor(userId, cecoIds, true, principal);
    }

    /**
     * Aprobador o suplente de cada CECO (un solo usuario por papel y CECO): los
     * CECOs nuevos se le asignan a este usuario (quitandoselos a quien los tenia)
     * y los que ya no vienen quedan sin ese papel. Aprobador y suplente de un
     * mismo CECO deben ser personas distintas.
     */
    private AdminDatosDto asignarCecosDecisor(UUID userId, List<UUID> cecoIds, boolean suplente,
                                              UsuarioPrincipal principal) {
        exigirAdmin(principal);
        String columna = suplente ? "backup_approver_user_id" : "approver_user_id";
        String otraColumna = suplente ? "approver_user_id" : "backup_approver_user_id";
        Usuario u = usuario(userId);
        Set<UUID> nuevos = new LinkedHashSet<>(cecoIds);
        if (!nuevos.isEmpty()) {
            if (!u.isActive()) {
                throw ApiException.badRequest("El aprobador debe estar activo.");
            }
            List<String> roles = usuarioRolRepository.findCodigosRolPorUsuario(userId);
            if (!roles.contains(Roles.APROBADOR) && !roles.contains(Roles.GERENCIA)) {
                throw ApiException.badRequest(u.getDisplayName() + " no tiene rol Aprobador ni Gerencia.");
            }
        }
        // Por JDBC y no por la entidad: datos() relee los CECO en esta misma
        // transaccion y una entidad ya cargada devolveria el aprobador viejo.
        Set<UUID> actuales = new HashSet<>(jdbc.queryForList(
                "select ceco_id from ceco where " + columna + " = ?", UUID.class, userId));
        List<UUID> agregados = nuevos.stream().filter(c -> !actuales.contains(c)).toList();
        if (!agregados.isEmpty()) {
            // Estado de todos los CECO nuevos en una consulta (antes una por CECO).
            Map<UUID, Boolean> activos = new HashMap<>();
            Map<UUID, String> conOtroPapel = new HashMap<>();
            jdbc.query("select ceco_id, active, code, " + otraColumna + " from ceco where ceco_id in ("
                            + String.join(",", Collections.nCopies(agregados.size(), "?")) + ")",
                    rs -> {
                        activos.put(rs.getObject(1, UUID.class), rs.getBoolean(2));
                        if (userId.equals(rs.getObject(4, UUID.class))) {
                            conOtroPapel.put(rs.getObject(1, UUID.class), rs.getString(3));
                        }
                    }, agregados.toArray());
            for (UUID cecoId : agregados) {
                Boolean activo = activos.get(cecoId);
                if (activo == null) {
                    throw ApiException.badRequest("CECO no encontrado.");
                }
                if (!activo) {
                    throw ApiException.badRequest("No se asignan CECOs inactivos.");
                }
                if (conOtroPapel.containsKey(cecoId)) {
                    throw ApiException.badRequest(u.getDisplayName() + " ya es " + (suplente ? "el aprobador" : "el suplente")
                            + " del CECO " + conOtroPapel.get(cecoId) + ": aprobador y suplente deben ser personas distintas.");
                }
            }
            for (UUID cecoId : agregados) {
                if (suplente) {
                    aplicarSuplente(cecoId, userId, principal);
                } else {
                    aplicarAprobador(cecoId, userId, principal);
                }
            }
        }
        for (UUID cecoId : actuales) {
            if (!nuevos.contains(cecoId)) {
                if (suplente) {
                    aplicarSuplente(cecoId, null, principal);
                } else {
                    aplicarAprobador(cecoId, null, principal);
                }
            }
        }
        return datos(principal);
    }

    /** Fija el suplente de un CECO (DEC-L087). No mueve los pendientes: decide junto al aprobador. Se audita. */
    private void aplicarSuplente(UUID cecoId, UUID suplenteId, UsuarioPrincipal principal) {
        UUID anterior = jdbc.query("select backup_approver_user_id from ceco where ceco_id = ?",
                (rs, n) -> rs.getObject(1, UUID.class), cecoId).getFirst();
        jdbc.update("update ceco set backup_approver_user_id = ? where ceco_id = ?", suplenteId, cecoId);
        Map<String, Object> antes = new HashMap<>();
        antes.put("suplente", anterior);
        Map<String, Object> despues = new HashMap<>();
        despues.put("suplente", suplenteId);
        auditoria.registrar("CECO", cecoId, "ASIGNAR_SUPLENTE", antes, despues, principal.userId());
    }

    /**
     * Fija el aprobador de un CECO. Los REQ del CECO que siguen pendientes pasan
     * al nuevo aprobador (asi un reemplazo por vacaciones no deja la bandeja
     * trabada); si el nuevo es el propio solicitante, ese REQ queda sin asignar.
     * Se audita.
     */
    private void aplicarAprobador(UUID cecoId, UUID aprobadorId, UsuarioPrincipal principal) {
        UUID anterior = jdbc.query("select approver_user_id from ceco where ceco_id = ?",
                (rs, n) -> rs.getObject(1, UUID.class), cecoId).getFirst();
        jdbc.update("update ceco set approver_user_id = ?, approver_updated_by = ?, approver_updated_at = now() where ceco_id = ?",
                aprobadorId, principal.userId(), cecoId);
        jdbc.update("""
                update aprobacion a
                   set assigned_to = case when r.requester_user_id = cast(? as uuid) then null else cast(? as uuid) end
                  from requerimiento r
                 where a.entity_type = 'REQUERIMIENTO' and a.status = 'PENDIENTE'
                   and a.entity_id = r.request_id and r.ceco_id = ?""",
                aprobadorId, aprobadorId, cecoId);
        Map<String, Object> antes = new HashMap<>();
        antes.put("aprobador", anterior);
        Map<String, Object> despues = new HashMap<>();
        despues.put("aprobador", aprobadorId);
        auditoria.registrar("CECO", cecoId, "ASIGNAR_APROBADOR", antes, despues, principal.userId());
    }

    // ---------------------------------------------------------------- padron (DEC-L041)

    /** Padron completo, activos e inactivos (DEC-L064). */
    public List<PersonalAdminDto> personal(UsuarioPrincipal principal) {
        return padron.listar(principal);
    }

    /** Persona del padron, leida para dar acceso. */
    private record Persona(UUID companyId, String dni, String nombre, String cargo, UUID cecoId, String fuente,
                           boolean activo, UUID userId) {
    }

    /**
     * Crea la cuenta de una persona del padron (DEC-L041): correo de ingreso, roles
     * y su CECO de planilla; devuelve la contrasena temporal. La cuenta hereda la
     * fuente del padron: la de RR.HH. la sigue controlando el sync. Si ya habia
     * una cuenta con su DNI (p. ej. de otra empresa), solo se vincula.
     */
    @Transactional
    public DarAccesoDto darAcceso(UUID personalId, DarAccesoRequest r, UsuarioPrincipal principal) {
        exigirAdmin(principal);
        Persona p = jdbc.query("""
                select company_id, dni, full_name, position, ceco_id, fuente, active, user_id
                  from personal where personal_id = ? for update""",
                (rs, n) -> new Persona(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, UUID.class), rs.getString(6), rs.getBoolean(7), rs.getObject(8, UUID.class)),
                personalId).stream().findFirst().orElseThrow(() -> ApiException.notFound("Persona no encontrada."));
        if (!p.activo()) {
            throw ApiException.badRequest(p.nombre() + " ya no esta activo en el padron.");
        }
        if (p.userId() != null) {
            throw ApiException.badRequest(p.nombre() + " ya tiene cuenta.");
        }
        Map<String, Rol> disponibles = rolesActivos();
        for (String c : r.roles()) {
            if (!disponibles.containsKey(c)) {
                throw ApiException.badRequest("Rol invalido: " + c + ".");
            }
        }
        String correo = r.correo().trim().toLowerCase(Locale.ROOT);
        Optional<Usuario> porDni = usuarioRepository.findByEmployeeExternalId(p.dni());
        if (porDni.isPresent()) {
            // Ya tenia cuenta (de otra empresa o anterior al padron): solo se vincula.
            jdbc.update("update personal set user_id = ? where personal_id = ?", porDni.get().getUserId(), personalId);
            return new DarAccesoDto(personal(principal), null);
        }
        usuarioRepository.findByCorporateEmailIgnoreCase(correo).ifPresent(otro -> {
            throw ApiException.badRequest("El correo " + correo + " ya lo usa " + otro.getDisplayName() + ".");
        });

        Usuario u = new Usuario();
        u.setUserId(UUID.randomUUID());
        u.setCorporateEmail(correo);
        u.setDisplayName(p.nombre());
        u.setEmployeeExternalId(p.dni());
        u.setCargo(p.cargo());
        u.setEmpresa(empresaRepository.getReferenceById(p.companyId()));
        u.setFuente(p.fuente());
        u.setActive(true);
        u.setSourceSyncedAt(FUENTE_MANUAL.equals(p.fuente()) ? null : Instant.now());
        usuarioRepository.saveAndFlush(u);
        for (String c : new LinkedHashSet<>(r.roles())) {
            jdbc.update("insert into usuario_rol (user_id, role_id, company_id) values (?, ?, ?)",
                    u.getUserId(), disponibles.get(c).getRoleId(), p.companyId());
        }
        if (p.cecoId() != null) {
            jdbc.update("insert into usuario_ceco (user_id, ceco_id) values (?, ?) on conflict do nothing",
                    u.getUserId(), p.cecoId());
        }
        // El padron manual guarda el correo; el de RR.HH. lo sigue reflejando el sync.
        jdbc.update("""
                update personal set user_id = ?,
                       email = case when fuente = 'MANUAL' then ? else email end
                 where personal_id = ?""", u.getUserId(), correo, personalId);
        u.setCorreoFijado(difiereDeRrhh(u.getUserId(), correo)); // DEC-L137
        PasswordTemporalDto acceso = credenciales.nueva(u);

        Map<String, Object> despues = new HashMap<>();
        despues.put("usuario", u.getUserId());
        despues.put("correo", correo);
        despues.put("roles", new ArrayList<>(new LinkedHashSet<>(r.roles())));
        auditoria.registrar("PERSONAL", personalId, "DAR_ACCESO", null, despues, principal.userId());
        accesoVigente.invalidar(u.getUserId());
        return new DarAccesoDto(personal(principal), acceso);
    }

    /** Sin transaccion propia: la llamada a RRHH no debe retener una conexion; el sync abre la suya. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public AdminDatosDto sincronizar(UsuarioPrincipal principal) {
        exigirAdmin(principal);
        syncService.sincronizar();
        accesoVigente.invalidarTodo();
        return datos(principal);
    }

    // ---------------------------------------------------------------- utilidades

    private Usuario usuario(UUID id) {
        return usuarioRepository.findById(id).orElseThrow(() -> ApiException.notFound("Usuario no encontrado."));
    }

    private Map<String, Rol> rolesActivos() {
        return rolRepository.findAll().stream().filter(Rol::isActive)
                .collect(Collectors.toMap(Rol::getCode, r -> r));
    }

    private Set<UUID> empresasManuales() {
        return new HashSet<>(jdbc.queryForList(
                "select company_id from identidad_manual_empresa_habilitada", UUID.class));
    }

    private Empresa empresaManual(String code) {
        Empresa e = empresaRepository.findByCode(code)
                .orElseThrow(() -> ApiException.badRequest("Empresa no encontrada."));
        if (!empresasManuales().contains(e.getCompanyId())) {
            throw ApiException.badRequest(e.getCode() + " se sincroniza desde RR.HH.: no admite altas manuales.");
        }
        return e;
    }

    /** Orden fijo de roles, del menor al mayor alcance. */
    private static List<String> ordenarRoles(Collection<String> roles) {
        List<String> orden = List.of(Roles.SOLICITANTE, Roles.APROBADOR, Roles.GERENCIA, Roles.PYC, Roles.LOGISTICA, Roles.ADMIN);
        return roles.stream().sorted(Comparator.comparingInt(r -> {
            int i = orden.indexOf(r);
            return i < 0 ? orden.size() : i;
        })).toList();
    }
}
