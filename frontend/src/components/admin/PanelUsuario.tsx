import { useEffect, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { Copy, Send, X } from "lucide-react";
import { asignarRoles, cambiarActivo, cambiarCorreo, cambiarTelefono, editarUsuario, enviarCredenciales, generarPasswordTemporal, permitirAprobarPropios } from "../../api/admin";
import type { AdminDatos, CecoAdmin, UsuarioAdmin } from "../../api/types";
import { useAuth } from "../../auth/AuthContext";
import { EMPRESAS } from "../empresas";
import Alert from "../ui/Alert";
import Badge from "../ui/Badge";
import Button from "../ui/Button";
import { useConfirmar } from "../ui/Confirmacion";
import Field, { inputClass } from "../ui/Field";
import CecosAprobados from "./CecosAprobados";
import CecosUsuario from "./CecosUsuario";
import FirmaUsuario from "./FirmaUsuario";
import { textoCorreo, textoIngreso } from "./ingreso";
import { ETIQUETA_ROL } from "./roles";

export type Aplicar = (res: { ok: boolean; result: AdminDatos | null; message: string }) => boolean;

/** Estado de acceso en una palabra: lo primero que ADMIN necesita saber de un usuario. */
export function EstadoAcceso({ u }: { u: UsuarioAdmin }) {
  if (!u.activo) return <Badge tone="gris">Inactivo</Badge>;
  if (!u.tieneAcceso) return <Badge tone="amarillo">Sin acceso</Badge>;
  if (u.debeCambiarPassword) return <Badge tone="azul">Por activar</Badge>;
  return <Badge tone="verde">Activo</Badge>;
}

function Seccion({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <section className="border-b border-slate-100 px-5 py-4 last:border-b-0">
      <h3 className="rotulo mb-2">{titulo}</h3>
      {children}
    </section>
  );
}

/**
 * Ficha de un usuario en panel lateral: roles, CECOs para pedir, CECOs que
 * aprueba, acceso y datos, todo en un solo lugar (Administracion > Usuarios).
 */
export default function PanelUsuario({
  u,
  roles,
  cecos,
  usuarios,
  aplicar: aplicarPagina,
  onCerrar,
}: {
  u: UsuarioAdmin;
  roles: string[];
  cecos: CecoAdmin[];
  usuarios: UsuarioAdmin[];
  aplicar: Aplicar;
  onCerrar: () => void;
}) {
  const { usuario: yo } = useAuth();
  const confirmar = useConfirmar();
  const [seleccion, setSeleccion] = useState<string[]>(u.roles);
  const [guardando, setGuardando] = useState<"roles" | "password" | "correo" | "activo" | null>(null);
  const [editando, setEditando] = useState(false);
  const [temporal, setTemporal] = useState<string | null>(null);
  const [copiado, setCopiado] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);
  // El resultado se muestra aqui: los avisos de la pagina quedan tapados por el panel.
  const aplicar: Aplicar = (res) => {
    const ok = aplicarPagina(res);
    setError(ok ? null : res.message);
    setAviso(ok ? res.message : null);
    return ok;
  };
  const cambiaronRoles = seleccion.toSorted().join() !== u.roles.toSorted().join();
  const aprueba = u.roles.includes("APROBADOR") || u.roles.includes("GERENCIA");
  const empresa = EMPRESAS.find((e) => e.code === u.empresaCode);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onCerrar();
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [onCerrar]);

  async function onGuardarRoles() {
    setGuardando("roles");
    try {
      aplicar(await asignarRoles(u.id, seleccion));
    } finally {
      setGuardando(null);
    }
  }

  async function onPassword() {
    if (
      u.tieneAcceso &&
      !(await confirmar({
        titulo: `¿Restablecer la contraseña de ${u.nombre}?`,
        mensaje: "Su contraseña actual deja de funcionar.",
        confirmar: "Restablecer",
      }))
    )
      return;
    setGuardando("password");
    setError(null);
    setAviso(null);
    try {
      const res = await generarPasswordTemporal(u.id);
      if (res.ok && res.result) setTemporal(res.result.password);
      else setError(res.message);
    } finally {
      setGuardando(null);
    }
  }

  async function onCorreo() {
    const ok = await confirmar({
      titulo: `¿Enviar credenciales a ${u.nombre}?`,
      mensaje: `Recibirá una contraseña nueva en ${u.correo}.${u.tieneAcceso ? " La actual deja de funcionar." : ""}`,
      confirmar: "Enviar",
    });
    if (!ok) return;
    setGuardando("correo");
    setTemporal(null);
    try {
      aplicar(await enviarCredenciales(u.id));
    } finally {
      setGuardando(null);
    }
  }

  async function onActivo() {
    if (
      u.activo &&
      !(await confirmar({
        titulo: `¿Desactivar a ${u.nombre}?`,
        mensaje: "No podrá ingresar al sistema.",
        confirmar: "Desactivar",
        peligro: true,
      }))
    )
      return;
    setGuardando("activo");
    try {
      aplicar(await cambiarActivo(u.id, !u.activo));
    } finally {
      setGuardando(null);
    }
  }

  return createPortal(
    <div
      className="animate-capa-in fixed inset-0 z-50 flex justify-end bg-slate-900/20"
      onMouseDown={(e) => e.target === e.currentTarget && onCerrar()}
    >
      <aside
        role="dialog"
        aria-modal="true"
        aria-labelledby="panel-usuario-titulo"
        className="flex h-full w-full max-w-xl flex-col border-l border-slate-200 bg-white shadow-flotante"
      >
        <header className="flex items-start gap-3 border-b border-slate-200 px-5 py-4">
          <div className="min-w-0 flex-1">
            <p className="flex items-center gap-1.5 text-xs text-slate-500">
              <span className={`size-1.5 rounded-full ${empresa?.marca ?? "bg-slate-400"}`} aria-hidden="true" />
              {empresa?.label ?? u.empresaCode ?? "Sin empresa"}
              <span className="text-slate-300">·</span>
              {u.fuente === "MANUAL" ? "Alta manual" : "RR.HH."}
            </p>
            <h2 id="panel-usuario-titulo" className="mt-1 truncate text-base font-semibold text-slate-900">
              {u.nombre}
            </h2>
            <p className="mt-0.5 flex items-center gap-2 text-sm text-slate-500">
              <span className="truncate">{u.correo}</span>
              <EstadoAcceso u={u} />
            </p>
          </div>
          <button
            type="button"
            onClick={onCerrar}
            aria-label="Cerrar"
            className="rounded-md p-1 text-slate-500 hover:bg-slate-100 hover:text-slate-900"
          >
            <X className="size-5" />
          </button>
        </header>

        <div className="flex-1 overflow-y-auto">
          {(error || aviso) && (
            <div className="px-5 pt-4">
              <Alert tone={error ? "danger" : "good"}>{error ?? aviso}</Alert>
            </div>
          )}

          <Seccion titulo="Roles">
            <div className="flex flex-wrap gap-1.5">
              {roles.map((r) => {
                const activo = seleccion.includes(r);
                const bloqueado = r === "ADMIN" && u.id === yo?.id;
                return (
                  <button
                    key={r}
                    type="button"
                    aria-pressed={activo}
                    disabled={bloqueado}
                    title={bloqueado ? "No puedes quitarte el rol de administrador" : undefined}
                    onClick={() => setSeleccion((prev) => (activo ? prev.filter((x) => x !== r) : [...prev, r]))}
                    className={`rounded-full border px-3 py-1 text-sm transition-colors disabled:cursor-not-allowed disabled:opacity-60 ${
                      activo
                        ? "border-brand-600 bg-brand-50 font-medium text-brand-800"
                        : "border-slate-200 text-slate-600 hover:border-slate-300"
                    }`}
                  >
                    {ETIQUETA_ROL[r] ?? r}
                  </button>
                );
              })}
            </div>
            {cambiaronRoles && (
              <div className="mt-3 flex gap-2">
                <Button size="sm" loading={guardando === "roles"} onClick={onGuardarRoles}>
                  Guardar roles
                </Button>
                <Button size="sm" variant="ghost" disabled={guardando === "roles"} onClick={() => setSeleccion(u.roles)}>
                  Descartar
                </Button>
              </div>
            )}
          </Seccion>

          <Seccion titulo="CECOs">
            {/* key: tras guardar, la seleccion se rehace con lo que devolvio el servidor. */}
            <CecosUsuario key={u.cecoIds.join()} u={u} cecos={cecos} aplicar={aplicar} />
            {aprueba && (
              <>
                <CecosAprobados
                  key={cecos.filter((c) => c.aprobadorId === u.id).map((c) => c.id).join()}
                  u={u}
                  cecos={cecos}
                  usuarios={usuarios}
                  aplicar={aplicar}
                />
                <CecosAprobados
                  key={`s-${cecos.filter((c) => c.suplenteId === u.id).map((c) => c.id).join()}`}
                  papel="suplente"
                  u={u}
                  cecos={cecos}
                  usuarios={usuarios}
                  aplicar={aplicar}
                />
                <ApruebaPropios u={u} aplicar={aplicar} />
              </>
            )}
          </Seccion>

          <Seccion titulo="Acceso">
            <dl className="mb-3 grid grid-cols-2 gap-x-4 text-sm">
              <div>
                <dt className="text-xs text-slate-500">Último ingreso</dt>
                <dd className="text-slate-800">{textoIngreso(u)}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-500">Correo con credenciales</dt>
                <dd className={u.ingreso.correoEstado === "ERROR" ? "text-rose-700" : "text-slate-800"}>
                  {textoCorreo(u.ingreso) || "—"}
                </dd>
              </div>
            </dl>
            <div className="flex flex-wrap gap-2">
              {u.activo && (
                <>
                  <Button
                    size="sm"
                    icon={<Send className="size-4" />}
                    loading={guardando === "correo"}
                    disabled={guardando !== null}
                    onClick={onCorreo}
                  >
                    Enviar credenciales
                  </Button>
                  <Button
                    size="sm"
                    variant="secondary"
                    loading={guardando === "password"}
                    disabled={guardando !== null}
                    onClick={onPassword}
                  >
                    {u.tieneAcceso ? "Restablecer contraseña" : "Dar acceso"}
                  </Button>
                </>
              )}
              {u.fuente === "MANUAL" && u.id !== yo?.id && (
                <Button size="sm" variant="ghost" loading={guardando === "activo"} onClick={onActivo}>
                  {u.activo ? "Desactivar" : "Activar"}
                </Button>
              )}
            </div>
            {u.fuente !== "MANUAL" && (
              <p className="mt-2 text-xs text-slate-500">Su estado lo controla la sincronización con RR.HH.</p>
            )}
            {temporal && (
              <div className="mt-3 flex flex-wrap items-center gap-3 rounded-md border border-brand-200 bg-brand-50 px-3 py-2.5 text-sm">
                <span className="text-slate-600">Contraseña temporal (se muestra una sola vez):</span>
                <code className="rounded bg-white px-2 py-0.5 font-mono text-base font-semibold tracking-wider text-slate-900">
                  {temporal}
                </code>
                <button
                  type="button"
                  onClick={() => {
                    navigator.clipboard?.writeText(temporal);
                    setCopiado(true);
                  }}
                  className="inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:text-brand-800"
                >
                  <Copy className="size-3.5" />
                  {copiado ? "Copiada" : "Copiar"}
                </button>
              </div>
            )}
          </Seccion>

          {u.tieneAcceso && (
            <Seccion titulo="Firma (F-LOG-08)">
              <FirmaUsuario u={u} aplicar={aplicar} />
            </Seccion>
          )}

          <Seccion titulo="Datos">
            {editando ? (
              <EditarDatos u={u} aplicar={aplicar} cerrar={() => setEditando(false)} />
            ) : (
              <>
                <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
                  <div>
                    <dt className="text-xs text-slate-500">DNI</dt>
                    <dd className="font-mono text-slate-800">{u.dni ?? "—"}</dd>
                  </div>
                  <div>
                    <dt className="text-xs text-slate-500">Cargo</dt>
                    <dd className="text-slate-800">{u.cargo ?? "—"}</dd>
                  </div>
                </dl>
                <Correo key={u.correo} u={u} aplicar={aplicar} />
                <Telefono key={u.id} u={u} aplicar={aplicar} />
                {u.fuente === "MANUAL" && (
                  <Button size="sm" variant="ghost" className="mt-2" onClick={() => setEditando(true)}>
                    Editar datos
                  </Button>
                )}
              </>
            )}
          </Seccion>
        </div>
      </aside>
    </div>,
    document.body,
  );
}

/** Excepción para aprobar lo que él mismo pide (DEC-L141), solo donde es aprobador o suplente. */
function ApruebaPropios({ u, aplicar }: { u: UsuarioAdmin; aplicar: Aplicar }) {
  const confirmar = useConfirmar();
  const [guardando, setGuardando] = useState(false);

  async function cambiar() {
    const permitido = !u.apruebaPropios;
    if (
      permitido &&
      !(await confirmar({
        titulo: `¿Permitir que ${u.nombre} apruebe sus propios requerimientos?`,
        mensaje: "Solo en los CECOs donde es aprobador o suplente. Nadie más tendrá que revisarlos.",
        confirmar: "Permitir",
      }))
    )
      return;
    setGuardando(true);
    try {
      aplicar(await permitirAprobarPropios(u.id, permitido));
    } finally {
      setGuardando(false);
    }
  }

  return (
    <label className="mt-3 flex cursor-pointer items-center gap-2 text-sm text-slate-700">
      <input
        type="checkbox"
        className="size-4 accent-brand-600"
        checked={u.apruebaPropios}
        disabled={guardando}
        onChange={() => void cambiar()}
      />
      Puede aprobar sus propios requerimientos
    </label>
  );
}

/** Correo de ingreso (DEC-L137): de cualquier usuario; la sincronización con RR.HH. lo respeta. */
function Correo({ u, aplicar }: { u: UsuarioAdmin; aplicar: Aplicar }) {
  const confirmar = useConfirmar();
  const [valor, setValor] = useState(u.correo);
  const [guardando, setGuardando] = useState(false);
  const nuevo = valor.trim().toLowerCase();
  const cambio = nuevo !== u.correo.toLowerCase();

  async function guardar(e: React.FormEvent) {
    e.preventDefault();
    if (!cambio) return;
    const ok = await confirmar({
      titulo: `¿Cambiar el correo de ${u.nombre}?`,
      mensaje: `Desde ahora ingresa con ${nuevo}. Su contraseña no cambia.`,
      confirmar: "Cambiar correo",
    });
    if (!ok) return;
    setGuardando(true);
    try {
      aplicar(await cambiarCorreo(u.id, nuevo));
    } finally {
      setGuardando(false);
    }
  }

  return (
    <form onSubmit={guardar} className="mt-3 flex items-end gap-2">
      <Field label="Correo de ingreso" className="flex-1">
        <input
          type="email"
          required
          className={inputClass}
          value={valor}
          maxLength={180}
          onChange={(e) => setValor(e.target.value)}
        />
      </Field>
      {cambio && (
        <Button type="submit" size="sm" disabled={guardando}>
          Guardar
        </Button>
      )}
    </form>
  );
}

/** Teléfono del F-LOG-02 (DEC-L105): de cualquier usuario, RR.HH. no lo trae. */
function Telefono({ u, aplicar }: { u: UsuarioAdmin; aplicar: Aplicar }) {
  const [valor, setValor] = useState(u.telefono ?? "");
  const [guardando, setGuardando] = useState(false);
  const cambio = valor.trim() !== (u.telefono ?? "");

  async function guardar(e: React.FormEvent) {
    e.preventDefault();
    setGuardando(true);
    try {
      aplicar(await cambiarTelefono(u.id, valor.trim()));
    } finally {
      setGuardando(false);
    }
  }

  return (
    <form onSubmit={guardar} className="mt-3 flex items-end gap-2">
      <Field label="Teléfono" className="flex-1">
        <input
          className={inputClass}
          value={valor}
          maxLength={40}
          inputMode="tel"
          onChange={(e) => setValor(e.target.value)}
        />
      </Field>
      {cambio && (
        <Button type="submit" size="sm" disabled={guardando}>
          Guardar
        </Button>
      )}
    </form>
  );
}

/** Datos de un usuario MANUAL (DEC-L028); los de RR.HH. se corrigen alla. */
function EditarDatos({ u, aplicar, cerrar }: { u: UsuarioAdmin; aplicar: Aplicar; cerrar: () => void }) {
  const [nombre, setNombre] = useState(u.nombre);
  const [dni, setDni] = useState(u.dni ?? "");
  const [cargo, setCargo] = useState(u.cargo ?? "");
  const [guardando, setGuardando] = useState(false);

  async function onGuardar(e: React.FormEvent) {
    e.preventDefault();
    setGuardando(true);
    try {
      const ok = aplicar(
        await editarUsuario(u.id, { nombre, correo: u.correo, dni: dni || undefined, cargo: cargo || undefined }),
      );
      if (ok) cerrar();
    } finally {
      setGuardando(false);
    }
  }

  return (
    <form onSubmit={onGuardar} className="grid gap-3 sm:grid-cols-2">
      <Field label="Nombre" required>
        <input required value={nombre} onChange={(e) => setNombre(e.target.value)} className={`${inputClass} w-full`} />
      </Field>
      <Field label="DNI">
        <input value={dni} onChange={(e) => setDni(e.target.value)} className={`${inputClass} w-full`} />
      </Field>
      <Field label="Cargo">
        <input value={cargo} onChange={(e) => setCargo(e.target.value)} className={`${inputClass} w-full`} />
      </Field>
      <div className="flex gap-2 sm:col-span-2">
        <Button type="submit" size="sm" loading={guardando}>
          Guardar
        </Button>
        <Button type="button" size="sm" variant="ghost" disabled={guardando} onClick={cerrar}>
          Cancelar
        </Button>
      </div>
    </form>
  );
}
