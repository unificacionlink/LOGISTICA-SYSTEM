import { useRef, useState } from "react";
import { Search, X } from "lucide-react";
import type { SerieDisponible, SerieElegida } from "../../api/types";
import Flotante from "../ui/Flotante";
import { inputClass } from "../ui/Field";
import { unidadesElegidas } from "./series";

/**
 * DEC-L125: elegir que series salen en una linea de la Nota de Inventario. Lo que no lleve
 * serie sale del stock anterior (sinSerie); en formateria se elige el rango y el tramo del–al.
 */
export default function SelectorSeries({
  modo,
  qty,
  disponibles,
  sinSerie,
  elegidas,
  onChange,
  titulo,
}: {
  modo: "UNIDAD" | "RANGO";
  qty: number;
  disponibles: SerieDisponible[];
  sinSerie: number;
  elegidas: SerieElegida[];
  onChange: (v: SerieElegida[]) => void;
  titulo?: string;
}) {
  const caja = useRef<HTMLDivElement>(null);
  const [busqueda, setBusqueda] = useState("");
  const [abierto, setAbierto] = useState(false);
  const conSerie = unidadesElegidas(elegidas, disponibles);
  const resto = qty - conSerie;
  const faltan = Math.max(0, resto - sinSerie);
  const tomadas = new Set(elegidas.map((e) => e.serialId));
  const texto = busqueda.trim().toUpperCase();
  const resultados = disponibles
    .filter((d) => !tomadas.has(d.serialId) && (!texto || d.numero.toUpperCase().includes(texto)))
    .slice(0, 50);
  const rango = modo === "RANGO";

  function agregar(d: SerieDisponible) {
    // En un rango se propone el tramo justo para lo que falta.
    const falta = Math.max(1, resto);
    const hasta = d.desde != null ? String(Math.min(Number(d.hasta), Number(d.desde) + falta - 1)) : null;
    onChange([...elegidas, { serialId: d.serialId, desde: d.desde, hasta }]);
    setBusqueda("");
    setAbierto(false);
  }

  function cambiarTramo(serialId: string, cambio: Partial<SerieElegida>) {
    onChange(elegidas.map((e) => (e.serialId === serialId ? { ...e, ...cambio } : e)));
  }

  return (
    <div className="flex flex-col gap-2" data-tutorial="series-nota">
      <div className="flex flex-wrap items-center gap-2 text-xs">
        <span className="font-medium text-slate-700">{titulo ?? (rango ? "Rangos que salen" : "Series que salen")}</span>
        <span className={`tabular-nums ${faltan > 0 || resto < 0 ? "text-amber-600" : "text-slate-500"}`}>
          {conSerie} con serie{resto > 0 ? ` + ${resto} sin serie` : ""}
          {faltan > 0 ? ` · elige ${faltan} más (sin serie hay ${sinSerie})` : ""}
          {resto < 0 ? ` · sobran ${-resto}` : ""}
        </span>
      </div>
      {elegidas.length > 0 && (
        <ul className="flex flex-wrap gap-1.5">
          {elegidas.map((e) => {
            const d = disponibles.find((x) => x.serialId === e.serialId);
            if (!d) return null;
            return (
              <li key={e.serialId} className="inline-flex items-center gap-1 rounded-md bg-slate-100 py-0.5 pl-2 pr-1 font-mono text-xs text-slate-700">
                {d.desde != null ? (
                  <>
                    <input
                      value={e.desde ?? ""}
                      onChange={(ev) => cambiarTramo(e.serialId, { desde: ev.target.value.replace(/\D/g, "") })}
                      aria-label={`Desde del rango ${d.numero}`}
                      className="w-16 rounded border border-slate-200 bg-white px-1 py-0.5 text-right"
                    />
                    <span>–</span>
                    <input
                      value={e.hasta ?? ""}
                      onChange={(ev) => cambiarTramo(e.serialId, { hasta: ev.target.value.replace(/\D/g, "") })}
                      aria-label={`Hasta del rango ${d.numero}`}
                      className="w-16 rounded border border-slate-200 bg-white px-1 py-0.5 text-right"
                    />
                    <span className="text-slate-400" title={`Rango en almacén ${d.numero}`}>de {d.numero}</span>
                  </>
                ) : (
                  <span title={d.marca ?? undefined}>{d.numero}</span>
                )}
                <button
                  type="button"
                  aria-label={`Quitar ${d.numero}`}
                  onClick={() => onChange(elegidas.filter((x) => x.serialId !== e.serialId))}
                  className="rounded p-0.5 text-slate-400 hover:bg-slate-200 hover:text-slate-700"
                >
                  <X className="size-3" />
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {disponibles.length > elegidas.length && (
        <div ref={caja} className="relative max-w-xs">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
          <input
            value={busqueda}
            onChange={(e) => setBusqueda(e.target.value)}
            onFocus={() => setAbierto(true)}
            onBlur={() => setTimeout(() => setAbierto(false), 150)}
            onKeyDown={(e) => {
              if (e.key === "Escape") setAbierto(false);
            }}
            placeholder={rango ? "Elegir rango" : "Buscar serie"}
            aria-label={rango ? "Elegir rango" : "Buscar serie"}
            className={`${inputClass} w-full py-1.5 pl-9 text-sm`}
          />
          {abierto && (
            <Flotante ancla={caja} anchoAncla altoMaximo={288} className="rounded-md border border-slate-200 bg-white py-1 shadow-flotante">
              <ul>
                {resultados.length === 0 ? (
                  <li className="px-3 py-2 text-xs text-slate-500">Sin resultados</li>
                ) : (
                  resultados.map((d) => (
                    <li key={d.serialId}>
                      <button
                        type="button"
                        onMouseDown={(e) => e.preventDefault()}
                        onClick={() => agregar(d)}
                        className="flex w-full items-center justify-between gap-2 px-3 py-1.5 text-left text-sm text-slate-700 hover:bg-slate-50"
                      >
                        <span className="truncate font-mono">{d.numero}</span>
                        {d.marca && <span className="shrink-0 text-xs text-slate-400">{d.marca}</span>}
                      </button>
                    </li>
                  ))
                )}
              </ul>
            </Flotante>
          )}
        </div>
      )}
    </div>
  );
}
