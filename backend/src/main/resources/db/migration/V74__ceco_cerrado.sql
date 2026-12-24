-- DEC-L134: CECO cerrado por ADMIN. A diferencia del inactivo (RR.HH. dejo de enviarlo),
-- la sincronizacion no lo reactiva aunque RR.HH. lo siga enviando; solo ADMIN lo reabre.
alter table ${schema}.ceco
  add column closed_at timestamptz,
  add column closed_by uuid references ${schema}.usuario(user_id);

-- Huancayo (proyecto terminado): RR.HH. no permite darlo de baja.
update ${schema}.ceco c
   set active = false, closed_at = now()
  from ${schema}.empresa e
 where e.company_id = c.company_id and e.code = 'TDEMSRL' and c.code = '1300';

insert into ${schema}.log_cambios (entidad, entidad_id, accion, despues)
select 'CECO', c.ceco_id, 'CERRAR', jsonb_build_object('activo', false, 'motivo', 'Proyecto terminado')
  from ${schema}.ceco c
 where c.closed_at is not null;

alter table ${schema}.ceco
  add constraint ceco_cerrado_inactivo check (closed_at is null or not active);

comment on column ${schema}.ceco.closed_at is
  'Cerrado por ADMIN (DEC-L134); null = no cerrado. La sincronizacion con RR.HH. no lo reactiva.';
