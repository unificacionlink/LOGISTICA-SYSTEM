import { Fragment, useEffect, useState } from "react";
import { useEnVivo } from "../realtime/useEnVivo";
import { Link, useNavigate, useParams } from "react-router-dom";
import { Eye, PackageCheck } from "lucide-react";
import { crearNotaInventario, obtenerDespacho, type CrearNotaInput } from "../api/almacen";
import { vistaPreviaNota } from "../api/documentos";
import { useVerDocumento } from "../components/documentos/visor";
import type { DespachoRequerimiento, EstadoBien, SerieElegida } from "../api/types";
import SelectorSeries from "../components/almacen/SelectorSeries";
import { unidadesElegidas } from "../components/almacen/series";
import { llevaSerie } from "../components/almacen/series";
import { EnvioBadge, NotaBadge } from "../components/AlmacenBadges";
import { fmtCantidad, fmtFecha } from "../components/formato";
import EstadoBadge from "../components/EstadoBadge";
import Alert from "../components/ui/Alert";
import Button from "../components/ui/Button";
import { Card, CardBody } from "../components/ui/Card";
import Field, { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton } from "../components/ui/Skeleton";

import CampoNumero from "../components/ui/CampoNumero";
const labelClass = "rotulo";

export default function AlmacenDespacho() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const [datos, setDatos] = useState<DespachoRequerimiento | null>(null);
  const [cargando, setCargando] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [guardando, setGuardando] = useState(false);

  const [cantidades, setCantidades] = useState<Record<string, string>>({});
  const [bultos, setBultos] = useState("");
  const [estadoBien, setEstadoBien] = useState<EstadoBien>("NUEVO");
  const [comentarios, setComentarios] = useState("");
  /** DEC-L125: series elegidas por item del requerimiento. */
  const [elegidas, setElegidas] = useState<Record<string, SerieElegida[]>>({});
  const verDocumento = useVerDocumento();

  useEffect(() => {
    if (!id) return;
    obtenerDespacho(id)
      .then((res) => {
        if (res.ok && res.result) {
          setDatos(res.result);
          // Por defecto se propone despachar todo lo reservado.
          const iniciales: Record<string, string> = {};
          for (const it of res.result.items) {
            if (it.qtyPorDespachar > 0) iniciales[it.requestItemId] = String(Number(it.qtyPorDespachar));
          }
          setCantidades(iniciales);
        } else {
          setError(res.message);
        }
      })
      .finally(() => setCargando(false));
  }, [id]);

  // DEC-L121: stock y reservas al día; las cantidades que el usuario escribe se conservan.
  useEnVivo(["almacen", "requerimientos", "stock", "compras"], () => {
    if (!id) return;
    obtenerDespacho(id).then((res) => res.ok && res.result && setDatos(res.result));
  }, { pausar: guardando });

  /** Lo que se va a emitir, validado; null (con el error a la vista) si falta algo. */
  function armarNota(): CrearNotaInput | null {
    if (!datos) return null;
    setError(null);

    const items: { requestItemId: string; qty: number; series?: SerieElegida[] }[] = [];
    for (const it of datos.items) {
      const valor = cantidades[it.requestItemId];
      if (valor === undefined || valor === "") continue;
      const qty = Number(valor);
      if (Number.isNaN(qty) || qty < 0) {
        setError(`Cantidad inválida para ${it.codigoVariante ?? it.skuBase}.`);
        return null;
      }
      if (qty > it.qtyPorDespachar) {
        setError(`${it.codigoVariante ?? it.skuBase}: no puedes despachar más de lo reservado (${fmtCantidad(it.qtyPorDespachar)}).`);
        return null;
      }
      if (qty > 0 && llevaSerie(it.modoSerie)) {
        const lista = elegidas[it.requestItemId] ?? [];
        const conSerie = unidadesElegidas(lista, it.seriesDisponibles);
        if (conSerie > qty || qty - conSerie > (it.sinSerie ?? 0)) {
          setError(`${it.codigoVariante ?? it.skuBase}: elige las series que salen.`);
          return null;
        }
        items.push({ requestItemId: it.requestItemId, qty, series: lista });
        continue;
      }
      if (qty > 0) items.push({ requestItemId: it.requestItemId, qty });
    }
    if (items.length === 0) {
      setError("Indica al menos una cantidad a despachar.");
      return null;
    }
    return {
      items,
      packageCount: bultos ? Number(bultos) : undefined,
      itemState: estadoBien,
      comments: comentarios || undefined,
    };
  }

  /** DEC-L127: el F-LOG-10 que saldría, sin emitirlo. */
  function onVistaPrevia() {
    const nota = armarNota();
    if (!id || !datos || !nota) return;
    void verDocumento(vistaPreviaNota(id, datos.requerimiento.code, nota)).then((res) => {
      if (!res.ok) setError(res.message);
    });
  }

  async function onEmitir(e: React.FormEvent) {
    e.preventDefault();
    const nota = armarNota();
    if (!id || !nota) return;
    setGuardando(true);
    try {
      const res = await crearNotaInventario(id, nota);
      if (res.ok && res.result) navigate(`/almacen/notas/${res.result.nota.inventoryNoteId}`);
      else setError(res.message);
    } finally {
      setGuardando(false);
    }
  }

  if (cargando) {
    return (
      <div>
        <Skeleton className="mb-4 h-4 w-32" />
        <Skeleton className="mb-6 h-8 w-64" />
        <Skeleton className="h-40 w-full" />
      </div>
    );
  }
  if (error && !datos) return <Alert tone="danger">{error}</Alert>;
  if (!datos) return null;

  const { requerimiento, items, notas } = datos;
  const hayReservado = items.some((i) => i.qtyPorDespachar > 0);

  return (
    <div>
      <PageHeader
        title={
          <span>
            Despacho · <span className="font-mono">{requerimiento.code}</span>
          </span>
        }
        subtitle={`${requerimiento.cecoNombre ?? "—"} · ${requerimiento.requesterNombre ?? "—"}`}
        backTo="/almacen?tab=despachar"
        backLabel="Almacén"
        actions={<EstadoBadge estado={requerimiento.status} />}
      />

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}

      <form onSubmit={onEmitir}>
        <Card className="mb-4 overflow-hidden">
          <CardBody className="pb-3">
            <div className={labelClass}>Items del requerimiento</div>
          </CardBody>
          <div className="overflow-hidden">
            <table className="tabla">
              <thead>
                <tr className="border-y border-slate-200 cabecera-tabla">
                  <th className="px-5 py-2.5">SKU</th>
                  <th className="px-5 py-2.5">Producto</th>
                  <th className="px-5 py-2.5">Solicitado</th>
                  <th className="px-5 py-2.5">Despachado</th>
                  <th className="col-sec px-5 py-2.5">Entregado</th>
                  <th className="px-5 py-2.5">Reservado</th>
                  <th className="px-5 py-2.5">A despachar</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {items.map((it) => (
                  <Fragment key={it.requestItemId}>
                  <tr>
                    <td className="px-5 py-2.5 font-mono text-xs text-slate-600">{it.codigoVariante ?? it.skuBase}</td>
                    <td className="col-flex px-5 py-2.5 text-slate-700" title={it.nombreProducto}>
                      {it.nombreProducto}
                      {it.atributo ? <span className="text-slate-400"> · {it.atributo}</span> : null}
                    </td>
                    <td className="px-5 py-2.5 text-slate-600">
                      {fmtCantidad(it.qtyRequested)} {it.unidadMedida}
                    </td>
                    <td className="px-5 py-2.5 text-slate-600">{fmtCantidad(it.qtyDespachado)}</td>
                    <td className="col-sec px-5 py-2.5 text-slate-600">{fmtCantidad(it.qtyEntregado)}</td>
                    <td className="px-5 py-2.5 font-medium text-slate-700">{fmtCantidad(it.qtyPorDespachar)}</td>
                    <td className="px-5 py-2.5">
                      {it.qtyPorDespachar > 0 ? (
                        <CampoNumero
                          decimales={0}
                          max={it.qtyPorDespachar}
                          value={cantidades[it.requestItemId] ?? ""}
                          onChange={(v) => setCantidades({ ...cantidades, [it.requestItemId]: v })}
                          className={`${inputClass} w-24 py-1.5`}
                          aria-label={`Cantidad a despachar de ${it.codigoVariante ?? it.skuBase}`}
                        />
                      ) : (
                        <span className="text-xs text-slate-400">—</span>
                      )}
                    </td>
                  </tr>
                  {llevaSerie(it.modoSerie) && it.qtyPorDespachar > 0 && Number(cantidades[it.requestItemId] || 0) > 0 && (
                    <tr>
                      <td colSpan={7} className="bg-slate-50/60 px-5 py-2.5">
                        <SelectorSeries
                          modo={it.modoSerie}
                          qty={Number(cantidades[it.requestItemId] || 0)}
                          disponibles={it.seriesDisponibles}
                          sinSerie={it.sinSerie ?? 0}
                          elegidas={elegidas[it.requestItemId] ?? []}
                          onChange={(v) => setElegidas({ ...elegidas, [it.requestItemId]: v })}
                        />
                      </td>
                    </tr>
                  )}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>
        </Card>

        {hayReservado ? (
          <Card className="mb-4">
            <CardBody className="grid gap-4 sm:grid-cols-[140px_200px_1fr]">
              <Field label="Bultos">
                <CampoNumero
                  decimales={0} maxEnteros={4}
                  value={bultos}
                  onChange={(v) => setBultos(v)}
                  className={`${inputClass} w-full`}
                />
              </Field>
              <Field label="Estado del bien">
                <select
                  value={estadoBien}
                  onChange={(e) => setEstadoBien(e.target.value as EstadoBien)}
                  className={`${inputClass} w-full`}
                >
                  <option value="NUEVO">Nuevo</option>
                  <option value="USADO">Usado</option>
                  <option value="REACONDICIONADO">Reacondicionado</option>
                  <option value="OTRO">Otro</option>
                </select>
              </Field>
              <Field label="Comentarios / condiciones">
                <input
                  value={comentarios}
                  onChange={(e) => setComentarios(e.target.value)}
                  placeholder="Opcional"
                  className={`${inputClass} w-full`}
                />
              </Field>
              <div className="flex flex-wrap gap-2 sm:col-span-3">
                <Button type="submit" loading={guardando} icon={<PackageCheck className="size-4" />}>
                  {guardando ? "Emitiendo…" : "Emitir Nota de Inventario"}
                </Button>
                <Button type="button" variant="secondary" onClick={onVistaPrevia} icon={<Eye className="size-4" />}>
                  Vista previa
                </Button>
              </div>
            </CardBody>
          </Card>
        ) : (
          <Alert tone="info" className="mb-4">
            No hay stock reservado pendiente de despacho para este requerimiento.
          </Alert>
        )}
      </form>

      {notas.length > 0 && (
        <Card className="overflow-hidden">
          <CardBody className="pb-3">
            <div className={labelClass}>Notas de inventario emitidas ({notas.length})</div>
          </CardBody>
          <div className="divide-y divide-slate-100 border-t border-slate-200">
            {notas.map((n) => (
              <Link
                key={n.inventoryNoteId}
                to={`/almacen/notas/${n.inventoryNoteId}`}
                className="flex flex-wrap items-center gap-3 px-5 py-3 text-sm hover:bg-slate-50"
              >
                <span className="font-mono text-xs text-slate-700">{n.inventoryNoteCode}</span>
                <NotaBadge estado={n.status} />
                {n.envio && <EnvioBadge estado={n.envio.status} />}
                <span className="text-xs text-slate-500">
                  {fmtCantidad(n.totalItemQty)} u. · {fmtFecha(n.issuedAt)}
                </span>
              </Link>
            ))}
          </div>
        </Card>
      )}
    </div>
  );
}
