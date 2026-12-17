package com.tdem.logistica.realtime;

import com.tdem.logistica.modules.notificaciones.dto.NotificacionDto;
import com.tdem.logistica.modules.aprobaciones.dto.AprobacionPendienteDto;
import com.tdem.logistica.modules.compras.dto.OrdenDto;
import com.tdem.logistica.modules.requerimientos.dto.RequerimientoDto;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

/**
 * Punto unico desde donde se publican eventos en tiempo real (WebSocket/STOMP)
 * — evita esparcir SimpMessagingTemplate por los *Service de negocio.
 * Dentro de una transaccion, cada evento sale recien despues del commit: el
 * cliente vuelve a pedir los datos al recibirlo y, si saliera antes, leeria el
 * estado anterior (o un cambio que termino en rollback).
 */
@Component
public class RealtimeNotifier {

    private final SimpMessagingTemplate messagingTemplate;

    public RealtimeNotifier(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * REQ sin aprobador asignado: avisa a todos los APROBADOR/GERENCIA/ADMIN
     * conectados (autorizado en el SUBSCRIBE, ver StompChannelInterceptor).
     */
    public void nuevaAprobacionPendiente(AprobacionPendienteDto dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSend("/topic/aprobaciones", dto));
    }

    /** REQ con aprobador asignado (DEC-L030): solo a ese usuario. */
    public void aprobacionAsignada(UUID aprobadorUserId, AprobacionPendienteDto dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(aprobadorUserId.toString(), "/queue/aprobaciones", dto));
    }

    /** Aviso de que un proveedor respondio por su enlace (DEC-L052). */
    public record CotizacionRecibida(UUID rfqId, String rfqCode, String proveedor) {
    }

    /** Solo a quien genero el enlace: es quien sigue esa solicitud. */
    public void cotizacionPorEnlace(UUID userId, CotizacionRecibida dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/cotizaciones", dto));
    }

    /** Avisa solo al dueno del requerimiento (cualquier pestana suya conectada). */
    /** DEC-L054: autorizada / observada / regularizada la compra con caja chica del proyecto. */
    public record AvisoCajaChica(UUID requestId, String requestCode, String evento, String detalle) {
    }

    public void cajaChica(UUID requesterUserId, AvisoCajaChica aviso) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(requesterUserId.toString(), "/queue/caja-chica", aviso));
    }

    /**
     * OC emitida, aprobada o rechazada (DEC-L061): a Gerencia, Logistica y Admin
     * conectados (autorizado en el SUBSCRIBE, ver StompChannelInterceptor).
     */
    public void ordenDeCompra(OrdenDto dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSend("/topic/ordenes-compra", dto));
    }

    public void decisionTomada(UUID requesterUserId, RequerimientoDto dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(requesterUserId.toString(), "/queue/mis-requerimientos", dto));
    }

    /**
     * DEC-L121: algo cambio en un modulo. Sin datos (cada cliente relee por REST con sus
     * permisos): hilo, entidad de la ruta, quien actuo y desde que pestana.
     */
    public record AvisoCambio(String hilo, UUID entidad, UUID actor, String pestana) {
    }

    /** A todos los conectados al hilo del modulo ({@code /topic/cambios/<hilo>}), ver CambiosEnVivoFilter. */
    public void cambio(String hilo, AvisoCambio aviso) {
        despuesDelCommit(() -> messagingTemplate.convertAndSend("/topic/cambios/" + hilo, aviso));
    }

    /** DEC-L076: aviso de la campana, solo al dueno del requerimiento. */
    public void notificacion(UUID userId, NotificacionDto dto) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/notificaciones", dto));
    }

    /** DEC-L090: el usuario ingreso en otro lugar; las demas sesiones abiertas se cierran solas. */
    public void sesionIniciada(UUID userId, UUID sesion) {
        despuesDelCommit(() -> messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/sesion", java.util.Map.of("sesion", sesion.toString())));
    }

    private static void despuesDelCommit(Runnable envio) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    envio.run();
                }
            });
        } else {
            envio.run();
        }
    }
}
