import { http } from "./http";
import type { EstadoSerie, Serie, SerieDetalle } from "./types";

/** DEC-L125: números de serie. */
export function buscarSeries(q: string, estado: EstadoSerie | "") {
  const params = new URLSearchParams();
  if (q.trim()) params.set("q", q.trim());
  if (estado) params.set("estado", estado);
  const qs = params.toString();
  return http.get<Serie[]>(`/api/series${qs ? `?${qs}` : ""}`);
}

export function detalleSerie(serialId: string) {
  return http.get<SerieDetalle>(`/api/series/${serialId}`);
}

export function darDeBajaSerie(serialId: string, motivo: string, desde?: string, hasta?: string) {
  return http.post<SerieDetalle>(`/api/series/${serialId}/baja`, { motivo, desde, hasta });
}
