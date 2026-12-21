import { verificacionesDeNota } from "../../api/almacen";
import { pdfVerificacionDeNota } from "../../api/documentos";
import { useDatos } from "../../api/useDatos";
import BotonVer from "../documentos/BotonVer";

/**
 * F-LOG-08 de las OC que compraron lo que despacha esta nota (DEC-L102): se
 * relacionan solos por las líneas del requerimiento que atiende cada OC.
 */
export default function VerificacionesNota({ noteId }: { noteId: string }) {
  const lista = useDatos(`ni-verif:${noteId}`, () => verificacionesDeNota(noteId), { conservar: true });
  return (
    <>
      {(lista.datos ?? []).map((v) => (
        <BotonVer
          key={v.orderId}
          etiqueta={`F-LOG-08 ${v.orderCode}`}
          documento={pdfVerificacionDeNota(noteId, v.orderId, v.orderCode)}
        />
      ))}
    </>
  );
}
