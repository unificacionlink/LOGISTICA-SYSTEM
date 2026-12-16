-- DEC-L119: la OC que espera a PyC o a Gerencia (DEC-L118) les llega por correo, a la
-- campana y en el recordatorio de las 8:00, como el requerimiento por aprobar.
alter table ${schema}.notificacion drop constraint if exists notificacion_kind_check;
alter table ${schema}.notificacion add constraint notificacion_kind_check check (kind in (
  'REQ_APROBADO', 'REQ_OBSERVADO', 'REQ_RECHAZADO', 'REQ_PARCIAL', 'REQ_COMPLETO',
  'DESPACHO_ENVIADO', 'RECEPCION_REGISTRADA',
  'PRODUCTO_SOLICITADO', 'PRODUCTO_APROBADO', 'PRODUCTO_RECHAZADO',
  'OC_POR_APROBAR'));

alter table ${schema}.correo_saliente drop constraint if exists correo_saliente_event_type_check;
alter table ${schema}.correo_saliente add constraint correo_saliente_event_type_check check (event_type in (
  'APROBACION_PENDIENTE', 'RECORDATORIO_APROBACION',
  'REQ_ENVIADO', 'REQ_APROBADO', 'REQ_OBSERVADO', 'REQ_RECHAZADO',
  'DESPACHO_ENVIADO', 'RECEPCION_REGISTRADA',
  'OC_POR_APROBAR', 'RECORDATORIO_OC'));
