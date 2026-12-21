import { invalidar } from "../api/cache";

/**
 * DEC-L121: tiempo real en todo el proyecto. Cada escritura exitosa en el servidor
 * publica un aviso en el hilo de su modulo (/topic/cambios/<hilo>, CambiosEnVivoFilter).
 * Aqui se decide que datos en memoria quedan viejos: lo que esta en pantalla se relee
 * solo (useDatos) y lo demas se pide al volver. Las pantallas que cargan por su cuenta
 * usan useEnVivo.
 *
 * Al agregar un modulo con escrituras: sumarlo aqui y en CambiosEnVivoFilter.HILOS.
 */
export const HILOS = [
  "requerimientos",
  "aprobaciones",
  "presupuestos",
  "compras",
  "almacen",
  "stock",
  "series",
  "maestro",
  "proveedores",
  "caja-chica",
  "admin",
] as const;

export type Hilo = (typeof HILOS)[number];

export interface AvisoCambio {
  hilo: Hilo;
  entidad: string | null;
  actor: string | null;
  pestana: string | null;
}

/**
 * Lo operativo: un cambio en cualquier modulo puede moverlo (aprobar un REQ reserva stock,
 * crea necesidades, cambia la bandeja y el dashboard). Se marca todo; solo se relee lo
 * que esta en pantalla.
 */
const OPERACION = [
  "bandeja",
  "tablero",
  "req",
  "avance",
  "tracking",
  "compras-req",
  "mi-resumen",
  "aprobaciones-req",
  "aprobaciones-oc",
  "notificaciones",
  "compras-consolidados",
  "compras-necesidades",
  "compras-ordenes",
  "compras-por-emitir",
  "compras-rfqs",
  "almacen-despachar",
  "almacen-diferencias",
  "almacen-notas",
  "almacen-recibir",
  "entrega-directa",
  "ni-verif",
  "oc-docs",
  "oc-verif",
  "stock-saldos",
  "series",
  "serie",
  "cajachica:mias",
  "cajachica:consolidado",
  "presupuestos",
  "repositorio",
  "dashboard",
  "dashboard-demanda",
  "dashboard-gasto",
  "dashboard-ventas",
];

/** Datos de referencia (catalogo, proveedores, administracion): solo cuando cambia su modulo. */
const REFERENCIA: Partial<Record<Hilo, string[]>> = {
  maestro: ["catalogo", "catalogo-formulario", "clasificacion"],
  stock: ["catalogo-formulario"],
  proveedores: ["proveedores", "proveedores-panel", "proveedor-cuentas", "proveedor-documentos", "proveedor-desempeno"],
  compras: ["proveedor-compras", "proveedor-desempeno", "puntos-entrega", "monedas"],
  almacen: ["proveedor-desempeno"],
  admin: ["admin", "admin-personal", "puntos-entrega", "catalogo-formulario"],
  requerimientos: ["numeracion"],
  presupuestos: ["presupuestos-periodos"],
};

/** Junta los avisos de una rafaga (una accion puede tocar varias rutas) en una sola relectura. */
const ESPERA_MS = 150;
let pendientes = new Set<string>();
let temporizador: ReturnType<typeof setTimeout> | null = null;

export function marcarViejo(hilo: Hilo) {
  for (const f of OPERACION) pendientes.add(f);
  for (const f of REFERENCIA[hilo] ?? []) pendientes.add(f);
  if (temporizador) return;
  temporizador = setTimeout(() => {
    const familias = [...pendientes];
    pendientes = new Set();
    temporizador = null;
    invalidar(...familias);
  }, ESPERA_MS);
}
