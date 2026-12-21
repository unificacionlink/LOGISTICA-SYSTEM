"""
importar_catalogo_detallado.py

Importacion unica del "DIRECTORIO Y CATALOGO DE PROVEEDORES - LOGISTICA" (hoja de Google de
Logistica, reunion del 18/12/2026) al catalogo del sistema (DEC-L124). Desde esta carga el
sistema es la fuente; la hoja queda como historico.

Lee la pestana "CATALOGO DE ITEMS" (xlsx exportado de la hoja: una fila por proveedor x item,
con el codigo del sistema anterior A0xxx en "CODIGO DE SKU") y una foto de la BD, y genera:

  REVISION_CATALOGO.xlsx         cruces, productos nuevos, repetidos, marcas descartadas, conflictos
  PROPUESTA_PRODUCTOS_NUEVOS.xlsx los productos que se crean (y los parecidos a uno existente)
  actualizar_catalogo.sql        idempotente: productos y tallas nuevas, detalle del producto, estado de
                                 cada talla, codigo anterior, minimo/maximo, proveedores habilitados y
                                 equivalencias proveedor -> SKU

Cruce de cada SKU de la hoja (A0xxx):
  1. legacySku de la base V38.7 -> sku (variante, p. ej. EP01027L) -> producto + talla.
  2. Descripcion sin talla == nombre de un producto del catalogo (+ la talla como variante).
  3. Mismas palabras que un producto del catalogo, contando la marca y el modelo de la fila
     (el sistema suele llevar la marca en el nombre: "LAPTOP ... LENOVO").
Lo que no cruza se crea (Logistica, 21/12/2026): un producto por descripcion sin talla; si la misma
descripcion viene con logos o modelos distintos (CAMISA DENIM ... LOGO TDEM / LOGO METRIN, KIT DE
RODILLOS para impresoras distintas) son productos distintos y el logo/modelo va en el nombre, como en
el catalogo. Las tallas son variantes. Solo es repetido lo identico (misma descripcion, logo y talla):
queda en una variante y el codigo anterior es el del primero. Familia: la del producto mas parecido
entre las que usa esa FAMILIA de la hoja.

Reglas (decididas con el usuario):
  - SERIE?=TRUE -> UNIDAD; en FORMATERIA -> RANGO (numeracion del talonario).
  - TIPO DE PASIVO -> cost_class; CRITICO? -> is_critical; MONITOREO -> catalog_status.
  - Marca/modelo que son empresa, cliente, logo o proyecto (GOYDEL, ENOSA, LOGO ..., ATC ...)
    no se cargan: el logo ya es parte del nombre del producto. Quedan en la revision.
  - Estado tal cual la hoja (Logistica, 21/12/2026): cada talla (variante) queda activa o no segun su fila;
    el producto queda activo si alguna talla lo esta. Critico y tipo, que son del producto, toman lo que
    dice la mayoria de sus filas (empate: critico / el tipo mas alto). Marca y modelo solo si son una
    sola (varias marcas = sin marca: la pone cada proveedor o se anota al recibir). Todo en "Conflictos".
  - Minimo y maximo: donde la hoja los trae (> 0) mandan los de la hoja, que es la definicion mas
    reciente de Logistica (reemplazan el minimo de la carga inicial, DEC-L085); el resto conserva el suyo.
    El minimo anterior queda en la revision.
  - Proveedores por item: RUC de la hoja -> proveedor del sistema; se habilita para el producto
    y se recuerda el "ITEM COMERCIALIZADO" como equivalencia (misma clave que
    CotizacionOcrParser.clave; si la clave ya existe para ese proveedor, no se toca).

Foto de la BD (--bd), generada con:
  select json_build_object(
   'productos', (select json_agg(json_build_object('sku', p.sku_base, 'nombre', p.name, 'activo', p.active,
      'familia', f.name, 'tipo', t.code)) from producto p join familia_producto f on f.family_id = p.family_id
      join tipo_producto t on t.product_type_id = f.product_type_id),
   'variantes', (select json_agg(json_build_object('sku', p.sku_base, 'codigo', v.internal_variant_code,
      'valor', v.attribute_value, 'activa', v.active)) from producto_variante v join producto p using (product_id)),
   'proveedores', (select json_agg(ruc) from proveedor),
   'minimos', (select json_agg(json_build_object('codigo', v.internal_variant_code, 'min', sm.min_qty))
      from stock_minimo sm join producto_variante v using (variant_id)),
   'equivalencias', (select json_agg(json_build_object('d', supplier_description, 'k', description_key))
      from proveedor_equivalencia)) as bd;

Uso:
  python scripts/importar_catalogo_detallado.py --hoja <catalogo.xlsx> --bd <bd.json>
         --usuario <user_id de Logistica> --salida <carpeta>
"""

import argparse
import collections
import json
import re
import sys
import unicodedata
from pathlib import Path

from openpyxl import Workbook, load_workbook
from openpyxl.styles import Font, PatternFill
from openpyxl.utils import get_column_letter

sys.path.insert(0, str(Path(__file__).resolve().parent))
from carga_inicial_stock import BASE_V387, STOP, codigo_talla, lista, norm, nombre_producto, sql_txt, talla  # noqa: E402

# Columnas de la pestana CATALOGO DE ITEMS (fila 4 = encabezados; 1-3 son grupos).
COL = {
    'ruc': 0, 'razon': 1, 'item': 2, 'sku': 11, 'desc': 12, 'marca': 13, 'modelo': 14, 'serie': 15,
    'um': 16, 'familia': 17, 'pasivo': 18, 'critico': 19, 'min': 24, 'max': 25, 'monitoreo': 28,
}
PASIVO = {'GASTO': 'GASTO', 'ACTIVO MENOR': 'ACTIVO_MENOR', 'ACTIVO': 'ACTIVO'}
MONITOREO = {'ACTIVO': 'ACTIVO', 'INACTIVO': 'INACTIVO', 'DESCONTINUADO': 'DESCONTINUADO'}
# Marca o modelo que en realidad es empresa, cliente, logo o proyecto.
NO_ES_MARCA = re.compile(
    r'^(GOYDEL|TDEM|METRIN|ENOSA|ELECTROCENTRO|ENEL|C\.?\s?C\.?\s?NORTE|LOGO\b|ATC\b|SULLANA|PIURA|AYACUCHO|'
    r'HUANCAVELICA|PUNO|\d{4}$|V\d+\b)|(\bATC\b|\bLOGO\b)')
# RUC mal escrito en la hoja -> el del proveedor ya registrado (revisado con Logistica el 21/12/2026).
CORRECCION_RUC = {'206000208781': '20600208781'}  # GRUPO COMPU & VISION S.A.C (un 0 de mas)
# Familia de productos nuevos que la regla automatica ubica mal (revisado a mano el 21/12/2026).
FAMILIA_MANUAL = {
    'GUANTE BADANA': 'EP03', 'KIT DESARMADORES': 'HE03', 'DISCO SOLIDO': 'AC03', 'MEMORIA (SATA)': 'AC03',
    'MAMELUCO DESCARTABLE': 'EP02', 'HIDROLAVADORA': 'EQ01', 'BALANZA': 'HE03', 'DISPENSADOR DE CINTA': 'HE03',
    'FOCO LED CON SENSOR': 'MA04', 'JUEGO DE MINI ALICATES': 'HE03',
}
MEDIDA = re.compile(r'^\d+([.,]\d+)?\s*(X|CM|MM|M\b)')
VACIO = {'', '-', '--', '.', 'N/A', 'NA', 'S/M', 'SIN MARCA', 'GENERICO', 'GENERICA'}
NUMERO_SUELTO = re.compile(r'(?<![A-Z0-9])\d+(?:[.,]\d+)*(?![A-Z0-9])')


def clave_equivalencia(descripcion):
    """Igual que CotizacionOcrParser.clave: mayusculas, sin tildes ni numeros sueltos."""
    if not descripcion:
        return ''
    t = unicodedata.normalize('NFD', descripcion)
    t = ''.join(c for c in t if unicodedata.category(c) != 'Mn').upper()
    t = NUMERO_SUELTO.sub(' ', t)
    t = re.sub(r'[^A-Z0-9]+', ' ', t).strip()
    t = re.sub(r'\s+', ' ', t)
    return t[:250]


def clave_nombre(s):
    return ' '.join(norm(nombre_producto(s)).split())


def texto(v):
    return re.sub(r'\s+', ' ', str(v)).strip() if v is not None else ''


def numero(v):
    try:
        n = float(str(v).replace(',', '.'))
        return int(n) if n > 0 else None
    except (TypeError, ValueError):
        return None


def marca_valida(v):
    t = texto(v).upper()
    if t in VACIO:
        return None, None
    if NO_ES_MARCA.search(t) or MEDIDA.search(t):
        return None, t
    return t[:80], None


ORDEN_COSTO = ('GASTO', 'ACTIVO_MENOR', 'ACTIVO')
ORDEN_SERIE = ('NINGUNA', 'UNIDAD', 'RANGO')


def unir(campo, valores):
    """Un valor por producto desde sus filas de la hoja (valores: Counter)."""
    v = set(valores)
    if campo in ('brand', 'model'):
        distintos = v - {None}
        return distintos.pop() if len(distintos) == 1 else None
    if campo == 'catalog_status':
        return 'ACTIVO' if 'ACTIVO' in v else valores.most_common(1)[0][0]
    if campo == 'serial_mode':
        return max(v, key=ORDEN_SERIE.index)
    orden = (False, True) if campo == 'is_critical' else ORDEN_COSTO
    tope = max(valores.values())
    return max((x for x in v if valores[x] == tope), key=orden.index)


def palabras(s):
    return set(lista(s or ''))


def ref_producto(ref):
    """SQL del product_id: ('E', sku_base) existente o ('N', codigo anterior) creado por este script."""
    if ref[0] == 'E':
        return f'(select product_id from producto where sku_base = {sql_txt(ref[1])})'
    return f'(select product_id from producto_variante where legacy_code = {sql_txt(ref[1])})'


def ref_variante(ref):
    if ref[0] == 'E':
        return f'(select variant_id from producto_variante where internal_variant_code = {sql_txt(ref[1])})'
    return f'(select variant_id from producto_variante where legacy_code = {sql_txt(ref[1])})'


def leer_hoja(path):
    wb = load_workbook(path, read_only=True, data_only=True)
    hoja = next(ws for ws in wb.worksheets if ws.title.upper().startswith('CAT'))
    filas = []
    for i, r in enumerate(hoja.iter_rows(values_only=True)):
        if i < 4 or not any(r):
            continue
        r = list(r) + [None] * (31 - len(r))
        filas.append({k: r[c] for k, c in COL.items()})
    return filas


def libro(path, hojas):
    wb = Workbook()
    wb.remove(wb.active)
    for nombre, encabezado, filas in hojas:
        ws = wb.create_sheet(nombre[:31])
        ws.append(encabezado)
        for c in ws[1]:
            c.font = Font(bold=True, color='FFFFFF')
            c.fill = PatternFill('solid', fgColor='1E3A8A')
        for f in filas:
            ws.append(list(f))
        for i, _ in enumerate(encabezado, 1):
            ws.column_dimensions[get_column_letter(i)].width = 22 if i > 2 else 14
        ws.freeze_panes = 'A2'
    wb.save(path)




def es_serie(f):
    if str(f['serie']).upper() not in ('TRUE', '1', 'VERDADERO', 'SI'):
        return 'NINGUNA'
    return 'RANGO' if texto(f['familia']).upper() == 'FORMATERIA' else 'UNIDAD'


def leer_bd(path):
    bd = json.load(open(path, encoding='utf8'))
    malas = [e for e in (bd['equivalencias'] or []) if clave_equivalencia(e['d']) != e['k']]
    if malas:  # la clave tiene que ser la misma que guarda el sistema
        sys.exit(f'La clave de equivalencia no coincide con el sistema en {len(malas)} casos: {malas[:3]}')
    return bd


class Catalogo:
    """Foto del catalogo del sistema y como ubicar en el una fila de la hoja."""

    def __init__(self, bd):
        self.productos = {p['sku']: p for p in bd['productos']}
        self.variantes = collections.defaultdict(list)
        self.codigos = {}
        for v in bd['variantes']:
            self.variantes[v['sku']].append(v)
            self.codigos[v['codigo']] = v
        self.por_nombre = collections.defaultdict(list)
        self.palabras = {}
        self.nombres = {p['sku']: ' '.join(norm(p['nombre']).split()) for p in bd['productos']}
        self.por_primera = collections.defaultdict(collections.Counter)
        for p in bd['productos']:
            primera = (norm(p['nombre']).split() or [''])[0]
            self.por_primera[primera][p['sku'][:4]] += 1
        for p in bd['productos']:
            self.por_nombre[clave_nombre(p['nombre'])].append(p['sku'])
            self.palabras[p['sku']] = palabras(p['nombre'])
        self.legacy = {}
        for p in json.load(open(BASE_V387, encoding='utf8'))['data']['products']:
            if p.get('legacySku'):
                self.legacy[p['legacySku'].strip().upper()] = (
                    p['skuBase'], p['skuBase'] + '-' + (p.get('attributeCode') or '00'))

    def con_tallas(self, base):
        return any(v['valor'] for v in self.variantes.get(base, []))

    def ubicar(self, sku, f):
        """(sku_base, codigo V38.7, como) del producto existente, o None."""
        desc = texto(f['desc'])
        if sku in self.legacy and self.legacy[sku][0] in self.productos:
            return self.legacy[sku][0], self.legacy[sku][1], 'codigo anterior'
        candidatos = self.por_nombre.get(clave_nombre(desc), [])
        if len(candidatos) == 1:
            return candidatos[0], None, 'nombre'
        hoja, extra = palabras(desc), palabras(texto(f['marca']) + ' ' + texto(f['modelo']))
        t = talla(desc)
        iguales = [b for b, pal in self.palabras.items() if hoja and hoja <= pal <= hoja | extra
                   and (self.con_tallas(b) or not t or talla(self.productos[b]['nombre']) in (None, t))]
        if iguales:  # el mas especifico: el que tambien coincide en logo o modelo
            tope = max(len(self.palabras[x]) for x in iguales)
            iguales = [x for x in iguales if len(self.palabras[x]) == tope]
        if len(iguales) == 1:
            return iguales[0], None, 'mismas palabras'
        recortados = [b for b, n in self.nombres.items() if recortado(n, desc)]
        if len(recortados) == 1:
            return recortados[0], None, 'nombre recortado'
        return None

    def variante(self, base, codigo, valor):
        if codigo in self.codigos and self.codigos[codigo]['sku'] == base:
            return codigo
        vs = self.variantes.get(base, [])
        if valor:
            c = f'{base}-{codigo_talla(valor)}'
            if c in self.codigos:
                return c
            return next((v['codigo'] for v in vs if (v['valor'] or '').upper() == valor.upper()), None)
        activas = [v for v in vs if v['activa']]
        return activas[0]['codigo'] if len(activas) == 1 else None

    def parecido(self, nombre):
        pal = palabras(nombre)
        mejor = max(self.palabras, key=lambda b: len(pal & self.palabras[b]) / max(1, len(pal | self.palabras[b])))
        j = len(pal & self.palabras[mejor]) / max(1, len(pal | self.palabras[mejor]))
        return mejor, j


def recortado(nombre_sistema, desc):
    """El nombre del sistema es la descripcion de la hoja cortada en una palabra despues de un numero o
    conector ("TECLE CON RATCHET DE 3/4" = "... DE 3/4 TONELADA"): la carga anterior perdio esa palabra."""
    hoja = ' '.join(norm(desc).split())
    if not hoja.startswith(nombre_sistema + ' '):
        return False
    resto = hoja[len(nombre_sistema):].split()
    ultima = nombre_sistema.split()[-1]
    return len(resto) == 1 and (bool(re.search(r'\d', ultima)) or ultima in STOP)


def nombre_nuevo(f, distinguir):
    nombre = nombre_producto(texto(f['desc']))
    if distinguir:  # el logo o el modelo distingue productos con la misma descripcion
        ya = set(nombre.split())
        extra = [w for w in f'{texto(f["marca"])} {texto(f["modelo"])}'.upper().split() if w not in ya]
        nombre = f'{nombre} {" ".join(extra)}'
    return re.sub(r'\s+', ' ', nombre).strip(' -')[:250]


def familia_para(cat, nombre, familia_hoja, prefijos):
    """Prefijo (tipo + familia) del producto mas parecido entre los que usa esa FAMILIA de la hoja."""
    manual = next((v for k, v in FAMILIA_MANUAL.items() if nombre.upper().startswith(k)), None)
    if manual:
        return manual
    usados = prefijos.get(familia_hoja) or collections.Counter()
    # Mismo tipo de articulo (GUANTE, TINTA, LAPTOP...): su familia, si es una que usa esa FAMILIA de la hoja
    # o si el catalogo la usa al menos 3 veces (KIT, JUEGO... son genericos y no alcanzan).
    primera = cat.por_primera.get((norm(nombre).split() or [''])[0]) or collections.Counter()
    en_ambas = [x for x, _ in primera.most_common() if x in usados]
    if en_ambas:
        return en_ambas[0]
    if primera and primera.most_common(1)[0][1] >= 3:
        return primera.most_common(1)[0][0]
    pal = palabras(nombre)
    candidatos = [b for b in cat.palabras if b[:4] in usados] or list(cat.palabras)
    mejor = max(candidatos, key=lambda b: len(pal & cat.palabras[b]) / max(1, len(pal | cat.palabras[b])))
    if usados and len(pal & cat.palabras[mejor]) / max(1, len(pal | cat.palabras[mejor])) < 0.2:
        return usados.most_common(1)[0][0]
    return mejor[:4]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--hoja', required=True)
    ap.add_argument('--bd', required=True)
    ap.add_argument('--usuario', required=True, help='user_id de Logistica que registra la carga')
    ap.add_argument('--salida', required=True)
    ap.add_argument('--esquema', default='logistica')
    a = ap.parse_args()
    salida = Path(a.salida)
    salida.mkdir(parents=True, exist_ok=True)

    bd = leer_bd(a.bd)
    cat = Catalogo(bd)
    rucs = set(bd['proveedores'] or [])
    minimos = {m['codigo']: m['min'] for m in (bd['minimos'] or [])}

    por_sku = collections.OrderedDict()
    for f in leer_hoja(a.hoja):
        sku = texto(f['sku']).upper()
        if sku:
            por_sku.setdefault(sku, []).append(f)

    # ---- 1) cruce con el catalogo: sku hoja -> (ref producto, ref variante)
    ubicado, cruces, tallas_nuevas, pendientes = {}, [], [], []
    prefijos = collections.defaultdict(collections.Counter)
    for sku, fs in por_sku.items():
        f, desc = fs[0], texto(fs[0]['desc'])
        u = cat.ubicar(sku, f)
        if not u:
            pendientes.append(sku)
            continue
        base, codigo_v387, como = u
        valor = talla(desc)
        codigo = cat.variante(base, codigo_v387, valor)
        if not codigo and valor and cat.con_tallas(base):
            # Talla que el producto aun no tiene: se crea como en MaestroService.agregarVariante.
            codigo = f'{base}-{codigo_talla(valor)}'
            tallas_nuevas.append((base, valor, codigo_talla(valor), codigo, sku))
            cat.codigos[codigo] = {'sku': base, 'codigo': codigo, 'valor': valor, 'activa': True}
            cat.variantes[base].append(cat.codigos[codigo])
        ubicado[sku] = (('E', base), ('E', codigo) if codigo else None)
        prefijos[texto(f['familia']).upper()][base[:4]] += 1
        cruces.append((sku, desc, base, cat.productos[base]['nombre'], codigo or '(sin variante)', como))

    # ---- 2) lo que no cruza se crea; logo/modelo distinto = producto distinto, identico = repetido
    por_desc = collections.defaultdict(list)
    for sku in pendientes:
        f = por_sku[sku][0]
        por_desc[(clave_nombre(texto(f['desc'])), talla(texto(f['desc'])) is not None)].append(sku)
    nuevos, repetidos, creados = [], [], collections.OrderedDict()
    for (_, _), skus in por_desc.items():
        estilos = {(texto(por_sku[s][0]['marca']).upper(), texto(por_sku[s][0]['modelo']).upper()) for s in skus}
        for sku in skus:
            f = por_sku[sku][0]
            nombre = nombre_nuevo(f, len(estilos) > 1)
            fam_hoja = texto(f['familia']).upper()
            pref = familia_para(cat, nombre, fam_hoja, prefijos)
            prod = creados.setdefault((pref, nombre.upper()), {'nombre': nombre.upper(), 'pref': pref, 'variantes': {},
                                                                'um': texto(f['um']).upper(), 'ancla': sku})
            valor = talla(texto(f['desc']))
            cod = codigo_talla(valor) if valor else '00'
            if cod in prod['variantes']:
                repetidos.append((sku, texto(f['desc']), prod['variantes'][cod]['legacy'], prod['nombre']))
                ubicado[sku] = (('N', prod['ancla']), ('N', prod['variantes'][cod]['legacy']))
                continue
            prod['variantes'][cod] = {'valor': valor, 'legacy': sku}
            ubicado[sku] = (('N', prod['ancla']), ('N', sku))
    for prod in creados.values():
        unidad = prod['um'] if prod['um'] in ('UND', 'PAR') else 'UND'
        prod['unidad'] = unidad
        mejor, j = cat.parecido(prod['nombre'])
        prod['parecido'] = f'{mejor} {cat.productos[mejor]["nombre"]} ({j:.0%})' if j >= 0.6 else ''
        for cod, v in prod['variantes'].items():
            nuevos.append((v['legacy'], prod['nombre'], prod['pref'][:2], prod['pref'][2:], unidad,
                           v['valor'] or '', '' if prod['um'] == unidad else f'{prod["um"]} -> UND', prod['parecido']))

    # ---- 3) detalle, estado por talla, codigo anterior, minimo/maximo, proveedores
    descartes, conflictos, prov_sin_ruc, max_min = [], [], [], []
    detalle = collections.defaultdict(list)
    estado_variante = collections.defaultdict(list)
    legados, prov_prod, equivalencias = {}, set(), {}
    for sku, fs in por_sku.items():
        f = fs[0]
        pref, vref = ubicado[sku]
        marca, marca_desc = marca_valida(f['marca'])
        modelo, modelo_desc = marca_valida(f['modelo'])
        if marca_desc or modelo_desc:
            descartes.append((sku, pref[1], texto(f['desc']), marca_desc or '', modelo_desc or ''))
        estado = MONITOREO.get(texto(f['monitoreo']).upper(), 'ACTIVO')
        detalle[pref].append({
            'brand': marca, 'model': (modelo or '')[:120] or None,
            'cost_class': PASIVO.get(texto(f['pasivo']).upper(), 'GASTO'),
            'is_critical': texto(f['critico']).upper() == 'CRITICO',
            'catalog_status': estado, 'serial_mode': es_serie(f),
        })
        if vref:
            estado_variante[vref].append(estado == 'ACTIVO')
            if vref[0] == 'E':
                legados.setdefault(vref[1], sku)
            mx, mn = numero(f['max']), numero(f['min'])
            if mx or mn:
                max_min.append((vref, mn, mx, minimos.get(vref[1]) if vref[0] == 'E' else None))
        for g in fs:
            ruc = CORRECCION_RUC.get(texto(g['ruc']), texto(g['ruc']))
            if ruc not in rucs:
                prov_sin_ruc.append((ruc, texto(g['razon']), sku, texto(g['item'])))
                continue
            prov_prod.add((pref, ruc))
            k = clave_equivalencia(texto(g['item']))
            if len(k) >= 3:
                equivalencias.setdefault((ruc, k), (pref, vref, texto(g['item'])[:250]))

    final = {}
    for pref, ds in detalle.items():
        elegido = {}
        for campo in ('brand', 'model', 'cost_class', 'is_critical', 'catalog_status', 'serial_mode'):
            valores = collections.Counter(d[campo] for d in ds)
            elegido[campo] = unir(campo, valores)
            if len(valores) > 1:
                conflictos.append((pref[1], campo, ', '.join(f'{v} ({n})' for v, n in valores.items()),
                                   str(elegido[campo])))
        final[pref] = elegido

    sql = generar_sql(a, creados, tallas_nuevas, final, estado_variante, legados, max_min, prov_prod, equivalencias)
    (salida / 'actualizar_catalogo.sql').write_text('\n'.join(sql), encoding='utf-8')

    resumen = [
        ('SKU de la hoja', len(por_sku)),
        ('Cruzados por codigo anterior', sum(1 for c in cruces if c[5] == 'codigo anterior')),
        ('Cruzados por nombre', sum(1 for c in cruces if c[5] == 'nombre')),
        ('Cruzados por mismas palabras (marca en el nombre)', sum(1 for c in cruces if c[5] == 'mismas palabras')),
        ('Cruzados por nombre recortado en el sistema', sum(1 for c in cruces if c[5] == 'nombre recortado')),
        ('Productos nuevos', len(creados)),
        ('Variantes nuevas de productos nuevos', len(nuevos)),
        ('Productos nuevos parecidos a uno existente', sum(1 for p in creados.values() if p['parecido'])),
        ('SKU repetidos (identicos a otro de la hoja)', len(repetidos)),
        ('Tallas nuevas en productos existentes', len(tallas_nuevas)),
        ('Productos con detalle', len(final)),
        ('Con N° de serie por unidad', sum(1 for d in final.values() if d['serial_mode'] == 'UNIDAD')),
        ('Con rango de talonario', sum(1 for d in final.values() if d['serial_mode'] == 'RANGO')),
        ('Productos fuera del catalogo (inactivo/descontinuado)',
         sum(1 for d in final.values() if d['catalog_status'] != 'ACTIVO')),
        ('Tallas inactivas', sum(1 for v in estado_variante.values() if not any(v))),
        ('Variantes con minimo/maximo', len(max_min)),
        ('Proveedor habilitado por producto', len(prov_prod)),
        ('Equivalencias proveedor -> SKU', len(equivalencias)),
        ('Filas con RUC que no esta en el sistema', len(prov_sin_ruc)),
        ('Marcas/modelos descartados', len(descartes)),
        ('Conflictos entre filas de un producto', len(conflictos)),
    ]
    encab_nuevos = ['SKU hoja', 'Nombre del producto nuevo', 'Tipo', 'Familia', 'Unidad', 'Talla', 'Unidad de la hoja',
                    'Parecido a']
    libro(salida / 'REVISION_CATALOGO.xlsx', [
        ('Resumen', ['Concepto', 'Cantidad'], resumen),
        ('Cruces', ['SKU hoja', 'Descripcion hoja', 'SKU sistema', 'Nombre sistema', 'Variante', 'Cruce'], cruces),
        ('Productos nuevos', encab_nuevos, nuevos),
        ('Repetidos', ['SKU hoja', 'Descripcion', 'Igual a (SKU hoja)', 'Producto'], repetidos),
        ('Marca descartada', ['SKU hoja', 'Producto', 'Descripcion', 'Marca (no cargada)', 'Modelo (no cargado)'],
         descartes),
        ('Conflictos', ['Producto', 'Campo', 'Valores en la hoja', 'Se cargo'], conflictos),
        ('Minimo y maximo', ['Variante', 'Minimo (hoja)', 'Maximo (hoja)', 'Minimo anterior (se reemplaza)'],
         [(v[1], mn, mx, ant) for v, mn, mx, ant in max_min]),
        ('Proveedor sin RUC', ['RUC', 'Razon social', 'SKU hoja', 'Item'], prov_sin_ruc),
        ('Tallas nuevas', ['SKU sistema', 'Talla', 'Codigo de talla', 'Variante nueva', 'SKU hoja'], tallas_nuevas),
    ])
    libro(salida / 'PROPUESTA_PRODUCTOS_NUEVOS.xlsx', [('Productos nuevos', encab_nuevos, nuevos)])
    for concepto, n in resumen:
        print(f'{concepto}: {n}')


def sql_alta_producto(prod, usuario):
    """Alta como MaestroService.crear: correlativo de la familia al momento de correr, subfamilia GENERAL."""
    tipo, fam = prod['pref'][:2], prod['pref'][2:]
    con_talla = any(v['valor'] for v in prod['variantes'].values())
    filas = []
    for cod, v in prod['variantes'].items():
        if con_talla:
            filas.append(f"(pid, 'TALLA', {sql_txt(v['valor'])}, {sql_txt(cod)}, sku || '-' || {sql_txt(cod)}, "
                         f"{sql_txt(v['legacy'])})")
        else:
            filas.append(f"(pid, null, null, '00', sku || '-00', {sql_txt(v['legacy'])})")
    return f"""do $$
declare fam record; sub uuid; pid uuid := gen_random_uuid(); sku text;
begin
  if exists (select 1 from producto_variante where legacy_code = {sql_txt(prod['ancla'])}) then return; end if;
  select f.family_id, f.product_type_id into fam from familia_producto f join tipo_producto t using (product_type_id)
   where t.code = {sql_txt(tipo)} and f.code = {sql_txt(fam)} for update of f;
  if fam.family_id is null then raise notice 'Sin familia {prod['pref']}'; return; end if;
  if exists (select 1 from producto where family_id = fam.family_id and upper(name) = {sql_txt(prod['nombre'])}) then
    raise notice 'Ya existe {prod['nombre'].replace("'", "''")}'; return;
  end if;
  select subfamily_id into sub from subfamilia_producto where family_id = fam.family_id and code = '00';
  if sub is null then
    sub := gen_random_uuid();
    insert into subfamilia_producto (subfamily_id, family_id, code, name) values (sub, fam.family_id, '00', 'GENERAL');
  end if;
  select {sql_txt(prod['pref'])} || lpad((coalesce(max(substring(sku_base from 5)::int), 0) + 1)::text, 3, '0') into sku
    from producto where sku_base ~ '^{prod['pref']}[0-9]{{3}}$';
  insert into producto (product_id, sku_base, product_type_id, family_id, subfamily_id, name, base_uom_id, active,
    approved_by, approved_at)
  values (pid, sku, fam.product_type_id, fam.family_id, sub, {sql_txt(prod['nombre'])},
    (select uom_id from unidad_medida where code = {sql_txt(prod['unidad'])}), true, {sql_txt(usuario)}, now());
  insert into producto_variante (product_id, attribute_type, attribute_value, attribute_code, internal_variant_code,
    legacy_code) values
    {(',' + chr(10) + '    ').join(filas)};
end $$;"""


def generar_sql(a, creados, tallas_nuevas, final, estado_variante, legados, max_min, prov_prod, equivalencias):
    u = sql_txt(a.usuario)
    sql = ['-- DEC-L124: carga unica del catalogo detallado desde la hoja de Logistica (18/12/2026).',
           '-- Idempotente: se puede correr de nuevo sin duplicar.', 'begin;',
           f'set local search_path to {a.esquema};', '']
    sql.append('-- Productos nuevos (lo que la hoja tiene y el catalogo no).')
    for prod in creados.values():
        sql.append(sql_alta_producto(prod, a.usuario))
    sql += ['', '-- Tallas que la hoja tiene y el producto no (se crean como MaestroService.agregarVariante).']
    for base, valor, cod, codigo, _ in tallas_nuevas:
        sql.append('insert into producto_variante (product_id, attribute_type, attribute_value, attribute_code, '
                   'internal_variant_code) '
                   f"select product_id, 'TALLA', {sql_txt(valor)}, {sql_txt(cod)}, {sql_txt(codigo)} from producto "
                   f'where sku_base = {sql_txt(base)} on conflict (internal_variant_code) do nothing;')
    sql += ['', '-- Codigo del sistema anterior en la variante.']
    for codigo, sku in sorted(legados.items()):
        sql.append(f'update producto_variante set legacy_code = {sql_txt(sku)} '
                   f'where internal_variant_code = {sql_txt(codigo)} and legacy_code is null '
                   f'and not exists (select 1 from producto_variante where legacy_code = {sql_txt(sku)});')
    sql += ['', '-- Detalle del producto (active, is_asset y serial_control siguen al detalle).']
    for pref, d in final.items():
        marca_modelo = ''.join(f'{col} = {sql_txt(d[col])}, ' for col in ('brand', 'model')
                               if d[col])  # sin marca en la hoja: no se borra la que haya
        sql.append(
            'update producto set {mm}cost_class = {c}, is_critical = {k}, catalog_status = {s}, serial_mode = {r}, '
            'active = {act}, is_asset = {i}, serial_control = {sc} where product_id = {p};'.format(
                mm=marca_modelo, c=sql_txt(d['cost_class']), k=str(d['is_critical']).lower(),
                s=sql_txt(d['catalog_status']), r=sql_txt(d['serial_mode']),
                act=str(d['catalog_status'] == 'ACTIVO').lower(), i=str(d['cost_class'] != 'GASTO').lower(),
                sc=str(d['serial_mode'] != 'NINGUNA').lower(), p=ref_producto(pref)))
    sql += ['', '-- Estado de cada talla tal cual la hoja.']
    for vref, activos in estado_variante.items():
        sql.append(f'update producto_variante set active = {str(any(activos)).lower()} '
                   f'where variant_id = {ref_variante(vref)};')
    sql += ['', '-- Minimo y maximo de la hoja en el almacen central.']
    for vref, mn, mx, _ in max_min:
        sql.append(
            'insert into stock_minimo (warehouse_id, variant_id, min_qty, max_qty, updated_by, updated_at) '
            'select a.warehouse_id, v.variant_id, {mn}, {mx}, {u}, now() from producto_variante v '
            'cross join (select warehouse_id from almacen where is_group_central and active limit 1) a '
            'where v.variant_id = {v} '
            'on conflict (warehouse_id, variant_id) do update set min_qty = coalesce(excluded.min_qty, stock_minimo.min_qty), '
            'max_qty = coalesce(excluded.max_qty, stock_minimo.max_qty), updated_by = excluded.updated_by, updated_at = now() '
            'where coalesce(excluded.max_qty, stock_minimo.max_qty) is null '
            'or coalesce(excluded.max_qty, stock_minimo.max_qty) >= coalesce(excluded.min_qty, stock_minimo.min_qty, 0);'.format(
                mn=mn if mn else 'null', mx=mx if mx else 'null', u=u, v=ref_variante(vref)))
    sql += ['', '-- Proveedores habilitados por producto.']
    for pref, ruc in sorted(prov_prod):
        sql.append('insert into proveedor_producto (product_id, supplier_id, created_by) '
                   f'select {ref_producto(pref)}, s.supplier_id, {u} from proveedor s '
                   f'where s.ruc = {sql_txt(ruc)} and {ref_producto(pref)} is not null on conflict do nothing;')
    sql += ['', '-- Como llama cada proveedor a nuestro SKU (equivalencias).']
    for (ruc, k), (pref, vref, item) in sorted(equivalencias.items()):
        variante = ref_variante(vref) if vref else 'null'
        sql.append('insert into proveedor_equivalencia (supplier_id, product_id, variant_id, supplier_description, '
                   'description_key, created_by) '
                   f'select s.supplier_id, {ref_producto(pref)}, {variante}, {sql_txt(item)}, {sql_txt(k)}, {u} '
                   f'from proveedor s where s.ruc = {sql_txt(ruc)} and {ref_producto(pref)} is not null '
                   'on conflict (supplier_id, description_key) do nothing;')
    sql += ['', 'commit;', '']
    return sql


if __name__ == '__main__':
    main()
