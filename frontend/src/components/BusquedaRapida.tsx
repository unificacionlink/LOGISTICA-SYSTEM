import { useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import {
  Building2,
  ClipboardList,
  Contact,
  CornerDownLeft,
  FilePlus2,
  FileQuestion,
  FileSpreadsheet,
  FileText,
  GraduationCap,
  KeyRound,
  ListTodo,
  Package,
  PackageCheck,
  PiggyBank,
  ReceiptText,
  ShoppingCart,
  Search,
  SlidersHorizontal,
  Wallet,
  type LucideIcon,
} from "lucide-react";
import { buscarDatos, type ResultadoBusqueda, type TipoResultado } from "../api/busqueda";
import type { EstadoNota, EstadoOrden, EstadoPresupuesto, EstadoProveedor, EstadoRequerimiento } from "../api/types";
import { useAuth } from "../auth/AuthContext";
import { NotaBadge } from "./AlmacenBadges";
import EstadoBadge from "./EstadoBadge";
import OrdenEstadoBadge from "./OrdenEstadoBadge";
import PresupuestoEstadoBadge from "./PresupuestoEstadoBadge";
import { ESTADO_PROVEEDOR } from "./proveedores/estados";
import Badge from "./ui/Badge";
import { Skeleton } from "./ui/Skeleton";
import { EVENTO_BUSQUEDA, GESTION, NAV_GRUPOS } from "./navegacion";
import { iniciarRecorrido, recorridosPara } from "./tutorial/recorridos";

interface Opcion {
  id: string;
  label: string;
  grupo: string;
  to: string;
  icon: LucideIcon;
  /** Palabras extra para encontrarla (sin tildes). */
  claves?: string;
  /** En vez de navegar (p. ej. abrir un recorrido guiado). */
  accion?: () => void;
  /** Resultado de datos (DEC-L131): segunda linea y estado. */
  detalle?: string | null;
  tipo?: TipoResultado;
  estado?: string | null;
}

/** DEC-L131: como se muestra y a donde lleva cada tipo de dato. */
const TIPOS: Record<TipoResultado, { grupo: string; icon: LucideIcon; ruta: (r: ResultadoBusqueda) => string }> = {
  REQUERIMIENTO: { grupo: "Requerimientos", icon: ClipboardList, ruta: (r) => `/requerimientos?req=${r.id}` },
  PRESUPUESTO: { grupo: "Presupuestos", icon: PiggyBank, ruta: (r) => `/presupuestos/${r.id}` },
  ORDEN: { grupo: "Órdenes de compra", icon: ShoppingCart, ruta: (r) => `/compras/ordenes/${r.id}` },
  NOTA: { grupo: "Notas de inventario", icon: ReceiptText, ruta: (r) => `/almacen/notas/${r.id}` },
  PROVEEDOR: { grupo: "Proveedores", icon: Building2, ruta: (r) => `/proveedores/${r.id}` },
  PRODUCTO: { grupo: "Productos", icon: Package, ruta: (r) => `/catalogo?q=${encodeURIComponent(r.titulo)}` },
};

const MINIMO_DATOS = 2;

function EstadoResultado({ tipo, estado }: { tipo: TipoResultado; estado: string }) {
  switch (tipo) {
    case "REQUERIMIENTO":
      return <EstadoBadge estado={estado as EstadoRequerimiento} />;
    case "PRESUPUESTO":
      return <PresupuestoEstadoBadge estado={estado as EstadoPresupuesto} />;
    case "ORDEN":
      return <OrdenEstadoBadge estado={estado as EstadoOrden} />;
    case "NOTA":
      return <NotaBadge estado={estado as EstadoNota} />;
    case "PROVEEDOR": {
      const e = ESTADO_PROVEEDOR[estado as EstadoProveedor];
      return e ? <Badge tone={e.tono}>{e.label}</Badge> : null;
    }
    default:
      return null;
  }
}

/** Atajos a pestanas y acciones frecuentes, ademas de las pantallas del menu. */
const ATAJOS: (Omit<Opcion, "id"> & { roles: readonly string[] | null })[] = [
  { label: "Nuevo requerimiento", grupo: "Acciones", to: "/requerimientos/nuevo", icon: FilePlus2, roles: null, claves: "crear pedir solicitar" },
  { label: "Compras · Necesidades", grupo: "Ir a", to: "/compras?tab=necesidades", icon: ListTodo, roles: GESTION, claves: "ruta faltante" },
  { label: "Compras · Solicitudes de cotización", grupo: "Ir a", to: "/compras?tab=solicitudes", icon: FileQuestion, roles: GESTION, claves: "rfq cotizar" },
  { label: "Compras · Caja chica", grupo: "Ir a", to: "/compras?tab=caja", icon: Wallet, roles: GESTION },
  { label: "Órdenes de compra", grupo: "Ir a", to: "/compras/ordenes", icon: FileText, roles: GESTION, claves: "oc" },
  { label: "Almacén · Por despachar", grupo: "Ir a", to: "/almacen?tab=despachar", icon: PackageCheck, roles: GESTION, claves: "nota inventario" },
  { label: "Almacén · Carga masiva", grupo: "Ir a", to: "/almacen/carga-masiva", icon: FileSpreadsheet, roles: GESTION, claves: "excel" },
  { label: "Inventario por Excel", grupo: "Ir a", to: "/stock/carga", icon: FileSpreadsheet, roles: GESTION, claves: "stock conteo carga masiva" },
  { label: "Ajuste manual de stock", grupo: "Ir a", to: "/stock/ajustes", icon: SlidersHorizontal, roles: GESTION, claves: "ingreso salida merma" },
  { label: "Administración · Personal", grupo: "Ir a", to: "/admin?tab=personal", icon: Contact, roles: ["ADMIN"], claves: "dar acceso trabajador" },
  { label: "Cambiar contraseña", grupo: "Cuenta", to: "/cambiar-password", icon: KeyRound, roles: null, claves: "clave" },
];

function normalizar(s: string): string {
  return s.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();
}

/**
 * Busqueda rapida (Ctrl+K / Cmd+K), al estilo de Linear: un solo campo para
 * ir a cualquier pantalla o accion sin recorrer el menu y, desde 2 letras,
 * encontrar datos (REQ, presupuestos, OC, notas, proveedores, productos;
 * DEC-L131). Solo ofrece lo que el rol del usuario puede abrir: los datos los
 * filtra el servidor.
 */
export default function BusquedaRapida() {
  const { tieneAlgunRol } = useAuth();
  const navigate = useNavigate();
  const [abierto, setAbierto] = useState(false);
  const [texto, setTexto] = useState("");
  const [activo, setActivo] = useState(0);
  const listaRef = useRef<HTMLUListElement>(null);
  const [datos, setDatos] = useState<{ q: string; items: ResultadoBusqueda[] } | null>(null);

  useEffect(() => {
    const abrir = () => {
      setTexto("");
      setActivo(0);
      setAbierto(true);
    };
    const teclado = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        abrir();
      }
    };
    window.addEventListener(EVENTO_BUSQUEDA, abrir);
    window.addEventListener("keydown", teclado);
    return () => {
      window.removeEventListener(EVENTO_BUSQUEDA, abrir);
      window.removeEventListener("keydown", teclado);
    };
  }, []);

  const opciones = useMemo<Opcion[]>(() => {
    const pantallas = NAV_GRUPOS.flatMap((g) =>
      g.items
        .filter((i) => !i.roles || tieneAlgunRol(...i.roles))
        .map((i) => ({ id: i.to, label: i.label, grupo: "Pantallas", to: i.to, icon: i.icon, claves: g.titulo ?? "" })),
    );
    const atajos = ATAJOS.filter((a) => !a.roles || tieneAlgunRol(...a.roles)).map((a) => ({ ...a, id: a.to }));
    const tutoriales = recorridosPara(tieneAlgunRol).map((r) => ({
      id: `tutorial-${r.id}`,
      label: `Tutorial · ${r.titulo}`,
      grupo: "Ayuda",
      to: "",
      icon: GraduationCap,
      claves: "ayuda tutorial recorrido guia como usar",
      accion: () => iniciarRecorrido(r.id),
    }));
    return [...pantallas, ...atajos, ...tutoriales];
  }, [tieneAlgunRol]);

  // Datos del servidor: espera una pausa al escribir y descarta respuestas viejas.
  const consulta = texto.trim();
  const buscaDatos = abierto && consulta.length >= MINIMO_DATOS;
  useEffect(() => {
    if (!buscaDatos) return;
    let vigente = true;
    const espera = setTimeout(async () => {
      const res = await buscarDatos(consulta);
      if (vigente) setDatos({ q: consulta, items: res.ok && res.result ? res.result : [] });
    }, 250);
    return () => {
      vigente = false;
      clearTimeout(espera);
    };
  }, [buscaDatos, consulta]);
  const datosVigentes = buscaDatos && datos?.q === consulta ? datos.items : null;
  const buscando = buscaDatos && datosVigentes === null;

  const resultados = useMemo(() => {
    const q = normalizar(consulta);
    const locales = !q
      ? opciones
      : opciones.filter((o) => {
          const donde = normalizar(`${o.label} ${o.grupo} ${o.claves ?? ""}`);
          return q.split(/\s+/).every((p) => donde.includes(p));
        });
    // Pantallas primero: llegan al instante y los datos se suman debajo sin mover la seleccion.
    const deDatos: Opcion[] = (datosVigentes ?? []).map((r) => ({
      id: `${r.tipo}-${r.id}`,
      label: r.titulo,
      grupo: TIPOS[r.tipo].grupo,
      to: TIPOS[r.tipo].ruta(r),
      icon: TIPOS[r.tipo].icon,
      detalle: r.detalle,
      tipo: r.tipo,
      estado: r.estado,
    }));
    return [...locales, ...deDatos];
  }, [opciones, consulta, datosVigentes]);

  useEffect(() => {
    listaRef.current?.querySelector(`[data-indice="${activo}"]`)?.scrollIntoView({ block: "nearest" });
  }, [activo]);

  if (!abierto) return null;

  function ir(o: Opcion | undefined) {
    if (!o) return;
    setAbierto(false);
    if (o.accion) o.accion();
    else navigate(o.to);
  }

  function onTecla(e: React.KeyboardEvent) {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setActivo((i) => Math.min(i + 1, resultados.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setActivo((i) => Math.max(i - 1, 0));
    } else if (e.key === "Enter") {
      e.preventDefault();
      ir(resultados[activo]);
    } else if (e.key === "Escape") {
      setAbierto(false);
    }
  }

  let grupoAnterior = "";
  return (
    <div className="animate-capa-in fixed inset-0 z-50 flex items-start justify-center bg-slate-900/25 px-4 pt-[12vh] backdrop-blur-[2px]">
      <button type="button" aria-label="Cerrar búsqueda" className="absolute inset-0 cursor-default" onClick={() => setAbierto(false)} />
      <div
        role="dialog"
        aria-modal="true"
        aria-label="Búsqueda rápida"
        className="relative w-full max-w-lg overflow-hidden rounded-xl border border-slate-200 bg-white shadow-flotante"
      >
        <div className="flex items-center gap-2.5 border-b border-slate-200 px-4">
          <Search className="size-4 shrink-0 text-slate-400" />
          <input
            autoFocus
            role="combobox"
            aria-expanded="true"
            aria-controls="busqueda-resultados"
            aria-activedescendant={resultados[activo] ? `busqueda-${activo}` : undefined}
            value={texto}
            onChange={(e) => {
              setTexto(e.target.value);
              setActivo(0);
            }}
            onKeyDown={onTecla}
            placeholder="Buscar pantallas, códigos, proveedores, productos…"
            className="h-12 w-full bg-transparent text-sm text-slate-900 placeholder:text-slate-400 focus:outline-none"
          />
          <kbd className="shrink-0 rounded border border-slate-200 bg-slate-50 px-1.5 py-0.5 font-mono text-[0.625rem] text-slate-500">
            Esc
          </kbd>
        </div>
        <ul ref={listaRef} id="busqueda-resultados" role="listbox" className="max-h-[50vh] overflow-y-auto p-1.5">
          {resultados.length === 0 && !buscando && (
            <li className="px-3 py-6 text-center text-sm text-slate-500">Sin resultados</li>
          )}
          {resultados.map((o, i) => {
            const titulo = o.grupo !== grupoAnterior ? o.grupo : null;
            grupoAnterior = o.grupo;
            const Icono = o.icon;
            return (
              <li key={`${o.grupo}-${o.id}`} role="presentation">
                {titulo && <div className="px-2.5 pb-1 pt-2.5 text-xs font-medium text-slate-400">{titulo}</div>}
                <div
                  id={`busqueda-${i}`}
                  role="option"
                  aria-selected={i === activo}
                  data-indice={i}
                  onMouseMove={() => setActivo(i)}
                  onClick={() => ir(o)}
                  className={`flex cursor-pointer items-center gap-3 rounded-md px-2.5 py-2 text-sm ${
                    i === activo ? "bg-brand-50 text-brand-800" : "text-slate-700"
                  }`}
                >
                  <Icono className={`size-4 shrink-0 ${i === activo ? "text-brand-600" : "text-slate-400"}`} />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate">{o.label}</span>
                    {o.detalle && <span className="block truncate text-xs text-slate-500">{o.detalle}</span>}
                  </span>
                  {o.tipo && o.estado && <EstadoResultado tipo={o.tipo} estado={o.estado} />}
                  {i === activo && <CornerDownLeft className="size-3.5 text-brand-500" />}
                </div>
              </li>
            );
          })}
          {buscando &&
            [0, 1].map((n) => (
              <li key={`esqueleto-${n}`} aria-hidden="true" className="flex items-center gap-3 px-2.5 py-2">
                <Skeleton className="size-4 shrink-0" />
                <span className="flex-1 space-y-1.5">
                  <Skeleton className="h-3 w-1/3" />
                  <Skeleton className="h-2.5 w-2/3" />
                </span>
              </li>
            ))}
        </ul>
      </div>
    </div>
  );
}
