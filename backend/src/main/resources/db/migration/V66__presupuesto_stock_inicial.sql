-- DEC-L120: stock inicial por partida del presupuesto. Lo que el proyecto ya
-- tiene del SKU al programar, para compararlo con lo requerido en el semestre.
-- Solo informativo: no descuenta cantidades, importe ni borradores de REQ.
-- La version aprobada lo congela junto con las cantidades.

alter table ${schema}.presupuesto_linea
  add column initial_stock numeric(14,3) not null default 0 check (initial_stock >= 0);

alter table ${schema}.presupuesto_version_linea
  add column initial_stock numeric(14,3) not null default 0 check (initial_stock >= 0);

comment on column ${schema}.presupuesto_linea.initial_stock is
  'Stock que el proyecto ya tiene del SKU al programar (informativo, DEC-L120).';
