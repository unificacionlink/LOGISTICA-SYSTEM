import { useMemo, useState } from "react";
import { useDatos } from "../api/useDatos";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import PanelPedirCotizacion from "../components/compras/PanelPedirCotizacion";
import { ClipboardList, FileQuestion, Layers, ListTodo, Scale, Send } from "lucide-react";
import {
  decidirRuta,
  dividirNecesidad,
  emitirOrden,
  listarConsolidados,
  listarNecesidades,
  listarPorEmitir,
  listarRfqsAbiertas,
  prepararSolicitudes,
} from "../api/compras";
import type { Consolidado, Necesidad, PorEmitir, Rfq } from "../api/types";
import VistaPreviaOc from "../components/compras/VistaPreviaOc";
import { fmtDia } from "../components/formato";
import { ConsolidadoEstadoBadge, OrigenesConsolidado } from "../components/compras/etiquetas";
import { cantidad, dinero, ETIQUETA_SUGERENCIA } from "../components/compras/formato";
import { EMPRESAS } from "../components/empresas";
import PrioridadBadge from "../components/PrioridadBadge";
import RfqEstadoBadge from "../components/RfqEstadoBadge";
import Alert from "../components/ui/Alert";
import Badge from "../components/ui/Badge";
import Button from "../components/ui/Button";
import { Card } from "../components/ui/Card";
import { useConfirmar } from "../components/ui/Confirmacion";
import EmptyState from "../components/ui/EmptyState";
import MenuAcciones from "../components/ui/MenuAcciones";
import CampoNumero from "../components/ui/CampoNumero";
import FilaConDetalle from "../components/ui/FilaConDetalle";
import { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { SkeletonTable } from "../components/ui/Skeleton";

type Pestana = "necesidades" | "consolidados" | "solicitudes";
const PESTANAS: Pestana[] = ["necesidades", "consolidados", "solicitudes"];

type Parte = "necesidades" | "consolidados" | "porEmitir" | "rfqs";
// Referencia estable para las listas que aun no llegan.
const VACIA: never[] = [];

const th = "px-5 py-3";
const cabecera =
  "border-b border-slate-200 cabecera-tabla";
const linkClass = "text-sm font-medium text-brand-600 hover:text-brand-700";

/**
 * Compras (Lote 16, DEC-L039): necesidades por decidir ruta, consolidados entre
 * requerimientos (preparar RFQ, adjudicar, emitir OC), solicitudes de
 * cotizacion. La caja chica es su propio modulo (DEC-L092).
 */
export default function Compras() {
  const confirmar = useConfirmar();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const tab = (PESTANAS.includes(params.get("tab") as Pestana) ? params.get("tab") : "consolidados") as Pestana;

  // Memoria de la pestana (DEC-L073): al volver se ven al instante y se
  // actualizan por detras. Cada accion vuelve a pedir solo las listas que cambia.
  const nec = useDatos("compras-necesidades", listarNecesidades);
  const con = useDatos("compras-consolidados", listarConsolidados);
  const emi = useDatos("compras-por-emitir", listarPorEmitir);
  const rfq = useDatos("compras-rfqs", listarRfqsAbiertas);
  const necesidades = nec.datos ?? VACIA;
  const consolidados = con.datos ?? VACIA;
  const porEmitir = emi.datos ?? VACIA;
  const rfqs = rfq.datos ?? VACIA;
  const cargando = nec.cargando || con.cargando || emi.cargando || rfq.cargando;
  const [errorAccion, setError] = useState<string | null>(null);
  const error = errorAccion ?? nec.error ?? con.error ?? emi.error ?? rfq.error;
  const [aviso, setAviso] = useState<string | null>(null);
  const [seleccion, setSeleccion] = useState<Set<string>>(new Set());
  const [procesando, setProcesando] = useState<string | null>(null);

  const listas: Record<Parte, { recargar: () => Promise<unknown> }> = {
    necesidades: nec,
    consolidados: con,
    porEmitir: emi,
    rfqs: rfq,
  };
  // Tras una accion: vuelve a pedir lo que cambio, sin vaciar la pantalla.
  function cargar(partes: readonly Parte[]) {
    return Promise.all(partes.map((p) => listas[p].recargar()));
  }

  function irA(id: Pestana) {
    setParams(id === "consolidados" ? {} : { tab: id }, { replace: true });
    setAviso(null);
  }

  async function ejecutar(
    clave: string,
    accion: () => Promise<{ ok: boolean; message: string }>,
    recargar: readonly Parte[],
  ) {
    setProcesando(clave);
    setAviso(null);
    try {
      const res = await accion();
      if (!res.ok) {
        setError(res.message);
        return false;
      }
      setError(null);
      setAviso(res.message);
      await cargar(recargar);
      return true;
    } finally {
      setProcesando(null);
    }
  }

  async function onRuta(n: Necesidad, ruta: "COMPRA" | "CAJA_CHICA" | "STOCK") {
    await ejecutar(n.needId, () => decidirRuta(n.needId, ruta), ["necesidades", "consolidados"]);
  }

  async function onDividir(n: Necesidad, unidades: number) {
    return ejecutar(n.needId, () => dividirNecesidad(n.needId, unidades), ["necesidades"]);
  }

  // DEC-L082: antes de pedir la cotizacion, Logistica elige a que proveedores.
  const [eligiendo, setEligiendo] = useState(false);

  // DEC-L093: "Cotizar" desde un requerimiento llega con ?pedir=<consolidados> y
  // abre directo la eleccion de proveedores (el comparativo viene despues).
  const pedir = params.get("pedir");
  const pedidos = useMemo(() => {
    if (!pedir || !con.datos) return null;
    const ids = new Set(pedir.split(","));
    const cotizables = con.datos.filter((c) => ids.has(c.consolidationId) && COTIZABLES.has(c.status));
    return cotizables.length > 0 ? cotizables : null;
  }, [pedir, con.datos]);
  const elegidosPanel = useMemo(
    () => pedidos ?? consolidados.filter((c) => seleccion.has(c.consolidationId)),
    [pedidos, consolidados, seleccion],
  );

  function cerrarPanel() {
    setEligiendo(false);
    if (pedir) setParams({}, { replace: true });
  }

  async function onPreparar(supplierIds: string[], reposicion: Record<string, number>) {
    const ids = elegidosPanel.map((c) => c.consolidationId);
    const ok = await ejecutar(
      "__preparar__",
      () => prepararSolicitudes(ids, supplierIds, reposicion),
      ["necesidades", "consolidados", "rfqs"],
    );
    if (ok) {
      setEligiendo(false);
      setSeleccion(new Set());
      irA("solicitudes");
    }
    return ok;
  }

  async function onEmitir(p: PorEmitir) {
    const r = await confirmar({
      titulo: `¿Emitir la orden de compra a ${p.proveedorNombre}?`,
      mensaje: `${p.lineas.length} producto(s) por ${dinero(p.total, p.currencyCode)}.`,
      confirmar: "Emitir OC",
    });
    if (!r) return;
    setProcesando(p.quotationId);
    try {
      const res = await emitirOrden(p.quotationId);
      if (res.ok && res.result) navigate(`/compras/ordenes/${res.result.orderId}`);
      else setError(res.message);
    } finally {
      setProcesando(null);
    }
  }

  const abiertos = useMemo(() => consolidados.filter((c) => c.status === "ABIERTA"), [consolidados]);
  const porDecidir = necesidades.filter((n) => n.status === "PENDIENTE_RUTA").length;
  const porEnviar = rfqs.filter((r) => r.status === "BORRADOR").length;

  const pestanas: { id: Pestana; label: string; icon: typeof Layers; conteo: number; tono: "gris" | "amarillo" }[] = [
    { id: "necesidades", label: "Necesidades", icon: ListTodo, conteo: porDecidir, tono: "amarillo" },
    { id: "consolidados", label: "Consolidados", icon: Layers, conteo: abiertos.length + porEmitir.length, tono: "gris" },
    { id: "solicitudes", label: "Solicitudes", icon: FileQuestion, conteo: porEnviar, tono: "amarillo" },
  ];

  return (
    <div>
      <PageHeader
        title="Compras"
        actions={
          <Button data-tutorial="compras-ordenes" href="/compras/ordenes" variant="secondary" icon={<ClipboardList className="size-4" />}>
            Órdenes emitidas
          </Button>
        }
      />

      <div role="tablist" className="mb-4 flex flex-wrap gap-1 border-b border-slate-200">
        {pestanas.map(({ id, label, icon: Icon, conteo, tono }) => (
          <button
            key={id}
            type="button"
            role="tab"
            data-tutorial={`compras-tab-${id}`}
            aria-selected={tab === id}
            onClick={() => irA(id)}
            className={`-mb-px flex shrink-0 items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors ${
              tab === id ? "border-brand-600 text-brand-700" : "border-transparent text-slate-500 hover:text-slate-700"
            }`}
          >
            <Icon className="size-4" />
            {label}
            {!cargando && conteo > 0 && <Badge tone={tono}>{conteo}</Badge>}
          </button>
        ))}
      </div>

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}
      {aviso && <Alert tone="good" className="mb-4">{aviso}</Alert>}

      {cargando ? (
        <Card className="overflow-hidden">
          <SkeletonTable cols={6} />
        </Card>
      ) : tab === "necesidades" ? (
        <TablaNecesidades necesidades={necesidades} procesando={procesando} onRuta={onRuta} onDividir={onDividir} />
      ) : tab === "solicitudes" ? (
        <TablaSolicitudes rfqs={rfqs} />
      ) : (
        <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
          <ListosParaOc porEmitir={porEmitir} procesando={procesando} onEmitir={onEmitir} onError={setError} />
          <TablaConsolidados
            consolidados={consolidados}
            seleccion={seleccion}
            onSeleccion={setSeleccion}
            onPreparar={() => setEligiendo(true)}
            preparando={procesando === "__preparar__"}
          />
        </div>
      )}
      {(eligiendo || pedidos) && (
        <PanelPedirCotizacion
          consolidados={elegidosPanel}
          onCerrar={cerrarPanel}
          onConfirmar={onPreparar}
        />
      )}
    </div>
  );
}

// ------------------------------------------------------------------ Necesidades

function TablaNecesidades({
  necesidades,
  procesando,
  onRuta,
  onDividir,
}: {
  necesidades: Necesidad[];
  procesando: string | null;
  onRuta: (n: Necesidad, ruta: "COMPRA" | "CAJA_CHICA" | "STOCK") => void;
  onDividir: (n: Necesidad, unidades: number) => Promise<boolean | undefined>;
}) {
  // DEC-L054: separar unidades de una necesidad para darle otra ruta.
  const [dividiendo, setDividiendo] = useState<string | null>(null);
  const [unidades, setUnidades] = useState("");
  const dividir = (n: Necesidad) =>
    n.qty > 1 ? [{ label: "Dividir…", onClick: () => (setDividiendo(n.needId), setUnidades("")) }] : [];
  if (necesidades.length === 0) {
    return (
      <Card>
        <EmptyState icon={ListTodo} title="No hay necesidades por atender" />
      </Card>
    );
  }
  return (
    <Card className="overflow-hidden">
      <table className="tabla">
        <thead>
          <tr className={cabecera}>
            <th className={th}>Requerimiento</th>
            <th className={th}>CECO</th>
            <th className={th}>Producto</th>
            <th className={th}>Cantidad</th>
            <th className={th}>Ruta</th>
            <th className={th} />
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {necesidades.map((n) => (
            <tr key={n.needId} className="hover:bg-slate-50">
              <td className="whitespace-nowrap px-5 py-3">
                <Link to={`/requerimientos/${n.requestId}`} className="font-mono text-xs font-medium text-brand-600 hover:text-brand-700">
                  {n.requestCode}
                </Link>
                <div className="mt-1">
                  <PrioridadBadge prioridad={n.priority} />
                </div>
              </td>
              <td className="col-flex px-5 py-3 text-xs" title={`${n.cecoCode} ${n.cecoNombre}`}>
                <span className="font-mono font-medium text-slate-700">{n.cecoCode}</span>{" "}
                <span className="text-slate-500">{n.cecoNombre}</span>
              </td>
              <td className="col-flex px-5 py-3" title={n.nombreProducto}>
                <p className="text-sm text-slate-700">{n.nombreProducto}</p>
                <p className="font-mono text-xs text-slate-500">{n.codigoVariante ?? n.skuBase}</p>
              </td>
              <td className="whitespace-nowrap px-5 py-3 text-slate-700">
                {cantidad(n.qty)} {n.unidadMedida}
                {(n.stockDisponible ?? 0) > 0 && (
                  <p className="mt-1 text-xs text-slate-500">
                    Almacén: {cantidad(n.stockDisponible ?? 0)} disp. ·{" "}
                    <button
                      type="button"
                      disabled={procesando === n.needId}
                      onClick={() => onRuta(n, "STOCK")}
                      className="font-medium text-brand-600 hover:text-brand-700 disabled:opacity-50"
                    >
                      Usar
                    </button>
                  </p>
                )}
              </td>
              <td className="px-5 py-3">
                {n.status === "CAJA_CHICA" ? (
                  <Badge tone="amarillo">Compra del proyecto</Badge>
                ) : (
                  <Badge tone="gris">Por decidir</Badge>
                )}
                {n.suggestedReason && (
                  <p className="mt-1 text-xs text-amber-700">
                    {n.suggestedReason === "SOLICITANTE" ? "" : "Sugerido: "}
                    {ETIQUETA_SUGERENCIA[n.suggestedReason]}
                  </p>
                )}
                {n.notaSolicitante && (
                  <p className="mt-0.5 max-w-56 text-xs text-slate-500" title={n.notaSolicitante}>
                    «{n.notaSolicitante}»
                  </p>
                )}
              </td>
              <td className="whitespace-nowrap px-5 py-3 text-right">
                {dividiendo === n.needId ? (
                  <div className="flex items-center justify-end gap-2">
                    <span className="text-xs text-slate-500">Separar</span>
                    <CampoNumero
                      decimales={0}
                      max={n.qty - 1}
                      value={unidades}
                      onChange={setUnidades}
                      autoFocus
                      aria-label={`Unidades a separar de ${n.codigoVariante ?? n.skuBase}`}
                      className={`${inputClass} w-16 py-1 text-sm`}
                    />
                    <span className="text-xs text-slate-500">de {cantidad(n.qty)}</span>
                    <Button
                      size="sm"
                      loading={procesando === n.needId}
                      disabled={!(Number(unidades) > 0 && Number(unidades) < n.qty)}
                      onClick={async () => {
                        if (await onDividir(n, Number(unidades))) setDividiendo(null);
                      }}
                    >
                      Dividir
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => setDividiendo(null)}>
                      Cancelar
                    </Button>
                  </div>
                ) : n.status === "CAJA_CHICA" ? (
                  <div className="flex items-center justify-end gap-1">
                    <Link to={`/requerimientos/${n.requestId}/caja-chica`} className={linkClass}>
                      Ver compra
                    </Link>
                    <MenuAcciones
                      acciones={[
                        { label: "Pasar a compra normal", onClick: () => onRuta(n, "COMPRA"), disabled: procesando === n.needId },
                        ...dividir(n),
                      ]}
                    />
                  </div>
                ) : (
                  <div className="flex justify-end gap-2">
                    <Button size="sm" loading={procesando === n.needId} onClick={() => onRuta(n, "COMPRA")}>
                      Compra normal
                    </Button>
                    {n.qty > 1 && <MenuAcciones acciones={dividir(n)} />}
                  </div>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

// ------------------------------------------------------------------ Consolidados

function ListosParaOc({
  porEmitir,
  procesando,
  onEmitir,
  onError,
}: {
  porEmitir: PorEmitir[];
  procesando: string | null;
  onEmitir: (p: PorEmitir) => void;
  onError: (mensaje: string) => void;
}) {
  return (
    <Card className="overflow-hidden">
      <div className="flex min-h-[3.25rem] items-center gap-2 px-5 py-3">
        <h2 className="text-sm font-semibold text-slate-900">Listos para orden de compra</h2>
        {porEmitir.length > 0 && <Badge tone="verde">{porEmitir.length}</Badge>}
      </div>
      {porEmitir.length === 0 ? (
        <div className="border-t border-slate-200">
          <EmptyState icon={ClipboardList} title="Nada pendiente de emitir" />
        </div>
      ) : (
        <table className="tabla">
          <thead>
            <tr className={`${cabecera} border-t`}>
              <th className={th}>Proveedor</th>
              <th className={`${th} text-right`}>Total</th>
              <th className={th} />
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {porEmitir.map((p) => (
              <FilaConDetalle key={p.quotationId} detalle={<DetalleCotizacion p={p} />} className="hover:bg-slate-50">
                <td className="col-flex px-5 py-2.5" title={p.proveedorNombre}>
                  <span className="font-medium text-slate-900">{p.proveedorNombre}</span>
                  <span className="ml-2 text-xs text-slate-400">
                    {p.empresaCode} · {p.lineas.length} {p.lineas.length === 1 ? "producto" : "productos"}
                  </span>
                </td>
                <td className="px-5 py-2.5 text-right font-medium text-slate-800">{dinero(p.total, p.currencyCode)}</td>
                <td className="py-2.5 pr-5 text-right">
                  <div className="flex justify-end gap-1">
                    <VistaPreviaOc p={p} onError={onError} />
                    <Button size="sm" loading={procesando === p.quotationId} onClick={() => onEmitir(p)}>
                      Emitir OC
                    </Button>
                  </div>
                </td>
              </FilaConDetalle>
            ))}
          </tbody>
        </table>
      )}
    </Card>
  );
}

/** Tope de renglones en la tarjeta de detalle (no tiene scroll: no recibe el mouse). */
const MAX_DETALLE = 8;

function DetalleCotizacion({ p }: { p: PorEmitir }) {
  const lineas = p.lineas.slice(0, MAX_DETALLE);
  return (
    <div className="flex flex-col gap-2">
      <div>
        <p className="font-medium text-slate-900">{p.proveedorNombre}</p>
        <p className="text-slate-500">
          {p.empresaCode}
          {p.supplierQuoteNumber ? ` · Cotización N° ${p.supplierQuoteNumber}` : ""}
          {p.paymentCondition ? ` · ${p.paymentCondition}` : ""}
        </p>
      </div>
      <ul className="flex flex-col gap-1 border-t border-slate-100 pt-2">
        {lineas.map((l) => (
          <li key={l.consolidationId} className="flex items-baseline justify-between gap-4">
            <span className="min-w-0 truncate text-slate-700">
              {l.nombreProducto}
              <span className="ml-1.5 font-mono text-slate-400">{l.codigoVariante ?? l.skuBase}</span>
            </span>
            <span className="shrink-0 tabular-nums text-slate-600">
              {cantidad(l.qty)} {l.unidadMedida} · {dinero(l.lineTotal, p.currencyCode)}
            </span>
          </li>
        ))}
        {p.lineas.length > lineas.length && <li className="text-slate-400">+{p.lineas.length - lineas.length} más</li>}
      </ul>
    </div>
  );
}

/** Se pueden comparar los que aun no tienen OC (DEC-L047). */
const COMPARABLES = new Set(["ABIERTA", "EN_COTIZACION", "ADJUDICADA"]);
/** DEC-L093: en cotizacion tambien se puede pedir a otros proveedores. */
const COTIZABLES = new Set(["ABIERTA", "EN_COTIZACION"]);

function TablaConsolidados({
  consolidados,
  seleccion,
  onSeleccion,
  onPreparar,
  preparando,
}: {
  consolidados: Consolidado[];
  seleccion: Set<string>;
  onSeleccion: (s: Set<string>) => void;
  onPreparar: () => void;
  preparando: boolean;
}) {
  const navigate = useNavigate();
  const [empresa, setEmpresa] = useState("");
  const empresas = useMemo(
    () =>
      EMPRESAS.map((e) => ({
        ...e,
        n: consolidados.filter((c) => c.empresaCode === e.code && COMPARABLES.has(c.status)).length,
      })).filter((e) => e.n > 0),
    [consolidados],
  );
  // Comparar y pedir cotizacion es por empresa (cada una compra con su RFQ): se trabaja una a la vez.
  const empresaActiva = empresas.some((e) => e.code === empresa) ? empresa : (empresas[0]?.code ?? "");

  const visibles = consolidados.filter((c) => !empresaActiva || c.empresaCode === empresaActiva);
  const seleccionables = visibles.filter((c) => COMPARABLES.has(c.status));
  const elegidos = seleccionables.filter((c) => seleccion.has(c.consolidationId));
  const todos = seleccionables.length > 0 && seleccionables.every((c) => seleccion.has(c.consolidationId));
  const soloAbiertos = elegidos.length > 0 && elegidos.every((c) => COTIZABLES.has(c.status));

  function alternar(id: string) {
    const s = new Set(seleccion);
    if (s.has(id)) s.delete(id);
    else s.add(id);
    onSeleccion(s);
  }

  function cambiarEmpresa(code: string) {
    setEmpresa(code);
    onSeleccion(new Set());
  }

  return (
    <Card className="overflow-hidden">
      <div data-tutorial="compras-acciones" className="flex min-h-[3.25rem] flex-wrap items-center justify-between gap-3 px-5 py-3">
        <div className="flex min-w-0 items-center gap-2">
          <h2 className="text-sm font-semibold text-slate-900">Consolidados</h2>
          {elegidos.length > 0 && <span className="text-sm text-slate-500">· {elegidos.length} seleccionado(s)</span>}
        </div>
        {consolidados.length > 0 && (
          <div className="flex items-center gap-2">
            <Button
              size="sm"
              variant="secondary"
              icon={<Send className="size-3.5" />}
              disabled={!soloAbiertos}
              loading={preparando}
              onClick={onPreparar}
              title="Elige a qué proveedores pedir la cotización"
            >
              Pedir cotización
            </Button>
            <Button
              size="sm"
              icon={<Scale className="size-3.5" />}
              disabled={elegidos.length === 0}
              onClick={() => navigate(`/compras/comparativo?ids=${elegidos.map((c) => c.consolidationId).join(",")}`)}
            >
              Comparar cotizaciones
            </Button>
          </div>
        )}
      </div>
      {consolidados.length === 0 ? (
        <div className="border-t border-slate-200">
          <EmptyState icon={Layers} title="No hay faltantes consolidados" />
        </div>
      ) : (
        <>
          {empresas.length > 1 && (
            <div role="tablist" aria-label="Empresa" className="flex gap-1 overflow-x-auto border-t border-slate-200 px-3 pt-2">
              {empresas.map((e) => (
                <button
                  key={e.code}
                  type="button"
                  role="tab"
                  aria-selected={empresaActiva === e.code}
                  onClick={() => cambiarEmpresa(e.code)}
                  className={`-mb-px flex shrink-0 items-center gap-2 border-b-2 px-3 py-2 text-sm font-medium transition-colors ${
                    empresaActiva === e.code
                      ? "border-brand-600 text-slate-900"
                      : "border-transparent text-slate-500 hover:text-slate-800"
                  }`}
                >
                  <span className={`size-2 rounded-full ${e.marca}`} aria-hidden="true" />
                  {e.label}
                  <span className="font-mono text-xs tabular-nums text-slate-400">{e.n}</span>
                </button>
              ))}
            </div>
          )}
          <table className="tabla">
            <thead>
              <tr className={`${cabecera} border-t`}>
                <th className="w-10 py-3 pl-5 pr-2">
                  <input
                    type="checkbox"
                    aria-label="Seleccionar todos"
                    checked={todos}
                    disabled={seleccionables.length === 0}
                    onChange={() => onSeleccion(todos ? new Set() : new Set(seleccionables.map((c) => c.consolidationId)))}
                  />
                </th>
                <th className="py-3 pr-5">Producto</th>
                <th className={`${th} text-right`}>A comprar</th>
                <th className={`${th} text-right`}>Cotizado</th>
                <th className={th}>Estado</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {visibles.map((c) => {
                const abierto = COMPARABLES.has(c.status);
                const codigo = c.codigoVariante ?? c.skuBase;
                const aCotizar = c.totalQty + c.reposicion;
                return (
                  <FilaConDetalle key={c.consolidationId} detalle={<DetalleConsolidado c={c} />} className="hover:bg-slate-50">
                    <td className="py-2.5 pl-5 pr-2">
                      {abierto && (
                        <input
                          type="checkbox"
                          aria-label={`Seleccionar ${codigo}`}
                          checked={seleccion.has(c.consolidationId)}
                          onChange={() => alternar(c.consolidationId)}
                        />
                      )}
                    </td>
                    <td className="col-flex py-2.5 pr-5">
                      <Link
                        to={`/compras/consolidados/${c.consolidationId}`}
                        className="text-slate-800 hover:text-brand-700 hover:underline"
                      >
                        {c.nombreProducto}
                      </Link>
                      <span className="ml-2 font-mono text-xs text-slate-400">{codigo}</span>
                    </td>
                    <td
                      className="px-5 py-2.5 text-right font-medium text-slate-800"
                      title={c.reposicion > 0 ? `${cantidad(c.totalQty)} para requerimientos + ${cantidad(c.reposicion)} para stock` : undefined}
                    >
                      {cantidad(aCotizar)} {c.unidadMedida}
                      {c.reposicion > 0 && <span className="ml-1 text-xs font-normal text-slate-400">(+{cantidad(c.reposicion)} stock)</span>}
                    </td>
                    <td className="px-5 py-2.5 text-right text-xs">
                      {c.cantidadCotizada != null ? (
                        <span className={`font-medium ${c.cantidadCotizada >= aCotizar ? "text-emerald-700" : "text-amber-700"}`}>
                          {cantidad(c.cantidadCotizada)} {c.unidadMedida}
                        </span>
                      ) : c.proveedores.length === 0 ? (
                        <span className="text-rose-600">Sin proveedor</span>
                      ) : (
                        <span className="text-slate-400">—</span>
                      )}
                    </td>
                    <td className="px-5 py-2.5">
                      <ConsolidadoEstadoBadge estado={c.status} />
                    </td>
                  </FilaConDetalle>
                );
              })}
            </tbody>
          </table>
        </>
      )}
    </Card>
  );
}

function DetalleConsolidado({ c }: { c: Consolidado }) {
  return (
    <div className="flex flex-col gap-2.5">
      <div>
        <p className="whitespace-normal font-medium text-slate-900">{c.nombreProducto}</p>
        <p className="font-mono text-slate-400">
          {c.codigoVariante ?? c.skuBase} · {c.consolidationCode} · {c.empresaCode}
        </p>
      </div>
      <div className="border-t border-slate-100 pt-2">
        <p className="mb-1 text-slate-500">Origen</p>
        <OrigenesConsolidado origenes={c.origenes} max={MAX_DETALLE} />
      </div>
      <div className="border-t border-slate-100 pt-2">
        <p className="text-slate-500">
          {c.cotizaciones} {c.cotizaciones === 1 ? "oferta" : "ofertas"}
          {c.cantidadCotizada != null &&
            ` · cubren ${cantidad(c.cantidadCotizada)} de ${cantidad(c.totalQty + c.reposicion)} ${c.unidadMedida}`}
        </p>
        {c.reposicion > 0 && (
          <p className="text-slate-500">
            {cantidad(c.totalQty)} para requerimientos + {cantidad(c.reposicion)} para reponer stock
          </p>
        )}
        {c.adjudicado && (
          <p className="mt-0.5">
            <span className="text-slate-500">Adjudicado a </span>
            <span className="font-medium text-slate-800">{c.adjudicado.proveedorNombre}</span>
            <span className="text-slate-500">{` · ${dinero(c.adjudicado.lineTotal, c.adjudicado.currencyCode)}`}</span>
          </p>
        )}
      </div>
      <div className="border-t border-slate-100 pt-2">
        <p className="text-slate-500">Proveedores habilitados</p>
        {c.proveedores.length === 0 ? (
          <p className="text-rose-600">Ninguno: habilítalo en el producto para pedirle cotización.</p>
        ) : (
          <p className="whitespace-normal text-slate-700">
            {c.proveedores.slice(0, MAX_DETALLE).join(", ")}
            {c.proveedores.length > MAX_DETALLE && ` y ${c.proveedores.length - MAX_DETALLE} más`}
          </p>
        )}
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ Solicitudes

function TablaSolicitudes({ rfqs }: { rfqs: Rfq[] }) {
  if (rfqs.length === 0) {
    return (
      <Card>
        <EmptyState icon={FileQuestion} title="No hay solicitudes de cotización en curso" />
      </Card>
    );
  }
  return (
    <Card className="overflow-hidden">
      <table className="tabla">
        <thead>
          <tr className={cabecera}>
            <th className={th}>Solicitud</th>
            <th className={th}>Proveedor</th>
            <th className={`${th} col-sec`}>Requerimientos</th>
            <th className={`${th} col-sec`}>Enviada</th>
            <th className={th}>Estado</th>
            <th className={th} />
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rfqs.map((r) => (
            <tr key={r.rfqId} className="hover:bg-slate-50">
              <td className="whitespace-nowrap px-5 py-3">
                <span className="font-mono text-xs text-slate-700">{r.rfqCode}</span>
                <span className="ml-2 text-xs text-slate-400">{r.empresaCode}</span>
              </td>
              <td className="col-flex px-5 py-3 text-slate-600" title={r.proveedorNombre}>
                {r.proveedorNombre}
              </td>
              <td className="col-sec col-flex px-5 py-3 font-mono text-xs text-slate-500" title={r.requestCode ?? ""}>
                {r.requestCode ?? "—"}
              </td>
              <td className="col-sec whitespace-nowrap px-5 py-3 text-xs text-slate-400">
                {r.sentAt ? fmtDia(r.sentAt.slice(0, 10)) : "—"}
              </td>
              <td className="px-5 py-3">
                <RfqEstadoBadge estado={r.status} />
              </td>
              <td className="whitespace-nowrap px-5 py-3 text-right">
                <Link to={`/compras/rfq/${r.rfqId}`} className={linkClass}>
                  {r.status === "BORRADOR" ? "Enviar" : "Cotizaciones"}
                </Link>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
