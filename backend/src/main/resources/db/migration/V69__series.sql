-- DEC-L125: trazabilidad por numero de serie (rige desde ahora: el stock anterior no lleva series).
-- Una fila por unidad fisica: en serial_mode UNIDAD un numero; en RANGO (formateria) un tramo
-- del-al del talonario, cuya cantidad es la de folios. Al despachar parte de un tramo, el tramo
-- se divide: cada parte es su propia fila (parent_serial_id apunta a la fila de la que salio).

alter table ${schema}.recepcion_item add column brand varchar(80);

create table ${schema}.serie (
  serial_id        uuid primary key,
  product_id       uuid not null references ${schema}.producto(product_id),
  variant_id       uuid references ${schema}.producto_variante(variant_id),
  serial_number    varchar(80) not null,
  serial_to        varchar(80),
  range_start      bigint,
  range_end        bigint,
  status           varchar(15) not null
    check (status in ('EN_ALMACEN', 'ENTREGADA', 'EN_CUARENTENA', 'BAJA')),
  current_ceco_id  uuid references ${schema}.ceco(ceco_id),
  receipt_item_id  uuid references ${schema}.recepcion_item(receipt_item_id),
  parent_serial_id uuid references ${schema}.serie(serial_id),
  brand            varchar(80),
  created_at       timestamptz not null default clock_timestamp(),
  created_by       uuid not null references ${schema}.usuario(user_id),
  constraint serie_rango_chk check (
    (serial_to is null and range_start is null and range_end is null)
    or (serial_to is not null and range_start is not null and range_end is not null and range_end >= range_start)),
  constraint serie_entregada_ceco_chk check (status <> 'ENTREGADA' or current_ceco_id is not null)
);

-- Un numero no se repite en el mismo producto (salvo lo dado de baja). Los rangos no se solapan:
-- lo comprueba SerieService con el producto bloqueado.
create unique index serie_producto_numero_uq
  on ${schema}.serie (product_id, serial_number) where status <> 'BAJA';
create index serie_disponible_idx on ${schema}.serie (product_id, variant_id) where status = 'EN_ALMACEN';
create index serie_numero_idx on ${schema}.serie (upper(serial_number));
create index serie_recepcion_idx on ${schema}.serie (receipt_item_id);

create table ${schema}.serie_movimiento (
  serial_movement_id uuid primary key,
  serial_id      uuid not null references ${schema}.serie(serial_id),
  movement_type  varchar(20) not null
    check (movement_type in ('ENTRADA', 'ENTREGA_DIRECTA', 'SALIDA', 'ANULACION', 'DEVOLUCION', 'BAJA', 'DIVISION')),
  reference_type varchar(30),
  reference_id   uuid,
  ceco_id        uuid references ${schema}.ceco(ceco_id),
  notes          varchar(500),
  created_at     timestamptz not null default clock_timestamp(),
  created_by     uuid not null references ${schema}.usuario(user_id)
);
create index serie_movimiento_serie_idx on ${schema}.serie_movimiento (serial_id, created_at);

-- Las series que salieron en cada linea de una Nota de Inventario.
create table ${schema}.salida_item_serie (
  issue_item_id uuid not null references ${schema}.salida_item(issue_item_id),
  serial_id     uuid not null references ${schema}.serie(serial_id),
  primary key (issue_item_id, serial_id)
);
create index salida_item_serie_serie_idx on ${schema}.salida_item_serie (serial_id);
