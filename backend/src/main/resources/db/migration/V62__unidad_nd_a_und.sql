-- DEC-L114: la unidad "ND" (no definida, placeholder del seed V1) deja de usarse.
-- Los productos que la tenian pasan a UND (unidad), salvo los guantes, que van en PAR
-- como el resto de guantes del catalogo. Los documentos que la copiaron (REQ, necesidad,
-- consolidado, RFQ, OC) toman la unidad nueva de su producto; sin producto, UND.
-- La fila ND queda inactiva (V1 la referencia) y no se ofrece en ninguna parte.

update ${schema}.producto p
   set base_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'PAR')
 where p.base_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND')
   and upper(p.name) ~ '^(SOBRE )?GUANTE';

update ${schema}.producto p
   set base_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'UND')
 where p.base_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.requerimiento_item t set uom_id = coalesce(
         (select p.base_uom_id from ${schema}.producto p where p.product_id = t.product_id),
         (select uom_id from ${schema}.unidad_medida where code = 'UND'))
 where t.uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.necesidad_compra t set uom_id = coalesce(
         (select p.base_uom_id from ${schema}.producto p where p.product_id = t.product_id),
         (select uom_id from ${schema}.unidad_medida where code = 'UND'))
 where t.uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.consolidacion t set uom_id = coalesce(
         (select p.base_uom_id from ${schema}.producto p where p.product_id = t.product_id),
         (select uom_id from ${schema}.unidad_medida where code = 'UND'))
 where t.uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.rfq_item t set uom_id = coalesce(
         (select p.base_uom_id from ${schema}.producto p where p.product_id = t.product_id),
         (select uom_id from ${schema}.unidad_medida where code = 'UND'))
 where t.uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.orden_item t set uom_id = coalesce(
         (select p.base_uom_id from ${schema}.producto p where p.product_id = t.product_id),
         (select uom_id from ${schema}.unidad_medida where code = 'UND'))
 where t.uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.solicitud_maestro_producto
   set proposed_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'UND')
 where proposed_uom_id = (select uom_id from ${schema}.unidad_medida where code = 'ND');

update ${schema}.unidad_medida set active = false where code = 'ND';
