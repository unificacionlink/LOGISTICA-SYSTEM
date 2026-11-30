-- DEC-L107: la solicitud de alta de producto (SMP) queda vinculada al requerimiento
-- desde el que se pidio, con su cantidad; al aprobarse, el SKU nuevo entra a ese REQ.
alter table ${schema}.solicitud_maestro_producto
  add column request_id uuid references ${schema}.requerimiento (request_id) on delete set null,
  add column requested_qty numeric(14,3) check (requested_qty is null or requested_qty > 0),
  add column request_item_id uuid references ${schema}.requerimiento_item (request_item_id) on delete set null;

create index idx_solicitud_maestro_req on ${schema}.solicitud_maestro_producto (request_id) where request_id is not null;

-- Avisos de la campana: Logistica recibe las solicitudes de alta; el solicitante, la decision.
alter table ${schema}.notificacion drop constraint if exists notificacion_kind_check;
alter table ${schema}.notificacion add constraint notificacion_kind_check check (kind in (
  'REQ_APROBADO', 'REQ_OBSERVADO', 'REQ_RECHAZADO', 'REQ_PARCIAL', 'REQ_COMPLETO',
  'DESPACHO_ENVIADO', 'RECEPCION_REGISTRADA',
  'PRODUCTO_SOLICITADO', 'PRODUCTO_APROBADO', 'PRODUCTO_RECHAZADO'));
