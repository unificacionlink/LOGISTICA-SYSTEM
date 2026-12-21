package com.tdem.logistica.documentos;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Supplier;

/**
 * Vista previa de un formato antes de guardarlo (DEC-L127). Mientras corre, los PDF salen
 * sin firmas ({@link #enCurso()}) y al final llevan la marca de agua: la vista previa no vale
 * como documento (su código, además, no es el definitivo).
 */
public final class VistaPrevia {

    public static final String MARCA = "VISTA PREVIA – SIN VALOR";

    private static final ThreadLocal<Boolean> EN_CURSO = ThreadLocal.withInitial(() -> false);

    private VistaPrevia() {
    }

    /** True mientras se arma una vista previa en este hilo. */
    public static boolean enCurso() {
        return EN_CURSO.get();
    }

    /** Ejecuta {@code accion} marcada como vista previa. */
    static <T> T durante(Supplier<T> accion) {
        EN_CURSO.set(true);
        try {
            return accion.get();
        } finally {
            EN_CURSO.remove();
        }
    }

    /** La marca de agua en diagonal, en cada hoja. */
    static byte[] marcar(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont fuente = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDExtendedGraphicsState transparencia = new PDExtendedGraphicsState();
            transparencia.setNonStrokingAlphaConstant(0.16f);
            for (PDPage hoja : doc.getPages()) {
                PDRectangle caja = hoja.getMediaBox();
                float ancho = caja.getWidth();
                float alto = caja.getHeight();
                float tam = Math.min(ancho, alto) / 11f;
                float largo = fuente.getStringWidth(MARCA) / 1000f * tam;
                double angulo = Math.atan2(alto, ancho);
                try (PDPageContentStream cs = new PDPageContentStream(doc, hoja,
                        PDPageContentStream.AppendMode.APPEND, true, true)) {
                    cs.setGraphicsStateParameters(transparencia);
                    cs.setNonStrokingColor(new Color(190, 18, 60));
                    cs.beginText();
                    cs.setFont(fuente, tam);
                    Matrix m = Matrix.getRotateInstance(angulo, ancho / 2f, alto / 2f);
                    m.translate(-largo / 2f, -tam / 3f);
                    cs.setTextMatrix(m);
                    cs.showText(MARCA);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo marcar la vista previa.", e);
        }
    }
}
