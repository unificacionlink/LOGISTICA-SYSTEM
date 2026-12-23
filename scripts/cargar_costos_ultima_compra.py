"""
cargar_costos_ultima_compra.py

Carga del "PRECIO UNITARIO ULTIMA COMPRA (SIN IGV)" de la hoja de Logistica
("DIRECTORIO Y CATALOGO DE PROVEEDORES - LOGISTICA", pestana "CATALOGO DE ITEMS") a la tabla
costo_compra_referencia (DEC-L130). No toca la BD: genera un SQL idempotente que reemplaza todo
lo cargado antes desde la hoja.

Una fila de la hoja = un proveedor x un item con su precio. Cruce de cada fila con el catalogo,
en este orden:
  1. CODIGO DE SKU (A0xxx) = producto_variante.legacy_code.
  2. CODIGO DE SKU -> variante de la hoja "Cruces" de REVISION_CATALOGO.xlsx (importacion del
     21/12, DEC-L124), para los codigos que no quedaron como codigo anterior.
  3. Equivalencia del proveedor: lo que el proveedor llama "ITEM COMERCIALIZADO" (misma clave
     que CotizacionOcrParser.clave, o el texto exacto).
Lo que no cruza (servicios, fletes, items sin codigo) no se carga.

Uso:
  python scripts/cargar_costos_ultima_compra.py --hoja <catalogo.xlsx> --usuario <user_id de Logistica>
         [--cruces docs/catalogo/2026-12-21/REVISION_CATALOGO.xlsx] --salida <archivo.sql>
"""

import argparse
import sys
from pathlib import Path

from openpyxl import load_workbook

sys.path.insert(0, str(Path(__file__).resolve().parent))
from importar_catalogo_detallado import clave_equivalencia, texto  # noqa: E402

PESTANA = 'CATÁLOGO DE ÍTEMS'
ENCABEZADO = 4
COL_RUC, COL_ITEM, COL_SKU = 0, 2, 11
TITULO_PRECIO = 'PRECIO UNITARIO ÚLTIMA COMPRA (SIN IGV)'


def sql_txt(v):
    return 'null' if v is None or v == '' else "'" + str(v).replace("'", "''") + "'"


def ruc_de(v):
    r = texto(v)
    return r[:-2] if r.endswith('.0') else r


def leer_cruces(ruta):
    """SKU de la hoja -> codigo de variante del sistema, de la revision de la importacion."""
    if not ruta:
        return {}
    ws = load_workbook(ruta, read_only=True)['Cruces']
    out = {}
    for fila in list(ws.iter_rows(values_only=True))[1:]:
        if fila[0] and fila[4]:
            out[texto(fila[0])] = texto(fila[4])
    return out


def leer_hoja(ruta, cruces):
    ws = load_workbook(ruta, data_only=True)[PESTANA]
    encabezados = [texto(c.value) for c in ws[ENCABEZADO]]
    if TITULO_PRECIO not in encabezados:
        sys.exit(f'No encuentro la columna "{TITULO_PRECIO}" en la fila {ENCABEZADO}.')
    col_precio = encabezados.index(TITULO_PRECIO)
    filas = []
    for n, r in enumerate(ws.iter_rows(min_row=ENCABEZADO + 1, values_only=True), start=ENCABEZADO + 1):
        precio = r[col_precio] if col_precio < len(r) else None
        if not isinstance(precio, (int, float)) or precio <= 0:
            continue
        codigo = texto(r[COL_SKU]) or None
        item = texto(r[COL_ITEM])[:250] or None
        filas.append((n, ruc_de(r[COL_RUC]) or None, codigo, cruces.get(codigo) if codigo else None,
                      item, clave_equivalencia(item) or None, round(float(precio), 4)))
    return filas


def generar_sql(filas, usuario):
    valores = ',\n'.join(
        f'({n}, {sql_txt(ruc)}, {sql_txt(cod)}, {sql_txt(var)}, {sql_txt(item)}, {sql_txt(clave)}, {precio})'
        for n, ruc, cod, var, item, clave, precio in filas)
    return f"""-- Generado por scripts/cargar_costos_ultima_compra.py (DEC-L130). Idempotente.
set search_path to logistica;
begin;

delete from costo_compra_referencia where source = 'HOJA_LOGISTICA';

with hoja(fila, ruc, codigo, variante, item, clave, precio) as (values
{valores}
),
cruce as (
  select h.*, s.supplier_id,
         coalesce(v1.variant_id, v2.variant_id, e.variant_id) as variant_id,
         coalesce(v1.product_id, v2.product_id, e.product_id) as product_id
  from hoja h
  left join proveedor s on s.ruc = h.ruc
  left join producto_variante v1 on v1.legacy_code = h.codigo
  left join producto_variante v2 on v1.variant_id is null and v2.internal_variant_code = h.variante
  left join lateral (
    select e.product_id, e.variant_id from proveedor_equivalencia e
    where v1.variant_id is null and v2.variant_id is null and e.supplier_id = s.supplier_id
      and (e.description_key = h.clave or upper(trim(e.supplier_description)) = upper(trim(h.item)))
    order by (e.description_key = h.clave) desc, e.last_used_at desc
    limit 1) e on true
)
insert into costo_compra_referencia (product_id, variant_id, supplier_id, supplier_ruc, supplier_description,
                                     unit_cost, source, source_row, created_by)
select product_id, variant_id, supplier_id, ruc, item, precio, 'HOJA_LOGISTICA', fila, '{usuario}'
from cruce where product_id is not null;

commit;
"""


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--hoja', required=True)
    ap.add_argument('--usuario', required=True)
    ap.add_argument('--cruces')
    ap.add_argument('--salida', required=True)
    a = ap.parse_args()
    filas = leer_hoja(a.hoja, leer_cruces(a.cruces))
    Path(a.salida).write_text(generar_sql(filas, a.usuario), encoding='utf-8')
    con_codigo = sum(1 for f in filas if f[2])
    print(f'{len(filas)} filas con precio ({con_codigo} con codigo de SKU) -> {a.salida}')


if __name__ == '__main__':
    main()
