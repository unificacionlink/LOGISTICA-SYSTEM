-- DEC-L105: numero correlativo del requerimiento por empresa (REQ-0730-TDEM) y
-- datos del formato F-LOG-02 v3 (telefono del solicitante, valor unitario).

-- Primer numero del ERP por empresa: continua la numeracion del sistema anterior.
-- Lo fija Logistica desde Requerimientos (corte); hasta entonces se numera desde 1.
alter table ${schema}.empresa
  add column request_number_start integer not null default 1 check (request_number_start > 0),
  add column request_number_cut_at timestamptz;

comment on column ${schema}.empresa.request_number_start is
  'Numero desde el que sigue la numeracion de requerimientos (ultimo del sistema anterior + 1). DEC-L105.';
comment on column ${schema}.empresa.request_number_cut_at is
  'Cuando Logistica hizo el corte con el sistema anterior; null = numeracion provisional desde 1.';

-- El numero se asigna al primer envio a aprobacion; un borrador no lo tiene.
alter table ${schema}.requerimiento
  add column request_number integer check (request_number is null or request_number > 0);

create unique index ux_requerimiento_numero
  on ${schema}.requerimiento (company_id, request_number) where request_number is not null;

-- Telefono del usuario (lo pide el F-LOG-02); lo edita ADMIN.
alter table ${schema}.usuario add column phone varchar(40);

-- Renumera lo ya enviado, por empresa y en orden de envio.
with numerados as (
  select r.request_id,
         e.request_number_start - 1
           + row_number() over (partition by r.company_id
                                order by coalesce(r.submitted_at, r.created_at), r.created_at, r.request_id) as numero,
         regexp_replace(e.code, '(SRL|SAC|SA)$', '') as corto
    from ${schema}.requerimiento r
    join ${schema}.empresa e on e.company_id = r.company_id
   where r.status <> 'BORRADOR' or r.submitted_at is not null
)
update ${schema}.requerimiento r
   set request_number = n.numero,
       request_code = 'REQ-' || lpad(n.numero::text, greatest(4, length(n.numero::text)), '0') || '-' || n.corto
  from numerados n
 where n.request_id = r.request_id;

-- Los borradores llevan un codigo provisional hasta que se envian.
update ${schema}.requerimiento r
   set request_code = 'BOR-' || regexp_replace(e.code, '(SRL|SAC|SA)$', '') || '-'
                      || upper(substr(replace(r.request_id::text, '-', ''), 1, 6))
  from ${schema}.empresa e
 where e.company_id = r.company_id and r.request_number is null;

-- Valor unitario (precio de venta interno sin IGV) congelado para lo ya enviado.
update ${schema}.requerimiento_item i
   set unit_value_snapshot = p.sale_price
  from ${schema}.requerimiento r
  join ${schema}.precio_venta_producto p on p.company_id = r.company_id and p.active
 where r.request_id = i.request_id and p.product_id = i.product_id
   and r.request_number is not null and i.unit_value_snapshot is null;

-- El repositorio vuelve a archivar los REQ con su codigo y formato nuevos.
delete from ${schema}.repositorio_documento where doc_type = 'REQUERIMIENTO';
