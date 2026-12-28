import type { IngresoUsuario, UsuarioAdmin } from "../../api/types";

export function fechaHora(iso: string): string {
  return new Date(iso).toLocaleString("es-PE", { dateStyle: "short", timeStyle: "short" });
}

/** Tiene cuenta con contraseña y todavía no ingresa: se le pueden enviar sus credenciales (DEC-L136). */
export function faltaIngresar(u: UsuarioAdmin): boolean {
  return u.activo && u.tieneAcceso && !u.ingreso.haIngresado;
}

/** Último ingreso; las cuentas anteriores al registro de ingresos no tienen fecha. */
export function textoIngreso(u: UsuarioAdmin): string {
  if (u.ingreso.ultimoIngreso) return fechaHora(u.ingreso.ultimoIngreso);
  if (u.ingreso.haIngresado) return "Sin fecha";
  return u.tieneAcceso ? "Aún no ingresa" : "—";
}

/** Estado del último correo de credenciales; vacío si nunca se le envió. */
export function textoCorreo(i: IngresoUsuario): string {
  if (!i.correoEstado) return "";
  if (i.correoEstado === "ERROR") return "No se pudo enviar";
  if (i.correoEstado === "PENDIENTE") return "Enviando…";
  return i.correoEn ? `Enviado ${fechaHora(i.correoEn)}` : "Enviado";
}
