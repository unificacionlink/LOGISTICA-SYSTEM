-- DEC-L133: un presupuesto se emite y aprueba aunque un SKU no tenga precio de venta.
-- La partida queda sin precio (null) y toma el primero que se registre para su empresa.
alter table ${schema}.presupuesto_version_linea alter column sale_price drop not null;

comment on column ${schema}.presupuesto_version_linea.sale_price is
  'Precio de venta congelado al aprobar; null = pendiente: se completa una sola vez con el primer precio que se registre (DEC-L133).';
