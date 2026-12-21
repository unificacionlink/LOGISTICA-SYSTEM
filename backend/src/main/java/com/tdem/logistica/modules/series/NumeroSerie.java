package com.tdem.logistica.modules.series;

import com.tdem.logistica.common.ApiException;

/**
 * Como se escriben las series (DEC-L125). Por unidad: el texto en mayusculas, sin espacios de
 * sobra. En rango (formateria): folios solo con digitos, que conservan los ceros a la izquierda
 * del primero ("0001-1000").
 */
final class NumeroSerie {

    static final int MAX_DIGITOS = 15;
    static final int MAX_TEXTO = 80;

    private NumeroSerie() {
    }

    /** Numero de una serie por unidad, normalizado; null si viene vacio. */
    static String unidad(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        String limpio = texto.trim().replaceAll("\\s+", " ").toUpperCase(java.util.Locale.ROOT);
        if (limpio.length() > MAX_TEXTO) {
            throw ApiException.badRequest("El número de serie " + limpio.substring(0, 20) + "… supera los "
                    + MAX_TEXTO + " caracteres.");
        }
        return limpio;
    }

    /** Folio de un talonario: solo digitos. */
    static long folio(String texto) {
        String limpio = texto == null ? "" : texto.trim();
        if (limpio.isEmpty() || limpio.length() > MAX_DIGITOS || !limpio.chars().allMatch(Character::isDigit)) {
            throw ApiException.badRequest("El folio \"" + recorte(limpio) + "\" debe tener solo dígitos (hasta "
                    + MAX_DIGITOS + ").");
        }
        return Long.parseLong(limpio);
    }

    static int ancho(String... textos) {
        int ancho = 1;
        for (String t : textos) {
            if (t != null) {
                ancho = Math.max(ancho, t.trim().length());
            }
        }
        return ancho;
    }

    static String formato(long folio, int ancho) {
        return String.format("%0" + ancho + "d", folio);
    }

    /** Lo que se muestra: el numero, o el rango "desde-hasta". */
    static String texto(String numero, String hasta) {
        return hasta == null ? numero : numero + "-" + hasta;
    }

    private static String recorte(String s) {
        return s.length() > 20 ? s.substring(0, 20) + "…" : s;
    }
}
