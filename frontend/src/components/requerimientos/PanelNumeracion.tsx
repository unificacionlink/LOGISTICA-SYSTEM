import { useState } from "react";
import { fijarNumeracion, obtenerNumeracion, type NumeracionEmpresa } from "../../api/requerimientos";
import { useDatos } from "../../api/useDatos";
import { EMPRESAS, nombreEmpresa } from "../empresas";
import Alert from "../ui/Alert";
import Badge from "../ui/Badge";
import Button from "../ui/Button";
import CampoNumero from "../ui/CampoNumero";
import { useConfirmar } from "../ui/Confirmacion";
import { inputClass } from "../ui/Field";
import PanelLateral, { SeccionPanel } from "../ui/PanelLateral";
import { Skeleton } from "../ui/Skeleton";

/** REQ-0730-TDEM: igual que NumeracionRequerimiento.codigo en el backend. */
function codigo(numero: number, empresa: string) {
  return `REQ-${String(numero).padStart(4, "0")}-${nombreEmpresa(empresa)}`;
}

function orden(e: NumeracionEmpresa) {
  const i = EMPRESAS.findIndex((x) => x.code === e.empresa);
  return i < 0 ? 99 : i;
}

/**
 * DEC-L109: Logistica fija el numero con que sigue la numeracion de cada empresa.
 * La primera vez es el corte con el sistema anterior (renumera lo ya enviado);
 * despues solo puede subir.
 */
export default function PanelNumeracion({ onCerrar }: { onCerrar: () => void }) {
  const { datos, cargando, error, mutar } = useDatos("numeracion", obtenerNumeracion);
  const empresas = [...(datos ?? [])].sort((a, b) => orden(a) - orden(b));

  return (
    <PanelLateral titulo="Numeración de requerimientos" onCerrar={onCerrar}>
      {error && (
        <div className="px-5 pt-4">
          <Alert tone="danger">{error}</Alert>
        </div>
      )}
      {cargando
        ? [0, 1, 2].map((i) => (
            <SeccionPanel key={i} titulo="">
              <Skeleton className="mb-3 h-4 w-2/5" />
              <Skeleton className="h-9 w-full" />
            </SeccionPanel>
          ))
        : empresas.map((e) => (
            <EmpresaNumeracion
              key={e.empresa}
              e={e}
              onGuardado={(nuevo) => mutar((previo) => (previo ?? []).map((x) => (x.empresa === nuevo.empresa ? nuevo : x)))}
            />
          ))}
    </PanelLateral>
  );
}

function EmpresaNumeracion({ e, onGuardado }: { e: NumeracionEmpresa; onGuardado: (n: NumeracionEmpresa) => void }) {
  const confirmar = useConfirmar();
  const [valor, setValor] = useState("");
  const [guardando, setGuardando] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const numero = Number(valor);
  const minimo = e.corteHecho && e.ultimo != null ? e.ultimo + 1 : 1;
  const valido = valor !== "" && numero >= minimo;

  async function guardar() {
    const mensaje = e.corteHecho ? (
      <>
        El próximo requerimiento de {nombreEmpresa(e.empresa)} será <strong>{codigo(numero, e.empresa)}</strong>. Los
        números intermedios no se usarán.
      </>
    ) : (
      <>
        El próximo requerimiento de {nombreEmpresa(e.empresa)} será{" "}
        <strong>{codigo(numero + e.enviados, e.empresa)}</strong>.
        {e.enviados > 0 && (
          <>
            {" "}
            {e.enviados === 1 ? "El requerimiento ya enviado pasa" : `Los ${e.enviados} requerimientos ya enviados pasan`}{" "}
            a {codigo(numero, e.empresa)}
            {e.enviados > 1 && <> … {codigo(numero + e.enviados - 1, e.empresa)}</>}, en el mismo orden.
          </>
        )}{" "}
        Después del corte el número solo puede subir.
      </>
    );
    const r = await confirmar({
      titulo: e.corteHecho ? "¿Saltar la numeración?" : "¿Hacer el corte de numeración?",
      mensaje,
      confirmar: e.corteHecho ? "Saltar" : "Hacer el corte",
      peligro: true,
      motivo: "Motivo",
    });
    if (!r) return;
    setGuardando(true);
    try {
      const res = await fijarNumeracion(e.empresa, numero, r.motivo);
      if (res.ok && res.result) {
        onGuardado(res.result);
        setValor("");
        setError(null);
      } else setError(res.message);
    } finally {
      setGuardando(false);
    }
  }

  const fecha = e.corteEn ? new Date(e.corteEn).toLocaleDateString("es-PE") : "";
  return (
    <SeccionPanel
      titulo={nombreEmpresa(e.empresa)}
      accion={
        e.corteHecho ? <Badge tone="verde">Corte {fecha}</Badge> : <Badge tone="amarillo">Sin corte</Badge>
      }
    >
      <dl className="mb-3 grid grid-cols-2 gap-2 text-sm">
        <div>
          <dt className="text-slate-500">Último usado</dt>
          <dd className="font-mono text-slate-900">{e.ultimo != null ? codigo(e.ultimo, e.empresa) : "—"}</dd>
        </div>
        <div>
          <dt className="text-slate-500">Próximo</dt>
          <dd className="font-mono text-slate-900">{codigo(e.proximo, e.empresa)}</dd>
        </div>
      </dl>
      {error && (
        <Alert tone="danger" className="mb-2">
          {error}
        </Alert>
      )}
      <div className="flex items-center gap-2">
        <CampoNumero
          value={valor}
          onChange={setValor}
          maxEnteros={6}
          aria-label={
            e.corteHecho ? `Próximo número de ${nombreEmpresa(e.empresa)}` : `Primer número de ${nombreEmpresa(e.empresa)}`
          }
          placeholder={e.corteHecho ? `Próximo número (desde ${minimo})` : "Último del sistema anterior + 1"}
          className={`${inputClass} min-w-0 flex-1`}
        />
        <Button variant="secondary" onClick={guardar} disabled={!valido} loading={guardando}>
          {e.corteHecho ? "Saltar" : "Hacer corte"}
        </Button>
      </div>
    </SeccionPanel>
  );
}
