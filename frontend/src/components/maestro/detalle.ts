import type { ModoSerie, TipoCosto } from "../../api/types";

// Etiquetas del detalle del catálogo (DEC-L124).

export const ETIQUETA_TIPO_COSTO: Record<TipoCosto, string> = {
  GASTO: "Gasto",
  ACTIVO_MENOR: "Activo menor",
  ACTIVO: "Activo",
};

export const ETIQUETA_SERIE: Record<ModoSerie, string> = {
  NINGUNA: "Sin serie",
  UNIDAD: "N° de serie por unidad",
  RANGO: "Rango de talonario (del – al)",
};
