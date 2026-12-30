package com.tdem.logistica.modules.auth;

import com.tdem.logistica.modules.registro.RegistroPlataforma;
import jakarta.servlet.http.HttpServletRequest;
import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.common.ApiException;
import com.tdem.logistica.config.LimiteSolicitudes;
import com.tdem.logistica.security.IntentosIngreso;
import com.tdem.logistica.security.JwtAuthFilter;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final IntentosIngreso intentos;
    private final boolean cookieSecure;

    public AuthController(AuthService authService, IntentosIngreso intentos,
                          @Value("${app.cookie-secure}") boolean cookieSecure) {
        this.authService = authService;
        this.intentos = intentos;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<UsuarioDto>> login(@Valid @RequestBody LoginRequest request,
                                                         HttpServletRequest http) {
        // DEC-L060: el ingreso (correcto o no) queda en el registro con el correo intentado, nunca la clave.
        http.setAttribute(RegistroPlataforma.ATR_DETALLE, request.correo() == null ? null : request.correo().trim().toLowerCase());
        AuthService.LoginResult resultado = ingresar(request, LimiteSolicitudes.ip(http));
        http.setAttribute(RegistroPlataforma.ATR_USUARIO, resultado.usuario().id());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieDe(resultado))
                .body(ApiResponse.ok(resultado.usuario(), "Sesion iniciada correctamente."));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(@AuthenticationPrincipal UsuarioPrincipal principal) {
        // DEC-L090: el token que se cierra no vuelve a servir, aunque alguien lo haya copiado.
        if (principal != null) {
            authService.cerrarSesion(principal.userId());
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .body(ApiResponse.ok(null, "Sesion cerrada."));
    }

    /** Con bloqueo temporal tras varios fallos (DEC-L140). */
    private AuthService.LoginResult ingresar(LoginRequest request, String ip) {
        intentos.registrar(request.correo(), ip);
        try {
            AuthService.LoginResult resultado =
                    authService.login(request.correo(), request.password(), request.debeRecordar());
            intentos.acierto(request.correo(), ip);
            return resultado;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            intentos.anular(request.correo(), ip);
            throw e;
        }
    }

    /** Sin "Recordar sesion" la cookie no lleva plazo: se borra al cerrar el navegador (DEC-L139). */
    private String cookieDe(AuthService.LoginResult r) {
        return cookie(r.token(), r.recordar() ? r.vigencia() : Duration.ofSeconds(-1));
    }

    private String cookie(String valor, Duration maxAge) {
        return ResponseCookie.from(JwtAuthFilter.COOKIE_NAME, valor)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build()
                .toString();
    }

    @PostMapping("/cambiar-password")
    public ResponseEntity<ApiResponse<UsuarioDto>> cambiarPassword(
            @Valid @RequestBody CambiarPasswordRequest request,
            @AuthenticationPrincipal UsuarioPrincipal principal,
            @CookieValue(name = JwtAuthFilter.COOKIE_NAME, required = false) String token) {
        AuthService.LoginResult resultado =
                authService.cambiarPassword(principal.userId(), request.actual(), request.nueva(), token);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieDe(resultado))
                .body(ApiResponse.ok(resultado.usuario(), "Contrasena actualizada."));
    }

    /** El propio usuario termina o salta un recorrido guiado (DEC-L055). */
    @PutMapping("/tutoriales/{codigo}")
    public ApiResponse<UsuarioDto> marcarTutorial(@PathVariable String codigo,
                                                  @Valid @RequestBody TutorialRequest request,
                                                  @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(authService.marcarTutorial(principal.userId(), codigo, request.estado()));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UsuarioDto>> me(@AuthenticationPrincipal UsuarioPrincipal principal) {
        UsuarioDto dto = authService.me(principal.userId());
        return ResponseEntity.ok(ApiResponse.ok(dto));
    }
}
