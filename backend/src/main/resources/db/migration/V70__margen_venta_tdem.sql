-- V70__margen_venta_tdem.sql
-- DEC-L128: TDEM, la empresa central, vende a GOYDEL y METRIN con un margen de
-- ganancia por producto. El precio de venta a esas empresas se calcula desde el
-- ultimo costo de compra (sin IGV, en soles) y se recalcula al aprobarse una OC.

create table ${schema}.margen_producto (
  margin_id    uuid primary key default gen_random_uuid(),
  product_id   uuid not null references ${schema}.producto(product_id),
  margin_pct   numeric(6,2) not null check (margin_pct >= 0 and margin_pct <= 1000),
  -- COMPRA: venta = costo x (1 + %); VENTA: venta = costo / (1 - %).
  margin_base  varchar(6) not null check (margin_base in ('COMPRA', 'VENTA')),
  active       boolean not null default true,
  created_by   uuid not null references ${schema}.usuario(user_id),
  created_at   timestamptz not null default now(),
  constraint ck_margen_venta_menor_100 check (margin_base = 'COMPRA' or margin_pct < 100)
);

comment on table ${schema}.margen_producto is
  'Margen de ganancia de TDEM por SKU para vender a GOYDEL y METRIN. Una fila activa por SKU; las inactivas son historial.';

create unique index ux_margen_producto_vigente
  on ${schema}.margen_producto (product_id) where active;

-- De donde salio cada precio calculado con margen (null = registrado a mano).
alter table ${schema}.precio_venta_producto
  add column margin_id         uuid references ${schema}.margen_producto(margin_id),
  add column purchase_cost     numeric(14,4),
  add column purchase_order_id uuid references ${schema}.orden_abastecimiento(order_id);

comment on column ${schema}.precio_venta_producto.purchase_cost is
  'Costo de compra sin IGV (PEN) sobre el que se aplico el margen; null si el precio se registro a mano.';
