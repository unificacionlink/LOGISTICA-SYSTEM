-- V63: editar una compra de caja chica (DEC-L115).
--
-- Quien la registro o Logistica/Admin corrige una compra REGISTRADA (datos del
-- comprobante, lineas y, si quiere, la factura). Cada edicion suma edit_count: el
-- repositorio archiva la OC de sustento otra vez como version EDITADA-<n>.

alter table ${schema}.caja_chica_compra
  add column edit_count integer not null default 0 check (edit_count >= 0),
  add column updated_at timestamptz,
  add column updated_by uuid references ${schema}.usuario(user_id);
