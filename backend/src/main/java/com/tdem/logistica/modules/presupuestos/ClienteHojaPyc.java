package com.tdem.logistica.modules.presupuestos;

import java.util.Map;

/** Destino de los presupuestos aprobados (DEC-L123). En produccion, el Apps Script de la hoja; en los tests, uno falso. */
public interface ClienteHojaPyc {

    boolean configurado();

    /** Manda el presupuesto; lanza {@link HojaNoActualizada} si la hoja no lo confirma. */
    void enviar(Map<String, Object> datos);

    class HojaNoActualizada extends RuntimeException {
        public HojaNoActualizada(String mensaje) {
            super(mensaje);
        }
    }
}
