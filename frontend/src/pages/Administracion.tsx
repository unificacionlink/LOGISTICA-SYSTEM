import { useMemo, useState } from "react";
import { useDatos } from "../api/useDatos";
import { useSearchParams } from "react-router-dom";
import { Bug, Building2, Contact, Landmark, MapPin, RefreshCw, ScrollText, Users } from "lucide-react";
import { cerrarCeco, crearCeco, fijarDireccionCeco, obtenerAdmin, reabrirCeco, renombrarCeco, sincronizarRrhh } from "../api/admin";
import type { AdminDatos, CecoAdmin } from "../api/types";
import Alert from "../components/ui/Alert";
import Button from "../components/ui/Button";
import { Card, CardBody } from "../components/ui/Card";
import { useConfirmar } from "../components/ui/Confirmacion";
import EmptyState from "../components/ui/EmptyState";
import Field, { inputClass } from "../components/ui/Field";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton, SkeletonTable } from "../components/ui/Skeleton";
import PestanaEmpresas from "../components/admin/PestanaEmpresas";
import PestanaPadron from "../components/admin/PestanaPadron";
import PestanaObservaciones from "../components/admin/PestanaObservaciones";
import PestanaRegistro from "../components/admin/PestanaRegistro";
import PestanaUsuarios from "../components/admin/PestanaUsuarios";
import { EMPRESAS } from "../components/empresas";

type Pestana = "usuarios" | "personal" | "cecos" | "empresas" | "rrhh" | "registro" | "observaciones";

const PESTANAS: { id: Pestana; label: string; icon: typeof Users }[] = [
  { id: "usuarios", label: "Usuarios", icon: Users },
  { id: "personal", label: "Personal", icon: Contact },
  { id: "cecos", label: "CECOs", icon: Building2 },
  { id: "empresas", label: "Empresas", icon: Landmark },
  { id: "rrhh", label: "RR.HH.", icon: RefreshCw },
  { id: "registro", label: "Registro", icon: ScrollText },
  { id: "observaciones", label: "Observaciones", icon: Bug },
];

const thClass = "px-5 py-3";

function fmtFechaHora(iso: string | null): string {
  if (!iso) return "—";
  return new Date(iso).toLocaleString("es-PE", { dateStyle: "short", timeStyle: "short" });
}

export default function Administracion() {
  const [params, setParams] = useSearchParams();
  const tab = (PESTANAS.some((p) => p.id === params.get("tab")) ? params.get("tab") : "usuarios") as Pestana;
  // Memoria de la pestana (DEC-L073): las escrituras devuelven los datos completos.
  const admin = useDatos("admin", obtenerAdmin);
  const datos = admin.datos;
  const setDatos = admin.mutar;
  const [errorAccion, setError] = useState<string | null>(null);
  const error = errorAccion ?? admin.error;
  const [exito, setExito] = useState<string | null>(null);

  function recargar() {
    void admin.recargar();
  }


  /** Aplica la respuesta de una escritura (siempre devuelve los datos completos). */
  function aplicar(res: { ok: boolean; result: AdminDatos | null; message: string }): boolean {
    if (res.ok && res.result) {
      setDatos(res.result);
      setError(null);
      setExito(res.message);
      return true;
    }
    setExito(null);
    setError(res.message);
    return false;
  }

  return (
    <div>
      <PageHeader title="Administración" />

      <div role="tablist" className="mb-4 flex flex-wrap gap-1 border-b border-slate-200">
        {PESTANAS.map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            type="button"
            role="tab"
            aria-selected={tab === id}
            onClick={() => {
              setParams({ tab: id }, { replace: true });
              setExito(null);
              setError(null);
            }}
            className={`-mb-px flex shrink-0 items-center gap-2 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors ${
              tab === id ? "border-brand-600 text-brand-700" : "border-transparent text-slate-500 hover:text-slate-700"
            }`}
          >
            <Icon className="size-4" />
            {label}
          </button>
        ))}
      </div>

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}
      {exito && <Alert tone="good" className="mb-4">{exito}</Alert>}

      {tab === "observaciones" ? (
        // DEC-L104: reportes hechos desde el boton "Reportar"; carga lo suyo.
        <PestanaObservaciones />
      ) : tab === "registro" ? (
        // DEC-L060: no depende de los datos de usuarios; carga lo suyo.
        <PestanaRegistro />
      ) : tab === "empresas" ? (
        // DEC-L079: datos, logo y firmas de la OC F-LOG-09; carga lo suyo.
        <PestanaEmpresas />
      ) : !datos ? (
        !error && (
          <Card className="overflow-hidden">
            <SkeletonTable cols={5} />
          </Card>
        )
      ) : tab === "usuarios" ? (
        <PestanaUsuarios datos={datos} aplicar={aplicar} />
      ) : tab === "personal" ? (
        <PestanaPadron datos={datos} recargarAdmin={recargar} />
      ) : tab === "cecos" ? (
        <PestanaCecos datos={datos} aplicar={aplicar} />
      ) : (
        <PestanaRrhh datos={datos} aplicar={aplicar} />
      )}
    </div>
  );
}

type Aplicar = (res: { ok: boolean; result: AdminDatos | null; message: string }) => boolean;

// ---------------------------------------------------------------- CECOs

/** Opción del filtro que muestra los CECOs cerrados. */
const CERRADOS = "cerrados";

function PestanaCecos({ datos, aplicar }: { datos: AdminDatos; aplicar: Aplicar }) {
  const [creando, setCreando] = useState(false);
  const [empresa, setEmpresa] = useState("");
  const [code, setCode] = useState("");
  const [nombre, setNombre] = useState("");
  const [guardando, setGuardando] = useState(false);
  const activos = useMemo(() => datos.cecos.filter((c) => c.activo), [datos.cecos]);
  // Filtro por empresa: los CECOs de las 3 empresas en una sola lista son muchos.
  const [filtroEmpresa, setFiltroEmpresa] = useState<string | null>(null);
  const empresasConCecos = useMemo(() => {
    const conteo = new Map<string, number>();
    for (const c of activos) conteo.set(c.empresaCode, (conteo.get(c.empresaCode) ?? 0) + 1);
    // Orden fijo de EMPRESAS; una empresa nueva va al final.
    const rango = (code: string) => {
      const i = EMPRESAS.findIndex((e) => e.code === code);
      return i < 0 ? EMPRESAS.length : i;
    };
    return [...conteo.entries()]
      .sort((a, b) => rango(a[0]) - rango(b[0]))
      .map(([code, n]) => ({ code, n, label: EMPRESAS.find((e) => e.code === code)?.label ?? code }));
  }, [activos]);
  // Cerrados (DEC-L134): se ven aparte, solo para reabrirlos.
  const cerrados = useMemo(() => datos.cecos.filter((c) => !c.activo), [datos.cecos]);
  const verCerrados = filtroEmpresa === CERRADOS && cerrados.length > 0;
  const opciones = [
    { code: null as string | null, label: "Todas", n: activos.length },
    ...empresasConCecos,
    ...(cerrados.length > 0 ? [{ code: CERRADOS, label: "Cerrados", n: cerrados.length }] : []),
  ];
  const confirmar = useConfirmar();
  const visibles = verCerrados ? cerrados : filtroEmpresa && filtroEmpresa !== CERRADOS ? activos.filter((c) => c.empresaCode === filtroEmpresa) : activos;
  // Aprobador del CECO (DEC-L030): se asigna desde la ficha del usuario (DEC-L037).
  const nombres = useMemo(() => new Map(datos.usuarios.map((u) => [u.id, u.nombre])), [datos.usuarios]);

  async function onCerrar(c: CecoAdmin) {
    const r = await confirmar({
      titulo: `¿Cerrar el CECO ${c.code} ${c.nombre}?`,
      mensaje: "Nadie podrá pedir para este CECO. Lo que ya está en curso continúa.",
      confirmar: "Cerrar CECO",
      peligro: true,
      motivo: "Motivo del cierre",
    });
    if (r) aplicar(await cerrarCeco(c.id, r.motivo));
  }

  async function onReabrir(c: CecoAdmin) {
    const r = await confirmar({ titulo: `¿Reabrir el CECO ${c.code} ${c.nombre}?`, confirmar: "Reabrir" });
    if (r && aplicar(await reabrirCeco(c.id)) && cerrados.length === 1) setFiltroEmpresa(null);
  }

  /** Abre el alta con la empresa que se está viendo; en «Todas» hay que elegirla. */
  function onNuevo() {
    setEmpresa(datos.empresas.some((e) => e.code === filtroEmpresa) ? (filtroEmpresa ?? "") : "");
    setCreando(true);
  }

  async function onCrear(e: React.FormEvent) {
    e.preventDefault();
    setGuardando(true);
    try {
      if (aplicar(await crearCeco(empresa, code, nombre))) {
        setCode("");
        setNombre("");
        setCreando(false);
        setFiltroEmpresa(empresa);
      }
    } finally {
      setGuardando(false);
    }
  }

  return (
    <>
      <div className="mb-3">
        {!creando ? (
          <Button variant="secondary" onClick={onNuevo}>
            Nuevo CECO
          </Button>
        ) : (
          <Card>
            <CardBody>
              <form onSubmit={onCrear} className="flex flex-wrap items-end gap-3">
                <Field label="Empresa" required>
                  <select required value={empresa} onChange={(e) => setEmpresa(e.target.value)} className={inputClass}>
                    <option value="">Elige…</option>
                    {datos.empresas.map((e) => (
                      <option key={e.id} value={e.code}>
                        {EMPRESAS.find((x) => x.code === e.code)?.label ?? e.code}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="Código" required>
                  <input required value={code} onChange={(e) => setCode(e.target.value)} className={`${inputClass} w-28`} />
                </Field>
                <Field label="Nombre" required>
                  <input required value={nombre} onChange={(e) => setNombre(e.target.value)} className={`${inputClass} w-64`} />
                </Field>
                <Button type="submit" loading={guardando}>
                  Crear
                </Button>
                <Button type="button" variant="ghost" onClick={() => setCreando(false)}>
                  Cancelar
                </Button>
              </form>
            </CardBody>
          </Card>
        )}
      </div>
      {opciones.length > 2 && (
        <div role="radiogroup" aria-label="Empresa" className="mb-3 inline-flex rounded-md border border-slate-200 bg-white p-0.5">
          {opciones.map((e) => (
            <button
              key={e.code ?? "todas"}
              type="button"
              role="radio"
              aria-checked={filtroEmpresa === e.code}
              onClick={() => setFiltroEmpresa(e.code)}
              className={`rounded px-3 py-1.5 text-[0.8125rem] transition-colors ${
                filtroEmpresa === e.code ? "bg-brand-700 font-medium text-white" : "text-slate-600 hover:text-slate-900"
              }`}
            >
              {e.label} <span className={filtroEmpresa === e.code ? "text-white/70" : "text-slate-400"}>{e.n}</span>
            </button>
          ))}
        </div>
      )}
      <Card className="overflow-hidden">
        {visibles.length === 0 ? (
          <EmptyState icon={Building2} title="Aún no hay CECOs" />
        ) : (
          <table className="tabla">
            <thead>
              <tr className="border-b border-slate-200 cabecera-tabla">
                <th className={thClass}>Empresa</th>
                <th className={thClass}>Código</th>
                <th className={thClass}>Nombre</th>
                <th className={thClass}>Aprobador</th>
                <th className={thClass}>Suplente</th>
                <th className={thClass}>Dirección de entrega</th>
                <th className={thClass} aria-label="Acciones" />
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {visibles.map((c) => (
                <tr key={c.id}>
                  <td className="px-5 py-2.5 font-mono text-xs">{c.empresaCode}</td>
                  <td className="px-5 py-2.5 font-mono text-xs">{c.code}</td>
                  <td className="col-flex px-5 py-1.5 text-sm" title={c.nombre}>
                    {c.activo ? (
                      <CeldaTexto
                        valor={c.nombre}
                        etiqueta="Nombre del CECO"
                        maxLength={120}
                        requerido
                        guardar={async (nombre) => aplicar(await renombrarCeco(c.id, nombre))}
                      />
                    ) : (
                      c.nombre
                    )}
                  </td>
                  <td className="px-5 py-2.5 text-xs text-slate-600">
                    {c.aprobadorId ? (nombres.get(c.aprobadorId) ?? "—") : <span className="text-slate-400">Sin asignar</span>}
                  </td>
                  <td className="px-5 py-2.5 text-xs text-slate-600">
                    {c.suplenteId ? (nombres.get(c.suplenteId) ?? "—") : <span className="text-slate-400">—</span>}
                  </td>
                  <td className="px-5 py-1.5 text-xs">
                    {c.activo ? (
                      <CeldaTexto
                        valor={c.direccion}
                        etiqueta="Dirección de entrega"
                        placeholder="Av., número, distrito, provincia"
                        maxLength={250}
                        guardar={async (direccion) => aplicar(await fijarDireccionCeco(c.id, direccion))}
                      />
                    ) : (
                      (c.direccion ?? "—")
                    )}
                  </td>
                  <td className="px-5 py-1.5 text-right">
                    <Button size="sm" variant="ghost" onClick={() => void (c.activo ? onCerrar(c) : onReabrir(c))}>
                      {c.activo ? "Cerrar" : "Reabrir"}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
    </>
  );
}

/**
 * Dato del CECO editable en la misma fila: su nombre (DEC-L138) o su dirección
 * de entrega (DEC-L112). Enter guarda, Escape cancela.
 */
function CeldaTexto({
  valor: actual,
  etiqueta,
  placeholder,
  maxLength,
  requerido = false,
  guardar: enviar,
}: {
  valor: string | null;
  etiqueta: string;
  placeholder?: string;
  maxLength: number;
  requerido?: boolean;
  /** true si se guardó. */
  guardar: (valor: string) => Promise<boolean>;
}) {
  const [editando, setEditando] = useState(false);
  const [valor, setValor] = useState(actual ?? "");
  const [guardando, setGuardando] = useState(false);

  function abrir() {
    setValor(actual ?? "");
    setEditando(true);
  }

  async function guardar() {
    if (valor.trim() === (actual ?? "")) {
      setEditando(false);
      return;
    }
    setGuardando(true);
    try {
      if (await enviar(valor)) setEditando(false);
    } finally {
      setGuardando(false);
    }
  }

  if (editando) {
    return (
      <form
        className="flex items-center gap-1.5"
        onSubmit={(e) => {
          e.preventDefault();
          void guardar();
        }}
      >
        <input
          autoFocus
          required={requerido}
          value={valor}
          maxLength={maxLength}
          disabled={guardando}
          onChange={(e) => setValor(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Escape") setEditando(false);
          }}
          placeholder={placeholder}
          aria-label={etiqueta}
          className={`${inputClass} h-8 w-[18rem] text-xs`}
        />
        <Button type="submit" size="sm" loading={guardando}>
          Guardar
        </Button>
      </form>
    );
  }
  return actual ? (
    <button
      type="button"
      onClick={abrir}
      title={`${actual} · Editar`}
      className="block max-w-[18rem] truncate text-left text-slate-700 hover:text-brand-700"
    >
      {actual}
    </button>
  ) : (
    <button type="button" onClick={abrir} className="inline-flex items-center gap-1 text-brand-700 hover:underline">
      <MapPin className="size-3.5" />
      Agregar
    </button>
  );
}

// ---------------------------------------------------------------- RR.HH.

function PestanaRrhh({ datos, aplicar }: { datos: AdminDatos; aplicar: Aplicar }) {
  const [sincronizando, setSincronizando] = useState(false);
  const r = datos.ultimoResultado;

  async function onSincronizar() {
    setSincronizando(true);
    try {
      aplicar(await sincronizarRrhh());
    } finally {
      setSincronizando(false);
    }
  }

  const cubiertas = datos.empresas.filter((e) => !e.altaManual).map((e) => e.code);
  const manuales = datos.empresas.filter((e) => e.altaManual).map((e) => e.code);

  return (
    <Card>
      <CardBody className="flex flex-col gap-5">
        {!datos.syncConfigurado && (
          <Alert tone="info">
            La sincronización no está configurada en el servidor (RRHH_API_URL y RRHH_SYNC_SERVICE_TOKEN).
          </Alert>
        )}
        <dl className="grid gap-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="rotulo">Última sincronización</dt>
            <dd className="mt-1 text-slate-800">{fmtFechaHora(datos.ultimaSincronizacion)}</dd>
          </div>
          <div>
            <dt className="rotulo">Personal desde RR.HH.</dt>
            <dd className="mt-1 font-mono text-xs text-slate-700">{cubiertas.join(" · ") || "—"}</dd>
          </div>
          <div>
            <dt className="rotulo">Personal a mano</dt>
            <dd className="mt-1 font-mono text-xs text-slate-700">{manuales.join(" · ") || "—"}</dd>
          </div>
        </dl>
        <Button
          className="self-start"
          loading={sincronizando}
          disabled={!datos.syncConfigurado}
          icon={<RefreshCw className="size-4" />}
          onClick={onSincronizar}
        >
          Sincronizar ahora
        </Button>
        {sincronizando && <Skeleton className="h-16 w-full" />}
        {r && !sincronizando && (
          <div className="rounded-lg border border-slate-200 p-4">
            <div className="rotulo mb-2">Resultado · {fmtFechaHora(r.ejecutadoEn)}</div>
            <div className="flex flex-wrap gap-x-6 gap-y-1 text-sm text-slate-600">
              <span>
                <b className="text-slate-900">{r.recibidos}</b> personas recibidas
              </span>
              <span>
                <b className="text-emerald-700">{r.creados}</b> nuevas
              </span>
              <span>
                <b className="text-slate-900">{r.actualizados}</b> con cambios
              </span>
              <span>
                <b className={r.desactivados ? "text-rose-700" : "text-slate-900"}>{r.desactivados}</b> ceses
              </span>
              <span>
                <b className="text-slate-900">{r.cecosCreados}</b> CECOs nuevos
              </span>
            </div>
            {r.avisos.length > 0 && (
              <ul className="mt-3 flex flex-col gap-1 text-xs text-amber-800">
                {r.avisos.map((a) => (
                  <li key={a}>{a}</li>
                ))}
              </ul>
            )}
          </div>
        )}
      </CardBody>
    </Card>
  );
}
