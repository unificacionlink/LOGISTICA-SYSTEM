-- DEC-L108: la OC de una compra por caja chica (formato F-LOG-09) se archiva en el repositorio.
alter table ${schema}.repositorio_documento drop constraint if exists repositorio_documento_doc_type_check;
alter table ${schema}.repositorio_documento add constraint repositorio_documento_doc_type_check
  check (doc_type in ('REQUERIMIENTO', 'ORDEN_COMPRA', 'NOTA_INVENTARIO', 'VERIFICACION_OC', 'ORDEN_CAJA_CHICA'));
