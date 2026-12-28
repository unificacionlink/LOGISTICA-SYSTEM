import { useState } from "react";
import { Send } from "lucide-react";
import { enviarCredencialesVarios } from "../../api/admin";
import type { UsuarioAdmin } from "../../api/types";
import Alert from "../ui/Alert";
import Button from "../ui/Button";
import { useConfirmar } from "../ui/Confirmacion";
import PanelLateral from "../ui/PanelLateral";
import type { Aplicar } from "./PanelUsuario";
import { textoCorreo } from "./ingreso";

/**
 * Envío de credenciales por correo a quienes aún no ingresan (DEC-L136). Vienen
 * marcados los que todavía no recibieron el correo: reenviarlo cambia la
 * contraseña que ya tienen.
 */
export default function EnviarCredenciales({
  pendientes,
  aplicar,
  cerrar,
}: {
  pendientes: UsuarioAdmin[];
  aplicar: Aplicar;
  cerrar: () => void;
}) {
  const confirmar = useConfirmar();
  const [elegidos, setElegidos] = useState(
    () => new Set(pendientes.filter((u) => !u.ingreso.correoEstado || u.ingreso.correoEstado === "ERROR").map((u) => u.id)),
  );
  const [enviando, setEnviando] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Alguien pudo ingresar con el panel abierto: ya no está en la lista.
  const ids = pendientes.filter((u) => elegidos.has(u.id)).map((u) => u.id);
  const todos = pendientes.length > 0 && ids.length === pendientes.length;

  function marcar(id: string, si: boolean) {
    setElegidos((prev) => {
      const s = new Set(prev);
      if (si) s.add(id);
      else s.delete(id);
      return s;
    });
  }

  async function onEnviar() {
    const ok = await confirmar({
      titulo: ids.length === 1 ? "¿Enviar credenciales a 1 usuario?" : `¿Enviar credenciales a ${ids.length} usuarios?`,
      mensaje: "Cada uno recibe una contraseña nueva. Si ya les diste una, deja de funcionar.",
      confirmar: "Enviar",
    });
    if (!ok) return;
    setEnviando(true);
    setError(null);
    try {
      const res = await enviarCredencialesVarios(ids);
      if (aplicar(res)) cerrar();
      else setError(res.message);
    } finally {
      setEnviando(false);
    }
  }

  return (
    <PanelLateral
      titulo="Enviar credenciales por correo"
      subtitulo="Usuarios que aún no ingresan"
      onCerrar={cerrar}
      pie={
        <Button icon={<Send className="size-4" />} loading={enviando} disabled={ids.length === 0} onClick={onEnviar}>
          Enviar a {ids.length}
        </Button>
      }
    >
      {error && (
        <div className="px-5 pt-4">
          <Alert tone="danger">{error}</Alert>
        </div>
      )}
      <label className="flex items-center gap-3 border-b border-slate-200 px-5 py-3 text-sm font-medium text-slate-700">
        <input
          type="checkbox"
          checked={todos}
          onChange={(e) => setElegidos(new Set(e.target.checked ? pendientes.map((u) => u.id) : []))}
        />
        Todos
      </label>
      <ul className="divide-y divide-slate-100">
        {pendientes.map((u) => (
          <li key={u.id}>
            <label className="flex cursor-pointer items-center gap-3 px-5 py-2.5 hover:bg-slate-50">
              <input type="checkbox" checked={elegidos.has(u.id)} onChange={(e) => marcar(u.id, e.target.checked)} />
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm text-slate-800" title={u.nombre}>
                  {u.nombre}
                </span>
                <span className="block truncate text-xs text-slate-500" title={u.correo}>
                  {u.correo}
                </span>
              </span>
              <span
                className={`shrink-0 text-xs ${u.ingreso.correoEstado === "ERROR" ? "text-rose-700" : "text-slate-500"}`}
              >
                {textoCorreo(u.ingreso)}
              </span>
            </label>
          </li>
        ))}
      </ul>
    </PanelLateral>
  );
}
