import type { Notificacion } from "../api/notificaciones";

/**
 * A donde lleva un aviso de la campana: la misma regla para la campana y para
 * el aviso en vivo (Toast). null = el aviso es solo informativo.
 */
export function destinoNotificacion(n: Pick<Notificacion, "tipo" | "requestId">): string | null {
  // DEC-L107: Logistica decide la solicitud de alta en el catalogo, no en el REQ.
  if (n.tipo === "PRODUCTO_SOLICITADO") return "/catalogo?tab=solicitudes";
  // DEC-L119: la OC que espera a PyC o a Gerencia se decide en Aprobaciones.
  if (n.tipo === "OC_POR_APROBAR") return "/aprobaciones";
  return n.requestId ? `/requerimientos?req=${n.requestId}` : null;
}
