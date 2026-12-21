import type { ModoSerie, SerieDisponible, SerieElegida, SerieInput } from "../../api/types";

/** DEC-L125: si el producto lleva número de serie. */
export function llevaSerie(modo: ModoSerie | null | undefined): modo is "UNIDAD" | "RANGO" {
  return modo === "UNIDAD" || modo === "RANGO";
}

/**
 * Series escritas o pegadas: por unidad, una por línea (también separadas por coma o tab);
 * en rango, "0001-1000" o "0001 al 1000" por línea (un número solo es un folio).
 */
export function seriesDeTexto(modo: ModoSerie, texto: string): SerieInput[] {
  if (modo === "RANGO") {
    return texto
      .split(/[\n,;]+/)
      .map((l) => l.trim())
      .filter(Boolean)
      .map((l) => {
        const m = l.match(/^(\d+)\s*(?:-|–|al|a)\s*(\d+)$/i);
        return m ? { numero: m[1], hasta: m[2] } : { numero: l, hasta: null };
      });
  }
  return texto
    .split(/[\n,;\t]+/)
    .map((l) => l.trim())
    .filter(Boolean)
    .map((numero) => ({ numero, hasta: null }));
}

/** Unidades que cubren las series escritas: una por serie, los folios en un rango (NaN si un folio no es número). */
export function unidadesDeSeries(modo: ModoSerie, series: SerieInput[]): number {
  if (modo !== "RANGO") return series.length;
  return series.reduce((total, s) => {
    const desde = Number(s.numero);
    const hasta = s.hasta == null ? desde : Number(s.hasta);
    if (!/^\d+$/.test(s.numero) || (s.hasta != null && !/^\d+$/.test(s.hasta)) || hasta < desde) return NaN;
    return total + (hasta - desde + 1);
  }, 0);
}

export const ETIQUETA_ESTADO_SERIE: Record<string, string> = {
  EN_ALMACEN: "En almacén",
  ENTREGADA: "Entregada",
  EN_CUARENTENA: "En cuarentena",
  BAJA: "De baja",
};

export const ETIQUETA_MOVIMIENTO_SERIE: Record<string, string> = {
  ENTRADA: "Ingreso al almacén",
  ENTREGA_DIRECTA: "Entrega directa al CECO",
  SALIDA: "Despacho",
  ANULACION: "Anulación de la nota",
  DEVOLUCION: "Devuelta a cuarentena",
  BAJA: "Baja",
  DIVISION: "Separada del rango",
};

/** Unidades de las series elegidas: una por serie, los folios del tramo en un rango. */
export function unidadesElegidas(elegidas: SerieElegida[], disponibles: SerieDisponible[]): number {
  return elegidas.reduce((total, e) => {
    const d = disponibles.find((x) => x.serialId === e.serialId);
    if (!d) return total;
    if (d.desde == null) return total + 1;
    const desde = Number(e.desde ?? d.desde);
    const hasta = Number(e.hasta ?? d.hasta);
    return total + (Number.isFinite(desde) && Number.isFinite(hasta) && hasta >= desde ? hasta - desde + 1 : 0);
  }, 0);
}
