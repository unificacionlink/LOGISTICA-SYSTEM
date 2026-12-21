// PDFs corporativos (RF-038/082/083). El nombre final lo pone el codigo del documento.
// Cada funcion describe el documento; `useVerDocumento` lo muestra o lo descarga.

/** Un archivo que se pide a la API con la sesion: ruta y nombre con el que se guarda. */
export interface Documento {
  ruta: string;
  nombre: string;
}

export function pdfRequerimiento(requestId: string, codigo: string): Documento {
  return { ruta: `/api/requerimientos/${requestId}/pdf`, nombre: `${codigo}.pdf` };
}

export function pdfTracking(requestId: string, codigo: string): Documento {
  return { ruta: `/api/requerimientos/${requestId}/tracking/pdf`, nombre: `TRACKING_${codigo}.pdf` };
}

/** Con el token recien generado, el PDF lleva el enlace del proveedor y su QR (DEC-L052). */
export function pdfRfq(rfqId: string, codigo: string, tokenEnlace?: string): Documento {
  const enlace = tokenEnlace ? `?enlace=${encodeURIComponent(tokenEnlace)}` : "";
  return { ruta: `/api/compras/rfq/${rfqId}/pdf${enlace}`, nombre: `${codigo}.pdf` };
}

export function pdfOrden(orderId: string, codigo: string): Documento {
  return { ruta: `/api/compras/ordenes/${orderId}/pdf`, nombre: `${codigo}.pdf` };
}

export function pdfNota(noteId: string, codigo: string): Documento {
  return { ruta: `/api/almacen/notas/${noteId}/pdf`, nombre: `${codigo}.pdf` };
}

/** F-LOG-08 de la OC (DEC-L102). */
export function pdfVerificacion(orderId: string, codigo: string): Documento {
  return { ruta: `/api/compras/ordenes/${orderId}/verificacion/pdf`, nombre: `F-LOG-08_${codigo}.pdf` };
}

/** F-LOG-08 de una OC desde la Nota de Inventario que despacha lo comprado. */
export function pdfVerificacionDeNota(noteId: string, orderId: string, codigo: string): Documento {
  return { ruta: `/api/almacen/notas/${noteId}/verificaciones/${orderId}/pdf`, nombre: `F-LOG-08_${codigo}.pdf` };
}

/** OC de sustento de una compra por caja chica (F-LOG-09). */
export function pdfOrdenCajaChica(id: string, codigo: string): Documento {
  return { ruta: `/api/caja-chica/compras/${id}/pdf`, nombre: `OC_${codigo}.pdf` };
}

/** Documento del legajo de un proveedor (bucket privado, DEC-L071): PDF o imagen. */
export function archivoDocumentoProveedor(supplierDocumentId: string, nombre: string): Documento {
  return { ruta: `/api/proveedores/documentos/${supplierDocumentId}/archivo`, nombre };
}
