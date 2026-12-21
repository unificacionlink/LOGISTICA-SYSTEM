import { useDeferredValue, useState } from "react";
import { Hash, Search } from "lucide-react";
import { useSearchParams } from "react-router-dom";
import { buscarSeries, darDeBajaSerie, detalleSerie } from "../api/series";
import { luegoInvalidar } from "../api/cache";
import type { EstadoSerie, Serie } from "../api/types";
import { useDatos } from "../api/useDatos";
import { useAuth } from "../auth/AuthContext";
import { ETIQUETA_ESTADO_SERIE, ETIQUETA_MOVIMIENTO_SERIE } from "../components/almacen/series";
import { fmtCantidad, fmtFecha } from "../components/formato";
import Alert from "../components/ui/Alert";
import Badge, { type BadgeTone } from "../components/ui/Badge";
import Button from "../components/ui/Button";
import { Card } from "../components/ui/Card";
import { useConfirmar } from "../components/ui/Confirmacion";
import EmptyState from "../components/ui/EmptyState";
import { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import PanelLateral, { SeccionPanel } from "../components/ui/PanelLateral";
import { Skeleton, SkeletonTable } from "../components/ui/Skeleton";

const ESTADOS: { id: EstadoSerie | ""; label: string }[] = [
  { id: "", label: "Todas" },
  { id: "EN_ALMACEN", label: "En almacén" },
  { id: "ENTREGADA", label: "Entregadas" },
  { id: "EN_CUARENTENA", label: "En cuarentena" },
  { id: "BAJA", label: "De baja" },
];

const TONO: Record<EstadoSerie, BadgeTone> = {
  EN_ALMACEN: "azul",
  ENTREGADA: "verde",
  EN_CUARENTENA: "amarillo",
  BAJA: "gris",
};

const SIN_SERIES: Serie[] = [];
const th = "px-4 py-3";

export function EstadoSerieBadge({ estado }: { estado: EstadoSerie }) {
  return <Badge tone={TONO[estado]}>{ETIQUETA_ESTADO_SERIE[estado]}</Badge>;
}

/**
 * DEC-L125: consulta de números de serie (cómputo, herramientas, talonarios de
 * formatería). Clic en una serie abre su historial: de qué OC entró, a qué CECO salió.
 */
export default function StockSeries() {
  const [params] = useSearchParams();
  const [texto, setTexto] = useState(() => params.get("q") ?? "");
  const q = useDeferredValue(texto.trim());
  const [estado, setEstado] = useState<EstadoSerie | "">("");
  const [abierta, setAbierta] = useState<Serie | null>(null);
  const lista = useDatos(`series:${estado}:${q}`, () => buscarSeries(q, estado), { conservar: true });
  const series = lista.datos ?? SIN_SERIES;

  return (
    <div>
      <PageHeader title="Números de serie" />

      {lista.error && <Alert tone="danger" className="mb-4">{lista.error}</Alert>}

      <div role="tablist" className="mb-3 flex flex-wrap gap-1.5">
        {ESTADOS.map((e) => (
          <button
            key={e.id || "todas"}
            type="button"
            role="tab"
            aria-selected={estado === e.id}
            onClick={() => setEstado(e.id)}
            className={`rounded-full border px-3 py-1 text-xs font-medium transition-colors ${
              estado === e.id
                ? "border-brand-600 bg-brand-50 text-brand-700"
                : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
            }`}
          >
            {e.label}
          </button>
        ))}
      </div>

      <label className="relative mb-3 block" data-tutorial="series-buscar">
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
        <input
          value={texto}
          onChange={(e) => setTexto(e.target.value)}
          placeholder="Buscar por serie, folio, código, producto, CECO u OC"
          className={`${inputClass} w-full pl-9`}
          autoFocus
        />
      </label>

      <Card className="overflow-hidden">
        {lista.cargando ? (
          <SkeletonTable cols={5} />
        ) : series.length === 0 ? (
          <EmptyState icon={Hash} title={q || estado ? "Sin resultados" : "Aún no hay series registradas"} />
        ) : (
          <table className="tabla">
            <thead>
              <tr className="cabecera-tabla border-b border-slate-200">
                <th className={th}>Serie</th>
                <th className={th}>Producto</th>
                <th className={th}>Estado</th>
                <th className={`${th} col-sec`}>CECO</th>
                <th className={`${th} col-sec`}>Ingreso</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {series.map((s) => (
                <tr
                  key={s.serialId}
                  onClick={() => setAbierta(s)}
                  onKeyDown={(e) => e.key === "Enter" && setAbierta(s)}
                  tabIndex={0}
                  className="cursor-pointer"
                >
                  <td className="px-4 py-2.5 font-mono text-sm text-slate-800">
                    {s.numero}
                    {s.cantidad > 1 && <span className="ml-1 font-sans text-xs text-slate-400">({fmtCantidad(s.cantidad)})</span>}
                  </td>
                  <td className="col-flex px-4 py-2.5" title={s.producto}>
                    <p className="truncate text-sm text-slate-800">
                      {s.producto}
                      {s.atributo && <span className="text-slate-400"> · {s.atributo}</span>}
                    </p>
                    <p className="truncate font-mono text-xs text-slate-500">{s.sku}</p>
                  </td>
                  <td className="px-4 py-2.5">
                    <EstadoSerieBadge estado={s.estado} />
                  </td>
                  <td className="col-sec px-4 py-2.5 text-sm text-slate-600" title={s.cecoNombre ?? undefined}>
                    {s.cecoCode ?? "—"}
                  </td>
                  <td className="col-sec px-4 py-2.5 text-sm text-slate-500">{fmtFecha(s.ingreso)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>

      {abierta && <PanelSerie serie={abierta} onCerrar={() => setAbierta(null)} />}
    </div>
  );
}

function PanelSerie({ serie, onCerrar }: { serie: Serie; onCerrar: () => void }) {
  const { tieneAlgunRol } = useAuth();
  const confirmar = useConfirmar();
  const detalle = useDatos(`serie:${serie.serialId}`, () => detalleSerie(serie.serialId));
  const s = detalle.datos?.serie ?? serie;
  const rango = s.numero.includes("-");
  const [desde, setDesde] = useState("");
  const [hasta, setHasta] = useState("");
  const [guardando, setGuardando] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const puedeBaja = tieneAlgunRol("LOGISTICA", "ADMIN") && (s.estado === "EN_ALMACEN" || s.estado === "EN_CUARENTENA");

  async function darDeBaja() {
    const tramo = rango && (desde || hasta) ? ` (folios ${desde || "inicio"} al ${hasta || "final"})` : "";
    const r = await confirmar({
      titulo: `¿Dar de baja ${s.numero}${tramo}?`,
      mensaje: s.estado === "EN_ALMACEN" ? "Sale del stock del almacén con un ajuste." : undefined,
      confirmar: "Dar de baja",
      peligro: true,
      motivo: "Motivo de la baja",
    });
    if (!r) return;
    setGuardando(true);
    setError(null);
    const res = await luegoInvalidar(
      darDeBajaSerie(s.serialId, r.motivo, rango ? desde || undefined : undefined, rango ? hasta || undefined : undefined),
      "series",
      "serie",
      "stock-saldos",
    );
    setGuardando(false);
    if (!res.ok) {
      setError(res.message ?? "No se pudo dar de baja.");
      return;
    }
    if (res.result) detalle.mutar(res.result);
    setDesde("");
    setHasta("");
  }

  return (
    <PanelLateral titulo={<span className="font-mono">{s.numero}</span>} subtitulo={`${s.sku} · ${s.producto}`} onCerrar={onCerrar}>
      <SeccionPanel titulo="Situación">
        <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
          <Dato rotulo="Estado"><EstadoSerieBadge estado={s.estado} /></Dato>
          <Dato rotulo="Cantidad">{fmtCantidad(s.cantidad)}</Dato>
          <Dato rotulo="CECO">{s.cecoCode ? `${s.cecoCode} · ${s.cecoNombre ?? ""}` : "—"}</Dato>
          <Dato rotulo="Marca">{s.marca ?? "—"}</Dato>
          <Dato rotulo="OC de ingreso">{s.ordenCode ?? "—"}</Dato>
          <Dato rotulo="Proveedor">{s.proveedor ?? "—"}</Dato>
        </dl>
      </SeccionPanel>

      <SeccionPanel titulo="Historial">
        {detalle.cargando ? (
          <div className="space-y-2">
            {[0, 1, 2].map((i) => <Skeleton key={i} className="h-10 w-full" />)}
          </div>
        ) : (
          <ol className="space-y-3">
            {(detalle.datos?.movimientos ?? []).map((m, i) => (
              <li key={i} className="border-l-2 border-slate-200 pl-3 text-sm">
                <p className="font-medium text-slate-800">{ETIQUETA_MOVIMIENTO_SERIE[m.tipo] ?? m.tipo}</p>
                <p className="text-xs text-slate-500">
                  {fmtFecha(m.fecha)} · {m.usuario}
                  {m.documento && <> · <span className="font-mono">{m.documento}</span></>}
                  {m.requerimiento && <> · <span className="font-mono">{m.requerimiento}</span></>}
                  {m.cecoCode && <> · {m.cecoCode}</>}
                </p>
                {m.notas && <p className="whitespace-normal text-xs text-slate-500">{m.notas}</p>}
              </li>
            ))}
          </ol>
        )}
      </SeccionPanel>

      {puedeBaja && (
        <SeccionPanel titulo="Baja">
          {error && <Alert tone="danger" className="mb-3">{error}</Alert>}
          {rango && (
            <div className="mb-3 grid grid-cols-2 gap-2">
              <input value={desde} onChange={(e) => setDesde(e.target.value)} placeholder="Desde (todo)" className={inputClass} inputMode="numeric" />
              <input value={hasta} onChange={(e) => setHasta(e.target.value)} placeholder="Hasta (todo)" className={inputClass} inputMode="numeric" />
            </div>
          )}
          <Button variant="danger" size="sm" onClick={darDeBaja} loading={guardando}>
            Dar de baja
          </Button>
        </SeccionPanel>
      )}
    </PanelLateral>
  );
}

function Dato({ rotulo, children }: { rotulo: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-slate-500">{rotulo}</dt>
      <dd className="truncate text-slate-800">{children}</dd>
    </div>
  );
}
