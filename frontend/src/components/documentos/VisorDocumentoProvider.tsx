import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { Download } from "lucide-react";
import type { Documento } from "../../api/documentos";
import { guardarArchivo, http, type ApiResponse } from "../../api/http";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import PanelLateral from "../ui/PanelLateral";
import { Skeleton } from "../ui/Skeleton";
import { modoVisor, sePuedeVer, VisorDocumentoContext, type VerDocumento } from "./visor";

interface Abierto {
  documento: Documento;
  archivo: Blob | null;
  url: string | null;
  error: string | null;
}

const LISTO: ApiResponse<null> = { ok: true, result: null, message: "Documento listo.", code: null, error: null };

/** Un solo visor para toda la app (DEC-L126); ver `useVerDocumento`. */
export function VisorDocumentoProvider({ children }: { children: ReactNode }) {
  const [abierto, setAbierto] = useState<Abierto | null>(null);
  // Si se cierra o se abre otro mientras llega el archivo, la respuesta vieja se descarta.
  const turno = useRef(0);

  const url = abierto?.url;
  useEffect(() => {
    if (!url) return;
    return () => URL.revokeObjectURL(url);
  }, [url]);

  const cerrar = useCallback(() => {
    turno.current++;
    setAbierto(null);
  }, []);

  const ver = useCallback<VerDocumento>(async (documento) => {
    const modo = modoVisor();
    if (modo === "descarga") return http.descargar(documento.ruta, documento.nombre, documento.cuerpo);
    if (modo === "pestana") return enPestana(documento);

    const mio = ++turno.current;
    setAbierto({ documento, archivo: null, url: null, error: null });
    const res = await http.obtenerArchivo(documento.ruta, documento.cuerpo);
    if (mio !== turno.current) return LISTO;
    if (!res.ok || !res.result) {
      // El error se ve dentro del panel; no se repite junto al botón.
      setAbierto({ documento, archivo: null, url: null, error: res.message });
      return LISTO;
    }
    if (!sePuedeVer(res.result.type)) {
      guardarArchivo(res.result, documento.nombre);
      setAbierto(null);
      return LISTO;
    }
    setAbierto({ documento, archivo: res.result, url: URL.createObjectURL(res.result), error: null });
    return LISTO;
  }, []);

  return (
    <VisorDocumentoContext.Provider value={ver}>
      {children}
      {abierto && <PanelVisor abierto={abierto} onCerrar={cerrar} />}
    </VisorDocumentoContext.Provider>
  );
}

/** La pestaña se abre en el mismo clic (si no, el navegador la bloquea) y luego recibe el archivo. */
async function enPestana(documento: Documento): Promise<ApiResponse<null>> {
  const pestana = window.open("", "_blank");
  if (!pestana) return http.descargar(documento.ruta, documento.nombre, documento.cuerpo);
  pestana.document.title = documento.nombre;
  const res = await http.obtenerArchivo(documento.ruta, documento.cuerpo);
  if (!res.ok || !res.result) {
    pestana.close();
    return { ...res, result: null };
  }
  if (!sePuedeVer(res.result.type)) {
    pestana.close();
    guardarArchivo(res.result, documento.nombre);
    return LISTO;
  }
  const url = URL.createObjectURL(res.result);
  pestana.location.href = url;
  // La pestaña ya lo cargó; se libera después para no retener el archivo en memoria.
  window.setTimeout(() => URL.revokeObjectURL(url), 5 * 60_000);
  return LISTO;
}

function PanelVisor({ abierto, onCerrar }: { abierto: Abierto; onCerrar: () => void }) {
  const { documento, archivo, url, error } = abierto;
  const esImagen = archivo?.type.startsWith("image/") ?? false;

  return (
    <PanelLateral
      titulo={documento.nombre}
      ancho="max-w-5xl"
      onCerrar={onCerrar}
      pie={
        <Button
          variant="secondary"
          disabled={!archivo}
          icon={<Download className="size-4" />}
          onClick={() => archivo && guardarArchivo(archivo, documento.nombre)}
        >
          Descargar
        </Button>
      }
    >
      <div className="h-full bg-slate-100" data-esqueleto-ignorar>
        {error ? (
          <div className="p-5">
            <Alert tone="danger">{error}</Alert>
          </div>
        ) : !url ? (
          <HojaCargando />
        ) : esImagen ? (
          <div className="flex h-full items-center justify-center p-4">
            <img src={url} alt={documento.nombre} className="max-h-full max-w-full object-contain shadow-superficie" />
          </div>
        ) : (
          // Ajustado al ancho: con "página completa" el visor de Edge deja la hoja pegada a la izquierda.
          <iframe src={`${url}#view=FitH`} title={documento.nombre} className="block h-full w-full border-0" />
        )}
      </div>
    </PanelLateral>
  );
}

/** Esqueleto con forma de hoja mientras llega el PDF. */
function HojaCargando() {
  return (
    <div className="flex h-full justify-center p-6">
      <div className="flex aspect-[210/297] h-full max-h-[56rem] flex-col gap-3 bg-white p-8 shadow-superficie">
        <div className="flex items-center justify-between">
          <Skeleton className="h-10 w-28" />
          <Skeleton className="h-6 w-36" />
        </div>
        <Skeleton className="mt-4 h-4 w-1/2" />
        <Skeleton className="h-4 w-2/3" />
        <Skeleton className="h-4 w-1/3" />
        <Skeleton className="mt-6 h-32 w-full" />
        <Skeleton className="h-4 w-3/4" />
        <Skeleton className="h-4 w-1/2" />
      </div>
    </div>
  );
}
