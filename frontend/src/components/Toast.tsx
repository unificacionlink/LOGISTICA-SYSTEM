import { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { BellRing, X } from "lucide-react";
import { useRealtime } from "../realtime/useRealtime";
import { useAuth } from "../auth/AuthContext";
import Button from "./ui/Button";
import { Card, CardBody } from "./ui/Card";
import { puedeDecidirOrden } from "./compras/formato";
import { destinoNotificacion } from "./destinoNotificacion";

/**
 * Aviso discreto cuando llega un evento en vivo (aviso de la campana, caja
 * chica, aprobaciones u OC) y el usuario NO esta ya mirando esa pantalla.
 */
export default function Toast() {
  const { onNotificacion, onNuevaAprobacion, onCajaChica, onOrdenDeCompra } = useRealtime();
  const { usuario, tieneAlgunRol } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();
  const [mensaje, setMensaje] = useState<{ texto: string; ir: string | null } | null>(null);

  // DEC-L076: cada aviso nuevo de la campana se muestra un momento, salvo que ya
  // se este mirando ese requerimiento (la pantalla se actualiza sola).
  useEffect(() => {
    return onNotificacion((n) => {
      if (n.requestId && location.pathname === `/requerimientos/${n.requestId}`) return;
      const ir = destinoNotificacion(n);
      if (ir && location.pathname + location.search === ir) return;
      setMensaje({ texto: n.detalle ? `${n.titulo}. ${n.detalle}` : `${n.titulo}.`, ir });
    });
  }, [onNotificacion, location.pathname, location.search]);

  // DEC-L054: Logistica autorizo, observo o regularizo la compra con caja chica del proyecto.
  useEffect(() => {
    return onCajaChica((a) => {
      const ir = `/requerimientos/${a.requestId}/caja-chica`;
      if (location.pathname === ir) return;
      const texto =
        a.evento === "AUTORIZADA"
          ? `Logística autorizó comprar con caja chica lo de ${a.requestCode}: registra la compra con su comprobante.`
          : a.evento === "OBSERVADA"
            ? `Logística observó la compra con caja chica de ${a.requestCode}: ${a.detalle ?? "revísala"}.`
            : `Logística verificó el comprobante de caja chica de ${a.requestCode}.`;
      setMensaje({ texto, ir });
    });
  }, [onCajaChica, location.pathname]);

  useEffect(() => {
    if (!tieneAlgunRol("APROBADOR", "GERENCIA", "ADMIN")) return;
    return onNuevaAprobacion((pendiente) => {
      if (location.pathname === "/aprobaciones") return;
      setMensaje({ texto: `Nuevo requerimiento por aprobar: ${pendiente.requerimiento.code}.`, ir: "/aprobaciones" });
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [onNuevaAprobacion, location.pathname]);

  useEffect(() => {
    if (!tieneAlgunRol("GERENCIA", "LOGISTICA", "ADMIN")) return;
    return onOrdenDeCompra((o) => {
      // DEC-L061: solo la OC recien emitida por otro y que este usuario puede decidir.
      // La que espera a PyC o a Gerencia ya llega como aviso de la campana (DEC-L119).
      const ir = `/compras/ordenes/${o.orderId}`;
      if (o.status !== "POR_APROBAR" || o.createdById === usuario?.id || location.pathname === ir) return;
      if (o.nivelAprobacion !== "LOGISTICA" || !puedeDecidirOrden(o, usuario?.id, tieneAlgunRol)) return;
      setMensaje({ texto: `Nueva orden de compra por aprobar: ${o.orderCode}.`, ir });
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [onOrdenDeCompra, location.pathname, usuario?.id]);

  useEffect(() => {
    if (!mensaje) return;
    const t = setTimeout(() => setMensaje(null), 8000);
    return () => clearTimeout(t);
  }, [mensaje]);

  if (!mensaje) return null;

  return (
    <div className="fixed right-4 top-4 z-50 w-full max-w-xs animate-toast-in">
      <Card className="shadow-flotante">
        <CardBody className="flex gap-3 p-4">
          <div className="flex size-8 shrink-0 items-center justify-center rounded-md border border-slate-200 bg-slate-50 text-slate-700">
            <BellRing className="size-4" />
          </div>
          <div className="min-w-0 flex-1">
            <p className="text-sm text-slate-700">{mensaje.texto}</p>
            <div className="mt-3 flex gap-2">
              {mensaje.ir && (
                <Button
                  size="sm"
                  onClick={() => {
                    if (mensaje.ir) navigate(mensaje.ir);
                    setMensaje(null);
                  }}
                >
                  Ver
                </Button>
              )}
              <Button size="sm" variant="ghost" icon={<X className="size-3.5" />} onClick={() => setMensaje(null)}>
                Cerrar
              </Button>
            </div>
          </div>
        </CardBody>
      </Card>
    </div>
  );
}
