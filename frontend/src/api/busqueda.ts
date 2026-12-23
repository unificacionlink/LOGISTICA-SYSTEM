import { http } from "./http";

/** DEC-L131: datos que la busqueda rapida encuentra, solo lo que el rol puede abrir. */
export type TipoResultado = "REQUERIMIENTO" | "PRESUPUESTO" | "ORDEN" | "NOTA" | "PROVEEDOR" | "PRODUCTO";

export interface ResultadoBusqueda {
  tipo: TipoResultado;
  id: string;
  titulo: string;
  detalle: string | null;
  /** Estado tal cual la BD; null si no aplica. */
  estado: string | null;
}

export function buscarDatos(q: string) {
  return http.get<ResultadoBusqueda[]>(`/api/busqueda?q=${encodeURIComponent(q)}`);
}
