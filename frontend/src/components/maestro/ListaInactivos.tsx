import { Archive } from "lucide-react";
import type { ProductoInactivo } from "../../api/types";
import { buscador } from "../busqueda";
import Badge from "../ui/Badge";
import Button from "../ui/Button";
import EmptyState from "../ui/EmptyState";
import { Skeleton } from "../ui/Skeleton";

/** Productos fuera del catálogo (DEC-L124): desde su ficha se reactivan. */
export default function ListaInactivos({
  productos,
  query,
  onAbrir,
}: {
  productos: ProductoInactivo[] | null;
  query: string;
  onAbrir: (productId: string) => void;
}) {
  if (!productos) {
    return (
      <div className="flex flex-col gap-3 p-4">
        {[0, 1, 2].map((k) => (
          <Skeleton key={k} className="h-10 w-full" />
        ))}
      </div>
    );
  }
  const coincide = buscador(query);
  const filtrados = productos.filter((p) => coincide(`${p.skuBase} ${p.nombre}`));
  if (filtrados.length === 0) return <EmptyState icon={Archive} title="Sin productos inactivos" />;
  return (
    <ul className="divide-y divide-slate-100">
      {filtrados.map((p) => (
        <li key={p.productId} className="flex items-center gap-3 px-4 py-3">
          <div className="min-w-0 flex-1">
            <p className="truncate text-sm text-slate-800" title={p.nombre}>
              {p.nombre}
            </p>
            <p className="mt-0.5 flex items-center gap-2">
              <span className="font-mono text-xs text-slate-500">{p.skuBase}</span>
              <span className="truncate text-xs text-slate-500">{p.familia}</span>
            </p>
          </div>
          <Badge tone={p.estado === "DESCONTINUADO" ? "rojo" : "gris"}>
            {p.estado === "DESCONTINUADO" ? "Descontinuado" : "Inactivo"}
          </Badge>
          <Button size="sm" variant="secondary" onClick={() => onAbrir(p.productId)}>
            Ficha
          </Button>
        </li>
      ))}
    </ul>
  );
}
