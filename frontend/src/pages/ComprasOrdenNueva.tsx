import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { ChevronDown, Eye, PackagePlus, Plus, Trash2, Wrench } from "lucide-react";
import { invalidar } from "../api/cache";
import { crearOrdenDirecta, listarMonedas, type OrdenDirectaInput } from "../api/compras";
import { vistaPreviaOrdenDirecta } from "../api/documentos";
import { obtenerClasificacion } from "../api/maestro";
import { listarProveedores } from "../api/proveedores";
import { obtenerCatalogoFormulario } from "../api/requerimientos";
import type { ModoIgv, TipoPlazo, VarianteCatalogo } from "../api/types";
import { useDatos } from "../api/useDatos";
import ProductoCombobox from "../components/ProductoCombobox";
import ProveedorCombobox from "../components/compras/ProveedorCombobox";
import { useVerDocumento } from "../components/documentos/visor";
import { CONDICIONES, ENTREGAS } from "../components/compras/condiciones";
import { dinero, QUIEN_APRUEBA } from "../components/compras/formato";
import CecoCombobox from "../components/CecoCombobox";
import { LugarEntregaCampo, PlazoEntregaCampo } from "../components/compras/CamposEntrega";
import Alert from "../components/ui/Alert";
import Button from "../components/ui/Button";
import CampoNumero from "../components/ui/CampoNumero";
import { Card, CardBody, CardHeader } from "../components/ui/Card";
import { useConfirmar } from "../components/ui/Confirmacion";
import Field, { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton } from "../components/ui/Skeleton";

const IGV: { id: ModoIgv; label: string }[] = [
  { id: "MAS_IGV", label: "Precios sin IGV (+18%)" },
  { id: "IGV_INCLUIDO", label: "Precios con IGV incluido" },
  { id: "NO_AFECTO", label: "No afecto a IGV" },
];

/** CATALOGO = producto con SKU; ESCRITO = producto a mano, solo texto en la OC (DEC-L094); SERVICIO. */
type TipoLinea = "CATALOGO" | "ESCRITO" | "SERVICIO";

interface Linea {
  clave: number;
  tipo: TipoLinea;
  variante: VarianteCatalogo | null;
  /** Texto que sale en la OC: el del catalogo (editable), el producto escrito o el servicio. */
  descripcion: string;
  uomId: string;
  cantidad: string;
  precio: string;
}

const nombreCatalogo = (v: VarianteCatalogo) => (v.atributo ? `${v.nombre} (${v.atributo})` : v.nombre);

const redondear = (n: number) => Math.round(n * 100) / 100;

/** Valor, IGV y precio total como los calcula el servidor (ImpuestoOrden). */
function totales(suma: number, modo: ModoIgv) {
  const s = redondear(suma);
  if (modo === "MAS_IGV") {
    const igv = redondear(s * 0.18);
    return { valor: s, igv, total: redondear(s + igv) };
  }
  if (modo === "IGV_INCLUIDO") {
    const valor = redondear(s / 1.18);
    return { valor, igv: redondear(s - valor), total: s };
  }
  return { valor: s, igv: 0, total: s };
}

/**
 * OC directa (DEC-L080): Logistica compra sin solicitud de cotizacion, con
 * productos del catalogo y/o servicios. Sale aprobada.
 */
export default function ComprasOrdenNueva() {
  const navigate = useNavigate();
  const confirmar = useConfirmar();
  const verDocumento = useVerDocumento();
  // Datos de referencia: comparten la memoria de enCache (misma clave, mismo dato).
  const catalogo = useDatos("catalogo", obtenerCatalogoFormulario, { fresco: 10 * 60_000 });
  const proveedores = useDatos("proveedores", () => listarProveedores(), { fresco: 5 * 60_000 });
  const monedas = useDatos("monedas", listarMonedas, { fresco: 60 * 60_000 });
  const clasificacion = useDatos("clasificacion", obtenerClasificacion, { fresco: 10 * 60_000 });
  const unidades = clasificacion.datos?.unidades ?? [];
  const und = unidades.find((u) => u.code === "UND")?.id ?? unidades[0]?.id ?? "";

  const [proveedor, setProveedor] = useState<string | null>(null);
  const [moneda, setMoneda] = useState("PEN");
  const [tipoCambio, setTipoCambio] = useState("");
  const [formaPago, setFormaPago] = useState("CREDITO_30");
  const [entrega, setEntrega] = useState("ALMACEN_CLIENTE");
  const [modoIgv, setModoIgv] = useState<ModoIgv>("MAS_IGV");
  // DEC-L089: plazo en dias habiles o calendario y lugar de la lista de direcciones.
  const [dias, setDias] = useState("");
  const [tipoPlazo, setTipoPlazo] = useState<TipoPlazo>("HABILES");
  const [lugar, setLugar] = useState<string | null>(null);
  const [especificaciones, setEspecificaciones] = useState("");
  const [cecoId, setCecoId] = useState("");
  const [directa, setDirecta] = useState(false);
  const [codigoReq, setCodigoReq] = useState("");
  const [lineas, setLineas] = useState<Linea[]>([]);
  const [siguiente, setSiguiente] = useState(1);
  const [guardando, setGuardando] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const suma = lineas.reduce((acc, l) => acc + (Number(l.cantidad) || 0) * (Number(l.precio) || 0), 0);
  const t = totales(suma, modoIgv);
  // DEC-L118 (AprobacionPorMonto): el total con IGV en soles dice si sale aprobada o quién la aprueba.
  const enSoles = moneda === "PEN";
  const totalSoles = enSoles ? t.total : Number(tipoCambio) > 0 ? t.total * Number(tipoCambio) : null;
  const nivel = totalSoles == null || totalSoles > 5000 ? "GERENCIA" : totalSoles > 3000 ? "PYC" : "LOGISTICA";

  function agregar(tipo: TipoLinea) {
    setLineas((ls) => [
      ...ls,
      { clave: siguiente, tipo, variante: null, descripcion: "", uomId: und, cantidad: "1", precio: "" },
    ]);
    setSiguiente((n) => n + 1);
  }

  function cambiar(clave: number, cambio: Partial<Linea>) {
    setLineas((ls) => ls.map((l) => (l.clave === clave ? { ...l, ...cambio } : l)));
  }

  function faltante(): string | null {
    if (!proveedor) return "Selecciona el proveedor.";
    if (!(Number(dias) >= 1)) return "Indica el plazo de entrega en días.";
    if (lineas.length === 0) return "Agrega al menos un producto o servicio.";
    for (const l of lineas) {
      if (l.tipo === "CATALOGO" && !l.variante) return "Elige el producto de cada línea o escríbelo.";
      if (l.tipo === "ESCRITO" && !l.descripcion.trim()) return "Escribe el nombre de cada producto.";
      if (l.tipo === "ESCRITO" && !(l.uomId || und)) return "Elige la unidad de cada producto escrito.";
      if (l.tipo === "SERVICIO" && !l.descripcion.trim()) return "Describe cada servicio.";
      if (!(Number(l.cantidad) > 0)) return "Indica la cantidad de cada línea.";
      if (!(Number(l.precio) > 0)) return "Indica el precio unitario de cada línea.";
    }
    return null;
  }

  function datosOrden(): OrdenDirectaInput {
    return {
      supplierId: proveedor!,
      currencyCode: moneda,
      paymentCondition: formaPago,
      deliveryMode: entrega,
      deliveryPointId: lugar,
      deliveryDays: Number(dias),
      deliveryDayType: tipoPlazo,
      taxMode: modoIgv,
      additionalSpecs: especificaciones.trim() || null,
      cecoId: cecoId || null,
      requestCode: codigoReq.trim() || null,
      entregaDirecta: directa && !!cecoId,
      exchangeRate: !enSoles && Number(tipoCambio) > 0 ? Number(tipoCambio) : null,
      lineas: lineas.map((l) => ({
        variantId: l.tipo === "CATALOGO" ? l.variante!.variantId : null,
        descripcion: l.descripcion.trim() || null,
        cantidad: Number(l.cantidad),
        precioUnitario: Number(l.precio),
        uomId: l.tipo === "ESCRITO" ? l.uomId || und : null,
      })),
    };
  }

  /** DEC-L127: el F-LOG-09 que saldría, sin emitirlo. */
  function vistaPrevia() {
    const falta = faltante();
    if (falta) {
      setError(falta);
      return;
    }
    setError(null);
    void verDocumento(vistaPreviaOrdenDirecta(datosOrden())).then((res) => {
      if (!res.ok) setError(res.message);
    });
  }

  async function emitir() {
    const falta = faltante();
    if (falta) {
      setError(falta);
      return;
    }
    const ok = await confirmar({
      titulo: "¿Emitir la orden de compra?",
      mensaje:
        nivel === "LOGISTICA"
          ? `Sale aprobada por ${dinero(t.total, moneda)}. Después no se pueden cambiar sus líneas.`
          : `Por ${dinero(t.total, moneda)} queda por aprobar de ${QUIEN_APRUEBA[nivel]}. Después no se pueden cambiar sus líneas.`,
      confirmar: "Emitir orden",
    });
    if (!ok) return;
    setGuardando(true);
    try {
      const res = await crearOrdenDirecta(datosOrden());
      if (res.ok && res.result) {
        invalidar("compras-ordenes");
        navigate(`/compras/ordenes/${res.result.orderId}`, { replace: true });
      } else {
        setError(res.message);
      }
    } finally {
      setGuardando(false);
    }
  }

  const cargando = !catalogo.datos || !proveedores.datos || !monedas.datos || !clasificacion.datos;

  return (
    <div>
      <PageHeader
        title="Nueva orden directa"
        backTo="/compras/ordenes"
        backLabel="Órdenes de compra"
        actions={
          <>
            <Button variant="secondary" icon={<Eye className="size-4" />} disabled={cargando} onClick={vistaPrevia}>
              Vista previa
            </Button>
            <Button icon={<PackagePlus className="size-4" />} loading={guardando} disabled={cargando} onClick={emitir}>
              Emitir orden
            </Button>
          </>
        }
      />

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}

      {cargando ? (
        <Card className="mb-4">
          <CardBody className="grid gap-4 sm:grid-cols-3">
            {Array.from({ length: 6 }, (_, i) => (
              <div key={i} className="flex flex-col gap-2">
                <Skeleton className="h-3 w-24" />
                <Skeleton className="h-9 w-full" />
              </div>
            ))}
          </CardBody>
        </Card>
      ) : (
        <>
          <Card className="mb-4">
            <CardBody className="flex flex-col gap-4">
              <div className="grid gap-4 sm:grid-cols-3">
                <Field label="Proveedor" required className="sm:col-span-3">
                  <ProveedorCombobox proveedores={proveedores.datos ?? []} valor={proveedor} onSeleccionar={setProveedor} />
                </Field>
                <Field label="Moneda">
                  <select className={`${inputClass} w-full`} value={moneda} onChange={(e) => setMoneda(e.target.value)}>
                    {(monedas.datos ?? []).map((m) => (
                      <option key={m.currencyCode} value={m.currencyCode}>
                        {m.currencyCode} · {m.name}
                      </option>
                    ))}
                  </select>
                </Field>
                {!enSoles && (
                  <Field label={`Tipo de cambio (S/ por ${moneda})`}>
                    <CampoNumero
                      value={tipoCambio}
                      onChange={setTipoCambio}
                      decimales={4}
                      maxEnteros={3}
                      placeholder="3.7500"
                      className={`${inputClass} w-full`}
                    />
                  </Field>
                )}
                <Field label="Forma de pago">
                  <select className={`${inputClass} w-full`} value={formaPago} onChange={(e) => setFormaPago(e.target.value)}>
                    {CONDICIONES.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.label}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="IGV">
                  <select className={`${inputClass} w-full`} value={modoIgv} onChange={(e) => setModoIgv(e.target.value as ModoIgv)}>
                    {IGV.map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.label}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="Plazo de entrega" required>
                  <PlazoEntregaCampo dias={dias} tipo={tipoPlazo} onDias={setDias} onTipo={setTipoPlazo} />
                </Field>
                <Field label="Entrega">
                  <select className={`${inputClass} w-full`} value={entrega} onChange={(e) => setEntrega(e.target.value)}>
                    {ENTREGAS.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.label}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="Lugar de entrega">
                  <LugarEntregaCampo valor={lugar} onCambio={setLugar} />
                </Field>
              </div>

              <details className="group">
                <summary className="flex cursor-pointer list-none items-center gap-1.5 text-sm font-medium text-slate-600 hover:text-slate-900">
                  <ChevronDown className="size-4 transition-transform group-open:rotate-180" />
                  Referencias y especificaciones
                </summary>
                <div className="mt-4 grid gap-4 sm:grid-cols-3">
                  <Field label="CECO">
                    <CecoCombobox
                      cecos={catalogo.datos?.cecos ?? []}
                      valor={cecoId}
                      vacio="Sin CECO"
                      onSeleccionar={(id) => {
                        setCecoId(id);
                        if (!id) setDirecta(false);
                      }}
                    />
                  </Field>
                  <Field label="Requerimiento">
                    <input
                      className={`${inputClass} w-full font-mono`}
                      value={codigoReq}
                      maxLength={50}
                      placeholder="REQ-…"
                      onChange={(e) => setCodigoReq(e.target.value)}
                    />
                  </Field>
                  {/* DEC-L084: los productos van al proyecto del CECO, no al almacén. */}
                  <label
                    className={`flex items-center gap-2 text-sm sm:col-span-3 ${cecoId ? "text-slate-700" : "text-slate-400"}`}
                  >
                    <input
                      type="checkbox"
                      checked={directa}
                      disabled={!cecoId}
                      onChange={(e) => setDirecta(e.target.checked)}
                      className="size-4 accent-brand-700"
                    />
                    Entrega directa en el proyecto del CECO
                  </label>
                  <Field label="Especificaciones adicionales" className="sm:col-span-3">
                    <textarea
                      className={`${inputClass} w-full`}
                      rows={3}
                      maxLength={2000}
                      value={especificaciones}
                      onChange={(e) => setEspecificaciones(e.target.value)}
                    />
                  </Field>
                </div>
              </details>
            </CardBody>
          </Card>

          <Card className="mb-4 overflow-hidden">
            <CardHeader className="flex items-center justify-between gap-3">
              <div className="rotulo">Productos y servicios ({lineas.length})</div>
              <div className="flex gap-2">
                <Button variant="secondary" size="sm" icon={<Plus className="size-3.5" />} onClick={() => agregar("CATALOGO")}>
                  Producto
                </Button>
                <Button variant="secondary" size="sm" icon={<Wrench className="size-3.5" />} onClick={() => agregar("SERVICIO")}>
                  Servicio
                </Button>
              </div>
            </CardHeader>
            {lineas.length === 0 ? (
              <CardBody className="text-sm text-slate-500">Agrega productos del catálogo o servicios.</CardBody>
            ) : (
              <div className="overflow-hidden">
                <table className="tabla">
                  <thead>
                    <tr className="border-b border-slate-200 cabecera-tabla">
                      <th className="px-5 py-2.5">Descripción</th>
                      <th className="w-28 px-3 py-2.5">Cantidad</th>
                      <th className="w-36 px-3 py-2.5">Precio unitario</th>
                      <th className="w-32 px-3 py-2.5 text-right">Subtotal</th>
                      <th className="w-12 px-3 py-2.5" />
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {lineas.map((l) => (
                      <tr key={l.clave}>
                        <td className="col-flex px-5 py-2">
                          <LineaDescripcion
                            linea={l}
                            variantes={catalogo.datos?.variantes ?? []}
                            unidades={unidades}
                            onCambio={(c) => cambiar(l.clave, c)}
                          />
                        </td>
                        <td className="px-3 py-2">
                          <CampoNumero
                            className={`${inputClass} w-full`}
                            value={l.cantidad}
                            maxEnteros={9}
                            onChange={(v) => cambiar(l.clave, { cantidad: v })}
                          />
                        </td>
                        <td className="px-3 py-2">
                          <CampoNumero
                            className={`${inputClass} w-full`}
                            value={l.precio}
                            decimales={4}
                            maxEnteros={10}
                            onChange={(v) => cambiar(l.clave, { precio: v })}
                          />
                        </td>
                        <td className="px-3 py-2 text-right text-sm text-slate-700">
                          {dinero(redondear((Number(l.cantidad) || 0) * (Number(l.precio) || 0)))}
                        </td>
                        <td className="px-3 py-2">
                          <button
                            type="button"
                            className="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-rose-600"
                            title="Quitar línea"
                            aria-label="Quitar línea"
                            onClick={() => setLineas((ls) => ls.filter((x) => x.clave !== l.clave))}
                          >
                            <Trash2 className="size-4" />
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            <CardBody className="flex justify-end border-t border-slate-200">
              <dl className="grid grid-cols-2 gap-x-6 gap-y-1 text-sm">
                <dt className="text-slate-500">Valor total</dt>
                <dd className="text-right text-slate-700">{dinero(t.valor, moneda)}</dd>
                <dt className="text-slate-500">IGV</dt>
                <dd className="text-right text-slate-700">{dinero(t.igv, moneda)}</dd>
                <dt className="font-medium text-slate-700">Precio total</dt>
                <dd className="text-right font-semibold text-slate-900">{dinero(t.total, moneda)}</dd>
                <dt className="text-slate-500">Aprueba</dt>
                <dd className="text-right text-slate-700">
                  {nivel === "LOGISTICA" ? "Sale aprobada" : QUIEN_APRUEBA[nivel]}
                </dd>
              </dl>
            </CardBody>
          </Card>
        </>
      )}
    </div>
  );
}

/**
 * Celda de descripcion (DEC-L094): el producto se elige del catalogo y su texto
 * en la OC se puede editar; si no esta en el catalogo, se escribe a mano con su
 * unidad (queda solo como texto en la OC, no entra al stock).
 */
function LineaDescripcion({
  linea: l,
  variantes,
  unidades,
  onCambio,
}: {
  linea: Linea;
  variantes: VarianteCatalogo[];
  unidades: { id: string; code: string; nombre: string }[];
  onCambio: (c: Partial<Linea>) => void;
}) {
  const enlace = "mt-1 text-xs text-brand-700 hover:underline";
  if (l.tipo === "SERVICIO") {
    return (
      <input
        className={`${inputClass} w-full`}
        placeholder="Describe el servicio"
        maxLength={250}
        value={l.descripcion}
        onChange={(e) => onCambio({ descripcion: e.target.value })}
      />
    );
  }
  if (l.tipo === "ESCRITO") {
    return (
      <div>
        <div className="flex gap-2">
          <input
            className={`${inputClass} min-w-0 flex-1`}
            placeholder="Escribe el producto"
            maxLength={250}
            value={l.descripcion}
            onChange={(e) => onCambio({ descripcion: e.target.value })}
          />
          <select
            className={`${inputClass} w-28`}
            aria-label="Unidad"
            value={l.uomId}
            onChange={(e) => onCambio({ uomId: e.target.value })}
          >
            {unidades.map((u) => (
              <option key={u.id} value={u.id}>
                {u.nombre}
              </option>
            ))}
          </select>
        </div>
        <button type="button" className={enlace} onClick={() => onCambio({ tipo: "CATALOGO", descripcion: "" })}>
          Buscar en el catálogo
        </button>
      </div>
    );
  }
  return (
    <div>
      <ProductoCombobox
        variantes={variantes}
        valor={l.variante}
        onSeleccionar={(v) => onCambio({ variante: v, descripcion: v ? nombreCatalogo(v) : "" })}
      />
      {l.variante ? (
        <input
          className={`${inputClass} mt-1.5 w-full`}
          aria-label="Descripción en la orden"
          title="Texto que sale en la orden de compra"
          maxLength={250}
          value={l.descripcion}
          onChange={(e) => onCambio({ descripcion: e.target.value })}
        />
      ) : (
        <button type="button" className={enlace} onClick={() => onCambio({ tipo: "ESCRITO", variante: null })}>
          No está en el catálogo: escribirlo
        </button>
      )}
    </div>
  );
}
