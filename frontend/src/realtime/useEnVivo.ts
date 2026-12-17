import { useEffect, useRef } from "react";
import type { Hilo } from "./cambios";
import { useRealtime } from "./useRealtime";

/**
 * DEC-L121: para pantallas que cargan por su cuenta (sin useDatos). Cuando otro usuario
 * cambia algo en alguno de los hilos, vuelve a llamar a `recargar` (una vez por rafaga).
 * `pausar`: mientras el usuario edita un formulario de la pantalla, el cambio se guarda y
 * se aplica al terminar, para no pisarle lo que esta escribiendo.
 */
export function useEnVivo(hilos: readonly Hilo[], recargar: () => unknown, { pausar = false } = {}) {
  const { onCambio } = useRealtime();
  const recargarRef = useRef(recargar);
  const pausarRef = useRef(pausar);
  const pendiente = useRef(false);
  const temporizador = useRef<ReturnType<typeof setTimeout> | null>(null);
  const clave = hilos.join(",");

  useEffect(() => {
    recargarRef.current = recargar;
    pausarRef.current = pausar;
  });

  // Al dejar de editar, aplica lo que llego mientras tanto.
  useEffect(() => {
    if (!pausar && pendiente.current) {
      pendiente.current = false;
      recargarRef.current();
    }
  }, [pausar]);

  useEffect(() => {
    const mios = new Set(clave.split(","));
    const off = onCambio((aviso) => {
      if (!mios.has(aviso.hilo)) return;
      if (pausarRef.current) {
        pendiente.current = true;
        return;
      }
      if (temporizador.current) return;
      temporizador.current = setTimeout(() => {
        temporizador.current = null;
        recargarRef.current();
      }, 150);
    });
    return () => {
      off();
      if (temporizador.current) clearTimeout(temporizador.current);
      temporizador.current = null;
    };
  }, [clave, onCambio]);
}
