/**
 * Identificador de esta pestana (DEC-L121). Viaja en cada escritura (cabecera X-Pestana)
 * y vuelve en el aviso de cambio: la pestana que actuo ya se actualizo con su respuesta
 * y no relee; las demas (de otros usuarios o del mismo) si.
 */
export const PESTANA: string =
  typeof crypto !== "undefined" && "randomUUID" in crypto
    ? crypto.randomUUID()
    : `p-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
