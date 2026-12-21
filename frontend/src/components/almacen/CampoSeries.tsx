import { inputClass } from "../ui/Field";
import type { ModoSerie } from "../../api/types";
import { seriesDeTexto, unidadesDeSeries } from "./series";

/**
 * DEC-L125: series de lo que se recibe, una por línea (o del–al en formatería), con la marca
 * opcional y un contador contra la cantidad.
 */
export default function CampoSeries({
  modo,
  cantidad,
  texto,
  marca,
  onTexto,
  onMarca,
}: {
  modo: "UNIDAD" | "RANGO";
  cantidad: number;
  texto: string;
  marca: string;
  onTexto: (v: string) => void;
  onMarca: (v: string) => void;
}) {
  const unidades = unidadesDeSeries(modo as ModoSerie, seriesDeTexto(modo, texto));
  const completo = unidades === cantidad;
  const rango = modo === "RANGO";
  return (
    <div className="grid w-full gap-3 sm:grid-cols-[1fr_12rem]" data-tutorial="series-recepcion">
      <div className="flex flex-col gap-1.5">
        <div className="flex items-center justify-between gap-2">
          <label className="text-[0.8125rem] font-medium text-slate-700">
            {rango ? "Rangos del talonario" : "Números de serie"} <span className="text-rose-600" aria-hidden="true">*</span>
          </label>
          <span className={`text-xs font-medium tabular-nums ${completo ? "text-emerald-600" : "text-amber-600"}`}>
            {Number.isNaN(unidades) ? "Revisa los folios" : `${unidades} de ${cantidad}`}
          </span>
        </div>
        <textarea
          value={texto}
          onChange={(e) => onTexto(e.target.value)}
          rows={Math.min(6, Math.max(2, cantidad > 6 ? 4 : cantidad))}
          placeholder={rango ? "0001-1000" : "Una serie por línea"}
          className={`${inputClass} w-full font-mono`}
          spellCheck={false}
        />
      </div>
      <div className="flex flex-col gap-1.5">
        <label className="text-[0.8125rem] font-medium text-slate-700">Marca</label>
        <input value={marca} onChange={(e) => onMarca(e.target.value)} maxLength={80} className={`${inputClass} w-full`} />
      </div>
    </div>
  );
}
