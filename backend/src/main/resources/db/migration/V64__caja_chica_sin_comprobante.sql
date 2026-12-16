-- DEC-L118: una compra de caja chica de hasta S/ 50 puede ir sin comprobante
-- (se sustenta con una foto). Su numero sale del codigo de la compra (SC-AAAAMMDD-XXXXXX).
alter table ${schema}.caja_chica_compra drop constraint caja_chica_compra_document_type_check;
alter table ${schema}.caja_chica_compra add constraint caja_chica_compra_document_type_check
  check (document_type in ('FACTURA','BOLETA','SIN_COMPROBANTE','TICKET','RECIBO','OTRO'));
