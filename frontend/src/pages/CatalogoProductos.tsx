import { useDeferredValue, useEffect, useMemo, useRef, useState } from "react";
import { useEnVivo } from "../realtime/useEnVivo";
import { useSearchParams } from "react-router-dom";
import { Camera, Clock, Images, Loader2, PackagePlus, Percent, Plus, Search, Truck, Upload } from "lucide-react";
import { guardarProveedoresProducto, listarProveedoresProducto } from "../api/compras";
import { listarProveedores } from "../api/proveedores";
import {
  configurarPlazo,
  listarPrecios,
  listarProductosInactivos,
  listarSolicitudesProducto,
  obtenerClasificacion,
  registrarPrecio,
} from "../api/maestro";
import { obtenerCatalogoFormulario, subirImagenProducto } from "../api/requerimientos";
import type {
  Clasificacion,
  EmpresaOpcion,
  Familia,
  ModoSerie,
  PrecioVenta,
  ProductoInactivo,
  Proveedor,
  SolicitudProducto,
  TipoCosto,
  VarianteCatalogo,
} from "../api/types";
import { useAuth } from "../auth/AuthContext";
import { Miniatura } from "../components/BuscadorProductos";
import Alert from "../components/ui/Alert";
import Badge from "../components/ui/Badge";
import Button from "../components/ui/Button";
import MenuAcciones from "../components/ui/MenuAcciones";
import BandejaSolicitudes, { PENDIENTE } from "../components/maestro/BandejaSolicitudes";
import CargaMasivaFotos from "../components/maestro/CargaMasivaFotos";
import DialogoProveedores from "../components/maestro/DialogoProveedores";
import DialogoValor from "../components/maestro/DialogoValor";
import FichaProducto from "../components/maestro/FichaProducto";
import { ETIQUETA_TIPO_COSTO } from "../components/maestro/detalle";
import ListaInactivos from "../components/maestro/ListaInactivos";
import MargenesVenta from "../components/maestro/MargenesVenta";
import NuevoProducto from "../components/maestro/NuevoProducto";
import { Card } from "../components/ui/Card";
import EmptyState from "../components/ui/EmptyState";
import FiltroFamilia from "../components/FiltroFamilia";
import { coincideFamilia, etiquetaFamilia } from "../components/familia";
import { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { SkeletonTable } from "../components/ui/Skeleton";
import { comprimirImagen } from "../utils/imagenes";
import { buscador } from "../components/busqueda";

interface ProductoCatalogo {
  productId: string;
  skuBase: string;
  nombre: string;
  familiaId: string;
  familiaNombre: string;
  tipoId: string;
  tipoNombre: string;
  imagenUrl: string | null;
  plazoAtencionDias: number | null;
  marca: string | null;
  modelo: string | null;
  tipoCosto: TipoCosto;
  critico: boolean;
  modoSerie: ModoSerie;
  /** Códigos del sistema anterior de sus variantes, para buscar. */
  codigosAnteriores: string;
}

/** Un solo selector para los filtros del detalle (ley de Hick). */
type FiltroDetalle = "" | "criticos" | "serie" | "activos" | "sinPrecio" | "inactivos";

const LIMITE_RESULTADOS = 100;

const soles = new Intl.NumberFormat("es-PE", { style: "currency", currency: "PEN" });

function agruparPorProducto(variantes: VarianteCatalogo[]): ProductoCatalogo[] {
  const porProducto = new Map<string, ProductoCatalogo>();
  for (const v of variantes) {
    const previo = porProducto.get(v.productId);
    if (previo && v.codigoAnterior) previo.codigosAnteriores += ` ${v.codigoAnterior}`;
    if (!previo) {
      porProducto.set(v.productId, {
        productId: v.productId,
        skuBase: v.skuBase,
        nombre: v.nombre,
        familiaId: v.familiaId,
        familiaNombre: v.familiaNombre,
        tipoId: v.tipoId,
        tipoNombre: v.tipoNombre,
        imagenUrl: v.imagenUrl,
        plazoAtencionDias: v.plazoAtencionDias,
        marca: v.marca,
        modelo: v.modelo,
        tipoCosto: v.tipoCosto,
        critico: v.critico,
        modoSerie: v.modoSerie,
        codigosAnteriores: v.codigoAnterior ?? "",
      });
    }
  }
  return Array.from(porProducto.values()).sort((a, b) => a.skuBase.localeCompare(b.skuBase));
}

export default function CatalogoProductos() {
  const { tieneAlgunRol } = useAuth();
  const puedeEditarImagenes = tieneAlgunRol("LOGISTICA", "ADMIN");
  // Precio de venta por empresa (DEC-L035): lo registran PYC y Logistica; Gerencia y Admin solo lo ven.
  const puedeVerPrecios = tieneAlgunRol("PYC", "GERENCIA", "LOGISTICA", "ADMIN");
  const puedeEditarPrecio = tieneAlgunRol("PYC", "LOGISTICA");
  const [cargando, setCargando] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [productos, setProductos] = useState<ProductoCatalogo[]>([]);
  const [familias, setFamilias] = useState<Familia[]>([]);

  const [query, setQuery] = useState("");
  // Filtrar no traba el teclado: la lista se actualiza apenas haya un respiro.
  const queryDiferido = useDeferredValue(query);
  const [filtroFamilia, setFiltroFamilia] = useState("");
  const [subiendoProductId, setSubiendoProductId] = useState<string | null>(null);
  const [errorSubida, setErrorSubida] = useState<string | null>(null);
  const inputArchivoRef = useRef<HTMLInputElement | null>(null);
  const inputCamaraRef = useRef<HTMLInputElement | null>(null);
  // SKU base y codigos de variante -> producto, para reconocer las fotos por su nombre.
  const [codigoAProducto, setCodigoAProducto] = useState<Map<string, string>>(new Map());
  const [cargaMasiva, setCargaMasiva] = useState(false);
  const productoParaSubirRef = useRef<string | null>(null);
  // Proveedores habilitados por producto (DEC-L039): la RFQ del consolidado va a todos.
  const [proveedores, setProveedores] = useState<Proveedor[]>([]);
  const [coberturaPorProducto, setCoberturaPorProducto] = useState<Record<string, string[]>>({});
  // Maestro (DEC-L025): alta de SKU y bandeja de solicitudes, en su propia pestana.
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab");
  // DEC-L131: la busqueda rapida abre el catalogo filtrado por el SKU (?q=).
  const qUrl = params.get("q");
  const [qAplicado, setQAplicado] = useState<string | null>(null);
  if (qUrl !== qAplicado) {
    setQAplicado(qUrl);
    if (qUrl !== null) setQuery(qUrl);
  }
  const pestana =
    tab === "solicitudes" && puedeEditarImagenes
      ? "solicitudes"
      : tab === "margenes" && puedeVerPrecios
        ? "margenes"
        : "productos";
  // Pestañas visibles: Solicitudes para Logística/Admin, Márgenes de TDEM (DEC-L128) para quien ve precios.
  const pestanas = (["productos", "solicitudes", "margenes"] as const).filter(
    (id) => id === "productos" || (id === "solicitudes" ? puedeEditarImagenes : puedeVerPrecios),
  );
  const [clasificacion, setClasificacion] = useState<Clasificacion | null>(null);
  const [solicitudes, setSolicitudes] = useState<SolicitudProducto[]>([]);
  const [creando, setCreando] = useState(false);
  const [exito, setExito] = useState<string | null>(null);
  const [empresas, setEmpresas] = useState<EmpresaOpcion[]>([]);
  const [empresaPrecios, setEmpresaPrecios] = useState("");
  const [precios, setPrecios] = useState<Record<string, PrecioVenta>>({});
  const [filtroDetalle, setFiltroDetalle] = useState<FiltroDetalle>("");
  const [inactivos, setInactivos] = useState<ProductoInactivo[] | null>(null);
  const [ficha, setFicha] = useState<string | null>(null);
  const [editando, setEditando] = useState<{ tipo: "precio" | "plazo" | "proveedores"; producto: ProductoCatalogo } | null>(null);

  function cargarCatalogo() {
    return obtenerCatalogoFormulario()
      .then((res) => {
        if (res.ok && res.result) {
          setProductos(agruparPorProducto(res.result.variantes));
          const codigos = new Map<string, string>();
          for (const v of res.result.variantes) {
            codigos.set(v.skuBase.toUpperCase(), v.productId);
            if (v.codigoVariante) codigos.set(v.codigoVariante.toUpperCase(), v.productId);
          }
          setCodigoAProducto(codigos);
          setFamilias(res.result.familias);
        } else {
          setError(res.message);
        }
      })
      .finally(() => setCargando(false));
  }

  useEffect(() => {
    cargarCatalogo();
  }, []);

  useEffect(() => {
    if (!puedeEditarImagenes) return;
    obtenerClasificacion().then((res) => res.ok && res.result && setClasificacion(res.result));
    listarSolicitudesProducto().then((res) => res.ok && res.result && setSolicitudes(res.result));
  }, [puedeEditarImagenes]);

  // DEC-L121: altas, precios, fotos o stock que cambió otro usuario; no mientras se edita un producto.
  useEnVivo(["maestro", "stock", "admin"], () => {
    cargarCatalogo();
    if (puedeEditarImagenes) {
      listarSolicitudesProducto().then((res) => res.ok && res.result && setSolicitudes(res.result));
    }
  }, { pausar: editando !== null || ficha !== null });

  // Productos fuera del catálogo (DEC-L124): se piden solo al elegir el filtro.
  useEffect(() => {
    if (filtroDetalle !== "inactivos" || !puedeEditarImagenes) return;
    listarProductosInactivos().then((res) => {
      if (res.ok && res.result) setInactivos(res.result);
      else setError(res.message);
    });
  }, [filtroDetalle, puedeEditarImagenes]);

  function onFichaGuardada(mensaje: string) {
    setFicha(null);
    setExito(mensaje);
    setInactivos(null);
    cargarCatalogo();
    if (filtroDetalle === "inactivos") {
      listarProductosInactivos().then((res) => res.ok && res.result && setInactivos(res.result));
    }
  }

  // Empresa de los precios en pantalla: la primera respuesta elige la empresa y
  // no debe volver a pedir los mismos precios al fijarla.
  const preciosDe = useRef<string | null>(null);
  useEffect(() => {
    if (!puedeVerPrecios) return;
    if (empresaPrecios && preciosDe.current === empresaPrecios) return;
    listarPrecios(empresaPrecios || undefined).then((res) => {
      if (!res.ok || !res.result) {
        setError(res.message);
        return;
      }
      preciosDe.current = res.result.companyId;
      setEmpresas(res.result.empresas);
      if (!empresaPrecios) setEmpresaPrecios(res.result.companyId);
      setPrecios(Object.fromEntries(res.result.precios.map((pv) => [pv.productId, pv])));
    });
  }, [puedeVerPrecios, empresaPrecios]);

  async function onGuardarPrecio(p: ProductoCatalogo, valor: number | null) {
    if (valor == null) return "Ingresa un precio de venta mayor que cero.";
    const res = await registrarPrecio(p.productId, empresaPrecios, valor);
    if (!res.ok || !res.result) return res.message;
    const precio = res.result;
    setPrecios((prev) => ({ ...prev, [p.productId]: precio }));
    setExito(`${p.skuBase}: precio de venta ${soles.format(precio.precio)}.`);
    return null;
  }

  async function onGuardarPlazo(p: ProductoCatalogo, valor: number | null) {
    if (valor != null && !Number.isInteger(valor)) return "Ingresa días enteros.";
    const res = await configurarPlazo(p.productId, valor);
    if (!res.ok) return res.message;
    setProductos((prev) => prev.map((x) => (x.productId === p.productId ? { ...x, plazoAtencionDias: valor } : x)));
    setExito(`${p.skuBase}: ${valor == null ? "plazo de atención sin configurar" : `atención en ${valor} días calendario`}.`);
    return null;
  }

  const pendientes = solicitudes.filter((s) => s.estado === PENDIENTE).length;

  useEffect(() => {
    if (!puedeEditarImagenes) return;
    listarProveedores().then((res) => {
      if (res.ok && res.result) setProveedores(res.result.filter((pr) => pr.active));
    });
    listarProveedoresProducto().then((res) => {
      if (res.ok && res.result) {
        const mapa: Record<string, string[]> = {};
        for (const c of res.result) (mapa[c.productId] ??= []).push(c.supplierId);
        setCoberturaPorProducto(mapa);
      }
    });
  }, [puedeEditarImagenes]);

  async function onGuardarProveedores(p: ProductoCatalogo, supplierIds: string[]): Promise<string | null> {
    const res = await guardarProveedoresProducto(p.productId, supplierIds);
    if (!res.ok) return res.message;
    setCoberturaPorProducto((prev) => ({ ...prev, [p.productId]: (res.result ?? []).map((c) => c.supplierId) }));
    setExito(`${p.skuBase}: ${supplierIds.length === 0 ? "sin proveedores habilitados" : `${supplierIds.length} proveedor(es) habilitado(s)`}.`);
    return null;
  }

  const filtrados = useMemo(() => {
    const coincide = buscador(queryDiferido);
    return productos
      .filter((p) => coincideFamilia(filtroFamilia, p.tipoId, p.familiaId))
      .filter((p) => coincide(`${p.skuBase} ${p.nombre} ${p.marca ?? ""} ${p.modelo ?? ""} ${p.codigosAnteriores}`))
      .filter((p) => {
        if (filtroDetalle === "criticos") return p.critico;
        if (filtroDetalle === "serie") return p.modoSerie !== "NINGUNA";
        if (filtroDetalle === "activos") return p.tipoCosto !== "GASTO";
        if (filtroDetalle === "sinPrecio") return !precios[p.productId];
        return true;
      });
  }, [productos, queryDiferido, filtroFamilia, filtroDetalle, precios]);

  const visibles = filtrados.slice(0, LIMITE_RESULTADOS);

  function abrirSelectorArchivo(productId: string, camara = false) {
    setErrorSubida(null);
    productoParaSubirRef.current = productId;
    (camara ? inputCamaraRef : inputArchivoRef).current?.click();
  }

  async function onArchivoSeleccionado(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    const productId = productoParaSubirRef.current;
    e.target.value = "";
    if (!file || !productId) return;
    setSubiendoProductId(productId);
    setErrorSubida(null);
    try {
      // Reducida en el navegador: una foto de celular sube en segundos y no pasa el limite de 8 MB.
      const res = await subirImagenProducto(productId, await comprimirImagen(file));
      if (!res.ok || !res.result) {
        setErrorSubida(res.message);
        return;
      }
      const url = res.result;
      setProductos((prev) => prev.map((p) => (p.productId === productId ? { ...p, imagenUrl: url } : p)));
    } finally {
      setSubiendoProductId(null);
    }
  }

  return (
    <div>
      <PageHeader
        title="Catálogo de productos"
        actions={
          puedeEditarImagenes &&
          clasificacion &&
          pestana === "productos" &&
          !creando && (
            <>
              <Button icon={<Plus className="size-4" />} onClick={() => setCreando(true)}>
                Nuevo producto
              </Button>
              <MenuAcciones acciones={[{ label: "Carga masiva de fotos", onClick: () => setCargaMasiva(true) }]} />
            </>
          )
        }
      />

      <input ref={inputArchivoRef} type="file" accept="image/*" className="hidden" onChange={onArchivoSeleccionado} />
      {/* En el celular abre directo la camara trasera, para fotografiar el producto en el almacen. */}
      <input
        ref={inputCamaraRef}
        type="file"
        accept="image/*"
        capture="environment"
        className="hidden"
        onChange={onArchivoSeleccionado}
      />

      {pestanas.length > 1 && (
        <div role="tablist" className="mb-4 flex flex-wrap gap-1 border-b border-slate-200">
          {pestanas.map((id) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={pestana === id}
              onClick={() => {
                setParams(id === "productos" ? {} : { tab: id }, { replace: true });
                setExito(null);
              }}
              className={`-mb-px flex shrink-0 items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors ${
                pestana === id ? "border-brand-600 text-brand-700" : "border-transparent text-slate-500 hover:text-slate-700"
              }`}
            >
              {id === "productos" ? (
                <Images className="size-4" />
              ) : id === "solicitudes" ? (
                <PackagePlus className="size-4" />
              ) : (
                <Percent className="size-4" />
              )}
              {id === "productos" ? "Productos" : id === "solicitudes" ? "Solicitudes de alta" : "Márgenes"}
              {id === "solicitudes" && pendientes > 0 && <Badge tone="amarillo">{pendientes}</Badge>}
            </button>
          ))}
        </div>
      )}

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}
      {exito && <Alert tone="good" className="mb-4">{exito}</Alert>}

      {pestana === "margenes" ? (
        <MargenesVenta />
      ) : pestana === "solicitudes" && clasificacion ? (
        <BandejaSolicitudes
          solicitudes={solicitudes}
          clasificacion={clasificacion}
          abrir={params.get("smp")}
          onActualizada={(s, mensaje) => {
            setSolicitudes((prev) => prev.map((x) => (x.id === s.id ? s : x)));
            setExito(mensaje);
            if (s.skuGenerado) cargarCatalogo();
          }}
        />
      ) : (
      <>
      {creando && clasificacion && (
        <NuevoProducto
          clasificacion={clasificacion}
          cerrar={() => setCreando(false)}
          onCreado={(p, mensaje) => {
            setCreando(false);
            setExito(`${mensaje} Variantes: ${p.variantes.join(", ")}.`);
            setQuery(p.skuBase);
            cargarCatalogo();
          }}
        />
      )}

      <Card className="overflow-hidden">
        {cargando ? (
          <SkeletonTable cols={4} />
        ) : (
          <>
            <div className="flex flex-col gap-2 border-b border-slate-100 p-4 sm:flex-row sm:items-center">
              <div className="relative flex-1">
                <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
                <input
                  type="text"
                  placeholder="Buscar por SKU, nombre, marca o código anterior…"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  className={`${inputClass} w-full pl-9`}
                />
              </div>
              <FiltroFamilia familias={familias} value={filtroFamilia} onChange={setFiltroFamilia} className="w-full sm:w-64" />
              {puedeVerPrecios && empresas.length > 1 && (
                <select
                  value={empresaPrecios}
                  onChange={(e) => setEmpresaPrecios(e.target.value)}
                  aria-label="Empresa de los precios de venta"
                  className={`${inputClass} w-full sm:w-36`}
                >
                  {empresas.map((e) => (
                    <option key={e.companyId} value={e.companyId}>
                      {e.code}
                    </option>
                  ))}
                </select>
              )}
              <select
                value={filtroDetalle}
                onChange={(e) => setFiltroDetalle(e.target.value as FiltroDetalle)}
                aria-label="Filtrar productos"
                className={`${inputClass} w-full sm:w-44`}
              >
                <option value="">Todos</option>
                <option value="criticos">Críticos</option>
                <option value="serie">Con N° de serie</option>
                <option value="activos">Activos y activos menores</option>
                {puedeVerPrecios && <option value="sinPrecio">Sin precio</option>}
                {puedeEditarImagenes && <option value="inactivos">Inactivos y descontinuados</option>}
              </select>
            </div>

            {errorSubida && <p className="px-4 pt-3 text-xs text-rose-600">{errorSubida}</p>}

            {filtroDetalle === "inactivos" ? (
              <ListaInactivos productos={inactivos} query={queryDiferido} onAbrir={setFicha} />
            ) : filtrados.length === 0 ? (
              <EmptyState icon={Images} title="Sin resultados" />
            ) : (
              <>
                <ul className="divide-y divide-slate-100">
                  {visibles.map((p) => {
                    const subiendo = subiendoProductId === p.productId;
                    return (
                      // Celular: foto + datos en la primera linea; precio y acciones en la segunda.
                      <li key={p.productId} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 py-3 sm:flex-nowrap">
                        <Miniatura url={p.imagenUrl} titulo={p.nombre} detalle={`${p.skuBase} · ${etiquetaFamilia(p.tipoNombre, p.familiaNombre)}`} />
                        <div className="min-w-0 flex-1">
                          <p className="truncate text-sm text-slate-800" title={p.nombre}>
                            {p.nombre}
                            {(p.marca || p.modelo) && (
                              <span className="text-slate-400"> · {[p.marca, p.modelo].filter(Boolean).join(" ")}</span>
                            )}
                          </p>
                          <p className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-1">
                            <span className="font-mono text-xs text-slate-500">{p.skuBase}</span>
                            <Badge tone="gris">{etiquetaFamilia(p.tipoNombre, p.familiaNombre)}</Badge>
                            {p.critico && <Badge tone="rojo">Crítico</Badge>}
                            {p.modoSerie !== "NINGUNA" && (
                              <Badge tone="azul">{p.modoSerie === "RANGO" ? "Talonario" : "Con serie"}</Badge>
                            )}
                            {p.tipoCosto !== "GASTO" && <Badge tone="gris">{ETIQUETA_TIPO_COSTO[p.tipoCosto]}</Badge>}
                            {puedeEditarImagenes && (coberturaPorProducto[p.productId]?.length ?? 0) > 0 && (
                              <span className="flex items-center gap-1 text-xs text-slate-500" title="Proveedores habilitados">
                                <Truck className="size-3.5" />
                                {coberturaPorProducto[p.productId].length}
                              </span>
                            )}
                            {p.plazoAtencionDias != null && (
                              <span className="flex items-center gap-1 text-xs text-slate-500" title="Plazo de atención">
                                <Clock className="size-3.5" />
                                {p.plazoAtencionDias} {p.plazoAtencionDias === 1 ? "día" : "días"}
                              </span>
                            )}
                          </p>
                        </div>
                        <div className="flex w-full items-center justify-end gap-2 pl-[3.25rem] sm:w-auto sm:shrink-0 sm:pl-0">
                          {puedeVerPrecios && (
                            <span
                              className={`mr-auto shrink-0 tabular-nums sm:mr-1 sm:text-right ${
                                precios[p.productId] ? "text-sm font-medium text-slate-800" : "text-xs text-slate-400"
                              }`}
                              title={precios[p.productId] ? `Registrado por ${precios[p.productId].actualizadoPor}` : undefined}
                            >
                              {precios[p.productId] ? soles.format(precios[p.productId].precio) : "Sin precio"}
                            </span>
                          )}
                          {puedeEditarPrecio && !puedeEditarImagenes && (
                            <Button variant="secondary" size="sm" onClick={() => setEditando({ tipo: "precio", producto: p })}>
                              {precios[p.productId] ? "Cambiar precio" : "Registrar precio"}
                            </Button>
                          )}
                          {puedeEditarImagenes && (
                            <button
                              type="button"
                              onClick={() => abrirSelectorArchivo(p.productId, true)}
                              disabled={subiendo}
                              aria-label={`Tomar foto de ${p.skuBase}`}
                              className="flex size-8 shrink-0 items-center justify-center rounded-md border border-slate-200 text-slate-600 hover:border-brand-300 hover:bg-brand-50 hover:text-brand-700 disabled:opacity-60 sm:hidden"
                            >
                              <Camera className="size-4" />
                            </button>
                          )}
                          {puedeEditarImagenes && (
                            <button
                              type="button"
                              onClick={() => abrirSelectorArchivo(p.productId)}
                              disabled={subiendo}
                              className="flex min-w-[7.5rem] shrink-0 items-center justify-center gap-1.5 rounded-md border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-brand-300 hover:bg-brand-50 hover:text-brand-700 disabled:opacity-60"
                            >
                              {subiendo ? (
                                <Loader2 className="size-3.5 animate-spin" />
                              ) : (
                                <Upload className="size-3.5" />
                              )}
                              {p.imagenUrl ? "Cambiar foto" : "Subir foto"}
                            </button>
                          )}
                          {puedeEditarImagenes && (
                            <MenuAcciones
                              acciones={[
                                ...(puedeEditarPrecio
                                  ? [{ label: "Precio de venta", onClick: () => setEditando({ tipo: "precio", producto: p }) }]
                                  : []),
                                { label: "Proveedores", onClick: () => setEditando({ tipo: "proveedores", producto: p }) },
                                { label: "Plazo de atención", onClick: () => setEditando({ tipo: "plazo", producto: p }) },
                                { label: "Ficha del producto", onClick: () => setFicha(p.productId) },
                              ]}
                            />
                          )}
                        </div>
                      </li>
                    );
                  })}
                </ul>
                {filtrados.length > LIMITE_RESULTADOS && (
                  <p className="border-t border-slate-100 px-4 py-3 text-center text-xs text-slate-400">
                    Mostrando {LIMITE_RESULTADOS} de {filtrados.length}
                  </p>
                )}
              </>
            )}
          </>
        )}
      </Card>
      </>
      )}

      {cargaMasiva && (
        <CargaMasivaFotos
          productos={productos}
          codigoAProducto={codigoAProducto}
          onSubida={(productId, url) =>
            setProductos((prev) => prev.map((p) => (p.productId === productId ? { ...p, imagenUrl: url } : p)))
          }
          onCerrar={() => setCargaMasiva(false)}
        />
      )}
      {ficha && <FichaProducto productId={ficha} onGuardado={onFichaGuardada} onCerrar={() => setFicha(null)} />}
      {editando?.tipo === "proveedores" && (
        <DialogoProveedores
          titulo={`Proveedores · ${editando.producto.skuBase}`}
          proveedores={proveedores}
          seleccionInicial={coberturaPorProducto[editando.producto.productId] ?? []}
          onGuardar={(ids) => onGuardarProveedores(editando.producto, ids)}
          onCerrar={() => setEditando(null)}
        />
      )}
      {editando?.tipo === "precio" && (
        <DialogoValor
          titulo={`Precio de venta · ${editando.producto.skuBase}`}
          etiqueta={`Precio unitario en ${empresas.find((e) => e.companyId === empresaPrecios)?.code ?? "la empresa"}`}
          valorInicial={precios[editando.producto.productId]?.precio ?? null}
          prefijo="S/"
          min={0.01}
          step="0.01"
          onGuardar={(v) => onGuardarPrecio(editando.producto, v)}
          onCerrar={() => setEditando(null)}
        />
      )}
      {editando?.tipo === "plazo" && (
        <DialogoValor
          titulo={`Plazo de atención · ${editando.producto.skuBase}`}
          etiqueta="Días calendario"
          valorInicial={editando.producto.plazoAtencionDias}
          sufijo="días"
          min={0}
          max={3650}
          step="1"
          permitirVacio
          onGuardar={(v) => onGuardarPlazo(editando.producto, v)}
          onCerrar={() => setEditando(null)}
        />
      )}
    </div>
  );
}
