import { memo, useCallback, useEffect, useMemo, useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { Repeat, X } from "lucide-react";
import {
  anularPresupuesto,
  catalogoPresupuesto,
  decidirPresupuesto,
  descargarPresupuestoExcel,
  emitirPresupuesto,
  guardarLineas,
  modificarPresupuesto,
  obtenerPresupuesto,
  reenviarHojaPyc,
} from "../api/presupuestos";
import { useAuth } from "../auth/AuthContext";
import type { ApiResponse } from "../api/http";
import type { PresupuestoDetalle as Detalle, ProductoPresupuesto } from "../api/types";
import { useEnVivo } from "../realtime/useEnVivo";
import BotonDescarga from "../components/BotonDescarga";
import EstadoBadge from "../components/EstadoBadge";
import PresupuestoEstadoBadge from "../components/PresupuestoEstadoBadge";
import BuscadorSku from "../components/presupuestos/BuscadorSku";
import CumplimientoPresupuesto from "../components/presupuestos/CumplimientoPresupuesto";
import ExcepcionesPresupuesto from "../components/presupuestos/ExcepcionesPresupuesto";
import { etiquetaPeriodo, mesesDelSemestre, soles } from "../components/presupuestos/formato";
import Alert from "../components/ui/Alert";
import Badge from "../components/ui/Badge";
import Button from "../components/ui/Button";
import { Card, CardBody } from "../components/ui/Card";
import { useConfirmar } from "../components/ui/Confirmacion";
import { inputClass } from "../components/ui/Field";
import MenuAcciones, { type AccionMenu } from "../components/ui/MenuAcciones";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton, SkeletonTable } from "../components/ui/Skeleton";

import CampoNumero from "../components/ui/CampoNumero";
/** Partida en edicion: las cantidades se editan como texto. */
interface Borrador {
  productId: string;
  sku: string;
  nombre: string;
  familia: string;
  unidad: string;
  precio: number | null;
  meses: string[];
  /** Lo que el proyecto ya tiene del SKU (DEC-L120). */
  stock: string;
}

const ACCION: Record<string, string> = {
  CREAR: "Creado",
  EMITIR: "Emitido",
  OBSERVAR: "Observado",
  APROBAR: "Aprobado",
  MODIFICAR: "Observado para modificar",
  ANULAR: "Anulado",
};

const cantidad = new Intl.NumberFormat("es-PE", { maximumFractionDigits: 3 });

/** DEC-L120: lo requerido en el semestre que el stock inicial del proyecto no cubre. */
function PorCubrir({ requerido, stock }: { requerido: number; stock: number }) {
  if (requerido <= 0) return <span className="text-slate-300">—</span>;
  const falta = requerido - stock;
  if (falta > 0) return <>{cantidad.format(falta)}</>;
  return (
    <span
      className="text-xs font-medium text-emerald-700"
      title={falta < 0 ? `Sobran ${cantidad.format(-falta)}` : undefined}
    >
      Cubierto
    </span>
  );
}

function fmtFechaHora(iso: string | null): string {
  if (!iso) return "—";
  return new Date(iso).toLocaleString("es-PE", { dateStyle: "short", timeStyle: "short" });
}

/**
 * Fila de una partida en edicion. Memorizada: al escribir una cantidad solo se
 * redibuja su fila, no las 6 celdas de cada partida de la tabla.
 */
const FilaBorrador = memo(function FilaBorrador({
  b,
  semestre,
  conPrecios,
  onCambiar,
  onStock,
  onRepetir,
  onQuitar,
}: {
  b: Borrador;
  semestre: number;
  conPrecios: boolean;
  onCambiar: (productId: string, mes: number, valor: string) => void;
  onStock: (productId: string, valor: string) => void;
  onRepetir: (productId: string) => void;
  onQuitar: (productId: string) => void;
}) {
  const meses = mesesDelSemestre(semestre);
  const total = b.meses.reduce((s, q) => s + (Number(q) || 0), 0);
  const hayBase = b.meses.some((q) => Number(q) > 0);
  return (
    <tr>
      <td className="max-w-64 px-4 py-2">
        <div className="font-mono text-xs text-slate-600">{b.sku}</div>
        <div className="truncate text-xs text-slate-500" title={b.nombre}>{b.nombre}</div>
      </td>
      <td className="px-1 py-2">
        <CampoNumero
          decimales={0}
          aria-label={`${b.sku} stock inicial`}
          value={b.stock}
          onChange={(v) => onStock(b.productId, v)}
          className={`${inputClass} w-20 px-2 text-right tabular-nums`}
        />
      </td>
      {b.meses.map((q, m) => (
        <td key={m} className="px-1 py-2">
          <div className="flex items-center gap-1">
            <CampoNumero
              decimales={0}
              aria-label={`${b.sku} ${meses[m]}`}
              value={q}
              onChange={(v) => onCambiar(b.productId, m, v)}
              className={`${inputClass} w-20 px-2 text-right tabular-nums`}
            />
            {m === 0 && (
              <button
                type="button"
                disabled={!hayBase}
                title="Repetir en todos los meses"
                aria-label={`Repetir la cantidad de ${b.sku} en todos los meses`}
                onClick={() => onRepetir(b.productId)}
                className="text-slate-400 hover:text-brand-700 disabled:opacity-40 disabled:hover:text-slate-400"
              >
                <Repeat className="size-4" />
              </button>
            )}
          </div>
        </td>
      ))}
      <td className="px-3 py-2 text-right tabular-nums text-slate-700">
        {cantidad.format(total)} <span className="text-xs text-slate-400">{b.unidad}</span>
      </td>
      <td className="px-3 py-2 text-right tabular-nums text-slate-700">
        <PorCubrir requerido={total} stock={Number(b.stock) || 0} />
      </td>
      {conPrecios && (
        <>
          <td className="px-3 py-2 text-right tabular-nums text-slate-600">
            {b.precio == null ? <span className="text-xs text-amber-600">Sin precio</span> : soles.format(b.precio)}
          </td>
          <td className="px-4 py-2 text-right tabular-nums text-slate-700">
            {b.precio == null ? "—" : soles.format(b.precio * total)}
          </td>
        </>
      )}
      <td className="px-2 py-2">
        <button
          type="button"
          aria-label={`Quitar ${b.sku}`}
          onClick={() => onQuitar(b.productId)}
          className="text-slate-400 hover:text-rose-600"
        >
          <X className="size-4" />
        </button>
      </td>
    </tr>
  );
});

export default function PresupuestoDetalle() {
  const { id } = useParams<{ id: string }>();
  const [searchParams] = useSearchParams();
  const confirmar = useConfirmar();
  const { tieneAlgunRol } = useAuth();
  const [detalle, setDetalle] = useState<Detalle | null>(null);
  const [cargando, setCargando] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [exito, setExito] = useState<string | null>(searchParams.get("msg"));
  const [procesando, setProcesando] = useState(false);
  const [borrador, setBorrador] = useState<Borrador[] | null>(null);
  const [catalogo, setCatalogo] = useState<ProductoPresupuesto[] | null>(null);
  const [vista, setVista] = useState<"programacion" | "cumplimiento">("programacion");
  const [cambioEnVivo, setCambioEnVivo] = useState(false);

  useEffect(() => {
    if (!id) return;
    obtenerPresupuesto(id)
      .then((res) => {
        if (res.ok) setDetalle(res.result);
        else setError(res.message);
      })
      .finally(() => setCargando(false));
  }, [id]);

  // DEC-L121: lo aprobó, observó o emitió otra persona: se actualiza sin recargar. Si cambió
  // el estado, se avisa; la programación en edición no se toca (vive en `borrador`).
  useEnVivo(["presupuestos", "requerimientos"], () => {
    if (!id) return;
    obtenerPresupuesto(id).then((res) => {
      if (!res.ok || !res.result) return;
      const nuevo = res.result;
      setDetalle((prev) => {
        if (prev && prev.estado !== nuevo.estado) setCambioEnVivo(true);
        return nuevo;
      });
    });
  });

  const excluir = useMemo(() => new Set(borrador?.map((b) => b.productId)), [borrador]);

  // Fijas para que FilaBorrador (memorizada) solo se redibuje en la fila que cambia.
  const cambiarCantidad = useCallback((productId: string, mes: number, valor: string) => {
    setBorrador((prev) =>
      prev!.map((x) =>
        x.productId === productId ? { ...x, meses: x.meses.map((y, j) => (j === mes ? valor : y)) } : x,
      ),
    );
  }, []);
  const cambiarStock = useCallback((productId: string, valor: string) => {
    setBorrador((prev) => prev!.map((x) => (x.productId === productId ? { ...x, stock: valor } : x)));
  }, []);
  /** Copia la primera cantidad escrita a los 6 meses: casi siempre se pide lo mismo. */
  const repetirMeses = useCallback((productId: string) => {
    setBorrador((prev) =>
      prev!.map((x) => {
        if (x.productId !== productId) return x;
        const base = x.meses.find((q) => Number(q) > 0);
        return base ? { ...x, meses: x.meses.map(() => base) } : x;
      }),
    );
  }, []);
  const quitarPartida = useCallback((productId: string) => {
    setBorrador((prev) => prev!.filter((x) => x.productId !== productId));
  }, []);

  /** Ejecuta una accion que devuelve el detalle actualizado. */
  async function ejecutar(accion: () => Promise<ApiResponse<Detalle>>) {
    setProcesando(true);
    setError(null);
    setExito(null);
    const res = await accion();
    setProcesando(false);
    if (res.ok && res.result) {
      setDetalle(res.result);
      setExito(res.message);
      return true;
    }
    setError(res.message);
    return false;
  }

  function editar(d: Detalle) {
    setBorrador(
      d.lineas.map((l) => ({
        productId: l.productId,
        sku: l.sku,
        nombre: l.nombre,
        familia: l.familia,
        unidad: l.unidad,
        precio: l.precio,
        meses: l.meses.map((q) => String(Number(q))),
        stock: String(Number(l.stockInicial ?? 0)),
      })),
    );
    if (!catalogo && id) {
      catalogoPresupuesto(id).then((res) => {
        if (res.ok) setCatalogo(res.result ?? []);
        else setError(res.message);
      });
    }
  }

  async function guardar() {
    if (!id || !borrador) return;
    const lineas = borrador.map((b) => ({
      productId: b.productId,
      meses: b.meses.map((q) => Number(q || 0)),
      stockInicial: Number(b.stock || 0),
    }));
    if (lineas.some((l) => [...l.meses, l.stockInicial].some((q) => !Number.isFinite(q) || q < 0))) {
      setError("Ingresa cantidades mayores o iguales a cero.");
      return;
    }
    if (await ejecutar(() => guardarLineas(id, lineas))) setBorrador(null);
  }

  async function observar() {
    if (!id) return;
    const r = await confirmar({ titulo: "¿Observar el presupuesto?", confirmar: "Observar", motivo: "Motivo de la observación" });
    if (r) await ejecutar(() => decidirPresupuesto(id, "OBSERVADO", r.motivo));
  }

  async function anular() {
    if (!id) return;
    const r = await confirmar({ titulo: "¿Anular el presupuesto?", confirmar: "Anular", peligro: true, motivo: "Motivo de la anulación" });
    if (r) await ejecutar(() => anularPresupuesto(id, r.motivo));
  }

  /** DEC-L123: la versión vigente vuelve a la hoja de Google de PyC. */
  async function reenviarHoja() {
    if (!id) return;
    setProcesando(true);
    setError(null);
    setExito(null);
    const res = await reenviarHojaPyc(id);
    setProcesando(false);
    if (res.ok) setExito(res.message);
    else setError(res.message);
  }

  async function emitir(d: Detalle) {
    if (!id) return;
    const ok = await confirmar({
      titulo: "¿Emitir el presupuesto?",
      mensaje: `Pasa a aprobación con ${d.lineas.length} ${d.lineas.length === 1 ? "partida" : "partidas"}.${
        d.lineasSinPrecio > 0 ? ` ${d.lineasSinPrecio} sin precio: se completa cuando Logística o PyC lo registren.` : ""
      }`,
      confirmar: "Emitir",
    });
    if (ok) await ejecutar(() => emitirPresupuesto(id));
  }

  async function modificar() {
    if (!id) return;
    const r = await confirmar({
      titulo: "¿Observar el presupuesto aprobado?",
      mensaje: "Vuelve al solicitante para corregirlo. La versión aprobada sigue rigiendo hasta que se apruebe la nueva.",
      confirmar: "Observar",
      motivo: "Qué debe corregir",
    });
    if (r) await ejecutar(() => modificarPresupuesto(id, r.motivo));
  }

  if (cargando) {
    return (
      <div>
        <Skeleton className="mb-4 h-4 w-32" />
        <Skeleton className="mb-6 h-8 w-64" />
        <Card className="mb-4">
          <CardBody className="grid gap-4 sm:grid-cols-4">
            {[0, 1, 2, 3].map((i) => (
              <Skeleton key={i} className="h-10 w-full" />
            ))}
          </CardBody>
        </Card>
        <Card className="overflow-hidden">
          <SkeletonTable cols={8} />
        </Card>
      </div>
    );
  }
  if (!detalle) return error ? <Alert tone="danger">{error}</Alert> : null;

  const d = detalle;
  const meses = mesesDelSemestre(d.semestre);
  const editando = borrador !== null;
  const menu: AccionMenu[] = [];
  if (d.versionVigente != null && tieneAlgunRol("PYC", "ADMIN")) {
    menu.push({ label: "Reenviar a la hoja de PyC", disabled: procesando, onClick: reenviarHoja });
  }
  if (d.permisos.anular) menu.push({ label: "Anular presupuesto", peligro: true, disabled: procesando, onClick: anular });

  return (
    <div>
      <PageHeader
        title={<span className="font-mono">{d.codigo}</span>}
        subtitle={
          <>
            {d.empresa} · {d.cecoCode} {d.cecoNombre} · {etiquetaPeriodo(d.anio, d.semestre)}
          </>
        }
        backTo="/presupuestos"
        backLabel="Presupuestos"
        actions={
          <>
            {d.controlObligatorio && <Badge tone="azul">Control obligatorio</Badge>}
            <PresupuestoEstadoBadge estado={d.estado} />
          </>
        }
      />

      <div className="mb-4 flex flex-col gap-3">
        {exito && <Alert tone="good">{exito}</Alert>}
        {cambioEnVivo && !exito && <Alert tone="good">El estado de este presupuesto acaba de cambiar.</Alert>}
        {error && <Alert tone="danger">{error}</Alert>}
        {d.periodoCerrado && <Alert tone="info">Periodo cerrado: solo consulta.</Alert>}
        {(d.estado === "OBSERVADO" || d.estado === "ANULADO") && d.motivoDecision && (
          <Alert tone="danger">
            {d.estado === "OBSERVADO" ? "Observado" : "Anulado"}: {d.motivoDecision}
          </Alert>
        )}
        {d.estado === "MODIFICADO" && d.motivoDecision && <Alert tone="danger">Observado: {d.motivoDecision}</Alert>}
        {(d.estado === "MODIFICADO" || d.estado === "OBSERVADO") && d.versionVigente && (
          <Alert tone="info">Rige la versión {d.versionVigente} aprobada hasta que se apruebe la nueva.</Alert>
        )}
      </div>

      {(d.permisos.decidir || d.permisos.editar || d.permisos.modificar || menu.length > 0) && (
        <Card className="mb-4">
          <CardBody className="flex flex-wrap items-center gap-2">
            {d.permisos.decidir ? (
              <>
                <Button loading={procesando} onClick={() => ejecutar(() => decidirPresupuesto(d.id, "APROBADO"))}>
                  Aprobar
                </Button>
                <Button variant="ghost" disabled={procesando} onClick={observar}>
                  Observar
                </Button>
              </>
            ) : editando ? (
              <>
                <Button loading={procesando} onClick={guardar}>
                  Guardar programación
                </Button>
                <Button variant="ghost" disabled={procesando} onClick={() => setBorrador(null)}>
                  Cancelar
                </Button>
              </>
            ) : d.permisos.editar ? (
              <>
                {d.permisos.emitir && (
                  <Button loading={procesando} onClick={() => emitir(d)}>
                    Emitir
                  </Button>
                )}
                <Button variant={d.permisos.emitir ? "ghost" : "primary"} disabled={procesando} onClick={() => editar(d)}>
                  {d.lineas.length === 0 ? "Programar partidas" : "Editar programación"}
                </Button>
              </>
            ) : d.permisos.modificar ? (
              <Button variant="ghost" loading={procesando} onClick={modificar}>
                Observar para modificar
              </Button>
            ) : null}
            {!editando && <MenuAcciones acciones={menu} />}
          </CardBody>
        </Card>
      )}

      <Card className="mb-4">
        <CardBody className="grid gap-4 sm:grid-cols-4">
          <div>
            <div className="rotulo">Solicitante</div>
            <div className="mt-1 text-sm text-slate-700">{d.solicitante}</div>
          </div>
          <div>
            <div className="rotulo">Aprobador</div>
            <div className="mt-1 text-sm text-slate-700">{d.aprobador ?? "Se asigna al emitir"}</div>
          </div>
          <div>
            <div className="rotulo">Versión vigente</div>
            <div className="mt-1 text-sm text-slate-700">
              {d.versionVigente ? (
                <>
                  v{d.versionVigente}{" "}
                  <span className="text-xs text-slate-400">
                    · {fmtFechaHora(d.aprobadoEn)} · {d.aprobadoPor}
                  </span>
                </>
              ) : (
                "Sin aprobar"
              )}
            </div>
          </div>
          <div>
            <div className="rotulo">{d.conPrecios ? "Total PEN neto" : "Total estimado sin IGV"}</div>
            <div className="mt-1 text-sm font-medium tabular-nums text-slate-900">
              {d.total == null ? "—" : soles.format(d.total)}
              {d.lineasSinPrecio > 0 && (
                <span className="block text-xs font-normal text-amber-600">{d.lineasSinPrecio} SKU sin precio de venta</span>
              )}
            </div>
          </div>
          {d.observaciones && (
            <div className="sm:col-span-4">
              <div className="rotulo">Observaciones</div>
              <div className="mt-1 text-sm text-slate-700">{d.observaciones}</div>
            </div>
          )}
        </CardBody>
      </Card>

      <ExcepcionesPresupuesto excepciones={d.excepciones} />

      {d.versionVigente && !editando && (
        <div role="tablist" aria-label="Vista del presupuesto" className="mb-4 flex gap-1 border-b border-slate-200">
          {(["programacion", "cumplimiento"] as const).map((v) => (
            <button
              key={v}
              type="button"
              role="tab"
              aria-selected={vista === v}
              onClick={() => setVista(v)}
              className={`-mb-px border-b-2 px-3 py-2 text-sm font-medium ${
                vista === v ? "border-brand-700 text-slate-900" : "border-transparent text-slate-500 hover:text-slate-800"
              }`}
            >
              {v === "programacion" ? "Programación" : "Cumplimiento"}
            </button>
          ))}
        </div>
      )}

      {vista === "cumplimiento" && d.versionVigente && !editando ? (
        <div className="mb-4">
          <CumplimientoPresupuesto presupuestoId={d.id} />
        </div>
      ) : (
      <Card className="mb-4 overflow-hidden">
        <CardBody className="pb-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="rotulo">
              Partidas ({editando ? borrador.length : d.lineas.length})
              {!editando && d.conPrecios && d.lineas.some((l) => l.precioCongelado) && " · precios congelados al aprobar"}
            </div>
            {!editando && d.lineas.length > 0 && (
              <BotonDescarga tipo="excel" etiqueta="Excel" descargar={() => descargarPresupuestoExcel(d.id, d.codigo)} />
            )}
          </div>
          {editando && (
            <div className="mt-3 max-w-xl">
              <BuscadorSku
                conPrecios={d.conPrecios}
                productos={catalogo}
                excluir={excluir}
                onSeleccionar={(p) =>
                  setBorrador((prev) => [
                    ...(prev ?? []),
                    { ...p, meses: ["0", "0", "0", "0", "0", "0"], stock: "0" },
                  ])
                }
              />
            </div>
          )}
        </CardBody>
        {(editando ? borrador.length : d.lineas.length) === 0 ? (
          <p className="px-5 pb-5 text-sm text-slate-500">Todavía no hay partidas.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="tabla">
              <thead>
                <tr className="border-y border-slate-200 cabecera-tabla">
                  <th className="px-4 py-2.5">SKU</th>
                  <th className="px-2 py-2.5 text-right">Stock inicial</th>
                  {meses.map((m) => (
                    <th key={m} className="px-2 py-2.5 text-right">
                      {m}
                    </th>
                  ))}
                  <th className="px-3 py-2.5 text-right">Requerido</th>
                  <th className="px-3 py-2.5 text-right">Por cubrir</th>
                  {d.conPrecios && <th className="px-3 py-2.5 text-right">Precio</th>}
                  {d.conPrecios && <th className="px-4 py-2.5 text-right">Importe</th>}
                  {editando && <th className="px-2 py-2.5" />}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {editando
                  ? borrador.map((b) => (
                      <FilaBorrador
                        key={b.productId}
                        b={b}
                        semestre={d.semestre}
                        conPrecios={d.conPrecios}
                        onCambiar={cambiarCantidad}
                        onStock={cambiarStock}
                        onRepetir={repetirMeses}
                        onQuitar={quitarPartida}
                      />
                    ))
                  : d.lineas.map((l) => (
                      <tr key={l.productId}>
                        <td className="max-w-64 px-4 py-2.5">
                          <div className="font-mono text-xs text-slate-600">{l.sku}</div>
                          <div className="truncate text-xs text-slate-500" title={l.nombre}>{l.nombre}</div>
                        </td>
                        <td className="px-2 py-2.5 text-right tabular-nums text-slate-600">
                          {Number(l.stockInicial) === 0 ? <span className="text-slate-300">0</span> : cantidad.format(l.stockInicial)}
                        </td>
                        {l.meses.map((q, m) => (
                          <td key={m} className="px-2 py-2.5 text-right tabular-nums text-slate-600">
                            {Number(q) === 0 ? <span className="text-slate-300">0</span> : cantidad.format(q)}
                          </td>
                        ))}
                        <td className="px-3 py-2.5 text-right tabular-nums text-slate-700">
                          {cantidad.format(l.cantidad)} <span className="text-xs text-slate-400">{l.unidad}</span>
                        </td>
                        <td className="px-3 py-2.5 text-right tabular-nums text-slate-700">
                          <PorCubrir requerido={Number(l.cantidad)} stock={Number(l.stockInicial)} />
                        </td>
                        {d.conPrecios && (
                          <td className="px-3 py-2.5 text-right tabular-nums text-slate-600">
                            {l.precio == null ? <span className="text-xs text-amber-600">Sin precio</span> : soles.format(l.precio)}
                          </td>
                        )}
                        {d.conPrecios && (
                          <td className="px-4 py-2.5 text-right tabular-nums text-slate-700">
                            {l.importe == null ? "—" : soles.format(l.importe)}
                          </td>
                        )}
                      </tr>
                    ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      )}

      {d.requerimientos.length > 0 && (
        <details open className="group mb-4 rounded-xl border border-slate-200 bg-white">
          <summary className="cursor-pointer px-5 py-3 text-sm font-medium text-slate-700">
            Requerimientos generados ({d.requerimientos.length})
          </summary>
          <ul className="divide-y divide-slate-100 border-t border-slate-100">
            {d.requerimientos.map((r) => (
              <li key={r.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-5 py-2.5 text-sm">
                <span className="w-24 text-slate-700">{mesesDelSemestre(d.semestre)[r.mes - 1]}</span>
                <Link to={`/requerimientos/${r.id}`} className="font-mono text-xs text-brand-700 hover:underline">
                  {r.codigo}
                </Link>
                <span className="text-xs text-slate-500">
                  {r.items} {r.items === 1 ? "ítem" : "ítems"}
                </span>
                <span className="ml-auto">
                  <EstadoBadge estado={r.estado} />
                </span>
              </li>
            ))}
          </ul>
        </details>
      )}

      {d.historial.length > 0 && (
        <details className="group rounded-xl border border-slate-200 bg-white">
          <summary className="cursor-pointer px-5 py-3 text-sm font-medium text-slate-700">
            Historial ({d.historial.length})
          </summary>
          <ul className="flex flex-col gap-2 px-5 pb-4">
            {d.historial.map((h, i) => (
              <li key={i} className="text-sm text-slate-600">
                <span className="font-medium text-slate-800">{ACCION[h.accion] ?? h.accion}</span> · {h.usuario ?? "—"} ·{" "}
                <span className="text-xs text-slate-400">{fmtFechaHora(h.fecha)}</span>
                {h.motivo && <span className="block text-xs text-slate-500">{h.motivo}</span>}
              </li>
            ))}
          </ul>
        </details>
      )}
    </div>
  );
}
