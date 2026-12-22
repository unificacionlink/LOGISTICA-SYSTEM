import { useEffect, useMemo, useState } from "react";
import { Search, Send } from "lucide-react";
import { candidatosRfq, reposicionConsolidados } from "../../api/compras";
import type { CandidatoRfq, Consolidado, ReposicionConsolidado } from "../../api/types";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import CampoNumero from "../ui/CampoNumero";
import { inputClass } from "../ui/Field";
import PanelLateral, { SeccionPanel } from "../ui/PanelLateral";
import { Skeleton } from "../ui/Skeleton";
import { cantidad } from "./formato";

const normal = (s: string) => s.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();

/**
 * Pedir cotizacion eligiendo a quien (DEC-L082): lista los proveedores
 * habilitados de los consolidados elegidos, primero los que cubren mas.
 * No se puede confirmar hasta que cada producto tenga al menos un proveedor.
 * DEC-L129: en los consolidados abiertos el sistema sugiere cuanto sumar para
 * reponer el stock y Logistica lo ajusta antes de pedir.
 */
export default function PanelPedirCotizacion({
  consolidados,
  onCerrar,
  onConfirmar,
}: {
  consolidados: Consolidado[];
  onCerrar: () => void;
  onConfirmar: (supplierIds: string[], reposicion: Record<string, number>) => Promise<boolean>;
}) {
  const [candidatos, setCandidatos] = useState<CandidatoRfq[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [elegidos, setElegidos] = useState<Set<string>>(new Set());
  const [busqueda, setBusqueda] = useState("");
  const [enviando, setEnviando] = useState(false);
  const [stock, setStock] = useState<Record<string, ReposicionConsolidado> | null>(null);
  const [reponer, setReponer] = useState<Record<string, string>>({});
  const ids = useMemo(() => consolidados.map((c) => c.consolidationId), [consolidados]);
  const abiertos = useMemo(() => consolidados.filter((c) => c.status === "ABIERTA"), [consolidados]);

  useEffect(() => {
    let vigente = true;
    void candidatosRfq(ids).then((res) => {
      if (!vigente) return;
      if (res.ok && res.result) setCandidatos(res.result);
      else setError(res.message);
    });
    void reposicionConsolidados(ids).then((res) => {
      if (!vigente) return;
      if (!res.ok || !res.result) {
        setError(res.message);
        return;
      }
      const porId: Record<string, ReposicionConsolidado> = {};
      const sugerido: Record<string, string> = {};
      for (const r of res.result) {
        porId[r.consolidationId] = r;
        sugerido[r.consolidationId] = r.sugerida > 0 ? String(r.sugerida) : "";
      }
      setStock(porId);
      setReponer(sugerido);
    });
    return () => {
      vigente = false;
    };
  }, [ids]);

  const cubiertos = useMemo(() => {
    const s = new Set<string>();
    for (const c of candidatos ?? []) if (elegidos.has(c.supplierId)) c.consolidados.forEach((id) => s.add(id));
    return s;
  }, [candidatos, elegidos]);
  const sinCubrir = consolidados.filter((c) => !cubiertos.has(c.consolidationId));
  const sinProveedor = consolidados.filter(
    (c) => candidatos && !candidatos.some((p) => p.consolidados.includes(c.consolidationId)),
  );
  const visibles = (candidatos ?? []).filter((c) => {
    const q = normal(busqueda.trim());
    return !q || normal(`${c.nombre} ${c.ruc}`).includes(q);
  });

  function alternar(id: string) {
    setElegidos((s) => {
      const n = new Set(s);
      if (n.has(id)) n.delete(id);
      else n.add(id);
      return n;
    });
  }

  async function confirmar() {
    setEnviando(true);
    try {
      const reposicion: Record<string, number> = {};
      for (const c of abiertos) {
        const n = Number(reponer[c.consolidationId] || 0);
        if (n > 0) reposicion[c.consolidationId] = n;
      }
      await onConfirmar(Array.from(elegidos), reposicion);
    } finally {
      setEnviando(false);
    }
  }

  const etiqueta = (c: Consolidado) => c.codigoVariante ?? c.skuBase;

  return (
    <PanelLateral
      titulo="Pedir cotización"
      subtitulo={`${consolidados.length} producto(s)`}
      onCerrar={onCerrar}
      pie={
        <div className="flex items-center justify-between gap-3">
          <span className="truncate text-sm text-slate-500">
            {sinCubrir.length > 0 ? `Falta proveedor para ${sinCubrir.length} producto(s)` : "Todos los productos cubiertos"}
          </span>
          <Button
            icon={<Send className="size-4" />}
            loading={enviando}
            disabled={elegidos.size === 0 || sinCubrir.length > 0 || (abiertos.length > 0 && !stock)}
            onClick={confirmar}
          >
            Pedir a {elegidos.size} proveedor(es)
          </Button>
        </div>
      }
    >
      {error && <Alert tone="danger">{error}</Alert>}
      {sinProveedor.some((c) => c.status !== "EN_COTIZACION") && (
        <Alert tone="info">
          Sin proveedor habilitado:{" "}
          {sinProveedor.filter((c) => c.status !== "EN_COTIZACION").map(etiqueta).join(", ")}. Asígnalo en el Catálogo de productos.
        </Alert>
      )}
      {sinProveedor.some((c) => c.status === "EN_COTIZACION") && (
        <Alert tone="info">
          Ya se pidió a todos sus proveedores:{" "}
          {sinProveedor.filter((c) => c.status === "EN_COTIZACION").map(etiqueta).join(", ")}. Habilita otro en el Catálogo de productos.
        </Alert>
      )}

      {abiertos.length > 0 && (
        <SeccionPanel titulo="Cantidades">
          {!stock ? (
            <div className="flex flex-col gap-2">
              {abiertos.slice(0, 3).map((c) => (
                <Skeleton key={c.consolidationId} className="h-14 w-full" />
              ))}
            </div>
          ) : (
            <ul className="divide-y divide-slate-100 rounded-md border border-slate-200">
              {abiertos.map((c) => (
                <FilaCantidad
                  key={c.consolidationId}
                  c={c}
                  stock={stock[c.consolidationId]}
                  valor={reponer[c.consolidationId] ?? ""}
                  onCambio={(v) => setReponer((r) => ({ ...r, [c.consolidationId]: v }))}
                />
              ))}
            </ul>
          )}
        </SeccionPanel>
      )}

      <SeccionPanel titulo="Proveedores">
        {!candidatos ? (
          <div className="flex flex-col gap-2">
            {[0, 1, 2, 3].map((i) => (
              <Skeleton key={i} className="h-12 w-full" />
            ))}
          </div>
        ) : candidatos.length === 0 ? (
          <p className="text-sm text-slate-500">Ningún proveedor habilitado para estos productos.</p>
        ) : (
          <div className="flex flex-col gap-2">
            {candidatos.length > 8 && (
              <div className="relative">
                <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
                <input
                  className={`${inputClass} w-full pl-9`}
                  placeholder="Buscar por razón social o RUC"
                  value={busqueda}
                  onChange={(e) => setBusqueda(e.target.value)}
                />
              </div>
            )}
            <ul className="divide-y divide-slate-100 rounded-md border border-slate-200">
              {visibles.map((c) => (
                <li key={c.supplierId}>
                  <label className="flex cursor-pointer items-center gap-3 px-3 py-2.5 hover:bg-slate-50">
                    <input type="checkbox" checked={elegidos.has(c.supplierId)} onChange={() => alternar(c.supplierId)} />
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-medium text-slate-800" title={c.nombre}>
                        {c.nombre}
                      </span>
                      <span className="font-mono text-xs text-slate-500">{c.ruc}</span>
                      {c.critico && <span className="ml-2 text-xs font-medium text-amber-700">Crítico</span>}
                    </span>
                    <span className="shrink-0 text-xs tabular-nums text-slate-500">
                      {c.consolidados.length} de {consolidados.length}
                    </span>
                  </label>
                </li>
              ))}
            </ul>
          </div>
        )}
      </SeccionPanel>

      {candidatos && sinCubrir.length > 0 && elegidos.size > 0 && (
        <SeccionPanel titulo="Sin proveedor elegido">
          <p className="whitespace-normal text-sm text-slate-600">{sinCubrir.map(etiqueta).join(", ")}</p>
        </SeccionPanel>
      )}
    </PanelLateral>
  );
}

/** Un consolidado abierto: lo de los requerimientos + lo que se decide reponer (DEC-L129). */
function FilaCantidad({
  c,
  stock,
  valor,
  onCambio,
}: {
  c: Consolidado;
  stock: ReposicionConsolidado | undefined;
  valor: string;
  onCambio: (v: string) => void;
}) {
  const reposicion = Number(valor || 0);
  const conPolitica = stock != null && (stock.minimo != null || stock.maximo != null);
  return (
    <li className="flex flex-col gap-1.5 px-3 py-2.5">
      <div className="flex items-center justify-between gap-3">
        <span className="min-w-0 truncate text-sm font-medium text-slate-800" title={c.nombreProducto}>
          {c.nombreProducto}
        </span>
        <span className="shrink-0 font-mono text-xs text-slate-400">{c.codigoVariante ?? c.skuBase}</span>
      </div>
      <div className="flex items-center gap-2 text-sm text-slate-600">
        <span className="tabular-nums">{cantidad(c.totalQty)} requerimientos +</span>
        <CampoNumero
          aria-label={`Unidades para reponer stock de ${c.codigoVariante ?? c.skuBase}`}
          className={`${inputClass} w-20 text-right tabular-nums`}
          placeholder="0"
          value={valor}
          onChange={onCambio}
        />
        <span>stock =</span>
        <span className="font-medium tabular-nums text-slate-900">
          {cantidad(c.totalQty + reposicion)} {c.unidadMedida}
        </span>
      </div>
      {stock && (
        <p className="text-xs tabular-nums text-slate-500">
          {conPolitica
            ? `Libre ${cantidad(stock.disponible)} · mín ${stock.minimo != null ? cantidad(stock.minimo) : "—"} · máx ${
                stock.maximo != null ? cantidad(stock.maximo) : "—"
              }${stock.enCamino > 0 ? ` · en camino ${cantidad(stock.enCamino)}` : ""} · sugerido ${cantidad(stock.sugerida)}`
            : `Libre ${cantidad(stock.disponible)} · sin mínimo fijado`}
        </p>
      )}
    </li>
  );
}
