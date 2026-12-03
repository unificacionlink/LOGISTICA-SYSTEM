import { memo } from "react";
import { Link } from "react-router-dom";
import { Clock3 } from "lucide-react";
import type { FilaBandeja } from "../../api/types";
import { fmtDia } from "../formato";
import EstadoBadge from "../EstadoBadge";
import { EMPRESAS } from "../empresas";
import PrioridadBadge from "../PrioridadBadge";
import { PRIORIDAD_POR_DEFECTO } from "./prioridades";
import { accionPrincipal, etiquetaAccion, rutaAccion } from "./acciones";
import BarraAvance from "./BarraAvance";
import { diasParaVencer, textoVencimiento } from "./bandeja";

const MARCA = new Map(EMPRESAS.map((e) => [e.code, e]));

/** Mismo grid que el encabezado de columnas de la bandeja. */
export const GRID_FILA = "md:grid-cols-[minmax(0,1fr)_9.5rem_7.5rem_10.5rem]";

/** Dia de creacion en hora de Lima (createdAt trae hora: fmtDia es solo para fechas sin hora). */
function creado(iso: string): string {
  return new Date(iso).toLocaleDateString("es-PE", { day: "2-digit", month: "2-digit", year: "numeric" });
}

function TextoAvance({ f }: { f: FilaBandeja }) {
  const { entregado, enCamino, listo, enCompra } = f.avance;
  if (f.status === "BORRADOR" || f.status === "PENDIENTE_APROBACION" || f.status === "OBSERVADO") {
    return <span className="text-slate-400">Sin aprobar</span>;
  }
  if (f.status === "RECHAZADO") return <span className="text-slate-400">—</span>;
  if (entregado + enCamino + listo + enCompra === 0) return <span className="text-slate-400">Sin atender</span>;
  return (
    <span className="text-slate-500">
      {f.itemsEntregados}/{f.itemsCount} entregado{f.itemsCount === 1 ? "" : "s"}
    </span>
  );
}

/**
 * Fila de la bandeja (DEC-L048): el numero del requerimiento como titulo y
 * debajo empresa, CECO, solicitante y fecha de creacion; luego avance,
 * vencimiento, estado y la siguiente accion. Los productos se ven al hacer clic
 * (panel lateral); el boton de accion lleva a su pantalla.
 *
 * Memorizada: al escribir en el buscador o abrir el panel solo se redibujan
 * las filas que cambian (onAbrir debe ser estable).
 */
export default memo(function FilaRequerimiento({
  f,
  esGestor,
  conEmpresa,
  seleccionada,
  vista,
  onAbrir,
}: {
  f: FilaBandeja;
  esGestor: boolean;
  conEmpresa: boolean;
  seleccionada: boolean;
  vista: string;
  onAbrir: (id: string) => void;
}) {
  const empresa = MARCA.get(f.empresaCode);
  const venc = textoVencimiento(diasParaVencer(f));
  const accion = accionPrincipal(f.acciones, vista);
  const otras = f.acciones.filter((a) => a !== accion);

  return (
    <li
      className={`relative flex flex-col md:flex-row md:items-stretch ${seleccionada ? "bg-brand-50/50" : "bg-white"}`}
    >
      {conEmpresa && (
        <span aria-hidden="true" className={`absolute inset-y-0 left-0 w-[3px] ${empresa?.marca ?? "bg-slate-300"}`} />
      )}
      <button
        type="button"
        onClick={() => onAbrir(f.id)}
        aria-current={seleccionada || undefined}
        className={`grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2 py-3 pl-4 pr-3 text-left transition-colors hover:bg-slate-50 focus-visible:bg-slate-50 focus-visible:outline-none md:items-center ${GRID_FILA}`}
      >
        <div className="col-span-2 min-w-0 md:col-span-1">
          <p className="flex min-w-0 items-center gap-2">
            <span className="truncate font-mono text-[0.8125rem] font-semibold text-slate-900">{f.code}</span>
            {f.priority !== PRIORIDAD_POR_DEFECTO && <PrioridadBadge prioridad={f.priority} />}
          </p>
          <p className="mt-0.5 flex min-w-0 items-center gap-1.5 text-xs text-slate-500">
            {conEmpresa && (
              <span className="flex shrink-0 items-center gap-1 font-medium text-slate-600">
                <span className={`size-1.5 rounded-full ${empresa?.marca ?? "bg-slate-400"}`} aria-hidden="true" />
                {empresa?.label ?? f.empresaCode}
                <span className="text-slate-300">·</span>
              </span>
            )}
            <span className="truncate" title={`${f.cecoCode ?? ""} ${f.cecoNombre ?? ""}`}>
              {f.cecoCode && <span className="font-mono text-[0.6875rem]">{f.cecoCode} </span>}
              {f.cecoNombre ?? "—"}
              {esGestor && f.solicitante && <span className="text-slate-400"> · {f.solicitante}</span>}
            </span>
            {(f.submittedAt ?? f.createdAt) && (
              <span className="shrink-0 text-slate-400" title={f.submittedAt ? "Fecha de emisión" : "Creado"}>
                <span className="text-slate-300">·</span> {creado((f.submittedAt ?? f.createdAt) as string)}
              </span>
            )}
          </p>
        </div>
        <div className="col-span-2 flex flex-col gap-1 text-xs md:col-span-1">
          <BarraAvance avance={f.avance} />
          <TextoAvance f={f} />
        </div>
        <div className="flex items-center gap-2 text-[0.8125rem] md:flex-col md:items-start md:gap-0 md:leading-tight">
          {f.requiredDate ? (
            <span className="tabular-nums text-slate-700">{fmtDia(f.requiredDate)}</span>
          ) : (
            <span className="text-slate-400">Sin fecha</span>
          )}
          {venc && <span className={`text-[0.6875rem] font-medium ${venc.tono}`}>{venc.texto}</span>}
        </div>
        <div className="text-right">
          <EstadoBadge estado={f.status} />
        </div>
      </button>
      <div className="flex items-center px-4 pb-3 empty:hidden md:w-44 md:shrink-0 md:justify-center md:pb-0 md:pl-0 md:pr-4">
        {/* El "+N" cuelga a la derecha del boton para no descentrarlo. */}
        {(accion || otras.length > 0) && (
        <span className="relative inline-flex items-center">
        {accion &&
          (accion.espera ? (
            <Link
              to={rutaAccion(accion, f.id)}
              className="inline-flex items-center gap-1.5 text-xs text-slate-500 hover:text-slate-800"
            >
              <Clock3 className="size-3.5" />
              {etiquetaAccion(accion)}
            </Link>
          ) : (
            <Link
              to={rutaAccion(accion, f.id)}
              className="inline-flex h-7 items-center rounded-md border border-brand-200 bg-brand-50 px-2.5 text-xs font-medium text-brand-800 transition-colors hover:border-brand-300 hover:bg-brand-100"
            >
              {etiquetaAccion(accion)}
            </Link>
          ))}
        {otras.length > 0 && (
          <span
            className="absolute left-full ml-1.5 text-[0.6875rem] text-slate-400"
            title={otras.map(etiquetaAccion).join(" · ")}
          >
            +{otras.length}
          </span>
        )}
        </span>
        )}
      </div>
    </li>
  );
});
