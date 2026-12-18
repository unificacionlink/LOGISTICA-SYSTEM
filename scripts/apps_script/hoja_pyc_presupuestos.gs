/**
 * Presupuestos aprobados del ERP Logístico → esta hoja de Google (DEC-L123).
 *
 * El sistema manda cada presupuesto al aprobarse (y al anularse) y este script
 * escribe una pestaña por CECO + periodo, por ejemplo "CC-101 2027-S1". Cada envío
 * reescribe esa pestaña entera con la versión vigente; las demás pestañas de la
 * hoja no se tocan.
 *
 * Instalación (una sola vez, con una cuenta que pueda editar la hoja):
 *  1. Extensiones › Apps Script › pegar este archivo completo › Guardar.
 *  2. Configuración del proyecto (engranaje) › Propiedades del script › Agregar:
 *     SECRETO = la misma clave que se pone en HOJA_PYC_SECRETO en Render.
 *  3. Implementar › Nueva implementación › tipo "Aplicación web":
 *     Ejecutar como: Yo · Quién tiene acceso: Cualquier persona › Implementar
 *     (aceptar los permisos). Copiar la URL que termina en /exec a HOJA_PYC_URL.
 *  4. Si se cambia este código: Implementar › Administrar implementaciones ›
 *     editar (lápiz) › Versión: Nueva versión. Así la URL no cambia.
 *
 * "Cualquier persona" solo permite llamar a la URL: sin la clave SECRETO no se
 * escribe nada.
 */

var FILA_TITULOS_SEPARACION = 1; // filas en blanco entre la cabecera y la tabla

function doPost(e) {
  var datos;
  try {
    datos = JSON.parse(e.postData.contents);
  } catch (err) {
    return responder({ ok: false, error: 'Contenido no válido' });
  }
  var secreto = PropertiesService.getScriptProperties().getProperty('SECRETO');
  if (!secreto || datos.secreto !== secreto) {
    return responder({ ok: false, error: 'Clave incorrecta' });
  }
  var lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    escribirPestana(datos);
    return responder({ ok: true });
  } catch (err) {
    return responder({ ok: false, error: String(err && err.message ? err.message : err) });
  } finally {
    lock.releaseLock();
  }
}

/** Para comprobar que la URL responde (abrirla en el navegador). */
function doGet() {
  return responder({ ok: true, servicio: 'Presupuestos a la hoja de PyC' });
}

function escribirPestana(datos) {
  var libro = SpreadsheetApp.getActiveSpreadsheet();
  var hoja = libro.getSheetByName(datos.pestana) || libro.insertSheet(datos.pestana);
  hoja.clear();
  hoja.setFrozenRows(0);

  var cabecera = datos.cabecera.map(function (f) { return [texto(f[0]), valor(f[1])]; });
  hoja.getRange(1, 1, cabecera.length, 2).setValues(cabecera);
  hoja.getRange(1, 1, cabecera.length, 1).setFontWeight('bold');
  hoja.getRange(cabecera.length, 2).setNumberFormat('#,##0.00');

  var filaTitulos = cabecera.length + FILA_TITULOS_SEPARACION + 1;
  var columnas = datos.columnas;
  hoja.getRange(filaTitulos, 1, 1, columnas.length)
    .setValues([columnas])
    .setFontWeight('bold')
    .setBackground('#e8eef7');

  var filas = datos.filas.map(function (f) { return f.map(valor); });
  if (filas.length > 0) {
    hoja.getRange(filaTitulos + 1, 1, filas.length, columnas.length).setValues(filas);
    // Columnas: SKU, Producto, Familia, Unidad, Stock inicial, 6 meses, Total, Por cubrir, Precio, Importe.
    hoja.getRange(filaTitulos + 1, 5, filas.length, 9).setNumberFormat('#,##0');
    hoja.getRange(filaTitulos + 1, 14, filas.length, 2).setNumberFormat('#,##0.00');
  }
  hoja.setFrozenRows(filaTitulos);

  var anulado = datos.estado === 'ANULADO';
  hoja.setTabColor(anulado ? '#c62828' : null);
  hoja.getRange(2, 2).setFontColor(anulado ? '#c62828' : null).setFontWeight(anulado ? 'bold' : null);
  hoja.autoResizeColumns(1, columnas.length);
}

/** Los textos que empiezan como fórmula se guardan como texto. */
function valor(v) {
  return typeof v === 'string' ? texto(v) : v;
}

function texto(v) {
  var s = v == null ? '' : String(v);
  return /^[=+\-@]/.test(s) ? "'" + s : s;
}

function responder(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
