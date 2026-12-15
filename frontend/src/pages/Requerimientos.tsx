import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { ArrowDownUp, Inbox, Kanban, List, Plus, Search, X } from "lucide-react";
import { obtenerBandeja, obtenerTablero } from "../api/requerimientos";
import type { FilaBandeja } from "../api/types";
import { invalidar } from "../api/cache";
import { useDatos } from "../api/useDatos";
import { useAuth } from "../auth/AuthContext";
import { EMPRESAS } from "../components/empresas";
import FilaRequerimiento, { GRID_FILA } from "../components/requerimientos/FilaRequerimiento";
import PanelNumeracion from "../components/requerimientos/PanelNumeracion";
import PanelRequerimiento from "../components/requerimientos/PanelRequerimiento";
import TableroRequerimientosVista from "../components/requerimientos/TableroRequerimientos";
import Alert from "../components/ui/Alert";
import Button from "../components/ui/Button";
import { Card } from "../components/ui/Card";
import EmptyState from "../components/ui/EmptyState";
import MenuAcciones from "../components/ui/MenuAcciones";
import { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton } from "../components/ui/Skeleton";

const CLAVE_EMPRESA = "requerimientos.empresa";

// Mismas vistas que BandejaService: se pintan antes de que llegue la respuesta.
const VISTAS_GESTOR = [
  { id: "atencion", label: "Requieren atención" },
  { id: "compras", label: "Compras" },
  { id: "despacho", label: "Despacho" },
  { id: "seguimiento", label: "Seguimiento" },
  { id: "cerrados", label: "Cerrados" },
];
const VISTAS_SOLICITANTE = [
  { id: "pendientes", label: "Pendientes míos" },
  { id: "proceso", label: "En proceso" },
  { id: "cerrados", label: "Cerrados" },
];

const VACIO: Record<string, string> = {
  atencion: "Nada por atender",
  compras: "Sin compras en curso",
  despacho: "Nada por despachar",
  seguimiento: "Nada en seguimiento",
  cerrados: "Sin requerimientos cerrados",
  pendientes: "No tienes pendientes",
  proceso: "Nada en proceso",
};

/**
 * Empresa elegida por Logistica/ADMIN, recordada por usuario. Quien pide no la
 * recuerda: si el navegador lo compartio otra cuenta, un filtro ajeno le dejaba
 * la bandeja en 0 sin selector para quitarlo.
 */
function leerEmpresaGuardada(usuarioId: string | undefined): string {
  if (!usuarioId) return "";
  try {
    return localStorage.getItem(`${CLAVE_EMPRESA}:${usuarioId}`) ?? "";
  } catch {
    return "";
  }
}

function FilaEsqueleto() {
  return (
    <div className={`grid gap-2 px-4 py-3.5 md:gap-4 md:pr-48 ${GRID_FILA}`}>
      <div className="flex flex-col gap-2">
        <Skeleton className="h-3.5 w-3/5" />
        <Skeleton className="h-3 w-2/5" />
      </div>
      <div className="flex flex-col gap-1.5">
        <Skeleton className="h-1.5 w-full" />
        <Skeleton className="h-3 w-16" />
      </div>
      <Skeleton className="h-3.5 w-20" />
      <Skeleton className="h-5 w-24 md:ml-auto" />
    </div>
  );
}

/** Orden de la lista (DEC-L105); "" = número de requerimiento, el más reciente arriba. */
const ORDENES = [
  { id: "", label: "Número" },
  { id: "emision", label: "Fecha de emisión" },
  { id: "requerida", label: "Fecha requerida" },
  { id: "prioridad", label: "Prioridad" },
  { id: "ceco", label: "Centro de costo" },
];

/**
 * Bandeja operativa de Requerimientos (DEC-L048, referencia ERPNext Material
 * Request): vistas por trabajo pendiente, empresa, busqueda y orden resueltos
 * en el servidor; cada fila muestra lo pedido, su avance y la siguiente accion;
 * el detalle se abre en un panel lateral sin salir de la bandeja.
 */
export default function Requerimientos() {
  const { tieneAlgunRol, usuario } = useAuth();
  const esGestor = tieneAlgunRol("LOGISTICA", "ADMIN");
  const vistasBase = esGestor ? VISTAS_GESTOR : VISTAS_SOLICITANTE;
  const [params, setParams] = useSearchParams();

  const vista = vistasBase.find((v) => v.id === params.get("vista"))?.id ?? vistasBase[0].id;
  const empresa = params.get("empresa") ?? (esGestor ? leerEmpresaGuardada(usuario?.id) : "");
  const q = params.get("q") ?? "";
  // Orden de la lista (DEC-L105): por defecto el numero de requerimiento.
  const orden = ORDENES.some((o) => o.id === params.get("orden")) ? (params.get("orden") as string) : "";
  const reqAbierto = params.get("req");
  // Tablero Kanban (DEC-L067): solo Logistica/ADMIN, con la misma empresa y busqueda.
  const enTablero = esGestor && params.get("modo") === "tablero";

  const [texto, setTexto] = useState(q);
  const [numeracionAbierta, setNumeracionAbierta] = useState(false);
  const [masCargando, setMasCargando] = useState(false);
  const [errorMas, setErrorMas] = useState<string | null>(null);

  // Memoria de la pestana (DEC-L073): al volver se ve al instante lo ultimo y se
  // actualiza por detras. La clave lleva los filtros.
  const claveBandeja = enTablero ? null : `bandeja:${vista}|${empresa}|${q}|${orden}`;
  const bandeja = useDatos(claveBandeja, () => obtenerBandeja({ vista, empresa, q, orden }));
  const tableroDatos = useDatos(enTablero ? `tablero:${empresa}|${q}` : null, () => obtenerTablero({ empresa, q }));
  const datos = bandeja.datos;
  const tablero = tableroDatos.datos;
  const cargando = enTablero ? tableroDatos.cargando : bandeja.cargando;
  const error = (enTablero ? tableroDatos.error : bandeja.error) ?? errorMas;

  // Paginas extra de "Mostrar mas": valen para la clave con que se pidieron.
  const [extra, setExtra] = useState<{ clave: string | null; pagina: number; filas: FilaBandeja[] }>({
    clave: null,
    pagina: 1,
    filas: [],
  });
  const extraVigente = extra.clave === claveBandeja ? extra : null;
  const filas = useMemo(() => {
    if (!datos) return [];
    if (!extraVigente) return datos.filas;
    const vistos = new Set(datos.filas.map((f) => f.id));
    return [...datos.filas, ...extraVigente.filas.filter((f) => !vistos.has(f.id))];
  }, [datos, extraVigente]);

  const cambiar = useCallback(
    (cambios: Record<string, string | null>) => {
      setParams(
        (prev) => {
          const p = new URLSearchParams(prev);
          for (const [k, v] of Object.entries(cambios)) {
            if (v) p.set(k, v);
            else p.delete(k);
          }
          return p;
        },
        { replace: true },
      );
    },
    [setParams],
  );

  // setParams cambia con cada cambio de URL: la fila memorizada recibe una
  // funcion fija que usa siempre la ultima version de cambiar.
  const cambiarRef = useRef(cambiar);
  useEffect(() => {
    cambiarRef.current = cambiar;
  }, [cambiar]);
  const abrirReq = useCallback((id: string) => cambiarRef.current({ req: id }), []);

  // La busqueda espera a que se deje de escribir.
  useEffect(() => {
    const t = setTimeout(() => {
      if (texto.trim() !== q) cambiar({ q: texto.trim() || null });
    }, 250);
    return () => clearTimeout(t);
  }, [texto, q, cambiar]);

  async function mostrarMas() {
    if (!datos) return;
    setMasCargando(true);
    try {
      const pagina = (extraVigente?.pagina ?? datos.pagina) + 1;
      const res = await obtenerBandeja({ vista, empresa, q, orden, pagina });
      const resultado = res.result;
      if (res.ok && resultado) {
        setExtra({ clave: claveBandeja, pagina, filas: [...(extraVigente?.filas ?? []), ...resultado.filas] });
        setErrorMas(null);
      } else setErrorMas(res.message);
    } finally {
      setMasCargando(false);
    }
  }

  function elegirEmpresa(code: string) {
    cambiar({ empresa: code || null });
    if (!esGestor || !usuario) return;
    try {
      localStorage.setItem(`${CLAVE_EMPRESA}:${usuario.id}`, code);
    } catch {
      // Sin almacenamiento: solo no se recuerda la eleccion.
    }
  }

  const conteoVista = useMemo(() => new Map((datos?.vistas ?? []).map((v) => [v.id, v.total])), [datos]);
  const fuenteEmpresas = enTablero ? tablero?.empresas : datos?.empresas;
  const conteoEmpresa = useMemo(() => new Map((fuenteEmpresas ?? []).map((e) => [e.code, e.total])), [fuenteEmpresas]);
  const totalEmpresas = (fuenteEmpresas ?? []).reduce((s, e) => s + e.total, 0);
  const hayConteo = enTablero ? !!tablero : !!datos;
  // Logistica ve siempre las tres empresas; quien pide, solo si tiene de varias.
  const empresas = esGestor ? EMPRESAS : EMPRESAS.filter((e) => conteoEmpresa.has(e.code));
  const conSelector = esGestor || empresas.length > 1;
  const conEmpresa = conSelector && !empresa;
  const filaAbierta =
    (enTablero
      ? tablero?.columnas.flatMap((c) => c.tarjetas).find((f) => f.id === reqAbierto)
      : filas.find((f) => f.id === reqAbierto)) ?? null;

  return (
    <div>
      <PageHeader
        title="Requerimientos"
        actions={
          <div className="flex items-center gap-2">
            <Button data-tutorial="req-nuevo" href="/requerimientos/nuevo" icon={<Plus className="size-4" />}>
              Nuevo requerimiento
            </Button>
            {esGestor && (
              <MenuAcciones
                acciones={[{ label: "Numeración de requerimientos", onClick: () => setNumeracionAbierta(true) }]}
              />
            )}
          </div>
        }
      />
      {numeracionAbierta && <PanelNumeracion onCerrar={() => setNumeracionAbierta(false)} />}
      {error && (
        <Alert tone="danger" className="mb-4">
          {error}
        </Alert>
      )}

      <div className="mb-3 flex flex-col gap-2 lg:flex-row lg:items-center">
        {conSelector && (
          <div
            role="tablist"
            aria-label="Empresa"
            className="flex shrink-0 gap-1 overflow-x-auto rounded-lg border border-slate-200 bg-slate-50 p-1"
          >
            {[{ code: "", label: "Todas", marca: "" }, ...empresas].map((e) => {
              const activa = empresa === e.code;
              const n = e.code ? (conteoEmpresa.get(e.code) ?? 0) : totalEmpresas;
              return (
                <button
                  key={e.code || "todas"}
                  type="button"
                  role="tab"
                  aria-selected={activa}
                  onClick={() => elegirEmpresa(e.code)}
                  className={`flex shrink-0 items-center gap-2 rounded-md px-3 py-1.5 text-sm font-medium transition-colors ${
                    activa ? "bg-white text-slate-900 shadow-boton" : "text-slate-500 hover:text-slate-800"
                  }`}
                >
                  {e.marca && <span className={`size-2 rounded-full ${e.marca}`} aria-hidden="true" />}
                  {e.label}
                  <span className="font-mono text-xs tabular-nums text-slate-400">{hayConteo ? n : "–"}</span>
                </button>
              );
            })}
          </div>
        )}
        <label className="relative min-w-0 flex-1">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-slate-400" />
          <input
            value={texto}
            onChange={(e) => setTexto(e.target.value)}
            placeholder={
              esGestor ? "Buscar por código, producto, CECO o solicitante" : "Buscar por código, producto o CECO"
            }
            className={`${inputClass} w-full pl-9 pr-9`}
          />
          {texto && (
            <button
              type="button"
              onClick={() => setTexto("")}
              aria-label="Limpiar búsqueda"
              className="absolute right-2 top-1/2 -translate-y-1/2 rounded p-1 text-slate-400 hover:text-slate-700"
            >
              <X className="size-3.5" />
            </button>
          )}
        </label>
        {!enTablero && (
          <label className="flex shrink-0 items-center gap-2 self-start text-sm text-slate-500 lg:self-auto">
            <ArrowDownUp className="size-4" aria-hidden />
            <span className="sr-only">Ordenar por</span>
            <select
              value={orden}
              onChange={(e) => cambiar({ orden: e.target.value || null })}
              className={`${inputClass} w-auto py-1.5`}
            >
              {ORDENES.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.label}
                </option>
              ))}
            </select>
          </label>
        )}
        {esGestor && (
          <div
            role="group"
            aria-label="Modo de vista"
            className="flex shrink-0 gap-1 self-start rounded-lg border border-slate-200 bg-slate-50 p-1 lg:self-auto"
          >
            {[
              { id: null, label: "Lista", icono: List },
              { id: "tablero", label: "Tablero", icono: Kanban },
            ].map((m) => {
              const activo = enTablero === (m.id === "tablero");
              return (
                <button
                  key={m.label}
                  type="button"
                  aria-pressed={activo}
                  onClick={() => cambiar({ modo: m.id })}
                  className={`flex items-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium transition-colors ${
                    activo ? "bg-white text-slate-900 shadow-boton" : "text-slate-500 hover:text-slate-800"
                  }`}
                >
                  <m.icono className="size-4" />
                  {m.label}
                </button>
              );
            })}
          </div>
        )}
      </div>

      {enTablero ? (
        <TableroRequerimientosVista
          datos={tablero}
          conEmpresa={!empresa}
          reqAbierto={reqAbierto}
          onAbrir={abrirReq}
        />
      ) : (
        <>
          <div role="tablist" aria-label="Vista" data-tutorial="req-vistas" className="mb-3 flex gap-1 overflow-x-auto border-b border-slate-200">
            {vistasBase.map((v) => (
              <button
                key={v.id}
                type="button"
                role="tab"
                aria-selected={vista === v.id}
                onClick={() => cambiar({ vista: v.id === vistasBase[0].id ? null : v.id })}
                className={`-mb-px flex shrink-0 items-center gap-1.5 border-b-2 px-3 py-2 text-sm font-medium transition-colors ${
                  vista === v.id
                    ? "border-brand-600 text-brand-700"
                    : "border-transparent text-slate-500 hover:text-slate-800"
                }`}
              >
                {v.label}
                <span
                  className={`rounded-md px-1.5 font-mono text-xs tabular-nums ${
                    vista === v.id ? "bg-brand-50 text-brand-700" : "text-slate-400"
                  }`}
                >
                  {datos ? (conteoVista.get(v.id) ?? 0) : "–"}
                </span>
              </button>
            ))}
          </div>

          <Card className="overflow-hidden">
            <div className="cabecera-tabla hidden border-b border-slate-200 pl-4 md:flex md:items-center">
              <div className={`grid flex-1 gap-x-4 pr-3 ${GRID_FILA}`}>
                <span className="py-2.5">Requerimiento</span>
                <span className="py-2.5">Avance</span>
                <span className="py-2.5">Requerido</span>
                <span className="py-2.5 text-right">Estado</span>
              </div>
              <span className="w-44 shrink-0 py-2.5 pr-4 text-center">Siguiente paso</span>
            </div>

            {cargando ? (
              <div className="divide-y divide-slate-100">
                {[0, 1, 2, 3, 4, 5].map((k) => (
                  <FilaEsqueleto key={k} />
                ))}
              </div>
            ) : filas.length === 0 ? (
              <EmptyState
                icon={Inbox}
                title={q ? "Sin resultados" : (VACIO[vista] ?? "Sin requerimientos")}
                action={
                  q ? (
                    <Button variant="secondary" size="sm" onClick={() => setTexto("")}>
                      Quitar búsqueda
                    </Button>
                  ) : undefined
                }
              />
            ) : (
              <>
                <ul className="divide-y divide-slate-100">
                  {filas.map((f) => (
                    <FilaRequerimiento
                      key={f.id}
                      f={f}
                      esGestor={esGestor}
                      conEmpresa={conEmpresa}
                      seleccionada={f.id === reqAbierto}
                      vista={vista}
                      onAbrir={abrirReq}
                    />
                  ))}
                </ul>
                {datos && filas.length < datos.total && (
                  <div className="border-t border-slate-100 px-4 py-3 text-center">
                    <Button variant="ghost" size="sm" loading={masCargando} onClick={mostrarMas}>
                      Mostrar más ({datos.total - filas.length} restantes)
                    </Button>
                  </div>
                )}
              </>
            )}
          </Card>
        </>
      )}

      {reqAbierto && (
        <PanelRequerimiento
          key={reqAbierto}
          id={reqAbierto}
          fila={filaAbierta}
          esGestor={esGestor}
          onCerrar={() => cambiar({ req: null })}
          onCambio={() => invalidar("bandeja", "tablero")}
        />
      )}
    </div>
  );
}
