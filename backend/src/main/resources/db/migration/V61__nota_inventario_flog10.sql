-- DEC-L110: el PDF de la Nota de Inventario pasa al formato F-LOG-10 v1. Se vacia su
-- registro en el repositorio para que el archivador vuelva a guardar cada NI con el
-- formato nuevo (la clave es la misma: el archivo se reemplaza).
delete from ${schema}.repositorio_documento where doc_type = 'NOTA_INVENTARIO';
