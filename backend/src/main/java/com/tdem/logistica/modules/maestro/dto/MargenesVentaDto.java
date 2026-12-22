package com.tdem.logistica.modules.maestro.dto;

import com.tdem.logistica.modules.stock.dto.EmpresaDto;

import java.util.List;

/**
 * Margenes de TDEM por SKU (DEC-L128): las empresas a las que vende (GOYDEL,
 * METRIN) y cada producto activo con su costo, margen y precios vigentes.
 */
public record MargenesVentaDto(List<EmpresaDto> empresas, boolean puedeEditar, List<MargenProductoDto> productos) {
}
