import { useState } from "react";
import { Eye } from "lucide-react";
import type { Documento } from "../../api/documentos";
import Button from "../ui/Button";
import { useVerDocumento } from "./visor";

/** Abre un documento en el visor (DEC-L126); descargar queda dentro del visor. */
export default function BotonVer({ documento, etiqueta = "Ver PDF" }: { documento: Documento; etiqueta?: string }) {
  const ver = useVerDocumento();
  const [cargando, setCargando] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function onClick() {
    setError(null);
    setCargando(true);
    try {
      const res = await ver(documento);
      if (!res.ok) setError(res.message);
    } finally {
      setCargando(false);
    }
  }

  return (
    <span className="inline-flex items-center gap-2">
      {error && <span className="text-xs text-rose-700">{error}</span>}
      <Button size="sm" variant="secondary" loading={cargando} onClick={onClick} icon={<Eye className="size-4" />}>
        {etiqueta}
      </Button>
    </span>
  );
}
