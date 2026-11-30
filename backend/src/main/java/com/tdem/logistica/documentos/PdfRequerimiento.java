package com.tdem.logistica.documentos;

import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * F-LOG-02 v3 "Atencion de requerimiento" (DEC-L105), igual al formato del sistema
 * de gestion que se presenta en auditoria: datos del solicitante, detalle del
 * producto con su valor unitario (precio de venta interno, sin IGV), detalle del
 * pedido y especificaciones adicionales, con la nota final del formato.
 */
final class PdfRequerimiento extends HojaPdf {

    record Datos(
            String empresaNombreCorto,
            byte[] logo,
            String codigo,
            String solicitante,
            String telefono,
            String aprobadoPor,
            String direccion,
            String centroCosto,
            String urgencia,
            String fechaEmision,
            String estado,
            String fechaAprobacion,
            List<Linea> lineas,
            String valorTotal,
            String cantidadItems,
            String modalidad,
            List<String> especificaciones) {
    }

    record Linea(String codigo, String descripcion, String cantidad, String unidad, String valorUnitario) {
    }

    static final String CODIGO_FORMATO = "F-LOG-02";
    static final String VERSION_FORMATO = "3";
    static final String FECHA_APROBACION_FORMATO = "19/06/2025";

    static final String NOTA_FINAL = "Una vez aprobado, no será posible realizar cambios. En caso de que desee agregar "
            + "más artículos o modificar la solicitud, será necesario generar un nuevo requerimiento. Agradecemos su "
            + "colaboración para asegurar que el proceso se realice de manera eficiente y dentro de los plazos "
            + "establecidos.";

    private static final Color AZUL = new Color(68, 114, 196);
    private static final float T = 7f;
    private static final float LINEA = 8.5f;
    /** CODIGO, DESCRIPCION, CANTIDAD, UNIDAD, VALOR UNITARIO. */
    private static final float[] COLS = {80f, W - 80f - 75f - 75f - 80f, 75f, 75f, 80f};

    private final PDFont negritaCursiva = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD_OBLIQUE);
    private final Datos d;
    private final PDImageXObject logo;

    private PdfRequerimiento(Datos d) {
        this.d = d;
        this.logo = imagen(d.logo(), "logo");
    }

    static byte[] generar(Datos d) {
        return new PdfRequerimiento(d).dibujar();
    }

    @Override
    protected void cabecera() {
        cabeceraFormato(logo, d.empresaNombreCorto(), "ATENCIÓN DE REQUERIMIENTO", CODIGO_FORMATO, VERSION_FORMATO,
                FECHA_APROBACION_FORMATO);
    }

    private byte[] dibujar() {
        nuevaPagina();
        numero();
        datosSolicitante();
        detalleProducto();
        detallePedido();
        especificaciones();
        return terminar();
    }

    private void numero() {
        y -= 6f;
        centrado("Nº REQUERIMIENTO", helvetica, 9f, X0, W, y, NEGRO);
        y -= 11f;
        centrado(d.codigo(), helveticaBold, 9.5f, X0, W, y, ROJO);
        y -= 20f;
    }

    private void titulo(String texto, Color color) {
        asegurar(40f);
        escribir(texto, helveticaBold, 9f, X0, y, color);
        y -= 7f;
    }

    private void datosSolicitante() {
        titulo("DATOS DEL SOLICITANTE", NEGRO);
        float wEtiqueta = 78f;
        float wValor = W / 3 - wEtiqueta;
        float[] anchos = {wEtiqueta, wValor, wEtiqueta, wValor, wEtiqueta, wValor};
        boolean[] etiquetas = {true, false, true, false, true, false};
        fila(anchos, etiquetas, "SOLICITANTE:", d.solicitante(), "TELÉFONO DE SOLICITANTE:", d.telefono(),
                "APROBADO POR:", d.aprobadoPor());
        fila(anchos, etiquetas, "DIRECCIÓN DE LLEGADA:", d.direccion(), "CENTRO DE COSTO:", d.centroCosto(),
                "NIVEL DE URGENCIA:", d.urgencia());
        fila(anchos, etiquetas, "FECHA DE EMISIÓN:", d.fechaEmision(), "ESTADO DE REQUERIMIENTO:", d.estado(),
                "FECHA DE APROBACIÓN:", d.fechaAprobacion());
        y -= 16f;
    }

    private void detalleProducto() {
        titulo("DETALLE DEL PRODUCTO", NEGRO);
        encabezadoProductos();
        boolean[] etiquetas = {false, false, false, false, false};
        for (Linea l : d.lineas()) {
            if (y - alto(COLS, l.codigo(), l.descripcion(), l.cantidad(), l.unidad(), l.valorUnitario()) < Y_MIN) {
                nuevaPagina();
                encabezadoProductos();
            }
            fila(COLS, etiquetas, l.codigo(), l.descripcion(), l.cantidad(), l.unidad(), l.valorUnitario());
        }
        y -= 16f;
    }

    private void encabezadoProductos() {
        boolean[] etiquetas = {true, true, true, true, true};
        fila(COLS, etiquetas, "CÓDIGO DEL PRODUCTO", "DESCRIPCIÓN DEL PRODUCTO", "CANTIDAD SOLICITADA",
                "UNIDAD DE MEDIDA", "VALOR UNITARIO");
    }

    private void detallePedido() {
        titulo("DETALLE DEL PEDIDO", NEGRO);
        float c = W / 4;
        fila(new float[]{c, c, c, c}, new boolean[]{true, false, true, false},
                "VALOR DE PEDIDO TOTAL SIN IGV:", d.valorTotal(), "CANTIDAD DE ÍTEMS:", d.cantidadItems());
        fila(new float[]{2 * c, 2 * c}, new boolean[]{true, false}, "MODALIDAD DE ENVÍO:", d.modalidad());
        y -= 16f;
    }

    private void especificaciones() {
        titulo("ESPECIFICACIONES ADICIONALES:", AZUL);
        y -= 4f;
        for (String parrafo : d.especificaciones()) {
            for (String l : envolver(parrafo, helvetica, T, W)) {
                asegurar(LINEA);
                escribir(l, helvetica, T, X0, y, NEGRO);
                y -= LINEA;
            }
        }
        y -= 4f;
        for (String l : envolver(NOTA_FINAL, negritaCursiva, T, W - 40f)) {
            asegurar(LINEA);
            centrado(l, negritaCursiva, T, X0, W, y, NEGRO);
            y -= LINEA;
        }
    }

    // ------------------------------------------------------------------ celdas

    private List<List<String>> celdas(float[] anchos, String... textos) {
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < anchos.length; i++) {
            List<String> c = envolver(guion(textos[i]), helvetica, T, anchos[i] - 6f);
            out.add(c.isEmpty() ? List.of("") : c);
        }
        return out;
    }

    private float alto(float[] anchos, String... textos) {
        int n = 1;
        for (List<String> c : celdas(anchos, textos)) {
            n = Math.max(n, c.size());
        }
        return n * LINEA + 6f;
    }

    /** Una fila de celdas con borde; las etiquetas en gris claro, el texto centrado. */
    private void fila(float[] anchos, boolean[] etiquetas, String... textos) {
        List<List<String>> celdas = celdas(anchos, textos);
        float alto = alto(anchos, textos);
        asegurar(alto);
        float abajo = y - alto;
        float x = X0;
        for (int i = 0; i < anchos.length; i++) {
            if (etiquetas[i]) {
                float xi = x;
                float ancho = anchos[i];
                io(() -> {
                    cs.setNonStrokingColor(new Color(242, 242, 242));
                    cs.addRect(xi, abajo, ancho, alto);
                    cs.fill();
                });
            }
            rect(x, abajo, anchos[i], alto);
            List<String> lineas = celdas.get(i);
            float yl = abajo + alto / 2 + (lineas.size() - 1) * LINEA / 2 - 2.5f;
            for (String l : lineas) {
                centrado(l, helvetica, T, x, anchos[i], yl, NEGRO);
                yl -= LINEA;
            }
            x += anchos[i];
        }
        y = abajo;
    }
}
