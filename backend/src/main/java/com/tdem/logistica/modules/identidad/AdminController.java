package com.tdem.logistica.modules.identidad;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.common.MotivoRequest;
import com.tdem.logistica.documentos.Descargas;
import com.tdem.logistica.modules.identidad.dto.*;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

import java.util.List;
import java.util.UUID;

/** Administracion de identidad (solo ADMIN, DEC-L024). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService service;
    private final PersonalManualService personal;
    private final PadronPersonalService padron;
    private final EmpresaAdminService empresas;
    private final FirmaUsuarioService firmas;

    public AdminController(AdminService service, PersonalManualService personal, PadronPersonalService padron,
                           EmpresaAdminService empresas, FirmaUsuarioService firmas) {
        this.service = service;
        this.firmas = firmas;
        this.empresas = empresas;
        this.personal = personal;
        this.padron = padron;
    }

    @GetMapping
    public ApiResponse<AdminDatosDto> datos(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.datos(principal));
    }

    @PutMapping("/usuarios/{id}/roles")
    public ApiResponse<AdminDatosDto> asignarRoles(@PathVariable UUID id, @Valid @RequestBody AsignarRolesRequest request,
                                                   @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.asignarRoles(id, request.roles(), principal), "Roles actualizados.");
    }

    @PutMapping("/usuarios/{id}/cecos")
    public ApiResponse<AdminDatosDto> asignarCecos(@PathVariable UUID id, @Valid @RequestBody AsignarCecosRequest request,
                                                   @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.asignarCecos(id, request.cecoIds(), principal), "CECOs actualizados.");
    }

    /** CECOs que aprueba el usuario (DEC-L037). */
    @PutMapping("/usuarios/{id}/cecos-aprobados")
    public ApiResponse<AdminDatosDto> asignarCecosAprobados(@PathVariable UUID id,
                                                            @Valid @RequestBody AsignarCecosRequest request,
                                                            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.asignarCecosAprobados(id, request.cecoIds(), principal),
                "CECOs que aprueba actualizados.");
    }

    /** CECOs donde el usuario es suplente del aprobador (DEC-L087). */
    @PutMapping("/usuarios/{id}/cecos-suplente")
    public ApiResponse<AdminDatosDto> asignarCecosSuplente(@PathVariable UUID id,
                                                           @Valid @RequestBody AsignarCecosRequest request,
                                                           @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.asignarCecosSuplente(id, request.cecoIds(), principal),
                "CECOs donde es suplente actualizados.");
    }

    @PostMapping("/usuarios/{id}/password-temporal")
    public ApiResponse<PasswordTemporalDto> passwordTemporal(@PathVariable UUID id,
                                                             @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.passwordTemporal(id, principal), "Contrasena temporal generada.");
    }

    /** Credenciales nuevas por correo (DEC-L136); la contrasena nunca vuelve en la respuesta. */
    @PostMapping("/usuarios/{id}/credenciales")
    public ApiResponse<AdminDatosDto> enviarCredenciales(@PathVariable UUID id,
                                                         @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.enviarCredenciales(id, principal), "Credenciales en camino a su correo.");
    }

    @PostMapping("/usuarios/credenciales")
    public ApiResponse<AdminDatosDto> enviarCredencialesVarios(@Valid @RequestBody EnviarCredencialesRequest request,
                                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        AdminService.EnvioCredenciales r = service.enviarCredenciales(request.userIds(), principal);
        return ApiResponse.ok(r.datos(), "Credenciales en camino a " + r.enviados()
                + (r.enviados() == 1 ? " usuario." : " usuarios."));
    }

    @PatchMapping("/usuarios/{id}/activo")
    public ApiResponse<AdminDatosDto> cambiarActivo(@PathVariable UUID id, @RequestBody CambiarActivoRequest request,
                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.cambiarActivo(id, request.activo(), principal),
                request.activo() ? "Usuario activado." : "Usuario desactivado.");
    }

    /** Correo de ingreso, tambien de los que vienen de RR.HH. (DEC-L137). */
    @PutMapping("/usuarios/{id}/correo")
    public ApiResponse<AdminDatosDto> correo(@PathVariable UUID id, @Valid @RequestBody CambiarCorreoRequest request,
                                             @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.cambiarCorreo(id, request.correo(), principal), "Correo actualizado.");
    }

    public record TelefonoRequest(@jakarta.validation.constraints.Size(max = 40) String telefono) {
    }

    @PutMapping("/usuarios/{id}/telefono")
    public ApiResponse<AdminDatosDto> telefono(@PathVariable UUID id, @RequestBody TelefonoRequest request,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.cambiarTelefono(id, request.telefono(), principal), "Teléfono guardado.");
    }

    public record ApruebaPropiosRequest(@jakarta.validation.constraints.NotNull Boolean permitido) {
    }

    /** Excepcion para decidir sus propios REQ (DEC-L141). */
    @PutMapping("/usuarios/{id}/aprueba-propios")
    public ApiResponse<AdminDatosDto> apruebaPropios(@PathVariable UUID id,
                                                     @Valid @RequestBody ApruebaPropiosRequest request,
                                                     @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.permitirAprobarPropios(id, request.permitido(), principal),
                request.permitido() ? "Ya puede aprobar sus propios requerimientos."
                        : "Ya no puede aprobar sus propios requerimientos.");
    }

    // ---------- Firma del usuario para el F-LOG-08 (DEC-L102) ----------

    @PostMapping(value = "/usuarios/{id}/firma", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AdminDatosDto> subirFirma(@PathVariable UUID id, @RequestParam("file") MultipartFile file,
                                                 @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(firmas.subir(id, file, principal), "Firma guardada.");
    }

    @DeleteMapping("/usuarios/{id}/firma")
    public ApiResponse<AdminDatosDto> quitarFirma(@PathVariable UUID id,
                                                  @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(firmas.quitar(id, principal), "Firma quitada.");
    }

    @GetMapping("/usuarios/{id}/firma")
    public ResponseEntity<byte[]> firma(@PathVariable UUID id, @AuthenticationPrincipal UsuarioPrincipal principal) {
        EmpresaAdminService.Imagen img = firmas.ver(id, principal);
        return Descargas.archivo(img.contenido(), "firma" + (img.tipo().endsWith("png") ? ".png" : ".jpg"),
                MediaType.parseMediaType(img.tipo()));
    }

    @PostMapping("/usuarios")
    public ApiResponse<AdminDatosDto> crearUsuario(@Valid @RequestBody CrearUsuarioRequest request,
                                                   @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.crearUsuario(request, principal), "Usuario creado.");
    }

    @PutMapping("/usuarios/{id}")
    public ApiResponse<AdminDatosDto> editarUsuario(@PathVariable UUID id, @Valid @RequestBody EditarUsuarioRequest request,
                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.editarUsuario(id, request, principal), "Datos actualizados.");
    }

    // ---------- Padron de personal (DEC-L041) ----------

    @GetMapping("/personal")
    public ApiResponse<List<PersonalAdminDto>> personal(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.personal(principal));
    }

    /** Alta individual (empresas sin padron en RR.HH., DEC-L064). */
    @PostMapping("/personal")
    public ApiResponse<List<PersonalAdminDto>> crearPersona(@Valid @RequestBody PersonaRequest request,
                                                            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(padron.crear(request, principal), "Persona agregada al padron.");
    }

    @PutMapping("/personal/{id}")
    public ApiResponse<List<PersonalAdminDto>> editarPersona(@PathVariable UUID id,
                                                             @Valid @RequestBody PersonaRequest request,
                                                             @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(padron.editar(id, request, principal), "Datos actualizados.");
    }

    /** No se elimina a nadie: se inactiva con fecha y solo ADMIN lo reactiva (DEC-L064). */
    @PatchMapping("/personal/{id}/activo")
    public ApiResponse<List<PersonalAdminDto>> cambiarActivoPersona(@PathVariable UUID id,
                                                                    @RequestBody CambiarActivoRequest request,
                                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(padron.cambiarActivo(id, request.activo(), principal),
                request.activo() ? "Persona reactivada." : "Persona inactivada.");
    }

    /** Borra a la persona del padron (DEC-L065): irreversible, con motivo. */
    @PostMapping("/personal/{id}/eliminar")
    public ApiResponse<List<PersonalAdminDto>> eliminarPersona(@PathVariable UUID id,
                                                               @RequestBody(required = false) MotivoRequest request,
                                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(padron.eliminar(id, request != null ? request.motivo() : null, principal),
                "Persona eliminada del padron.");
    }

    @PostMapping("/personal/{id}/acceso")
    public ApiResponse<DarAccesoDto> darAcceso(@PathVariable UUID id, @Valid @RequestBody DarAccesoRequest request,
                                               @AuthenticationPrincipal UsuarioPrincipal principal) {
        DarAccesoDto r = service.darAcceso(id, request, principal);
        return ApiResponse.ok(r, r.acceso() != null ? "Cuenta creada."
                : "Ya tenia cuenta: quedo vinculada. Revisa sus roles en Usuarios.");
    }

    // ---------- Padron de personal manual (GOYDEL/METRIN, DEC-L028) ----------

    @GetMapping("/personal/plantilla")
    public ResponseEntity<byte[]> plantillaPersonal(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return Descargas.archivo(personal.plantilla(principal), "PERSONAL_GOYDEL_METRIN_" + LocalDate.now() + ".xlsx",
                Descargas.XLSX);
    }

    @PostMapping(value = "/personal/validar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<PersonalCargaDto> validarPersonal(@RequestParam("file") MultipartFile file,
                                                         @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(personal.validar(file, principal));
    }

    @PostMapping(value = "/personal/confirmar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<PersonalCargaDto> confirmarPersonal(@RequestParam("file") MultipartFile file,
                                                           @AuthenticationPrincipal UsuarioPrincipal principal) {
        PersonalCargaDto r = personal.confirmar(file, principal);
        return ApiResponse.ok(r, "Personal actualizado: " + r.nuevos() + " nuevos, " + r.actualizados()
                + " actualizados, " + r.desactivados() + " desactivados.");
    }

    @PostMapping("/cecos")
    public ApiResponse<AdminDatosDto> crearCeco(@Valid @RequestBody CrearCecoRequest request,
                                                @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.crearCeco(request, principal), "CECO creado.");
    }

    /** Corrige el nombre de un CECO (DEC-L138). */
    @PutMapping("/cecos/{id}/nombre")
    public ApiResponse<AdminDatosDto> renombrarCeco(@PathVariable UUID id, @Valid @RequestBody RenombrarCecoRequest request,
                                                    @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.renombrarCeco(id, request.nombre(), principal), "Nombre del CECO guardado.");
    }

    /** Cierra un CECO terminado (DEC-L134). */
    @PostMapping("/cecos/{id}/cerrar")
    public ApiResponse<AdminDatosDto> cerrarCeco(@PathVariable UUID id, @RequestBody MotivoRequest request,
                                                 @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.cerrarCeco(id, request.motivo(), principal), "CECO cerrado.");
    }

    @PostMapping("/cecos/{id}/reabrir")
    public ApiResponse<AdminDatosDto> reabrirCeco(@PathVariable UUID id,
                                                  @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.reabrirCeco(id, principal), "CECO reabierto.");
    }

    /** Direccion de entrega del CECO (DEC-L112). */
    @PutMapping("/cecos/{id}/direccion")
    public ApiResponse<AdminDatosDto> fijarDireccionCeco(@PathVariable UUID id,
                                                         @Valid @RequestBody DireccionCecoRequest request,
                                                         @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.fijarDireccionCeco(id, request.direccion(), principal),
                "Dirección del CECO guardada.");
    }


    // ---------- Empresas: datos, logo y firmas del formato F-LOG-09 (DEC-L079) ----------

    @GetMapping("/empresas")
    public ApiResponse<List<EmpresaDatosDto>> empresas(@AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(empresas.listar(principal));
    }

    @PutMapping("/empresas/{id}")
    public ApiResponse<List<EmpresaDatosDto>> editarEmpresa(@PathVariable UUID id,
                                                            @Valid @RequestBody EditarEmpresaRequest request,
                                                            @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(empresas.editar(id, request, principal), "Datos de la empresa guardados.");
    }

    @PostMapping(value = "/empresas/{id}/imagen/{tipo}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<List<EmpresaDatosDto>> subirImagenEmpresa(@PathVariable UUID id, @PathVariable String tipo,
                                                                 @RequestParam("file") MultipartFile file,
                                                                 @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(empresas.subirImagen(id, tipo, file, principal), "Imagen guardada.");
    }

    @DeleteMapping("/empresas/{id}/imagen/{tipo}")
    public ApiResponse<List<EmpresaDatosDto>> quitarImagenEmpresa(@PathVariable UUID id, @PathVariable String tipo,
                                                                  @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(empresas.quitarImagen(id, tipo, principal), "Imagen quitada.");
    }

    @GetMapping("/empresas/{id}/imagen/{tipo}")
    public ResponseEntity<byte[]> imagenEmpresa(@PathVariable UUID id, @PathVariable String tipo,
                                                @AuthenticationPrincipal UsuarioPrincipal principal) {
        EmpresaAdminService.Imagen img = empresas.leerImagen(id, tipo, principal);
        return Descargas.archivo(img.contenido(), tipo + (img.tipo().endsWith("png") ? ".png" : ".jpg"),
                MediaType.parseMediaType(img.tipo()));
    }

    @PostMapping("/sincronizar-rrhh")
    public ApiResponse<AdminDatosDto> sincronizar(@AuthenticationPrincipal UsuarioPrincipal principal) {
        AdminDatosDto d = service.sincronizar(principal);
        SyncResultadoDto r = d.ultimoResultado();
        return ApiResponse.ok(d, "Sincronizacion lista: " + r.recibidos() + " personas recibidas, " + r.creados()
                + " nuevas, " + r.actualizados() + " con cambios, " + r.desactivados() + " ceses; "
                + r.cecosCreados() + " CECOs nuevos.");
    }
}
