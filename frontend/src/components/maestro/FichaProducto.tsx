import { useEffect, useState } from "react";
import { editarProducto, obtenerFichaProducto, type CambiosProducto } from "../../api/maestro";
import type { EstadoCodigo, FichaProducto as Ficha, ModoSerie, TipoCosto } from "../../api/types";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import { useConfirmar } from "../ui/Confirmacion";
import Field, { inputClass } from "../ui/Field";
import PanelLateral, { SeccionPanel } from "../ui/PanelLateral";
import { Skeleton } from "../ui/Skeleton";
import { solesCosto } from "../presupuestos/formato";
import { ETIQUETA_SERIE, ETIQUETA_TIPO_COSTO } from "./detalle";

const ETIQUETA_ESTADO: Record<EstadoCodigo, string> = {
  ACTIVO: "Activo",
  INACTIVO: "Inactivo",
  DESCONTINUADO: "Descontinuado",
};

interface Formulario {
  marca: string;
  modelo: string;
  tipoCosto: TipoCosto;
  critico: boolean;
  estado: EstadoCodigo;
  modoSerie: ModoSerie;
}

function desdeFicha(f: Ficha): Formulario {
  return {
    marca: f.marca ?? "",
    modelo: f.modelo ?? "",
    tipoCosto: f.tipoCosto,
    critico: f.critico,
    estado: f.estado,
    modoSerie: f.modoSerie,
  };
}

/** Precio de la última compra por proveedor (hoja de Logística, DEC-L130); el promedio es el costo sin OC. */
function PreciosUltimaCompra({ precios }: { precios: Ficha["preciosUltimaCompra"] }) {
  const promedio = precios.reduce((s, p) => s + p.precio, 0) / precios.length;
  return (
    <SeccionPanel titulo="Última compra (sin IGV)">
      <ul className="divide-y divide-slate-100 text-sm">
        {precios.map((p, i) => (
          <li key={`${p.ruc}-${p.variante}-${i}`} className="flex items-center gap-3 py-1.5">
            <span className="flex-1 truncate text-slate-700" title={p.proveedor ?? p.ruc ?? undefined}>
              {p.proveedor ?? `RUC ${p.ruc ?? "—"}`}
            </span>
            {p.variante && <span className="font-mono text-xs text-slate-400">{p.variante}</span>}
            <span className="tabular-nums text-slate-700">{solesCosto.format(p.precio)}</span>
          </li>
        ))}
      </ul>
      {precios.length > 1 && (
        <p className="mt-2 flex justify-between border-t border-slate-200 pt-2 text-sm font-medium text-slate-700">
          <span>Promedio</span>
          <span className="tabular-nums">{solesCosto.format(promedio)}</span>
        </p>
      )}
    </SeccionPanel>
  );
}

/** Ficha del producto en el maestro (DEC-L124): marca, modelo, tipo, criticidad, serie y estado. */
export default function FichaProducto({
  productId,
  onGuardado,
  onCerrar,
}: {
  productId: string;
  onGuardado: (mensaje: string, estado: EstadoCodigo) => void;
  onCerrar: () => void;
}) {
  const confirmar = useConfirmar();
  const [ficha, setFicha] = useState<Ficha | null>(null);
  const [form, setForm] = useState<Formulario | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [guardando, setGuardando] = useState(false);

  useEffect(() => {
    obtenerFichaProducto(productId).then((res) => {
      if (res.ok && res.result) {
        setFicha(res.result);
        setForm(desdeFicha(res.result));
      } else setError(res.message);
    });
  }, [productId]);

  function cambiar<K extends keyof Formulario>(campo: K, valor: Formulario[K]) {
    setForm((f) => (f ? { ...f, [campo]: valor } : f));
  }

  async function onGuardar(e: React.FormEvent) {
    e.preventDefault();
    if (!ficha || !form) return;
    const cambios: CambiosProducto = {};
    if (form.marca.trim() !== (ficha.marca ?? "")) cambios.marca = form.marca;
    if (form.modelo.trim() !== (ficha.modelo ?? "")) cambios.modelo = form.modelo;
    if (form.tipoCosto !== ficha.tipoCosto) cambios.tipoCosto = form.tipoCosto;
    if (form.critico !== ficha.critico) cambios.critico = form.critico;
    if (form.modoSerie !== ficha.modoSerie) cambios.modoSerie = form.modoSerie;
    if (form.estado !== ficha.estado) cambios.estado = form.estado;
    if (Object.keys(cambios).length === 0) {
      onCerrar();
      return;
    }

    if (cambios.estado && cambios.estado !== "ACTIVO") {
      const descontinuar = cambios.estado === "DESCONTINUADO";
      const r = await confirmar({
        titulo: `¿${descontinuar ? "Descontinuar" : "Inactivar"} ${ficha.skuBase}?`,
        mensaje: "Dejará de aparecer al crear requerimientos.",
        confirmar: descontinuar ? "Descontinuar" : "Inactivar",
        peligro: true,
        motivo: descontinuar ? "Motivo" : undefined,
      });
      if (!r) return;
      if (descontinuar) cambios.motivo = r.motivo;
    } else if (cambios.modoSerie && ficha.stockFisico > 0) {
      const r = await confirmar({
        titulo: `¿Cambiar la serie de ${ficha.skuBase}?`,
        mensaje: `Hay ${ficha.stockFisico} ${ficha.unidad} en el almacén.`,
        confirmar: "Cambiar",
      });
      if (!r) return;
    }

    setGuardando(true);
    setError(null);
    try {
      const res = await editarProducto(productId, cambios);
      if (res.ok) onGuardado(`${ficha.skuBase} actualizado.`, form.estado);
      else setError(res.message);
    } finally {
      setGuardando(false);
    }
  }

  return (
    <PanelLateral
      titulo={ficha ? ficha.nombre : "Ficha del producto"}
      subtitulo={ficha ? `${ficha.skuBase} · ${ficha.familia} · ${ficha.unidad}` : undefined}
      onCerrar={onCerrar}
      pie={
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onCerrar}>
            Cancelar
          </Button>
          <Button type="submit" form="ficha-producto" loading={guardando} disabled={!form}>
            Guardar
          </Button>
        </div>
      }
    >
      {error && (
        <div className="px-5 pt-4">
          <Alert tone="danger">{error}</Alert>
        </div>
      )}
      {!form || !ficha ? (
        !error && (
          <div className="flex flex-col gap-4 px-5 py-4">
            {[0, 1, 2, 3].map((k) => (
              <Skeleton key={k} className="h-10 w-full" />
            ))}
          </div>
        )
      ) : (
        <form id="ficha-producto" onSubmit={onGuardar}>
          <SeccionPanel titulo="Identificación">
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Marca">
                <input
                  value={form.marca}
                  onChange={(e) => cambiar("marca", e.target.value)}
                  maxLength={80}
                  placeholder="Sin marca"
                  className={`${inputClass} w-full`}
                />
              </Field>
              <Field label="Modelo">
                <input
                  value={form.modelo}
                  onChange={(e) => cambiar("modelo", e.target.value)}
                  maxLength={120}
                  placeholder="Sin modelo"
                  className={`${inputClass} w-full`}
                />
              </Field>
            </div>
          </SeccionPanel>

          <SeccionPanel titulo="Control">
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Tipo">
                <select
                  value={form.tipoCosto}
                  onChange={(e) => cambiar("tipoCosto", e.target.value as TipoCosto)}
                  className={`${inputClass} w-full`}
                >
                  {(Object.keys(ETIQUETA_TIPO_COSTO) as TipoCosto[]).map((t) => (
                    <option key={t} value={t}>
                      {ETIQUETA_TIPO_COSTO[t]}
                    </option>
                  ))}
                </select>
              </Field>
              <Field label="Número de serie">
                <select
                  value={form.modoSerie}
                  onChange={(e) => cambiar("modoSerie", e.target.value as ModoSerie)}
                  className={`${inputClass} w-full`}
                >
                  {(Object.keys(ETIQUETA_SERIE) as ModoSerie[]).map((m) => (
                    <option key={m} value={m}>
                      {ETIQUETA_SERIE[m]}
                    </option>
                  ))}
                </select>
              </Field>
              <Field label="Estado del código">
                <select
                  value={form.estado}
                  onChange={(e) => cambiar("estado", e.target.value as EstadoCodigo)}
                  className={`${inputClass} w-full`}
                >
                  {(Object.keys(ETIQUETA_ESTADO) as EstadoCodigo[]).map((s) => (
                    <option key={s} value={s}>
                      {ETIQUETA_ESTADO[s]}
                    </option>
                  ))}
                </select>
              </Field>
              <label className="flex cursor-pointer items-center gap-2 self-end pb-2 text-sm text-slate-700">
                <input
                  type="checkbox"
                  checked={form.critico}
                  onChange={(e) => cambiar("critico", e.target.checked)}
                  className="size-4 rounded border-slate-300 accent-brand-700"
                />
                Producto crítico
              </label>
            </div>
          </SeccionPanel>

          {ficha.preciosUltimaCompra.length > 0 && <PreciosUltimaCompra precios={ficha.preciosUltimaCompra} />}

          <SeccionPanel titulo="Variantes">
            <ul className="divide-y divide-slate-100 text-sm">
              {ficha.variantes.map((v) => (
                <li key={v.variantId} className="flex items-center gap-3 py-1.5">
                  <span className="font-mono text-xs text-slate-600">{v.codigo}</span>
                  <span className="flex-1 truncate text-slate-700">{v.atributo ?? "—"}</span>
                  {v.codigoAnterior && (
                    <span className="font-mono text-xs text-slate-400" title="Código del sistema anterior">
                      {v.codigoAnterior}
                    </span>
                  )}
                </li>
              ))}
            </ul>
          </SeccionPanel>
        </form>
      )}
    </PanelLateral>
  );
}
