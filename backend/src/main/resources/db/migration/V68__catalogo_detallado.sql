-- DEC-L124: catalogo con mas detalle por producto (reunion de Logistica del 18/12/2026).
-- Marca, modelo, tipo de costo (gasto / activo menor / activo), criticidad, estado del codigo
-- (activo / inactivo / descontinuado) y modo de serie (sin serie / por unidad / rango de
-- talonario). El codigo del sistema anterior (A0xxx) queda en la variante para cruzar y buscar.
-- Stock maximo junto al minimo del almacen central.

alter table ${schema}.producto
  add column brand varchar(80),
  add column model varchar(120),
  add column cost_class varchar(20) not null default 'GASTO',
  add column is_critical boolean not null default false,
  add column catalog_status varchar(15) not null default 'ACTIVO',
  add column serial_mode varchar(10) not null default 'NINGUNA';

alter table ${schema}.producto
  add constraint producto_cost_class_chk check (cost_class in ('GASTO', 'ACTIVO_MENOR', 'ACTIVO')),
  add constraint producto_catalog_status_chk check (catalog_status in ('ACTIVO', 'INACTIVO', 'DESCONTINUADO')),
  add constraint producto_serial_mode_chk check (serial_mode in ('NINGUNA', 'UNIDAD', 'RANGO'));

-- Lo inactivado antes de este cambio queda como INACTIVO; lo ya marcado como activo fijo o con
-- serie (columnas del diseño original, sin uso hasta hoy) se respeta.
update ${schema}.producto set catalog_status = 'INACTIVO' where not active;
update ${schema}.producto set cost_class = 'ACTIVO' where is_asset;
update ${schema}.producto set serial_mode = 'UNIDAD' where serial_control;

alter table ${schema}.producto_variante add column legacy_code varchar(10);
create unique index producto_variante_legacy_code_uq
  on ${schema}.producto_variante (legacy_code) where legacy_code is not null;

-- Una fila puede tener solo minimo, solo maximo o ambos; sin ninguno se borra.
alter table ${schema}.stock_minimo add column max_qty numeric(14, 3);
alter table ${schema}.stock_minimo alter column min_qty drop not null;
alter table ${schema}.stock_minimo
  add constraint stock_minimo_max_chk check (max_qty is null or max_qty >= 0),
  add constraint stock_minimo_alguno_chk check (min_qty is not null or max_qty is not null),
  add constraint stock_minimo_rango_chk check (min_qty is null or max_qty is null or max_qty >= min_qty);
