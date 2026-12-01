package com.tdem.logistica.documentos;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.util.ArrayList;
import java.util.List;

/**
 * F-LOG-10 v1 "Nota de inventario" (DEC-L110), igual al formato del sistema de gestion:
 * datos del movimiento (tipo, picking, solicitante, origen y destino), una fila por
 * producto con su valor, los totales, los comentarios, las dos clausulas del formato
 * y el V°B° de Logistica con la firma de la empresa que emite la nota (TDEM, DEC-L086).
 */
final class PdfNotaInventario extends HojaPdf {

    record Datos(
            String empresaNombreCorto,
            byte[] logo,
            String codigo,
            boolean anulada,
            String tipoMovimiento,
            String fechaPicking,
            String estadoArticulos,
            String usuarioPicking,
            String solicitante,
            String origen,
            String direccionEntrega,
            String documentoSolicitante,
            String destino,
            List<Linea> lineas,
            String valorTotal,
            String totalItems,
            String totalBultos,
            String comentarios,
            byte[] firmaLogistica) {
    }

    record Linea(String codigo, String descripcion, String serie, String um, String cantidad, String valorUnitario,
                 String subtotal) {
    }

    static final String CODIGO_FORMATO = "F-LOG-10";
    static final String VERSION_FORMATO = "1";
    static final String FECHA_APROBACION_FORMATO = "20/05/2025";

    static final String CLAUSULAS = """
            1. Los productos detallados en esta nota han sido verificados y registrados correctamente, autorizando \
            el tratamiento de la información proporcionada por TDEM para fines logísticos y de trazabilidad.
            2. El receptor se compromete a asegurar el manejo adecuado, garantizando su resguardo y correcto \
            almacenamiento de los ítems.""";

    private static final float T = 7f;
    private static final float LINEA = 8.5f;
    /** CODIGO, DESCRIPCION, N° SERIE, UM, CANTIDAD, VALOR UNITARIO, SUBTOTAL. */
    private static final float[] COLS = {72f, W - 72f - 58f - 38f - 62f - 70f - 70f, 58f, 38f, 62f, 70f, 70f};
    private static final String[] TITULOS = {"CÓDIGO", "DESCRIPCIÓN DEL PRODUCTO", "N° SERIE", "UM", "CANTIDAD",
            "VALOR UNITARIO", "SUBTOTAL"};
    /** Alineacion de cada columna: -1 izquierda, 0 centro, 1 derecha. */
    private static final int[] ALINEAR = {-1, -1, 0, 0, 1, 1, 1};

    private final PDFont cursiva = new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD_OBLIQUE);
    private final Datos d;
    private final PDImageXObject logo;

    private PdfNotaInventario(Datos d) {
        this.d = d;
        this.logo = imagen(d.logo(), "logo");
    }

    static byte[] generar(Datos d) {
        return new PdfNotaInventario(d).dibujar();
    }

    @Override
    protected void cabecera() {
        cabeceraFormato(logo, d.empresaNombreCorto(), "NOTA DE INVENTARIO", CODIGO_FORMATO, VERSION_FORMATO,
                FECHA_APROBACION_FORMATO);
    }

    private byte[] dibujar() {
        nuevaPagina();
        titulo();
        datosGenerales();
        detalle();
        totales();
        comentarios();
        clausulas();
        firma();
        return terminar();
    }

    private void titulo() {
        y -= 6f;
        String etiqueta = "NOTA DE INVENTARIO: ";
        float wEtiqueta = ancho(seguro(etiqueta, courierBold), courierBold, 10f);
        float wCodigo = ancho(seguro(d.codigo(), courierBold), courierBold, 10f);
        float x = X0 + (W - wEtiqueta - wCodigo) / 2;
        escribir(etiqueta, courierBold, 10f, x, y, NEGRO);
        escribir(d.codigo(), courierBold, 10f, x + wEtiqueta, y, ROJO);
        if (d.anulada()) {
            y -= 12f;
            centrado("ANULADA", courierBold, 9f, X0, W, y, ROJO);
        }
        y -= 16f;
    }

    /** Tres columnas de etiqueta | valor, como el formato (sin bordes). */
    private void datosGenerales() {
        String[][] filas = {
                {"TIPO DE\nMOVIMIENTO:", d.tipoMovimiento(), "FECHA PICKING:", d.fechaPicking(),
                        "ESTADO DE\nARTÍCULOS:", d.estadoArticulos()},
                {"USUARIO\nPICKING:", d.usuarioPicking(), "SOLICITANTE:", d.solicitante(), "ORIGEN:", d.origen()},
                {"DIRECCIÓN DE\nENTREGA:", d.direccionEntrega(), "COD. DOCUMENTO\nSOLICITANTE:",
                        d.documentoSolicitante(), "DESTINO:", d.destino()}};
        float grupo = W / 3;
        float wEtiqueta = 74f;
        float wValor = grupo - wEtiqueta;
        for (String[] f : filas) {
            List<List<String>> textos = new ArrayList<>();
            int n = 1;
            for (int i = 0; i < f.length; i++) {
                List<String> l = i % 2 == 0 ? List.of(f[i].split("\n"))
                        : envolver(guion(f[i]), courier, T, wValor - 6f);
                textos.add(l);
                n = Math.max(n, l.size());
            }
            float alto = n * LINEA + 4f;
            asegurar(alto);
            for (int g = 0; g < 3; g++) {
                float x = X0 + g * grupo;
                List<String> etiqueta = textos.get(2 * g);
                List<String> valor = textos.get(2 * g + 1);
                float yl = y - LINEA + 1f - (n - etiqueta.size()) * LINEA / 2;
                for (String l : etiqueta) {
                    centrado(l, courierBold, T, x, wEtiqueta, yl, NEGRO);
                    yl -= LINEA;
                }
                yl = y - LINEA + 1f - (n - valor.size()) * LINEA / 2;
                for (String l : valor) {
                    escribir(l, courier, T, x + wEtiqueta + 4f, yl, NEGRO);
                    yl -= LINEA;
                }
            }
            y -= alto;
        }
        y -= 6f;
    }

    private void detalle() {
        encabezadoDetalle();
        for (Linea l : d.lineas()) {
            String[] textos = {l.codigo(), l.descripcion(), l.serie(), l.um(), l.cantidad(), l.valorUnitario(),
                    l.subtotal()};
            List<List<String>> celdas = new ArrayList<>();
            int n = 1;
            for (int i = 0; i < textos.length; i++) {
                List<String> c = envolver(textos[i] == null ? "" : textos[i], courier, T, COLS[i] - 6f);
                celdas.add(c);
                n = Math.max(n, c.size());
            }
            float alto = n * LINEA + 5f;
            if (y - alto < Y_MIN) {
                nuevaPagina();
                encabezadoDetalle();
            }
            float abajo = y - alto;
            float x = X0;
            for (int i = 0; i < COLS.length; i++) {
                rect(x, abajo, COLS[i], alto);
                float yl = abajo + alto / 2 + (celdas.get(i).size() - 1) * LINEA / 2 - 2.5f;
                for (String linea : celdas.get(i)) {
                    alineado(linea, courier, x, COLS[i], yl, ALINEAR[i]);
                    yl -= LINEA;
                }
                x += COLS[i];
            }
            y = abajo;
        }
    }

    private void encabezadoDetalle() {
        float alto = 13f;
        asegurar(alto + LINEA + 5f);
        float abajo = y - alto;
        float x = X0;
        for (int i = 0; i < COLS.length; i++) {
            rect(x, abajo, COLS[i], alto);
            centrado(TITULOS[i], courierBold, T, x, COLS[i], abajo + 4f, NEGRO);
            x += COLS[i];
        }
        y = abajo;
    }

    /** VALOR TOTAL, TOTAL DE ITEMS y TOTAL DE BULTOS bajo CANTIDAD..SUBTOTAL. */
    private void totales() {
        float xEtiqueta = X0 + COLS[0] + COLS[1] + COLS[2] + COLS[3];
        float wEtiqueta = COLS[4] + COLS[5];
        float xValor = xEtiqueta + wEtiqueta;
        float alto = 11f;
        asegurar(3 * alto);
        String[][] filas = {{"VALOR TOTAL", d.valorTotal()}, {"TOTAL DE ITEMS:", d.totalItems()},
                {"TOTAL DE BULTOS:", d.totalBultos()}};
        for (String[] f : filas) {
            float abajo = y - alto;
            rect(xEtiqueta, abajo, wEtiqueta, alto);
            rect(xValor, abajo, COLS[6], alto);
            centrado(f[0], courierBold, T, xEtiqueta, wEtiqueta, abajo + 3.5f, NEGRO);
            derecha(f[1] == null ? "" : f[1], courier, T, xValor, COLS[6], abajo + 3.5f, NEGRO);
            y = abajo;
        }
        y -= 14f;
    }

    private void comentarios() {
        List<String> lineas = envolver(d.comentarios() == null ? "" : d.comentarios(), courier, T, W - 90f);
        float alto = Math.max(14f, lineas.size() * LINEA + 6f);
        asegurar(alto);
        rect(X0, y - alto, W, alto);
        escribir("COMENTARIOS:", courierBold, T, X0 + 3f, y - LINEA + 1f, NEGRO);
        float yl = y - LINEA + 1f;
        for (String l : lineas) {
            escribir(l, courier, T, X0 + 75f, yl, NEGRO);
            yl -= LINEA;
        }
        y -= alto + 10f;
    }

    private void clausulas() {
        for (String l : envolver(CLAUSULAS, cursiva, T, W)) {
            asegurar(LINEA);
            escribir(l, cursiva, T, X0, y, NEGRO);
            y -= LINEA;
        }
        y -= 20f;
    }

    /** V°B° Logistica: la firma de Logistica de la empresa (Administracion › Empresas), si la nota vale. */
    private void firma() {
        float ancho = 170f;
        float altoFirma = 70f;
        asegurar(altoFirma + 20f);
        float x = X0 + (W - ancho) / 2;
        float base = y - altoFirma;
        PDImageXObject img = d.anulada() ? null : imagen(d.firmaLogistica(), "firma");
        if (img != null) {
            float escala = Math.min((ancho - 20f) / img.getWidth(), (altoFirma - 6f) / img.getHeight());
            float fw = img.getWidth() * escala;
            float fh = img.getHeight() * escala;
            io(() -> cs.drawImage(img, x + (ancho - fw) / 2, base + 3f, fw, fh));
        }
        linea(x, base, x + ancho, base);
        centrado("V° B° Logística", helveticaBold, 7f, x, ancho, base - 9f, NEGRO);
        y = base - 20f;
    }

    private void alineado(String texto, PDFont f, float x, float ancho, float yBase, int alinear) {
        if (alinear < 0) {
            escribir(texto, f, T, x + 3f, yBase, NEGRO);
        } else if (alinear == 0) {
            centrado(texto, f, T, x, ancho, yBase, NEGRO);
        } else {
            derecha(texto, f, T, x, ancho, yBase, NEGRO);
        }
    }
}
