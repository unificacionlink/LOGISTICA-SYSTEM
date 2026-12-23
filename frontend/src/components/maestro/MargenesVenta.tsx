import { useDeferredValue, useEffect, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import { Search } from "lucide-react";
import { fijarMargen, listarMargenes, quitarMargen } from "../../api/maestro";
import type { BaseMargen, MargenesVenta as Datos, MargenProducto } from "../../api/types";
import { useEnVivo } from "../../realtime/useEnVivo";
import { buscador } from "../busqueda";
import { soles, solesCosto } from "../presupuestos/formato";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import CampoNumero from "../ui/CampoNumero";
import { Card } from "../ui/Card";
import { useConfirmar } from "../ui/Confirmacion";
import EmptyState from "../ui/EmptyState";
import Field, { inputClass } from "../ui/Field";
import { SkeletonTable } from "../ui/Skeleton";

/**
 * Margen de TDEM por SKU (DEC-L128). TDEM vende a GOYDEL y METRIN: el precio de
 * venta sale del último costo de compra (sin IGV) y del margen, sobre la compra
 * o sobre la venta. Se recalcula solo al aprobarse una OC.
 */

type Filtro = "" | "conMargen" | "sinMargen" | "sinCompra";
const LIMITE = 300;
const pct = new Intl.NumberFormat("es-PE", { maximumFractionDigits: 2 });

/** Precio de venta con el margen; null si no se puede calcular. */
function origenDelCosto(p: MargenProducto): string | undefined {
  if (p.origenCosto === "REFERENCIA") {
    const n = p.proveedoresReferencia ?? 1;
    return `Precio de la última compra en la hoja de Logística${n > 1 ? `, promedio de ${n} proveedores` : ""}. La próxima OC aprobada lo reemplaza.`;
  }
  if (!p.ordenCodigo) return undefined;
  return `${p.ordenCodigo}${p.fechaCompra ? ` · ${new Date(p.fechaCompra).toLocaleDateString("es-PE")}` : ""}`;
}

function precioConMargen(costo: number | null, margen: number | null, base: BaseMargen | null) {
  if (costo == null || margen == null || base == null || costo <= 0) return null;
  if (base === "VENTA" && margen >= 100) return null;
  const venta = base === "COMPRA" ? costo * (1 + margen / 100) : costo / (1 - margen / 100);
  return Math.round(venta * 100) / 100;
}

function Rentabilidad({ costo, venta }: { costo: number | null; venta: number | null }) {
  if (costo == null || venta == null || costo <= 0 || venta <= 0) return <span className="text-slate-300">—</span>;
  const utilidad = venta - costo;
  return (
    <span className={utilidad < 0 ? "text-rose-600" : undefined}>
      {soles.format(utilidad)}
      <span className="block text-xs text-slate-500">
        {pct.format((utilidad / costo) * 100)} % s/compra · {pct.format((utilidad / venta) * 100)} % s/venta
      </span>
    </span>
  );
}

export default function MargenesVenta() {
  const [datos, setDatos] = useState<Datos | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [exito, setExito] = useState<string | null>(null);
  const [query, setQuery] = useState("");
  const queryDiferido = useDeferredValue(query);
  const [filtro, setFiltro] = useState<Filtro>("");
  const [editando, setEditando] = useState<MargenProducto | null>(null);

  function cargar() {
    return listarMargenes().then((res) => {
      if (res.ok && res.result) setDatos(res.result);
      else setError(res.message);
    });
  }

  useEffect(() => {
    cargar();
  }, []);

  // Una OC aprobada o un margen que cambió otro usuario; no mientras se edita.
  useEnVivo(["maestro", "compras"], cargar, { pausar: editando !== null });

  const filtrados = useMemo(() => {
    if (!datos) return [];
    const coincide = buscador(queryDiferido);
    return datos.productos.filter((p) => {
      if (filtro === "conMargen" && p.margen == null) return false;
      if (filtro === "sinMargen" && p.margen != null) return false;
      if (filtro === "sinCompra" && p.costo != null) return false;
      return coincide(`${p.sku} ${p.nombre} ${p.familia}`);
    });
  }, [datos, queryDiferido, filtro]);

  function actualizar(fila: MargenProducto, mensaje: string) {
    setDatos((prev) =>
      prev ? { ...prev, productos: prev.productos.map((p) => (p.productId === fila.productId ? fila : p)) } : prev,
    );
    setExito(mensaje);
  }

  if (!datos) {
    return (
      <>
        {error && <Alert tone="danger" className="mb-4">{error}</Alert>}
        <Card className="overflow-hidden">
          <SkeletonTable cols={5} />
        </Card>
      </>
    );
  }

  const empresas = datos.empresas;
  const visibles = filtrados.slice(0, LIMITE);

  return (
    <>
      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}
      {exito && <Alert tone="good" className="mb-4">{exito}</Alert>}
      <Card className="overflow-hidden">
        <div className="flex flex-col gap-2 border-b border-slate-100 p-4 sm:flex-row sm:items-center">
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              placeholder="Buscar por SKU o nombre…"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              className={`${inputClass} pl-9`}
            />
          </div>
          <select
            value={filtro}
            onChange={(e) => setFiltro(e.target.value as Filtro)}
            aria-label="Filtrar productos"
            className={`${inputClass} sm:w-48`}
          >
            <option value="">Todos</option>
            <option value="conMargen">Con margen</option>
            <option value="sinMargen">Sin margen</option>
            <option value="sinCompra">Sin compra en soles</option>
          </select>
        </div>
        {filtrados.length === 0 ? (
          <EmptyState icon={Search} title="No hay productos para esta búsqueda" />
        ) : (
          <div className="overflow-x-auto">
            <table className="tabla">
              <thead>
                <tr className="border-b border-slate-200 cabecera-tabla">
                  <th className="px-4 py-2.5">Producto</th>
                  <th className="px-3 py-2.5 text-right">Último costo</th>
                  <th className="px-3 py-2.5 text-right">Margen</th>
                  <th className="px-3 py-2.5 text-right">Utilidad bruta</th>
                  <th className="px-3 py-2.5 text-right">Precio de venta</th>
                  {datos.puedeEditar && <th className="px-3 py-2.5" />}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {visibles.map((p) => {
                  const valores = empresas.map((e) => p.precios[e.companyId] ?? null);
                  const iguales = valores.every((v) => v === valores[0]);
                  return (
                    <tr key={p.productId} className="text-slate-700">
                      <td className="col-flex px-4 py-2.5" title={p.nombre}>
                        <span className="font-mono text-xs text-slate-500">{p.sku}</span> {p.nombre}
                      </td>
                      <td
                        className="px-3 py-2.5 text-right tabular-nums"
                        title={origenDelCosto(p)}
                      >
                        {p.costo != null ? (
                          <>
                            {solesCosto.format(p.costo)}
                            {p.origenCosto === "REFERENCIA" && (
                              <span className="block text-xs text-slate-400">Hoja de Logística</span>
                            )}
                          </>
                        ) : (
                          <span className="text-xs text-slate-400">
                            {p.monedaCompra && p.monedaCompra !== "PEN" ? `Compra en ${p.monedaCompra}` : "Sin compra"}
                          </span>
                        )}
                      </td>
                      <td className="px-3 py-2.5 text-right tabular-nums">
                        {p.margen != null ? (
                          <>
                            {pct.format(p.margen)} %
                            <span className="block text-xs text-slate-500">
                              {p.base === "COMPRA" ? "sobre compra" : "sobre venta"}
                            </span>
                          </>
                        ) : (
                          <span className="text-xs text-slate-400">A mano</span>
                        )}
                      </td>
                      <td className="px-3 py-2.5 text-right tabular-nums">
                        <Rentabilidad costo={p.costo} venta={iguales ? valores[0] : null} />
                      </td>
                      <td className="px-3 py-2.5 text-right tabular-nums">
                        {iguales ? (
                          valores[0] != null ? soles.format(valores[0]) : <span className="text-xs text-amber-600">Sin precio</span>
                        ) : (
                          empresas.map((e, i) => (
                            <span key={e.companyId} className="block text-xs">
                              {e.code} {valores[i] != null ? soles.format(valores[i]) : "sin precio"}
                            </span>
                          ))
                        )}
                      </td>
                      {datos.puedeEditar && (
                        <td className="px-3 py-2.5 text-right">
                          <Button variant="secondary" size="sm" onClick={() => setEditando(p)}>
                            Margen
                          </Button>
                        </td>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
            {filtrados.length > LIMITE && (
              <p className="px-4 py-3 text-xs text-slate-500">
                Se muestran {LIMITE} de {filtrados.length}. Usa el buscador para ver los demás.
              </p>
            )}
          </div>
        )}
      </Card>
      {editando && (
        <DialogoMargen
          producto={editando}
          empresas={empresas.map((e) => e.code).join(" y ")}
          onCerrar={() => setEditando(null)}
          onGuardado={(fila, mensaje) => {
            setEditando(null);
            actualizar(fila, mensaje);
          }}
        />
      )}
    </>
  );
}

function DialogoMargen({
  producto,
  empresas,
  onCerrar,
  onGuardado,
}: {
  producto: MargenProducto;
  empresas: string;
  onCerrar: () => void;
  onGuardado: (fila: MargenProducto, mensaje: string) => void;
}) {
  const confirmar = useConfirmar();
  const [valor, setValor] = useState(producto.margen == null ? "" : String(producto.margen));
  const [base, setBase] = useState<BaseMargen>(producto.base ?? "COMPRA");
  const [error, setError] = useState<string | null>(null);
  const [guardando, setGuardando] = useState(false);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onCerrar();
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [onCerrar]);

  const margen = valor.trim() === "" ? null : Number(valor);
  const venta = precioConMargen(producto.costo, margen, base);

  async function guardar(e: React.FormEvent) {
    e.preventDefault();
    if (margen == null || !Number.isFinite(margen) || margen < 0) {
      setError("Ingresa el porcentaje de margen.");
      return;
    }
    if (base === "VENTA" && margen >= 100) {
      setError("Sobre el precio de venta, el margen debe ser menor que 100 %.");
      return;
    }
    setGuardando(true);
    setError(null);
    const res = await fijarMargen(producto.productId, margen, base);
    setGuardando(false);
    if (!res.ok || !res.result) {
      setError(res.message);
      return;
    }
    onGuardado(
      res.result,
      res.result.costo == null
        ? `${producto.sku}: margen guardado. El precio se calculará con la primera compra en soles.`
        : `${producto.sku}: margen guardado.`,
    );
  }

  async function quitar() {
    const ok = await confirmar({
      titulo: `Quitar el margen de ${producto.sku}`,
      mensaje: "El precio de venta actual se queda y desde ahora se registra a mano.",
      confirmar: "Quitar margen",
    });
    if (!ok) return;
    setGuardando(true);
    const res = await quitarMargen(producto.productId);
    setGuardando(false);
    if (!res.ok || !res.result) {
      setError(res.message);
      return;
    }
    onGuardado(res.result, `${producto.sku}: margen quitado.`);
  }

  return createPortal(
    <div
      className="animate-capa-in fixed inset-0 z-[60] flex items-center justify-center bg-slate-900/30 p-4"
      onMouseDown={(e) => e.target === e.currentTarget && onCerrar()}
    >
      <form
        role="dialog"
        aria-modal="true"
        aria-labelledby="dialogo-margen-titulo"
        onSubmit={guardar}
        className="w-full max-w-md rounded-xl border border-slate-200 bg-white p-5 shadow-flotante"
      >
        <h2 id="dialogo-margen-titulo" className="font-semibold text-slate-900">
          Margen · {producto.sku}
        </h2>
        <p className="mt-1 truncate text-sm text-slate-500" title={producto.nombre}>
          {producto.nombre}
        </p>

        <div role="radiogroup" aria-label="Base del margen" className="mt-4 flex rounded-md border border-slate-200 p-0.5">
          {(["COMPRA", "VENTA"] as const).map((b) => (
            <button
              key={b}
              type="button"
              role="radio"
              aria-checked={base === b}
              onClick={() => setBase(b)}
              className={`flex-1 rounded px-2.5 py-1.5 text-sm font-medium ${
                base === b ? "bg-slate-900 text-white" : "text-slate-600 hover:bg-slate-100"
              }`}
            >
              {b === "COMPRA" ? "Sobre precio de compra" : "Sobre precio de venta"}
            </button>
          ))}
        </div>

        <Field label="Margen de ganancia" className="mt-4">
          <div className="flex items-center gap-2">
            <CampoNumero
              decimales={2}
              maxEnteros={4}
              autoFocus
              value={valor}
              onChange={(v) => setValor(v)}
              className={`${inputClass} w-full tabular-nums`}
            />
            <span className="shrink-0 text-sm text-slate-500">%</span>
          </div>
        </Field>

        <dl className="mt-4 grid grid-cols-2 gap-x-4 gap-y-1.5 rounded-lg bg-slate-50 p-3 text-sm">
          <dt className="text-slate-500">Último costo (sin IGV)</dt>
          <dd className="text-right tabular-nums">{producto.costo != null ? soles.format(producto.costo) : "Sin compra en soles"}</dd>
          <dt className="text-slate-500">Utilidad bruta</dt>
          <dd className="text-right tabular-nums">
            {venta != null && producto.costo != null ? soles.format(venta - producto.costo) : "—"}
          </dd>
          <dt className="font-medium text-slate-700">Precio a {empresas}</dt>
          <dd className="text-right font-medium tabular-nums text-slate-900">{venta != null ? soles.format(venta) : "—"}</dd>
        </dl>

        {error && <p className="mt-2 text-xs text-rose-600">{error}</p>}
        <div className="mt-5 flex items-center justify-end gap-2">
          {producto.margen != null && (
            <Button variant="ghost" className="mr-auto" onClick={quitar} disabled={guardando}>
              Quitar margen
            </Button>
          )}
          <Button variant="ghost" onClick={onCerrar}>
            Cancelar
          </Button>
          <Button type="submit" loading={guardando}>
            Guardar
          </Button>
        </div>
      </form>
    </div>,
    document.body,
  );
}
