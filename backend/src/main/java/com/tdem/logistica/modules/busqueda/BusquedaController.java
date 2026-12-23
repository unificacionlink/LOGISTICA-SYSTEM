package com.tdem.logistica.modules.busqueda;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.modules.busqueda.dto.ResultadoBusquedaDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Busqueda rapida de datos segun el rol (DEC-L131). */
@RestController
@RequestMapping("/api/busqueda")
public class BusquedaController {

    private final BusquedaService service;

    public BusquedaController(BusquedaService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ResultadoBusquedaDto>> buscar(@RequestParam(name = "q", defaultValue = "") String q,
                                                          @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(service.buscar(q, principal));
    }
}
