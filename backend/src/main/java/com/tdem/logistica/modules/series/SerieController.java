package com.tdem.logistica.modules.series;

import com.tdem.logistica.common.ApiResponse;
import com.tdem.logistica.modules.series.dto.BajaSerieRequest;
import com.tdem.logistica.modules.series.dto.SerieDetalleDto;
import com.tdem.logistica.modules.series.dto.SerieDto;
import com.tdem.logistica.security.UsuarioPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Numeros de serie (DEC-L125): buscar, ver su historial y dar de baja. */
@RestController
@RequestMapping("/api/series")
public class SerieController {

    private final ConsultaSeriesService consultas;
    private final SerieService service;

    public SerieController(ConsultaSeriesService consultas, SerieService service) {
        this.consultas = consultas;
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<SerieDto>> buscar(@RequestParam(required = false) String q,
                                              @RequestParam(required = false) String estado,
                                              @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(consultas.buscar(q, estado, principal));
    }

    @GetMapping("/{serialId}")
    public ApiResponse<SerieDetalleDto> detalle(@PathVariable UUID serialId,
                                                @AuthenticationPrincipal UsuarioPrincipal principal) {
        return ApiResponse.ok(consultas.detalle(serialId, principal));
    }

    @PostMapping("/{serialId}/baja")
    public ApiResponse<SerieDetalleDto> baja(@PathVariable UUID serialId, @Valid @RequestBody BajaSerieRequest request,
                                             @AuthenticationPrincipal UsuarioPrincipal principal) {
        service.darDeBaja(serialId, request, principal);
        return ApiResponse.ok(consultas.detalle(serialId, principal), "Serie dada de baja.");
    }
}
