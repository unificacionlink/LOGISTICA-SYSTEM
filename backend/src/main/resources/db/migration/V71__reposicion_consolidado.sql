-- V71__reposicion_consolidado.sql
-- DEC-L129: al pedir cotizacion de un consolidado, Logistica puede sumar unidades
-- para reponer el stock del almacen central (el sistema sugiere volver al maximo,
-- o al minimo si no hay maximo). total_qty sigue siendo lo que piden los
-- requerimientos; se cotiza total_qty + restock_qty y lo que sobra de la
-- recepcion queda libre en el almacen. Se fija una sola vez, al pasar de
-- ABIERTA a EN_COTIZACION.

alter table ${schema}.consolidacion
  add column restock_qty numeric(14,3) not null default 0
    constraint ck_consolidacion_restock check (restock_qty >= 0);
