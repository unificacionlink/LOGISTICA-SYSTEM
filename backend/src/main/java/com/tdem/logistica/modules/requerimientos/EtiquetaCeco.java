package com.tdem.logistica.modules.requerimientos;

/**
 * Como se muestra un CECO, igual que en gestion de pagos (DEC-L115):
 * "(0104) TDEM LIMA TRANSPORTE" = codigo, empresa corta y nombre.
 */
public final class EtiquetaCeco {

    private EtiquetaCeco() {
    }

    public static String de(String codigo, String nombre, String empresaCode) {
        StringBuilder s = new StringBuilder();
        if (codigo != null && !codigo.isBlank()) {
            s.append('(').append(codigo).append(") ");
        }
        if (empresaCode != null && !empresaCode.isBlank()) {
            s.append(NumeracionRequerimiento.nombreCorto(empresaCode)).append(' ');
        }
        return s.append(nombre == null ? "" : nombre).toString().trim();
    }
}
