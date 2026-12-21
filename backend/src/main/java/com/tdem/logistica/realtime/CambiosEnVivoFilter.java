package com.tdem.logistica.realtime;

import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DEC-L121: todo cambio que hace un usuario se ve al instante en la pantalla de los demas.
 * Cada POST/PUT/PATCH/DELETE exitoso bajo /api publica un aviso en el hilo de su modulo
 * ({@code /topic/cambios/<hilo>}) cuando la respuesta ya salio, es decir, con la transaccion
 * confirmada. El aviso no lleva datos: solo modulo, entidad y la pestana que actuo; cada
 * cliente vuelve a leer por REST, donde se autoriza como siempre.
 *
 * <p>Una ruta nueva no necesita nada: queda cubierta por estar bajo su modulo.
 */
@Component
public class CambiosEnVivoFilter extends OncePerRequestFilter {

    /** Hilos (uno por modulo de la API). Lo que no esta aqui no cambia nada de otros usuarios. */
    public static final Set<String> HILOS = Set.of("requerimientos", "aprobaciones", "presupuestos", "compras",
            "almacen", "stock", "series", "maestro", "proveedores", "caja-chica", "admin");

    /** Modulos de la ruta que publican en el hilo de otro (el proveedor cotiza por su enlace). */
    private static final Map<String, String> ALIAS = Map.of("publico", "compras");

    private static final Set<String> CAMBIAN = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final Pattern UUID_EN_RUTA =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern PESTANA = Pattern.compile("[A-Za-z0-9-]{1,40}");
    /** Identifica la pestana que actuo: esa ya se actualizo con su respuesta. */
    public static final String CABECERA_PESTANA = "X-Pestana";

    private final RealtimeNotifier realtime;

    public CambiosEnVivoFilter(RealtimeNotifier realtime) {
        this.realtime = realtime;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !CAMBIAN.contains(request.getMethod()) || hilo(request.getRequestURI()) == null;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        chain.doFilter(request, response);
        int estado = response.getStatus();
        if (estado < 200 || estado >= 300) {
            return;
        }
        try {
            String ruta = request.getRequestURI();
            realtime.cambio(hilo(ruta), new RealtimeNotifier.AvisoCambio(hilo(ruta), entidad(ruta), usuario(),
                    pestana(request.getHeader(CABECERA_PESTANA))));
        } catch (RuntimeException ignorado) {
            // Avisar nunca debe cambiar la respuesta: el cambio ya se guardo.
        }
    }

    /** Hilo de la ruta ({@code /api/<modulo>/...}), o null si no avisa. */
    static String hilo(String ruta) {
        // DEC-L127: la vista previa se revierte; no cambia nada que avisar.
        if (ruta == null || !ruta.startsWith("/api/") || ruta.endsWith("/vista-previa")) {
            return null;
        }
        String resto = ruta.substring(5);
        int fin = resto.indexOf('/');
        String modulo = fin < 0 ? resto : resto.substring(0, fin);
        modulo = ALIAS.getOrDefault(modulo, modulo);
        return HILOS.contains(modulo) ? modulo : null;
    }

    private static UUID entidad(String ruta) {
        Matcher m = UUID_EN_RUTA.matcher(ruta);
        return m.find() ? UUID.fromString(m.group()) : null;
    }

    private static UUID usuario() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UsuarioPrincipal p ? p.userId() : null;
    }

    private static String pestana(String valor) {
        return valor != null && PESTANA.matcher(valor).matches() ? valor : null;
    }
}
