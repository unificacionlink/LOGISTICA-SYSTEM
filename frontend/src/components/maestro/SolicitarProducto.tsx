import { useEffect, useState } from "react";
import { useEnVivo } from "../../realtime/useEnVivo";
import { PackagePlus, X } from "lucide-react";
import { crearSolicitudProducto, listarSolicitudesProducto, obtenerClasificacion } from "../../api/maestro";
import type { Clasificacion, SolicitudProducto, TipoAtributo } from "../../api/types";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import Field, { inputClass } from "../ui/Field";
import { Skeleton } from "../ui/Skeleton";
import { EstadoSolicitud } from "./BandejaSolicitudes";
import { SelectorFamilia, SelectorUnidad } from "./SelectoresMaestro";
import { codigoAtributo, ETIQUETA_ATRIBUTO, unidadPorDefecto } from "./atributos";

/**
 * RF-004: "¿No encuentras el producto?" bajo el buscador del requerimiento.
 * Plegado por defecto (ley de Hick); la clasificacion se pide solo al abrirlo.
 *
 * Va DENTRO del <form> del requerimiento: por eso no es un <form> (anidado, su
 * envio tambien disparaba el del requerimiento y la solicitud no se guardaba),
 * no usa `required` nativo (bloquearia el envio del requerimiento) y valida a mano.
 */
export default function SolicitarProducto({ onSolicitado }: { onSolicitado?: (s: SolicitudProducto) => void } = {}) {
  const [abierto, setAbierto] = useState(false);
  const [clasificacion, setClasificacion] = useState<Clasificacion | null>(null);
  const [mias, setMias] = useState<SolicitudProducto[]>([]);
  const [exito, setExito] = useState<string | null>(null);

  useEffect(() => {
    listarSolicitudesProducto().then((res) => res.ok && res.result && setMias(res.result));
  }, []);
  // DEC-L121: Logística aprobó o rechazó una solicitud de alta.
  useEnVivo(["maestro"], () =>
    listarSolicitudesProducto().then((res) => res.ok && res.result && setMias(res.result)),
  );

  useEffect(() => {
    if (abierto && !clasificacion) {
      obtenerClasificacion().then((res) => res.ok && res.result && setClasificacion(res.result));
    }
  }, [abierto, clasificacion]);

  return (
    <div className="mt-4 border-t border-slate-100 pt-3">
      {!abierto ? (
        <button
          type="button"
          onClick={() => {
            setAbierto(true);
            setExito(null);
          }}
          className="inline-flex items-center gap-1.5 text-xs font-medium text-brand-600 hover:text-brand-700"
        >
          <PackagePlus className="size-3.5" />
          ¿No encuentras el producto? Solicita su alta
        </button>
      ) : !clasificacion ? (
        <div className="flex flex-col gap-2">
          <Skeleton className="h-4 w-1/3" />
          <Skeleton className="h-9 w-full" />
        </div>
      ) : (
        <Formulario
          clasificacion={clasificacion}
          cerrar={() => setAbierto(false)}
          onEnviada={(s, mensaje) => {
            setMias((prev) => [s, ...prev]);
            setExito(onSolicitado ? `${mensaje} Quedó en tu pedido: indica cuántos necesitas.` : mensaje);
            onSolicitado?.(s);
            setAbierto(false);
          }}
        />
      )}

      {exito && <Alert tone="good" className="mt-3">{exito}</Alert>}

      {mias.length > 0 && (
        <details className="mt-3">
          <summary className="cursor-pointer list-none text-xs text-slate-500 hover:text-slate-800">
            Mis solicitudes de producto ({mias.length})
          </summary>
          <ul className="mt-2 flex flex-col gap-1.5">
            {mias.map((s) => (
              <li key={s.id} className="flex flex-wrap items-center gap-2 text-xs text-slate-600">
                <EstadoSolicitud estado={s.estado} />
                <span className="min-w-0 flex-1 truncate">{s.nombre}</span>
                {s.skuGenerado && <span className="font-mono text-slate-800">{s.skuGenerado}</span>}
                {s.comentarioRevision && <span className="text-slate-500">— {s.comentarioRevision}</span>}
              </li>
            ))}
          </ul>
        </details>
      )}
    </div>
  );
}

function Formulario({
  clasificacion,
  cerrar,
  onEnviada,
}: {
  clasificacion: Clasificacion;
  cerrar: () => void;
  onEnviada: (s: SolicitudProducto, mensaje: string) => void;
}) {
  const [nombre, setNombre] = useState("");
  const [familyId, setFamilyId] = useState("");
  const [uomId, setUomId] = useState(unidadPorDefecto(clasificacion));
  const [atributoTipo, setAtributoTipo] = useState<TipoAtributo>("TALLA");
  const [atributoValor, setAtributoValor] = useState("");
  const [justificacion, setJustificacion] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);

  function faltante(): string | null {
    if (nombre.trim().length < 3) return "Describe el producto (al menos 3 letras).";
    if (!familyId) return "Selecciona la familia.";
    if (!uomId) return "Selecciona la unidad.";
    if (!justificacion.trim()) return "Indica para qué se necesita.";
    return null;
  }

  async function onEnviar() {
    if (enviando) return;
    const falta = faltante();
    if (falta) {
      setError(falta);
      return;
    }
    setEnviando(true);
    setError(null);
    try {
      const res = await crearSolicitudProducto({
        familyId,
        nombre,
        uomId,
        atributoTipo: atributoValor.trim() ? atributoTipo : undefined,
        atributoValor: atributoValor.trim() || undefined,
        justificacion,
      });
      if (res.ok && res.result) onEnviada(res.result, res.message);
      else setError(res.message);
    } finally {
      setEnviando(false);
    }
  }

  return (
    <div
      role="group"
      aria-label="Solicitar alta de producto"
      // Enter en un campo envia esta solicitud, no el requerimiento que la contiene.
      onKeyDown={(e) => {
        if (e.key === "Enter" && e.target instanceof HTMLInputElement) {
          e.preventDefault();
          // Enter que confirma una composicion IME (acentos, chino, japones) no envia;
          // keyCode 229 cubre Safari, que entrega compositionend antes de este keydown.
          if (e.nativeEvent.isComposing || e.keyCode === 229) return;
          void onEnviar();
        }
      }}
      className="grid gap-3 rounded-lg border border-slate-200 bg-slate-50/60 p-3 sm:grid-cols-2"
    >
      <div className="flex items-center justify-between sm:col-span-2">
        <span className="text-sm font-medium text-slate-900">Solicitar alta de producto</span>
        <button type="button" onClick={cerrar} title="Cerrar" className="text-slate-400 hover:text-slate-700">
          <X className="size-4" />
        </button>
      </div>
      <Field label="Producto" required className="sm:col-span-2">
        <input
          aria-required
          value={nombre}
          onChange={(e) => setNombre(e.target.value)}
          placeholder="Nombre y características principales"
          className={`${inputClass} w-full`}
        />
      </Field>
      <Field label="Familia › Subfamilia" required>
        <SelectorFamilia clasificacion={clasificacion} value={familyId} onChange={setFamilyId} requerido={false} />
      </Field>
      <Field label="Unidad" required>
        <SelectorUnidad clasificacion={clasificacion} value={uomId} onChange={setUomId} requerido={false} />
      </Field>
      <Field
        label="Atributo (opcional)"
        hint={
          atributoValor.trim()
            ? (codigoAtributo(atributoTipo, atributoValor)
                ? `Código de la variante: SKU-${codigoAtributo(atributoTipo, atributoValor)}`
                : "Usa letras y números (máximo 20 caracteres en el código).")
            : undefined
        }
      >
        <div className="flex gap-2">
          <select
            value={atributoTipo}
            onChange={(e) => setAtributoTipo(e.target.value as TipoAtributo)}
            className={`${inputClass} w-28`}
            aria-label="Tipo de atributo"
          >
            {(Object.keys(ETIQUETA_ATRIBUTO) as TipoAtributo[]).map((t) => (
              <option key={t} value={t}>
                {ETIQUETA_ATRIBUTO[t]}
              </option>
            ))}
          </select>
          <input value={atributoValor} onChange={(e) => setAtributoValor(e.target.value)} className={`${inputClass} w-full`} />
        </div>
      </Field>
      <Field label="¿Para qué se necesita?" required>
        <input aria-required value={justificacion} onChange={(e) => setJustificacion(e.target.value)} className={`${inputClass} w-full`} />
      </Field>
      {error && <Alert tone="danger" className="sm:col-span-2">{error}</Alert>}
      <div className="sm:col-span-2">
        <Button size="sm" loading={enviando} onClick={() => void onEnviar()}>
          Enviar a Logística
        </Button>
      </div>
    </div>
  );
}
