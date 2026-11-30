import { useEffect, useMemo, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { ShoppingCart, Trash2 } from "lucide-react";
import {
  actualizarRequerimiento,
  crearRequerimiento,
  enviarRequerimiento,
  obtenerCatalogoFormulario,
  obtenerSla,
  obtenerStockDisponible,
  obtenerRequerimiento,
} from "../api/requerimientos";
import type { Ceco, Familia, Prioridad, SlaRequerimiento, VarianteConStock } from "../api/types";
import { etiquetaFamilia } from "../components/familia";
import { useAuth } from "../auth/AuthContext";
import BuscadorProductos, { Miniatura, StockDisponible } from "../components/BuscadorProductos";
import CecoCombobox from "../components/CecoCombobox";
import { useVerCantidadStock } from "../components/stock/verCantidad";
import SolicitarProducto from "../components/maestro/SolicitarProducto";
import Alert from "../components/ui/Alert";
import Badge from "../components/ui/Badge";
import Button from "../components/ui/Button";
import { Card, CardBody, CardHeader } from "../components/ui/Card";
import EmptyState from "../components/ui/EmptyState";
import Field, { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton } from "../components/ui/Skeleton";

import CampoNumero from "../components/ui/CampoNumero";
import ConfirmarRequerimiento, { type LineaConfirmacion } from "../components/requerimientos/ConfirmarRequerimiento";
import { diasHabiles, fechaLarga, PRIORIDAD_POR_DEFECTO, PRIORIDADES } from "../components/requerimientos/prioridades";
import TiempoAtencion from "../components/requerimientos/TiempoAtencion";
interface ItemCarrito {
  variante: VarianteConStock;
  qty: string;
  observacion: string;
  /** DEC-L054: unidades por caja chica del proyecto ("" = ninguna). */
  cajaChica: string;
}

/** Item que llego sin talla/color (borrador generado desde un presupuesto, DEC-L049). */
interface ItemPendiente {
  key: string;
  skuBase: string;
  nombre: string;
  qty: string;
  observacion: string;
}

export default function RequerimientosNuevo() {
  const { id } = useParams<{ id: string }>();
  const editando = Boolean(id);
  const navigate = useNavigate();
  const { tieneAlgunRol } = useAuth();
  const puedeEditarImagenes = tieneAlgunRol("LOGISTICA", "ADMIN");
  const verCantidadStock = useVerCantidadStock();
  const [cargando, setCargando] = useState(true);
  const [errorCarga, setErrorCarga] = useState<string | null>(null);
  const [variantes, setVariantes] = useState<VarianteConStock[]>([]);
  const [familias, setFamilias] = useState<Familia[]>([]);
  const [cecos, setCecos] = useState<Ceco[]>([]);

  const [cecoId, setCecoId] = useState("");
  const [priority, setPriority] = useState<Prioridad>(PRIORIDAD_POR_DEFECTO);
  const [purpose, setPurpose] = useState("");
  // DEC-L068: la fecha no se escribe; sale de la prioridad (hoy + dias habiles).
  const [sla, setSla] = useState<SlaRequerimiento | null>(null);
  const [justification, setJustification] = useState("");
  // DEC-L054: nota para Logistica sobre lo marcado para la caja chica del proyecto.
  const [cajaChicaNota, setCajaChicaNota] = useState("");
  const [items, setItems] = useState<ItemCarrito[]>([]);
  const [pendientes, setPendientes] = useState<ItemPendiente[]>([]);
  // DEC-L107: productos por dar de alta; entran al REQ cuando Logistica crea el SKU.
  const [altas, setAltas] = useState<{ id: string; codigo: string; nombre: string; cantidad: string }[]>([]);
  // Plazo de atencion (DEC-L035): el mayor de los SKU del pedido, contado desde hoy.
  const plazoMaximo = items.reduce<number | null>(
    (max, it) => (it.variante.plazoAtencionDias == null ? max : Math.max(max ?? 0, it.variante.plazoAtencionDias)),
    null,
  );
  const fechaTentativa = sla?.plazos.find((p) => p.prioridad === priority)?.fechaTentativa ?? null;
  const [errorItems, setErrorItems] = useState<string | null>(null);
  const [errorEnvio, setErrorEnvio] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);
  // Ventana de confirmacion: guardar y enviar a aprobacion en un solo paso.
  const [confirmando, setConfirmando] = useState(false);
  const [guardadoId, setGuardadoId] = useState<string | null>(null);
  const [excepcion, setExcepcion] = useState<string | null>(null);
  const [errorModal, setErrorModal] = useState<string | null>(null);

  useEffect(() => {
    let vigente = true;
    void obtenerSla().then((res) => {
      if (vigente && res.ok && res.result) setSla(res.result);
    });
    return () => {
      vigente = false;
    };
  }, []);

  useEffect(() => {
    // El catalogo puede venir de la cache de la pestana; el stock siempre fresco.
    Promise.all([
      obtenerCatalogoFormulario(),
      obtenerStockDisponible(),
      editando ? obtenerRequerimiento(id!) : Promise.resolve(null),
    ])
      .then(([catalogoRes, stockRes, detalleRes]) => {
        if (!catalogoRes.ok || !catalogoRes.result) {
          setErrorCarga(catalogoRes.message);
          return;
        }
        const stock = stockRes.ok ? (stockRes.result ?? {}) : {};
        const conStock: VarianteConStock[] = catalogoRes.result.variantes.map((v) => ({
          ...v,
          stockDisponible: stock[v.variantId] ?? 0,
        }));
        setVariantes(conStock);
        setFamilias(catalogoRes.result.familias);
        setCecos(catalogoRes.result.cecos);

        if (detalleRes) {
          if (!detalleRes.ok || !detalleRes.result) {
            setErrorCarga(detalleRes.message);
            return;
          }
          const { requerimiento, items: itemsExistentes } = detalleRes.result;
          if (requerimiento.status !== "BORRADOR" && requerimiento.status !== "OBSERVADO") {
            setErrorCarga("Solo se puede editar un requerimiento en borrador u observado.");
            return;
          }
          setCecoId(requerimiento.cecoId ?? "");
          // Al corregir no cambia la empresa (va en el codigo del REQ); su CECO se conserva
          // aunque ya no este asignado (DEC-L029).
          const deSuEmpresa = catalogoRes.result.cecos.filter((c) => c.empresaCode === requerimiento.empresaCode);
          if (requerimiento.cecoId && !deSuEmpresa.some((c) => c.cecoId === requerimiento.cecoId)) {
            deSuEmpresa.unshift({
              cecoId: requerimiento.cecoId,
              code: "",
              name: requerimiento.cecoNombre ?? "",
              empresaCode: requerimiento.empresaCode ?? "",
            });
          }
          setCecos(deSuEmpresa);
          setPriority(PRIORIDADES.some((p) => p.id === requerimiento.priority) ? requerimiento.priority : PRIORIDAD_POR_DEFECTO);
          setPurpose(requerimiento.purpose);
          setJustification(requerimiento.justification ?? "");
          setCajaChicaNota(requerimiento.cajaChicaNota ?? "");

          const porCodigoVariante = new Map(conStock.map((v) => [v.codigoVariante, v]));
          const conVariantes = new Set(catalogoRes.result.variantes.map((v) => v.skuBase));
          const itemsPrecargados: ItemCarrito[] = [];
          const sinVariante: ItemPendiente[] = [];
          for (const it of itemsExistentes) {
            const variante = it.codigoVariante ? porCodigoVariante.get(it.codigoVariante) : undefined;
            if (variante) {
              itemsPrecargados.push({
                variante,
                qty: String(it.cantidad),
                observacion: it.observacion ?? "",
                cajaChica: it.cantidadCajaChica > 0 ? String(it.cantidadCajaChica) : "",
              });
            } else if (!it.codigoVariante && conVariantes.has(it.skuBase)) {
              sinVariante.push({
                key: it.id,
                skuBase: it.skuBase,
                nombre: it.nombreProducto,
                qty: String(it.cantidad),
                observacion: it.observacion === "Elegir talla/color" ? "" : (it.observacion ?? ""),
              });
            }
          }
          setItems(itemsPrecargados);
          setPendientes(sinVariante);
          setAltas(
            (detalleRes.result.solicitudesAlta ?? [])
              .filter((a) => a.estado === "PENDIENTE_APROBACION_LOGISTICA")
              .map((a) => ({
                id: a.id,
                codigo: a.codigo,
                nombre: a.atributo ? `${a.nombre} (${a.atributo})` : a.nombre,
                cantidad: a.cantidad != null ? String(a.cantidad) : "1",
              })),
          );
        }
      })
      .finally(() => setCargando(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editando, id]);


  const cantidadesEnCarrito = useMemo(() => {
    const mapa: Record<string, number> = {};
    for (const it of items) mapa[it.variante.variantId] = Number(it.qty) || 0;
    return mapa;
  }, [items]);

  function agregarAlCarrito(v: VarianteConStock) {
    setErrorItems(null);
    setItems((prev) => {
      const idx = prev.findIndex((it) => it.variante.variantId === v.variantId);
      if (idx === -1) return [...prev, { variante: v, qty: "1", observacion: "", cajaChica: "" }];
      const copia = [...prev];
      const actual = Number(copia[idx].qty) || 0;
      copia[idx] = { ...copia[idx], qty: String(actual + 1) };
      return copia;
    });
  }

  function actualizarItem(variantId: string, cambios: Partial<ItemCarrito>) {
    setItems((prev) => prev.map((it) => (it.variante.variantId === variantId ? { ...it, ...cambios } : it)));
  }

  /** Al elegir la talla/color, el pendiente pasa al pedido con su cantidad. */
  function elegirVariante(p: ItemPendiente, variantId: string) {
    const v = variantes.find((x) => x.variantId === variantId);
    if (!v) return;
    setErrorItems(null);
    setPendientes((prev) => prev.filter((x) => x.key !== p.key));
    setItems((prev) => {
      const idx = prev.findIndex((it) => it.variante.variantId === v.variantId);
      if (idx === -1) return [...prev, { variante: v, qty: p.qty, observacion: p.observacion, cajaChica: "" }];
      const copia = [...prev];
      copia[idx] = { ...copia[idx], qty: String((Number(copia[idx].qty) || 0) + (Number(p.qty) || 0)) };
      return copia;
    });
  }

  function quitarItem(variantId: string) {
    setItems((prev) => prev.filter((it) => it.variante.variantId !== variantId));
  }

  function manejarImagenSubida(productId: string, url: string) {
    setVariantes((prev) => prev.map((v) => (v.productId === productId ? { ...v, imagenUrl: url } : v)));
    setItems((prev) =>
      prev.map((it) => (it.variante.productId === productId ? { ...it, variante: { ...it.variante, imagenUrl: url } } : it)),
    );
  }

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!cecoId) {
      setErrorItems("Elige el centro de costo (CECO).");
      return;
    }
    if (pendientes.length > 0) {
      setErrorItems(`Elige la talla/color de ${pendientes.map((p) => p.skuBase).join(", ")} o quítalo.`);
      return;
    }
    const validos = items.filter((it) => Number(it.qty) > 0);
    if (validos.length === 0) {
      setErrorItems(
        altas.length > 0
          ? "Agrega al menos un producto del catálogo; el que pediste dar de alta se suma cuando Logística lo cree."
          : "Agrega al menos un producto con cantidad mayor a 0.",
      );
      return;
    }
    const sinCantidad = altas.find((a) => !(Number(a.cantidad) > 0));
    if (sinCantidad) {
      setErrorItems(`Indica cuántos necesitas de ${sinCantidad.nombre}.`);
      return;
    }
    setErrorItems(null);
    setErrorEnvio(null);
    setErrorModal(null);
    setExcepcion(null);
    setConfirmando(true);
  }

  function datosDelPedido() {
    const validos = items.filter((it) => Number(it.qty) > 0);
    return {
      cecoId,
      priority,
      purpose,
      justification,
      cajaChicaNota:
        validos.some((it) => Number(it.cajaChica) > 0) && cajaChicaNota.trim() ? cajaChicaNota.trim() : undefined,
      items: validos.map((it) => ({
        variantId: it.variante.variantId,
        qtyRequested: Number(it.qty),
        observation: it.observacion || undefined,
        cantidadCajaChica: Math.min(Number(it.cajaChica) || 0, Number(it.qty) || 0),
      })),
      solicitudes: altas.map((a) => ({ id: a.id, cantidad: Number(a.cantidad) })),
    };
  }

  /** Guarda (una sola vez) y, si se pide, envia a aprobacion; la excepcion presupuestal se resuelve en la ventana. */
  async function confirmar(enviarAhora: boolean, justificacionPresupuestal?: string) {
    setErrorModal(null);
    setEnviando(true);
    try {
      let reqId = guardadoId;
      let mensaje = "";
      if (!reqId) {
        const res = editando ? await actualizarRequerimiento(id!, datosDelPedido()) : await crearRequerimiento(datosDelPedido());
        if (!res.ok || !res.result) {
          setErrorModal(res.message);
          return;
        }
        reqId = res.result.id;
        mensaje = res.message;
        setGuardadoId(reqId);
      }
      if (!enviarAhora) {
        navigate(`/requerimientos/${reqId}?msg=${encodeURIComponent(mensaje || "Tu requerimiento quedó en borrador.")}`);
        return;
      }
      const env = await enviarRequerimiento(reqId, justificacionPresupuestal);
      if (!env.ok && env.code === "EXCEPCION_PRESUPUESTAL") {
        setExcepcion(env.message);
        return;
      }
      if (!env.ok) {
        setErrorModal(`${env.message} Tu requerimiento quedó guardado en borrador.`);
        return;
      }
      navigate(`/requerimientos/${reqId}?msg=${encodeURIComponent(env.message)}`);
    } finally {
      setEnviando(false);
    }
  }

  function cerrarConfirmacion() {
    // Ya guardado: seguir editando aqui crearia otro; se sigue desde su detalle.
    if (guardadoId) {
      navigate(`/requerimientos/${guardadoId}?msg=${encodeURIComponent("Tu requerimiento quedó en borrador.")}`);
      return;
    }
    setConfirmando(false);
  }

  const cecoElegido = cecos.find((c) => c.cecoId === cecoId);
  const lineasConfirmacion: LineaConfirmacion[] = items
    .filter((it) => Number(it.qty) > 0)
    .map((it) => {
      const cantidad = Number(it.qty);
      const cajaChica = Math.min(Number(it.cajaChica) || 0, cantidad);
      const normal = cantidad - cajaChica;
      const delAlmacen = Math.min(Math.max(0, it.variante.stockDisponible), normal);
      return {
        key: it.variante.variantId,
        nombre: it.variante.nombre,
        detalle: `${it.variante.codigoVariante} · ${etiquetaFamilia(it.variante.tipoNombre, it.variante.familiaNombre)}`,
        imagenUrl: it.variante.imagenUrl,
        cantidad,
        delAlmacen,
        aComprar: normal - delAlmacen,
        cajaChica,
        conStock: it.variante.stockDisponible > 0,
      };
    });

  return (
    <div>
      <PageHeader
        title={editando ? "Editar requerimiento" : "Nuevo requerimiento"}
        subtitle={
          editando
            ? undefined
            : "Busca y agrega productos a tu pedido."
        }
        backTo={editando ? `/requerimientos/${id}` : "/requerimientos"}
        backLabel={editando ? "Requerimiento" : "Requerimientos"}
      />

      {cargando ? (
        <Card>
          <CardBody className="flex flex-col gap-3">
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-24 w-full" />
          </CardBody>
        </Card>
      ) : errorCarga ? (
        <Alert tone="danger">{errorCarga}</Alert>
      ) : cecos.length === 0 ? (
        <Alert tone="info">
          No tienes centros de costo asignados. Pide a un administrador que te los asigne para crear requerimientos.
        </Alert>
      ) : (
        <form onSubmit={onSubmit} className="grid grid-cols-1 gap-6 lg:grid-cols-[1fr_380px]">
          <div className="flex flex-col gap-6">
            <Card>
              <CardBody className="flex flex-col gap-5">
                <div data-tutorial="req-datos" className="grid gap-4 sm:grid-cols-2">
                  <Field label="Centro de costo (CECO)" required>
                    <CecoCombobox cecos={cecos} valor={cecoId} onSeleccionar={setCecoId} />
                  </Field>
                  <Field label="Prioridad" required>
                    <select
                      required
                      value={priority}
                      onChange={(e) => setPriority(e.target.value as Prioridad)}
                      className={`${inputClass} w-full`}
                    >
                      {PRIORIDADES.map((p) => (
                        <option key={p.id} value={p.id}>
                          {p.label} · {diasHabiles(p.dias)}
                        </option>
                      ))}
                    </select>
                  </Field>
                </div>

                <div className="grid gap-4 sm:grid-cols-2">
                  <Field label="Propósito" required>
                    <select
                      required
                      value={purpose}
                      onChange={(e) => setPurpose(e.target.value)}
                      className={`${inputClass} w-full`}
                    >
                      <option value="" disabled>
                        Selecciona…
                      </option>
                      <option value="CONSUMO">Consumo</option>
                      <option value="VENTA">Venta</option>
                      <option value="PRESTAMO">Préstamo</option>
                      <option value="IMPLEMENTACION">Implementación</option>
                    </select>
                  </Field>
                  <Field
                    label="Atención tentativa"
                    hint={
                      <span className="flex flex-wrap items-center gap-x-1.5">
                        {sla && <span>Solicitud {fechaLarga(sla.hoy)} ·</span>}
                        <TiempoAtencion sla={sla} seleccionada={priority} plazoProductos={plazoMaximo} />
                      </span>
                    }
                  >
                    <div
                      aria-live="polite"
                      className={`${inputClass} flex w-full items-center justify-between gap-2 bg-slate-50 text-slate-700 shadow-none`}
                    >
                      {fechaTentativa ? (
                        <span className="tabular-nums">{fechaLarga(fechaTentativa)}</span>
                      ) : (
                        <Skeleton className="h-4 w-28" />
                      )}
                    </div>
                  </Field>
                </div>

                <Field label="Justificación">
                  <textarea
                    rows={3}
                    maxLength={2000}
                    placeholder="Motivo del requerimiento (opcional)"
                    value={justification}
                    onChange={(e) => setJustification(e.target.value)}
                    className={`${inputClass} w-full`}
                  />
                </Field>

              </CardBody>
            </Card>

            <Card data-tutorial="req-buscador">
              <CardHeader>
                <h2 className="font-semibold text-slate-900">Agregar productos</h2>
                <p className="mt-0.5 text-sm text-slate-500">Búscalos por SKU o nombre y añádelos a tu pedido.</p>
              </CardHeader>
              <CardBody>
                <BuscadorProductos
                  variantes={variantes}
                  familias={familias}
                  cantidadesEnCarrito={cantidadesEnCarrito}
                  onAgregar={agregarAlCarrito}
                  puedeEditarImagenes={puedeEditarImagenes}
                  onImagenSubida={manejarImagenSubida}
                />
                <SolicitarProducto
                  onSolicitado={(sol) =>
                    setAltas((prev) => [
                      ...prev,
                      {
                        id: sol.id,
                        codigo: sol.codigo,
                        nombre: sol.atributoValor ? `${sol.nombre} (${sol.atributoValor})` : sol.nombre,
                        cantidad: "1",
                      },
                    ])
                  }
                />
              </CardBody>
            </Card>
          </div>

          {/* En computadora el pedido ocupa toda la altura de la columna izquierda: la lista se desplaza por dentro. */}
          <aside className="lg:relative lg:min-h-[30rem]">
            <Card data-tutorial="req-pedido" className="flex flex-col overflow-hidden lg:absolute lg:inset-0">
              <CardHeader className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <ShoppingCart className="size-4.5 text-slate-500" />
                  <h2 className="font-semibold text-slate-900">Tu pedido</h2>
                </div>
                <Badge tone={items.length + pendientes.length + altas.length > 0 ? "azul" : "gris"}>
                  {items.length + pendientes.length + altas.length}
                </Badge>
              </CardHeader>

              {altas.length > 0 && (
                <ul className="max-h-48 shrink-0 divide-y divide-brand-100 overflow-y-auto border-b border-brand-100 bg-brand-50/50">
                  {altas.map((a) => (
                    <li key={a.id} className="flex flex-col gap-2 p-4">
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <p className="truncate text-sm text-slate-700" title={a.nombre}>
                            {a.nombre}
                          </p>
                          <p className="text-xs text-brand-700">Por dar de alta · {a.codigo}</p>
                        </div>
                        <button
                          type="button"
                          onClick={() => setAltas((prev) => prev.filter((x) => x.id !== a.id))}
                          title="Quitar del pedido"
                          className="shrink-0 text-slate-400 hover:text-rose-600"
                        >
                          <Trash2 className="size-4" />
                        </button>
                      </div>
                      <CampoNumero
                        decimales={0}
                        value={a.cantidad}
                        onChange={(v) => setAltas((prev) => prev.map((x) => (x.id === a.id ? { ...x, cantidad: v } : x)))}
                        aria-label={`Cantidad de ${a.nombre}`}
                        className={`${inputClass} w-20 py-1.5 text-sm`}
                      />
                    </li>
                  ))}
                </ul>
              )}

              {pendientes.length > 0 && (
                <ul className="max-h-48 shrink-0 divide-y divide-amber-100 overflow-y-auto border-b border-amber-100 bg-amber-50/60">
                  {pendientes.map((p) => (
                    <li key={p.key} className="flex flex-col gap-2 p-4">
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <p className="truncate text-sm text-slate-700" title={p.nombre}>
                            {p.nombre}
                          </p>
                          <p className="font-mono text-xs text-slate-500">
                            {p.skuBase} · {p.qty} und
                          </p>
                        </div>
                        <button
                          type="button"
                          onClick={() => setPendientes((prev) => prev.filter((x) => x.key !== p.key))}
                          title="Quitar del pedido"
                          className="shrink-0 text-slate-400 hover:text-rose-600"
                        >
                          <Trash2 className="size-4" />
                        </button>
                      </div>
                      <select
                        value=""
                        onChange={(e) => elegirVariante(p, e.target.value)}
                        aria-label={`Talla o color de ${p.skuBase}`}
                        className={`${inputClass} w-full py-1.5 text-sm`}
                      >
                        <option value="" disabled>
                          Elige talla/color…
                        </option>
                        {variantes
                          .filter((v) => v.skuBase === p.skuBase)
                          .map((v) => (
                            <option key={v.variantId} value={v.variantId}>
                              {v.atributo ?? v.codigoVariante}
                            </option>
                          ))}
                      </select>
                    </li>
                  ))}
                </ul>
              )}

              {items.length === 0 && pendientes.length + altas.length > 0 ? null : items.length === 0 ? (
                <div className="flex flex-1 items-center justify-center">
                  <EmptyState icon={ShoppingCart} title="Aún no agregas productos" />
                </div>
              ) : (
                <ul className="max-h-[26.25rem] divide-y divide-slate-100 overflow-y-auto lg:max-h-none lg:min-h-0 lg:flex-1">
                  {items.map((it) => (
                    <li key={it.variante.variantId} className="flex flex-col gap-2 p-4">
                      <div className="flex items-start justify-between gap-2">
                        <div className="flex min-w-0 flex-1 items-center gap-2">
                          <Miniatura
                            url={it.variante.imagenUrl}
                            titulo={it.variante.nombre}
                            detalle={`${it.variante.codigoVariante} · ${etiquetaFamilia(it.variante.tipoNombre, it.variante.familiaNombre)}`}
                          />
                          <div className="min-w-0 flex-1">
                            <span className="block truncate font-mono text-xs text-slate-700">{it.variante.etiqueta}</span>
                            <span className="mt-1 flex flex-wrap items-center gap-1.5">
                              <StockDisponible cantidad={it.variante.stockDisponible} enPedido={Number(it.qty) || 0} />
                              {verCantidadStock &&
                                it.variante.stockDisponible > 0 &&
                                Number(it.qty) - (Number(it.cajaChica) || 0) > it.variante.stockDisponible && (
                                  <span className="text-xs text-amber-700">
                                    {Number(it.qty) - (Number(it.cajaChica) || 0) - it.variante.stockDisponible} se comprarán
                                  </span>
                                )}
                            </span>
                            {it.variante.plazoAtencionDias != null && (
                              <span className="text-xs text-slate-400">
                                Atención en {it.variante.plazoAtencionDias}{" "}
                                {it.variante.plazoAtencionDias === 1 ? "día" : "días"}
                              </span>
                            )}
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => quitarItem(it.variante.variantId)}
                          title="Quitar del pedido"
                          className="shrink-0 text-slate-400 hover:text-rose-600"
                        >
                          <Trash2 className="size-4" />
                        </button>
                      </div>
                      <div className="flex gap-2">
                        <CampoNumero
                          decimales={0}
                          value={it.qty}
                          onChange={(v) => actualizarItem(it.variante.variantId, { qty: v })}
                          className={`${inputClass} w-20 py-1.5 text-sm`}
                        />
                        <input
                          type="text"
                          value={it.observacion}
                          onChange={(e) => actualizarItem(it.variante.variantId, { observacion: e.target.value })}
                          placeholder="Observación (opcional)"
                          className={`${inputClass} flex-1 py-1.5 text-sm`}
                        />
                      </div>
                    </li>
                  ))}
                </ul>
              )}

              <div className="mt-auto flex shrink-0 flex-col gap-3 border-t border-slate-100 p-4">
                {errorItems && <Alert tone="danger">{errorItems}</Alert>}
                {errorEnvio && <Alert tone="danger">{errorEnvio}</Alert>}
                <Button data-tutorial="req-enviar" type="submit" disabled={items.length + pendientes.length === 0} className="w-full">
                  {editando ? "Revisar y enviar" : "Solicitar"}
                </Button>
              </div>
            </Card>
          </aside>
        </form>
      )}
      {confirmando && (
        <ConfirmarRequerimiento
          editando={editando}
          empresaCode={cecoElegido?.empresaCode ?? null}
          cecoCodigo={cecoElegido?.code ?? ""}
          cecoNombre={cecoElegido?.name ?? ""}
          prioridad={priority}
          proposito={purpose}
          fechaTentativa={fechaTentativa}
          lineas={lineasConfirmacion}
          conCantidades={verCantidadStock}
          procesando={enviando}
          guardado={!!guardadoId}
          excepcion={excepcion}
          error={errorModal}
          onCancelar={cerrarConfirmacion}
          onConfirmar={(enviarAhora, justificacion) => void confirmar(enviarAhora, justificacion)}
        />
      )}
    </div>
  );
}
