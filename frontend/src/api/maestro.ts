import { enCache, luegoInvalidar, MINUTO } from "./cache";
import { http } from "./http";
import type {
  BaseMargen,
  Clasificacion,
  EstadoCodigo,
  FichaProducto,
  MargenesVenta,
  MargenProducto,
  ModoSerie,
  PrecioVenta,
  PreciosVenta,
  ProductoCreado,
  ProductoInactivo,
  SolicitudProducto,
  TipoAtributo,
  TipoCosto,
} from "./types";

// Maestro de productos y solicitudes de alta (DEC-L025, RF-004).

/** Tipos, familias y unidades: en la pestana 10 min; se invalida al aprobar una solicitud de producto. */
export function obtenerClasificacion() {
  return enCache("clasificacion", 10 * MINUTO, () => http.get<Clasificacion>("/api/maestro/clasificacion"));
}

export interface CrearProductoInput {
  familyId: string;
  nombre: string;
  uomId: string;
  variantes?: { tipo: TipoAtributo; valor: string }[];
}

export function crearProducto(input: CrearProductoInput) {
  return luegoInvalidar(http.post<ProductoCreado>("/api/maestro/productos", input), "catalogo");
}

/** Cambios a un producto: lo que no se envía no cambia; marca o modelo vacíos se borran (DEC-L124). */
export interface CambiosProducto {
  nombre?: string;
  uomId?: string;
  activo?: boolean;
  marca?: string;
  modelo?: string;
  tipoCosto?: TipoCosto;
  critico?: boolean;
  estado?: EstadoCodigo;
  modoSerie?: ModoSerie;
  motivo?: string;
}

export function editarProducto(productId: string, cambios: CambiosProducto) {
  return luegoInvalidar(http.patch<ProductoCreado>(`/api/maestro/productos/${productId}`, cambios), "catalogo");
}

export function obtenerFichaProducto(productId: string) {
  return http.get<FichaProducto>(`/api/maestro/productos/${productId}`);
}

export function listarProductosInactivos() {
  return http.get<ProductoInactivo[]>("/api/maestro/productos/inactivos");
}

export function agregarVariante(productId: string, tipo: TipoAtributo, valor: string) {
  return luegoInvalidar(
    http.post<ProductoCreado>(`/api/maestro/productos/${productId}/variantes`, { tipo, valor }),
    "catalogo",
  );
}

export function listarSolicitudesProducto() {
  return http.get<SolicitudProducto[]>("/api/maestro/solicitudes");
}

export interface CrearSolicitudInput {
  familyId: string;
  nombre: string;
  uomId: string;
  atributoTipo?: TipoAtributo;
  atributoValor?: string;
  descripcionTecnica?: string;
  justificacion: string;
}

export function crearSolicitudProducto(input: CrearSolicitudInput) {
  return http.post<SolicitudProducto>("/api/maestro/solicitudes", input);
}

/** DEC-L107: atributoValor vacío = sin atributo; el SKU entra al REQ desde el que se pidió. */
export function aprobarSolicitudProducto(
  id: string,
  familyId: string,
  nombre: string,
  uomId: string,
  atributoTipo: string | null,
  atributoValor: string,
) {
  return luegoInvalidar(
    http.post<SolicitudProducto>(`/api/maestro/solicitudes/${id}/aprobar`, {
      familyId,
      nombre,
      uomId,
      atributoTipo,
      atributoValor: atributoValor.trim(),
    }),
    "catalogo",
    "clasificacion",
  );
}

export function rechazarSolicitudProducto(id: string, motivo: string) {
  return http.post<SolicitudProducto>(`/api/maestro/solicitudes/${id}/rechazar`, { motivo });
}

// Precio de venta por empresa y plazo de atención por SKU (DEC-L035).

export function listarPrecios(companyId?: string) {
  return http.get<PreciosVenta>(`/api/maestro/precios${companyId ? `?companyId=${companyId}` : ""}`);
}

export function registrarPrecio(productId: string, companyId: string, precio: number) {
  return http.put<PrecioVenta>(`/api/maestro/productos/${productId}/precio`, { companyId, precio });
}

// Margen de TDEM por SKU (DEC-L128): el precio a GOYDEL y METRIN sale del último costo de compra.

export function listarMargenes() {
  return http.get<MargenesVenta>("/api/maestro/margenes");
}

export function fijarMargen(productId: string, porcentaje: number, base: BaseMargen) {
  return http.put<MargenProducto>(`/api/maestro/productos/${productId}/margen`, { porcentaje, base });
}

export function quitarMargen(productId: string) {
  return http.delete<MargenProducto>(`/api/maestro/productos/${productId}/margen`);
}

export function configurarPlazo(productId: string, dias: number | null) {
  return luegoInvalidar(http.put<number | null>(`/api/maestro/productos/${productId}/plazo`, { dias }), "catalogo");
}
