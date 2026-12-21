import { Eye } from "lucide-react";
import { vistaPreviaOrdenDeCotizacion } from "../../api/documentos";
import type { PorEmitir } from "../../api/types";
import { useVerDocumento } from "../documentos/visor";
import Button from "../ui/Button";

/** DEC-L127: la OC que saldría de esta cotización, sin emitirla. */
export default function VistaPreviaOc({ p, onError }: { p: PorEmitir; onError: (mensaje: string) => void }) {
  const verDocumento = useVerDocumento();

  function ver() {
    void verDocumento(vistaPreviaOrdenDeCotizacion(p.quotationId, p.proveedorNombre)).then((res) => {
      if (!res.ok) onError(res.message);
    });
  }

  return (
    <Button size="sm" variant="ghost" icon={<Eye className="size-3.5" />} onClick={ver}>
      Vista previa
    </Button>
  );
}
