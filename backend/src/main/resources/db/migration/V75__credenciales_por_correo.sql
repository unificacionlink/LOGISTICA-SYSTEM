-- DEC-L136: ADMIN envia las credenciales por correo y ve quien ya ingreso.

-- Ultimo ingreso con correo y contrasena. null = no hay ingreso registrado.
alter table ${schema}.usuario add column last_login_at timestamptz;

comment on column ${schema}.usuario.last_login_at is
  'DEC-L136: ultimo ingreso a la plataforma; null = sin ingreso registrado.';

-- Los ingresos ya anotados en el registro de la plataforma (DEC-L060).
update ${schema}.usuario u
   set last_login_at = r.ultimo
  from (select user_id, max(created_at) ultimo
          from ${schema}.registro_actividad
         where path = '/api/auth/login' and status = 200 and user_id is not null
         group by user_id) r
 where r.user_id = u.user_id;

alter table ${schema}.correo_saliente drop constraint if exists correo_saliente_event_type_check;
alter table ${schema}.correo_saliente add constraint correo_saliente_event_type_check check (event_type in (
  'APROBACION_PENDIENTE', 'RECORDATORIO_APROBACION',
  'REQ_ENVIADO', 'REQ_APROBADO', 'REQ_OBSERVADO', 'REQ_RECHAZADO',
  'DESPACHO_ENVIADO', 'RECEPCION_REGISTRADA',
  'OC_POR_APROBAR', 'RECORDATORIO_OC',
  'CREDENCIALES'));

create index if not exists ix_correo_saliente_credenciales
  on ${schema}.correo_saliente (recipient_user_id, created_at desc) where event_type = 'CREDENCIALES';
