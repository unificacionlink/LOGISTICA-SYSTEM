import { avisarSesionReemplazada } from "../auth/sesion";
import { conProgreso } from "./progreso";
import { PESTANA } from "../realtime/pestana";

/**
 * Base de la API. En desarrollo, el backend corre aparte (VITE_API_URL en
 * .env.local, o :8080). En produccion Spring sirve el frontend y la API en el
 * mismo dominio: sin VITE_API_URL se usa el origen de la pagina (antes caia en
 * localhost:8080 y el navegador no llegaba al backend).
 */
export const API_URL =
  import.meta.env.VITE_API_URL ?? (import.meta.env.DEV ? "http://localhost:8080" : window.location.origin);

export interface ApiResponse<T> {
  ok: boolean;
  result: T | null;
  message: string;
  code: string | null;
  error: string | null;
}

async function parsearRespuesta<T>(res: Response): Promise<ApiResponse<T>> {
  const texto = await res.text();
  if (!texto) {
    return { ok: false, result: null, message: "No tienes sesion activa.", code: "NO_AUTORIZADO", error: null };
  }
  const respuesta = JSON.parse(texto) as ApiResponse<T>;
  // DEC-L090: alguien ingreso con este usuario en otro lugar; esta sesion se cierra.
  if (respuesta.code === "SESION_REEMPLAZADA") avisarSesionReemplazada();
  return respuesta;
}

// fetch() rechaza (TypeError) si el backend no esta corriendo, no responde, o
// CORS bloquea la request — sin este catch, esos casos quedaban sin manejar
// en ningun lado: el boton de turno volvia a su estado normal (el `finally`
// de cada pantalla) pero no se mostraba ningun mensaje de error.
function fetchSeguro<T>(input: string, init: RequestInit): Promise<ApiResponse<T>> {
  const tipo = !init.method || init.method === "GET" ? "cargando" : "guardando";
  return conProgreso(tipo, () => fetchSinProgreso<T>(input, init));
}

async function fetchSinProgreso<T>(input: string, init: RequestInit): Promise<ApiResponse<T>> {
  let res: Response;
  try {
    res = await fetch(input, init);
  } catch {
    return {
      ok: false,
      result: null,
      message: "No se pudo conectar con el servidor. Verifica tu conexion o que el backend este corriendo.",
      code: "SIN_CONEXION",
      error: null,
    };
  }
  return parsearRespuesta<T>(res);
}

async function request<T>(path: string, options?: RequestInit): Promise<ApiResponse<T>> {
  return fetchSeguro<T>(`${API_URL}${path}`, {
    ...options,
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      // DEC-L121: el aviso en vivo de esta escritura no vuelve a esta pestana.
      "X-Pestana": PESTANA,
      ...(options?.headers ?? {}),
    },
  });
}

// Descarga un archivo (Excel/PDF) con la cookie de sesion y lo guarda con el
// nombre indicado. Si el backend responde un error JSON, se devuelve su mensaje.
function descargar(path: string, nombreArchivo: string, cuerpo?: unknown): Promise<ApiResponse<null>> {
  return conProgreso("descargando", async () => {
    const res = await obtenerSinProgreso(path, cuerpo);
    if (!res.ok || !res.result) return { ...res, result: null };
    guardarArchivo(res.result, nombreArchivo);
    return { ok: true, result: null, message: "Descarga lista.", code: null, error: null };
  });
}

/**
 * El archivo como Blob (para verlo sin descargarlo); su `type` viene del Content-Type.
 * Con `cuerpo` se pide por POST con ese JSON: la vista previa de un formulario (DEC-L127).
 */
function obtenerArchivo(path: string, cuerpo?: unknown): Promise<ApiResponse<Blob>> {
  return conProgreso("descargando", () => obtenerSinProgreso(path, cuerpo));
}

/** Guarda en el equipo un archivo ya obtenido. */
export function guardarArchivo(archivo: Blob, nombreArchivo: string) {
  const url = URL.createObjectURL(archivo);
  const a = document.createElement("a");
  a.href = url;
  a.download = nombreArchivo;
  a.click();
  URL.revokeObjectURL(url);
}

async function obtenerSinProgreso(path: string, cuerpo?: unknown): Promise<ApiResponse<Blob>> {
  const init: RequestInit =
    cuerpo === undefined
      ? { method: "GET", credentials: "include" }
      : {
          method: "POST",
          credentials: "include",
          headers: { "Content-Type": "application/json", "X-Pestana": PESTANA },
          body: JSON.stringify(cuerpo),
        };
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, init);
  } catch {
    return {
      ok: false,
      result: null,
      message: "No se pudo conectar con el servidor. Verifica tu conexion o que el backend este corriendo.",
      code: "SIN_CONEXION",
      error: null,
    };
  }
  if (!res.ok || (res.headers.get("Content-Type") ?? "").includes("application/json")) {
    const error = await parsearRespuesta<null>(res);
    return { ...error, ok: false, result: null };
  }
  return { ok: true, result: await res.blob(), message: "Archivo listo.", code: null, error: null };
}

export const http = {
  get: <T>(path: string) => request<T>(path, { method: "GET" }),
  post: <T>(path: string, body?: unknown) =>
    request<T>(path, { method: "POST", body: body !== undefined ? JSON.stringify(body) : undefined }),
  put: <T>(path: string, body?: unknown) =>
    request<T>(path, { method: "PUT", body: body !== undefined ? JSON.stringify(body) : undefined }),
  patch: <T>(path: string, body?: unknown) =>
    request<T>(path, { method: "PATCH", body: body !== undefined ? JSON.stringify(body) : undefined }),
  delete: <T>(path: string) => request<T>(path, { method: "DELETE" }),
  // Sin header Content-Type manual: el navegador arma el boundary de multipart.
  postForm: <T>(path: string, form: FormData) =>
    fetchSeguro<T>(`${API_URL}${path}`, { method: "POST", credentials: "include", headers: { "X-Pestana": PESTANA }, body: form }),
  /** Igual que postForm pero sin la capa que bloquea la pantalla: para lotes con su propio progreso. */
  postFormEnLote: <T>(path: string, form: FormData) =>
    conProgreso("cargando", () =>
      fetchSinProgreso<T>(`${API_URL}${path}`, { method: "POST", credentials: "include", headers: { "X-Pestana": PESTANA }, body: form }),
    ),
  descargar,
  obtenerArchivo,
};
