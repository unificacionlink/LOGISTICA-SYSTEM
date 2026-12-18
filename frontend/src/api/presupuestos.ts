import { http } from "./http";
import type {
  Cumplimiento,
  EstadoPresupuesto,
  PeriodoPresupuestal,
  PeriodosPresupuestales,
  PresupuestoDetalle,
  PresupuestoResumen,
  ProductoPresupuesto,
} from "./types";

// Presupuestos semestrales por CECO (Lote 14, DEC-L036).

export function listarPeriodos() {
  return http.get<PeriodosPresupuestales>("/api/presupuestos/periodos");
}

export function crearPeriodo(cecoId: string, anio: number, semestre: number) {
  return http.post<PeriodoPresupuestal>("/api/presupuestos/periodos", { cecoId, anio, semestre });
}

export function cerrarPeriodo(periodId: string, cerrado: boolean) {
  return http.put<PeriodoPresupuestal>(`/api/presupuestos/periodos/${periodId}/cierre`, { cerrado });
}

export function controlPeriodo(periodId: string, obligatorio: boolean) {
  return http.put<PeriodoPresupuestal>(`/api/presupuestos/periodos/${periodId}/control`, { obligatorio });
}

export function listarPresupuestos(filtros: { anio?: number; semestre?: number; estado?: EstadoPresupuesto }) {
  const q = new URLSearchParams();
  if (filtros.anio) q.set("anio", String(filtros.anio));
  if (filtros.semestre) q.set("semestre", String(filtros.semestre));
  if (filtros.estado) q.set("estado", filtros.estado);
  const qs = q.toString();
  return http.get<PresupuestoResumen[]>(`/api/presupuestos${qs ? `?${qs}` : ""}`);
}

export function crearPresupuesto(periodId: string, observaciones: string) {
  return http.post<PresupuestoDetalle>("/api/presupuestos", { periodId, observaciones });
}

export function obtenerPresupuesto(id: string) {
  return http.get<PresupuestoDetalle>(`/api/presupuestos/${id}`);
}

export function catalogoPresupuesto(id: string) {
  return http.get<ProductoPresupuesto[]>(`/api/presupuestos/${id}/catalogo`);
}

export function obtenerCumplimiento(id: string) {
  return http.get<Cumplimiento>(`/api/presupuestos/${id}/cumplimiento`);
}

export function descargarCumplimientoExcel(id: string, codigo: string) {
  return http.descargar(`/api/presupuestos/${id}/cumplimiento/excel`, `Cumplimiento_${codigo}.xlsx`);
}

export function descargarPresupuestoExcel(id: string, codigo: string) {
  return http.descargar(`/api/presupuestos/${id}/excel`, `Presupuesto_${codigo}.xlsx`);
}

export function guardarLineas(id: string, lineas: { productId: string; meses: number[]; stockInicial: number }[]) {
  return http.put<PresupuestoDetalle>(`/api/presupuestos/${id}/lineas`, { lineas });
}

export function emitirPresupuesto(id: string) {
  return http.post<PresupuestoDetalle>(`/api/presupuestos/${id}/emitir`, {});
}

export function decidirPresupuesto(id: string, decision: "APROBADO" | "OBSERVADO", motivo?: string) {
  return http.post<PresupuestoDetalle>(`/api/presupuestos/${id}/decidir`, { decision, motivo });
}

/** DEC-L122: el decisor observa un presupuesto aprobado y lo devuelve al solicitante. */
export function modificarPresupuesto(id: string, motivo: string) {
  return http.post<PresupuestoDetalle>(`/api/presupuestos/${id}/modificar`, { motivo });
}

export function anularPresupuesto(id: string, motivo: string) {
  return http.post<PresupuestoDetalle>(`/api/presupuestos/${id}/anular`, { motivo });
}

/** DEC-L123: vuelve a mandar la versión vigente a la hoja de Google de PyC. */
export function reenviarHojaPyc(id: string) {
  return http.post<null>(`/api/presupuestos/${id}/hoja-pyc`, {});
}
