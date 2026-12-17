import { useEffect, useState } from "react";
import { useEnVivo } from "../realtime/useEnVivo";
import { etiquetaRequerimientos } from "../components/compras/formato";
import { useParams } from "react-router-dom";
import { anularOrden, obtenerOrden } from "../api/compras";
import type { OrdenDetalle } from "../api/types";
import OrdenEstadoBadge from "../components/OrdenEstadoBadge";
import Alert from "../components/ui/Alert";
import { Card, CardBody } from "../components/ui/Card";
import PageHeader from "../components/ui/PageHeader";
import { Skeleton } from "../components/ui/Skeleton";
import BotonDescarga from "../components/BotonDescarga";
import { descargarPdfOrden } from "../api/documentos";
import { useConfirmar } from "../components/ui/Confirmacion";
import MenuAcciones from "../components/ui/MenuAcciones";
import CicloOrden from "../components/compras/CicloOrden";
import CondicionesOrden from "../components/compras/CondicionesOrden";
import DocumentosOrden from "../components/compras/DocumentosOrden";
import VerificacionOrden from "../components/compras/VerificacionOrden";
import { useAuth } from "../auth/AuthContext";

export default function ComprasOrdenDetalle() {
  const confirmar = useConfirmar();
  const { tieneAlgunRol } = useAuth();
  const { id } = useParams<{ id: string }>();

  const [cargando, setCargando] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [detalle, setDetalle] = useState<OrdenDetalle | null>(null);
  const [anulando, setAnulando] = useState(false);

  function cargar() {
    if (!id) return;
    return obtenerOrden(id).then((res) => {
      if (res.ok && res.result) setDetalle(res.result);
      else setError(res.message);
    });
  }

  useEffect(() => {
    cargar()?.finally(() => setCargando(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  // DEC-L121: aprobación, pago, recepción o anulación hecha por otro usuario.
  useEnVivo(["compras", "aprobaciones", "almacen"], cargar, { pausar: anulando });

  async function onAnular() {
    if (!id || !detalle) return;
    const r = await confirmar({
      titulo: `¿Anular ${detalle.orden.orderCode}?`,
      mensaje: "La anulación no se puede deshacer.",
      confirmar: "Anular orden",
      peligro: true,
      motivo: "Motivo de la anulación",
    });
    if (!r) return;
    setAnulando(true);
    try {
      const res = await anularOrden(id, r.motivo);
      if (res.ok) await cargar();
      else setError(res.message);
    } finally {
      setAnulando(false);
    }
  }

  if (cargando) {
    return (
      <div>
        <Skeleton className="mb-4 h-4 w-32" />
        <Skeleton className="mb-6 h-8 w-64" />
        <Card>
          <CardBody className="flex flex-col gap-3">
            <Skeleton className="h-4 w-full" />
            <Skeleton className="h-4 w-3/4" />
          </CardBody>
        </Card>
      </div>
    );
  }
  if (error && !detalle) return <Alert tone="danger">{error}</Alert>;
  if (!detalle) return null;

  const { orden, items } = detalle;
  // Con recepciones o con pago registrado la OC ya no se anula (el backend lo rechaza, DEC-L061).
  const puedeAnular =
    tieneAlgunRol("LOGISTICA", "ADMIN") &&
    (orden.status === "EMITIDA" || orden.status === "EN_ATENCION") &&
    orden.paymentStatus === "PENDIENTE";

  return (
    <div>
      <PageHeader
        title={<span className="font-mono">{orden.orderCode}</span>}
        subtitle={[
          orden.proveedorNombre,
          orden.orderType === "OC_DIRECTA" ? "Orden directa" : null,
          orden.requestCode ? etiquetaRequerimientos(orden.requestCode) : null,
          orden.cecoCode ? `CECO ${orden.cecoCode}` : null,
        ]
          .filter(Boolean)
          .join(" · ")}
        backTo="/compras/ordenes"
        backLabel="Órdenes de compra"
        actions={
          <>
            <BotonDescarga descargar={() => descargarPdfOrden(orden.orderId, orden.orderCode)} />
            <OrdenEstadoBadge estado={orden.status} />
            {puedeAnular && (
              <MenuAcciones acciones={[{ label: anulando ? "Anulando…" : "Anular orden", onClick: onAnular, peligro: true, disabled: anulando }]} />
            )}
          </>
        }
      />

      {error && <Alert tone="danger" className="mb-4">{error}</Alert>}

      <CicloOrden
        orden={orden}
        onCambio={(o) => {
          setError(null);
          setDetalle({ ...detalle, orden: o });
        }}
        onError={setError}
      />

      <CondicionesOrden
        orden={orden}
        onCambio={(o) => {
          setError(null);
          setDetalle({ ...detalle, orden: o });
        }}
        onError={setError}
      />

      <Card className="mb-4 overflow-hidden">
        <CardBody className="pb-3">
          <div className="rotulo">Items ({items.length})</div>
        </CardBody>
        <div className="overflow-hidden">
          <table className="tabla">
            <thead>
              <tr className="border-y border-slate-200 cabecera-tabla">
                <th className="px-5 py-2.5">SKU</th>
                <th className="px-5 py-2.5">Producto</th>
                <th className="px-5 py-2.5">Cantidad</th>
                <th className="px-5 py-2.5">Costo unitario</th>
                <th className="px-5 py-2.5">Total</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {items.map((it) => (
                <tr key={it.orderItemId}>
                  <td className="px-5 py-2.5 font-mono text-xs text-slate-600">
                    {it.codigoVariante ?? <span className="font-sans text-slate-400">{it.unidadMedida ? "Sin SKU" : "Servicio"}</span>}
                  </td>
                  <td className="col-flex px-5 py-2.5 text-slate-700" title={String(it.description)}>
                    {it.description}
                    {it.referenciaProveedor && (
                      <span className="block truncate text-xs text-slate-400" title={it.referenciaProveedor}>
                        Ref. proveedor: {it.referenciaProveedor}
                      </span>
                    )}
                  </td>
                  <td className="px-5 py-2.5 text-slate-600">
                    {it.qtyOrdered} {it.unidadMedida ?? ""}
                  </td>
                  <td className="px-5 py-2.5 text-slate-600">{it.unitCost}</td>
                  <td className="px-5 py-2.5 text-slate-600">{it.lineTotal}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>

      {/* DEC-L102: verificación F-LOG-08 cuando se recibió todo. */}
      {orden.status !== "POR_APROBAR" && orden.status !== "ANULADA" && (
        <VerificacionOrden orderId={orden.orderId} version={orden.status} />
      )}

      {/* DEC-L089: pagos, guías, recepciones y notas de inventario de esta OC. */}
      {orden.status !== "POR_APROBAR" && (
        <DocumentosOrden orderId={orden.orderId} version={`${orden.status}|${orden.paymentStatus}|${orden.releasedAt ?? ""}`} />
      )}
    </div>
  );
}
