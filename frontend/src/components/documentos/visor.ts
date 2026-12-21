import { createContext, useContext } from "react";
import type { Documento } from "../../api/documentos";
import type { ApiResponse } from "../../api/http";

/**
 * Ver un documento (PDF o imagen) sin descargarlo (DEC-L126). Se pide a la
 * misma ruta y con los mismos permisos que la descarga.
 *
 *   const ver = useVerDocumento();
 *   const res = await ver(pdfOrden(id, codigo));
 *   if (!res.ok) setError(res.message);
 *
 * Llamarlo directo en el clic (sin un await antes): en el celular abre una
 * pestaña nueva y el navegador solo lo permite dentro del gesto del usuario.
 */
export type VerDocumento = (documento: Documento) => Promise<ApiResponse<null>>;

export const VisorDocumentoContext = createContext<VerDocumento | null>(null);

export function useVerDocumento(): VerDocumento {
  const ctx = useContext(VisorDocumentoContext);
  if (!ctx) throw new Error("useVerDocumento debe usarse dentro de VisorDocumentoProvider");
  return ctx;
}

/**
 * Dónde se ve: en un panel (computadora), en una pestaña nueva (celular o
 * tableta con visor de PDF, como Safari) o se descarga si el navegador no sabe
 * mostrar PDFs (Chrome de Android: la pestaña quedaría en blanco y lo bajaría igual).
 */
export function modoVisor(): "panel" | "pestana" | "descarga" {
  if (navigator.pdfViewerEnabled === false) return "descarga";
  return window.matchMedia("(pointer: coarse)").matches ? "pestana" : "panel";
}

/** Lo que el visor sabe mostrar; lo demás (Excel, ZIP) se descarga. */
export function sePuedeVer(tipo: string): boolean {
  return tipo === "application/pdf" || tipo.startsWith("image/");
}
