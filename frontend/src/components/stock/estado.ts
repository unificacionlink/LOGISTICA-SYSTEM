import type { SaldoStock } from "../../api/types";

export type Estado = "SIN_STOCK" | "AGOTADO" | "BAJO_MINIMO" | "SOBRE_MAXIMO" | "OK";

/**
 * SIN_STOCK: no hay nada y no tiene mínimo. AGOTADO: tiene mínimo y no queda
 * nada disponible. BAJO_MINIMO: lo disponible no llega al mínimo (reponer).
 * SOBRE_MAXIMO: el físico pasa el máximo (no comprar más, DEC-L124).
 */
export function estadoStock(s: SaldoStock): Estado {
  if (s.minimo != null && s.minimo > 0) {
    if (s.disponible <= 0) return "AGOTADO";
    if (s.disponible < s.minimo) return "BAJO_MINIMO";
  }
  if (s.maximo != null && s.maximo > 0 && s.fisico > s.maximo) return "SOBRE_MAXIMO";
  return s.fisico <= 0 && s.reservado <= 0 ? "SIN_STOCK" : "OK";
}
