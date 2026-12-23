-- V72__costo_compra_referencia.sql
-- DEC-L130: precio unitario de la ultima compra (sin IGV, en soles) por proveedor y producto,
-- traido de la hoja de Logistica (columna "PRECIO UNITARIO ULTIMA COMPRA (SIN IGV)").
-- Mientras un producto no tenga una OC aprobada, su ultimo costo es el promedio de estos
-- precios; la primera OC aprobada lo reemplaza (MargenVentaService).

create table ${schema}.costo_compra_referencia (
  reference_cost_id    uuid primary key default gen_random_uuid(),
  product_id           uuid not null references ${schema}.producto(product_id),
  variant_id           uuid references ${schema}.producto_variante(variant_id),
  -- null si el RUC de la hoja no es un proveedor registrado.
  supplier_id          uuid references ${schema}.proveedor(supplier_id),
  supplier_ruc         varchar(20),
  supplier_description varchar(250),
  unit_cost            numeric(14,4) not null check (unit_cost > 0),
  source               varchar(30) not null default 'HOJA_LOGISTICA' check (source in ('HOJA_LOGISTICA')),
  source_row           integer,
  created_by           uuid references ${schema}.usuario(user_id),
  created_at           timestamptz not null default now()
);

comment on table ${schema}.costo_compra_referencia is
  'Precio de la ultima compra (sin IGV, PEN) por proveedor y producto, de la hoja de Logistica. '
  'Ultimo costo de un SKU sin OC aprobada = promedio de sus filas.';

create index idx_costo_compra_referencia_producto on ${schema}.costo_compra_referencia (product_id);
