# Decisiones — ERP Logistico Corporativo

Registro de decisiones de arquitectura y de negocio. CONFIG no se modifica sin
actualizar esta lista y el CHANGELOG.

## Arquitectura

- **DEC-L141 — Excepción para aprobar los propios REQ (2026-12-30, v0.116.0).**
  Pedido del usuario: Daisy Valdivia (Logística y suplente de todos los CECOs) no podía aprobar lo que ella misma pide y
  no debe ser ADMIN.
  - Es un permiso por usuario (`usuario.can_approve_own`), no un rol ni un nombre en el código: lo activa y lo quita ADMIN
    desde la ficha y queda auditado. Apagado para todos los demás.
  - Vale solo en los CECOs donde es aprobador o suplente, aunque el CECO tenga aprobador titular. No cambia los topes por
    monto de las OC (DEC-L118) ni los presupuestos.
  - Riesgo aceptado: esos REQ no los revisa una segunda persona. La aprobación registra quién decidió.
- **DEC-L140 — Bloqueo temporal del login (2026-12-30, v0.115.0).**
  Pedido del usuario: el login no limitaba los intentos fallidos.
  - 5 fallos con el mismo correo desde la misma IP bloquean 15 minutos, aunque luego la contraseña sea correcta.
  - No se bloquea la cuenta entera con pocos fallos: cualquiera dejaría fuera a otro sabiendo su correo. Contra quien
    rote de correo o de IP hay topes más altos: 50 por IP (las oficinas comparten una) y 30 por correo.
  - Un correo que no existe se bloquea igual, para no revelar cuáles existen.
  - En memoria, como `LimiteSolicitudes`: un despliegue lo reinicia. Con más de una instancia habría que llevarlo a la BD.
- **DEC-L139 — Recordar sesión y ver la contraseña en el login (2026-12-30, v0.114.0).**
  Pedido del usuario, cuidando la seguridad.
  - Recordar = el mismo JWT en la cookie httpOnly, con 14 días (`JWT_REMEMBER_DAYS`) y sin renovarse solo. La contraseña
    nunca se guarda en el navegador desde la app. Viene desmarcada; sin ella la cookie se borra al cerrar el navegador.
  - Sigue la sesión única (DEC-L090): ingresar en otro equipo cierra también la recordada; desactivar al usuario la corta.
  - Como un token ahora puede durar días, cambiar la contraseña (el usuario o ADMIN) cierra las sesiones abiertas.
  - La contraseña visible se vuelve a ocultar al enviar y no pasa por el corrector ortográfico del navegador.
- **DEC-L138 — Los CECO los administra este ERP, no RR.HH. (2026-12-28, v0.113.0).**
  Pedido del usuario: depender de la sincronización le impedía administrar
  TDEM. ADMIN crea CECO en cualquiera de las tres empresas, corrige su nombre
  y los cierra o reabre. El sync solo agrega los que faltan; nunca renombra,
  desactiva ni reactiva uno existente, y ya no agrega el CECO de planilla a la
  cuenta (al dar acceso sí se propone una vez). Consecuencia: un CECO que
  RR.HH. da de baja se cierra aquí a mano. El personal de TDEM sigue viniendo
  de RR.HH. (altas, ceses, nombre, cargo y empresa). Cambia DEC-L031 y DEC-L134.
- **DEC-L137 — ADMIN cambia el correo de ingreso de cualquier usuario (2026-12-28, v0.112.0).**
  Antes solo se editaba el de las altas manuales; el de RR.HH. se corregía allá y el sync lo volvía a poner.
  - Si difiere del de RR.HH. queda fijado (`usuario.email_locked`) y el sync lo respeta; volver a poner el de RR.HH. lo suelta.
    Lo mismo vale para el correo escrito al dar acceso.
  - La contraseña y la sesión no cambian. Un correo de credenciales aún en cola se descarta: iba a la dirección anterior.
  - No modifica RR.HH.

- **DEC-L136 — ADMIN envía las credenciales por correo y ve quién ya ingresó (2026-12-28, v0.111.0).**
  Entregar a mano las contraseñas de las 34 cuentas era lento.
  - La contraseña solo se guarda como hash: enviar credenciales **siempre genera una temporal nueva** (cambio obligatorio al
    ingresar) y la anterior deja de funcionar.
  - El envío a varios es solo para quienes **aún no ingresan**; el servidor omite a quien ya ingresó. A uno solo se le puede
    enviar siempre, desde su ficha.
  - El correo lleva la contraseña, así que su contenido se borra de `correo_saliente` apenas sale (o falla del todo). Si se
    genera otra antes de que salga, el correo en cola se descarta.
  - «Ya ingresó» = tiene ingreso anotado (`usuario.last_login_at`), abrió sesión o usa contraseña propia; las cuentas
    anteriores al registro de ingresos salen «Sin fecha».

- **DEC-L135 — El solicitante retira su requerimiento pendiente para corregirlo (2026-12-24, v0.110.0).**
  Lo pidieron los coordinadores de Sullana y Piura: para agregar un producto dependían de que el aprobador lo observara.
  - Solo el **dueño** y solo en `PENDIENTE_APROBACION`; vale para todos los solicitantes. No alcanza a los REQ de sus compañeros de CECO.
  - Sale de la bandeja del aprobador (nadie aprueba algo que se está cambiando) y queda `OBSERVADO`, sin estado nuevo; al
    reenviarlo conserva su número, recalcula la fecha y pasa otra vez el control presupuestal.
  - Si el aprobador decide primero, ya no se retira. Una vez aprobado sigue DEC-L106 (lo devuelve Logística).

- **DEC-L134 — ADMIN cierra un CECO y la sincronización no lo reactiva (2026-12-24, v0.109.0).**
  RR.HH. no permite dar de baja el 1300 (Huancayo, proyecto terminado, aún con personal) y el sync reactivaba todo CECO que
  RR.HH. enviara. Cambia en parte DEC-L031.
  - **Cerrado** (`ceco.closed_at`) es distinto de **inactivo** (RR.HH. dejó de enviarlo): solo ADMIN lo cierra, con motivo, y lo reabre.
  - Los módulos siguen leyendo solo `ceco.active`, que en un CECO cerrado siempre es falso (check en la BD).
  - El personal conserva su CECO en el padrón; lo que ya estaba en curso continúa.

- **DEC-L133 — El presupuesto avanza sin precio de venta y lo toma al registrarse (2026-12-23, v0.108.0).**
  Pedido del usuario: un SKU sin precio impedía emitir el presupuesto y el solicitante dependía de Logística.
  - Se emite y se aprueba con partidas sin precio; quedan pendientes (null) y el total, INCOMPLETO para quien ve precios.
  - El **primer** precio que se registre para esa empresa (a mano o por el margen de TDEM) completa la partida de la versión
    vigente y desde ahí queda congelado, como los demás. Los precios ya congelados nunca cambian.
  - El control presupuestal sigue por cantidades; su monto queda vacío mientras falte un precio.
  - La versión completada se vuelve a mandar a la hoja de PyC.

- **DEC-L132 — Los precios no se muestran ni se pueden deducir para solicitante y aprobador (2026-12-23, v0.107.0).**
  Los usuarios pedían el precio unitario para presupuestar mejor; Gerencia no quiere que se conozca. Cambia en parte DEC-L128.
  - **Quién ve precios:** PYC, GERENCIA, LOGISTICA y ADMIN (`common/PreciosReservados.ve`).
  - **Total protegido** (`PreciosReservados.totalProtegido`), lo único que ven los demás en Presupuestos y en el PDF del REQ:
    redondeado hacia arriba a S/ 100 y solo si el documento ya se envió (sin poder cambiar cantidades), tiene 5 productos
    con precio o más y ninguno pesa más de la mitad. Si no, no hay total: con un borrador, probar cantidades daría el precio;
    con pocos productos, una división también.
  - **PDF del requerimiento (F-LOG-02):** sin «Valor unitario» para todos los roles; el total exacto, solo para quien ve precios
    (también la copia del repositorio). El valor se sigue congelando al enviar (`unit_value_snapshot`).
  - **También sin montos:** Tracking (pantalla, PDF y Excel), control presupuestal del REQ y la matriz ABC de Demanda (el
    aprobador ve la clase, no el valor). La pestaña Gasto sigue visible para el aprobador (DEC-L083): totales de OC, sin productos.
  - Todo dato nuevo con precio o importe que llegue a un solicitante o aprobador debe pasar por `PreciosReservados`.

- **DEC-L131 — La búsqueda rápida (Ctrl+K) encuentra datos según el rol (2026-12-23, v0.106.0).**
  Antes solo llevaba a pantallas y acciones; los datos se buscaban dentro de cada módulo.
  - **`GET /api/busqueda?q=`** (`modules/busqueda/BusquedaService`): desde 2 letras, una sola consulta SQL
    (`union all`, 6 por tipo) sobre requerimientos (código, empresa, CECO, solicitante), presupuestos (código, CECO),
    órdenes de compra (código, proveedor, RUC), notas de inventario (código, REQ, CECO), proveedores (razón social,
    nombre comercial, RUC) y productos activos (SKU, nombre, marca, modelo, código anterior). Cada palabra debe estar,
    sin tildes ni mayúsculas; los comodines de LIKE se buscan como texto.
  - **Cada tipo copia la regla de visibilidad de su pantalla**, porque no hay otro filtro: REQ como
    `RequerimientoService.exigirLectura` (y el borrador solo su dueño, como la bandeja), presupuestos como
    `PresupuestoService.puedeVer`, OC para `esDecisorDeOrden` (GERENCIA, LOGISTICA, PYC, ADMIN), notas y proveedores
    para LOGISTICA/ADMIN, productos para quien abre el catálogo (LOGISTICA, ADMIN, PYC, GERENCIA). Al cambiar la regla
    de una pantalla, cambiarla aquí también.
  - **Abre el detalle:** `/requerimientos?req=`, `/presupuestos/:id`, `/compras/ordenes/:id`, `/almacen/notas/:id`,
    `/proveedores/:id` y el catálogo filtrado por el SKU (`/catalogo?q=`). Caja chica queda fuera: no tiene pantalla de detalle.
  - En la ventana, las pantallas y acciones van primero (llegan al instante) y los datos se suman debajo, agrupados por
    tipo con su estado.

- **DEC-L130 — Precio de la última compra de la hoja de Logística como costo de referencia (2026-12-23, v0.105.0).**
  Logística agregó a la hoja «DIRECTORIO Y CATÁLOGO DE PROVEEDORES - LOGÍSTICA» (pestaña CATÁLOGO DE ÍTEMS) la
  columna «PRECIO UNITARIO ÚLTIMA COMPRA (SIN IGV)», una por fila proveedor × ítem, sin fecha de compra.
  - **Tabla `costo_compra_referencia` (V72):** un precio por fila de la hoja con su producto, variante y proveedor
    (`supplier_id` null si el RUC no está registrado; queda `supplier_ruc`), `source = 'HOJA_LOGISTICA'`.
  - **Último costo de un SKU** (`MargenVentaService`): el de la última OC aprobada (DEC-L128); **sin OC aprobada, el
    promedio simple** de sus precios de la hoja (decisión del usuario, 23/12: un mismo SKU tiene precios distintos
    según el proveedor y la hoja no dice cuál fue el último). La primera OC aprobada lo reemplaza; una OC en otra
    moneda no usa la hoja (como antes, sin precio). El precio con margen guarda ese costo con
    `purchase_order_id` null. La pantalla Márgenes marca «Hoja de Logística» y cuántos proveedores promedia.
  - **Ficha del producto:** «Última compra (sin IGV)» con el precio de cada proveedor y el promedio.
  - **Carga:** `scripts/cargar_costos_ultima_compra.py` (no toca la BD; SQL idempotente que reemplaza lo cargado
    desde la hoja). Cruce: código anterior → hoja «Cruces» de la importación del 21/12 (DEC-L124) → equivalencia
    del proveedor (clave o texto exacto). Las filas sin código de SKU que no son una equivalencia (servicios,
    fletes, ítems nunca codificados) no se cargan. Un margen ya fijado no se recalcula al cargar: se vuelve a
    guardar o espera la próxima OC.

- **DEC-L129 — Reposición de stock al pedir cotización: el sistema sugiere y Logística decide (2026-12-22, v0.104.0).**
  Pedido del usuario: hasta ahora la compra cubría solo el faltante de los
  requerimientos (2 pedidos sin stock = se compran 2) y el stock mínimo solo
  marcaba «Bajo mínimo» en Stock; el almacén quedaba en cero después de despachar.
  - **Dónde**: en el panel «Pedir cotización» (Compras › Consolidados), cada
    consolidado **ABIERTA** muestra «requerimientos + [reponer] stock = a comprar» y
    el stock del almacén central (libre, mínimo, máximo, en camino). La reposición
    viene **pre-llenada con la sugerencia** y Logística la cambia o la deja en 0. Nunca
    se compra sola: sin pedir cotización no hay reposición.
  - **Sugerencia** (`compras/ReposicionStock`, una consulta): objetivo = el **máximo**
    si es mayor que el mínimo, si no el **mínimo**; sugerida = objetivo − disponible
    (físico − reservado) − **en camino**, nunca negativa. En camino = reposición de
    otros consolidados aún sin OC + la parte de stock de las OC por consolidado que
    falta recibir (pedido − requerimientos − lo ya recibido por encima de eso) + las
    OC directas pendientes; no cuenta OC anuladas, cerradas ni con recepción completa.
    Sin mínimo ni máximo, la sugerencia es 0.
  - **Dato** (V71): `consolidacion.restock_qty`, aparte de `total_qty` (que sigue
    siendo lo que piden los requerimientos). Se fija **una vez, al pasar de ABIERTA a
    EN_COTIZACION** (`prepararSolicitudes`, entero ≥ 0, auditado en `PREPARAR_RFQ`);
    pedir el mismo consolidado a otros proveedores conserva la suya. La solicitud de
    cotización, el comparativo y el OCR usan `cantidadACotizar()` = requerimientos +
    reposición. Un consolidado abierto nunca tiene reposición, así que devolver un REQ
    o cambiar la ruta de una necesidad no la tocan; anular el consolidado la pierde.
  - **Recepción**: no cambia. Lo recibido se reparte primero entre las necesidades
    del consolidado y **el sobrante queda libre** en el almacén central (como la OC
    directa, DEC-L080). La reposición es stock de TDEM: no se carga a ningún CECO ni
    presupuesto; se vende a GOYDEL/METRIN cuando sale a un requerimiento suyo (DEC-L086).

- **DEC-L128 — Margen de TDEM por producto y precio de venta oculto en Presupuestos (2026-12-21, v0.103.0).**
  Pedido del usuario: TDEM, la empresa central (DEC-L086), vende a GOYDEL y METRIN
  con un porcentaje de ganancia por producto, y el usuario de Presupuestos no ve el
  precio de venta.
  - **Margen** (`margen_producto`, V70): uno vigente por SKU (las filas inactivas son
    historial), de TDEM, **el mismo para GOYDEL y METRIN**. Cada producto elige su
    base: `COMPRA` (venta = costo × (1 + %)) o `VENTA` (venta = costo ÷ (1 − %),
    menor que 100 %). Se muestra la **utilidad bruta** (venta − costo, en S/ y en %
    sobre compra y sobre venta); la neta no (decisión del usuario).
  - **Costo**: el último de una OC **aprobada** y no anulada (de cualquier tipo),
    **sin IGV** (`IGV_INCLUIDO` se desglosa ÷ 1.18) y **en soles**; una compra en otra
    moneda no recalcula (nunca se convierte ni se inventa).
  - **Precio**: al guardar el margen y **al aprobarse una OC** (`OrdenCompraService.decidir`
    y la OC directa que sale aprobada, `alAprobarse`) se recalcula y queda vigente en
    `precio_venta_producto` de cada empresa compradora (activas menos la central),
    redondeado a céntimos, con `margin_id`, `purchase_cost` y `purchase_order_id` y
    auditado (`PRECIO_VENTA`). Lo ya presupuestado o despachado no cambia (precio
    congelado). El precio de TDEM sigue siendo a mano.
  - **Quién**: lo fijan PYC y LOGISTICA (como el precio, DEC-L035); lo ven también
    GERENCIA y ADMIN. Con margen, el precio de GOYDEL/METRIN no se registra a mano;
    quitar el margen (`QUITAR_MARGEN_VENTA`) deja el precio vigente y vuelve al
    registro a mano. Pantalla: Catálogo › pestaña **Márgenes**.
  - **Presupuestos**: el precio de venta y los montos (total del listado y del
    detalle, precio e importe por partida, buscador de SKU, cumplimiento en S/ y
    Excel) solo para PYC, GERENCIA, LOGISTICA y ADMIN (`PresupuestoService.vePrecios`).
    El SOLICITANTE y el APROBADOR programan y deciden por cantidades; el servidor
    no les envía esos datos (`conPrecios`/`conVenta` en los DTO).

- **DEC-L127 — Vista previa de un formato antes de guardarlo (2026-12-21, v0.102.0).**
  Pedido del usuario: ver el PDF que va a salir con lo que hay en el formulario, antes de emitirlo.
  - Formatos con vista previa: Nota de Inventario (F-LOG-10), OC directa y OC desde una cotización (F-LOG-09),
    verificación de la OC (F-LOG-08) y OC de sustento de caja chica (nueva y corregida).
  - **Se corre la operación de verdad y se deshace** (`documentos/VistaPreviaService`): la misma llamada que al
    guardar, dentro de una transacción que se marca para revertirse antes de empezar; `em.flush()` y el PDF
    sale del mismo `DocumentosService`. Así la vista previa aplica las mismas validaciones, permisos,
    precios, IGV y textos, y no hay un segundo armado del PDF que mantener. Nada escapa al rollback: no hay
    secuencias, los avisos en vivo y la campana salen después del commit, los correos y el repositorio se
    encolan en la BD, y la factura de caja chica no se sube (`CompraCajaChicaService.registrarParaVistaPrevia`,
    que solo corre dentro de una vista previa).
  - El número que se ve no es el definitivo (el de la OC y la caja chica lleva un sufijo al azar; el de la NI
    puede cambiar si otra se emite antes). Sin firmas (`VistaPrevia.enCurso()` en `DocumentosService`) y con la marca de agua
    diagonal «VISTA PREVIA – SIN VALOR» en cada hoja (`VistaPrevia.marcar`), para que no circule como válida.
  - Rutas: la de guardar + `/vista-previa`, por POST con el mismo cuerpo (JSON; caja chica sin la factura)
    (`VistaPreviaController`). No cambian nada: `CambiosEnVivoFilter` no avisa en vivo y lo auditado
    (`log_cambios`) se deshace con lo demás; el registro de actividad de ADMIN sí anota la llamada. En el frontend `Documento` suma `cuerpo` y el mismo visor de DEC-L126 la muestra; el botón
    «Vista previa» (secundario) va junto al de guardar.
  - Alternativa descartada: armar el PDF desde los datos del formulario sin tocar la BD; obligaba a duplicar la
    lógica de cada formato (precios, IGV, plazos, numeración, series) y la vista previa podía no coincidir.

- **DEC-L126 — Ver los documentos sin descargarlos (2026-12-21, v0.101.0).**
  Pedido del usuario: la plataforma genera y descarga muchos documentos; se quieren ver antes sin bajarlos.
  - Un solo visor para toda la app (`components/documentos/VisorDocumentoProvider`, montado en `App.tsx`) y
    `useVerDocumento()` / `BotonVer`. Los PDFs se describen como `Documento { ruta, nombre }`
    (`api/documentos.ts`: `pdfRequerimiento`, `pdfOrden`, `pdfNota`, `pdfRfq`, `pdfTracking`,
    `pdfVerificacion*`, `pdfOrdenCajaChica`, `archivoDocumentoProveedor`); el visor pide el archivo a la misma
    ruta con la sesión (`http.obtenerArchivo`), así que **los permisos son los mismos que la descarga** y el
    backend no cambia (sin rutas nuevas).
  - Dónde se ve (`modoVisor`): en computadora, panel lateral ancho con el visor de PDF del navegador (zoom,
    buscar, imprimir) o la imagen; en celular o tableta con visor (Safari), en una pestaña nueva abierta en el
    mismo clic; si el navegador no sabe mostrar PDFs (`navigator.pdfViewerEnabled === false`, Chrome de
    Android) se descarga, porque la pestaña quedaría en blanco y lo bajaría igual. Lo que no es PDF ni imagen
    se descarga.
  - Una acción por documento («Ver PDF», «Ver archivo»); descargar queda dentro del visor. `BotonDescarga`
    sigue solo para Excel, ZIP y plantillas.
  - Pendiente (segunda etapa): vista previa de un formato antes de guardarlo (NI, OC directa), que pide una
    ruta por formato que arme el PDF con los datos sin guardar.

- **DEC-L125 — Trazabilidad por N° de serie (2026-12-21, v0.100.0).**
  Segunda parte del pedido de Logística del 18/12: los productos con `serial_mode` distinto de `NINGUNA`
  (la columna SERIE? de su hoja) se siguen unidad por unidad. Respuestas de Logística del 21/12: la serie la
  anota quien recibe (venga o no en la guía o factura), rige desde ahora (el stock previo no se inventaría) y
  la formatería se compra por millar con su numeración del–al.
  - **Modelo (V69):** `serie` = una fila por unidad física; en `RANGO` la fila es un tramo del talonario
    (`serial_number`–`serial_to`, folios en `range_start`/`range_end`) y su cantidad es la de folios (los
    formatos están en UND: 0001–1000 = 1000). Estados `EN_ALMACEN`, `ENTREGADA` (con `current_ceco_id`),
    `EN_CUARENTENA`, `BAJA`. Número único por producto (salvo dados de baja); rangos sin solapes.
    `serie_movimiento` es el historial (`ENTRADA`, `ENTREGA_DIRECTA`, `SALIDA`, `ANULACION`, `DEVOLUCION`,
    `BAJA`, `DIVISION`) y `salida_item_serie` liga cada línea de la Nota de Inventario con sus series.
    `recepcion_item.brand`: la marca se anota al recibir (un producto con varias marcas queda sin marca en el
    catálogo).
  - **Regla:** toda unidad de un producto con serie que entra desde ahora entra con su serie (cantidad =
    series), y al salir se eligen series mientras haya en almacén. Lo que había antes (físico − series
    `EN_ALMACEN`) sale sin serie: una línea de la NI valida cantidad − elegidas ≤ ese saldo.
  - **Un rango se parte** al despachar, devolver o dar de baja un tramo: el tramo tomado conserva la fila y su
    historial; lo que queda son filas nuevas con `parent_serial_id` y un movimiento `DIVISION`. El historial
    se lee por el linaje (los movimientos del padre hasta que nació el hijo) y la recepción muestra el rango
    tal como entró (los tramos contiguos se juntan).
  - **Dónde pasa:** todo en `modules/series/SerieService` — recepción en almacén (`EN_ALMACEN`), entrega
    directa (va directo a `ENTREGADA` en el CECO), Nota de Inventario (`ENTREGADA` con el CECO del REQ),
    anular la NI (vuelve a `EN_ALMACEN`), devolver desde destino (`EN_CUARENTENA`; la cuarentena no está en el
    kardex) y baja (desde Stock › Números de serie, LOGISTICA/ADMIN, con motivo y auditoría; si estaba en el
    almacén deja un `AJUSTE` negativo en el kardex).
  - **Candados:** el ajuste manual y el inventario por Excel no pueden dejar el físico por debajo de las
    unidades con serie en el almacén (se retiran con su baja); la carga masiva de recepciones rechaza los
    productos con serie; la ficha no deja cambiar el modo de serie de un producto que ya tiene series.
  - **Consulta** `GET /api/series?q=&estado=` y `GET /api/series/{id}` (LOGISTICA, ADMIN, GERENCIA, PYC):
    busca por número, folio dentro de un rango, SKU, producto, CECO u OC; el detalle trae OC/proveedor de
    origen, NI, REQ y CECO de cada movimiento. El PDF F-LOG-10 llena la columna «N° de serie».

- **DEC-L124 — Catálogo con más detalle por producto e importación de la hoja de Logística (2026-12-21, v0.99.0).**
  En la reunión del 18/12 Logística pidió más detalle por producto y distinguir los que llevan N° de serie;
  armó la hoja «DIRECTORIO Y CATÁLOGO DE PROVEEDORES - LOGÍSTICA» (una fila por proveedor × ítem, con el
  código del sistema anterior `A0xxx`).
  - **Campos del producto (V68):** `brand`, `model`, `cost_class` (`GASTO`/`ACTIVO_MENOR`/`ACTIVO`),
    `is_critical`, `catalog_status` (`ACTIVO`/`INACTIVO`/`DESCONTINUADO`) y `serial_mode`
    (`NINGUNA`/`UNIDAD`/`RANGO`; `RANGO` = numeración del talonario de la formatería). `active` sigue siendo
    lo que leen los módulos y se mantiene = `catalog_status = 'ACTIVO'`; las columnas de diseño
    `is_asset` y `serial_control` se mantienen como espejo (`cost_class <> 'GASTO'`, `serial_mode <> 'NINGUNA'`).
    `producto_variante.legacy_code` guarda el `A0xxx` (único) y el buscador busca por él, marca y modelo.
  - **Ficha del producto** (Catálogo › ⋯ › Ficha del producto, LOGISTICA/ADMIN, `FichaProductoService`):
    edita esos campos; descontinuar exige motivo; cambiar estado, serie, tipo o criticidad queda en
    `log_cambios` (con el stock físico al momento del cambio). Inactivos y descontinuados se listan aparte.
  - **Stock máximo:** `stock_minimo.max_qty` (mínimo o máximo, al menos uno; máximo ≥ mínimo). Se fija en el
    kardex junto al mínimo; sobre el máximo, la fila se marca «Sobre máximo». La carga de inventario por Excel
    sigue fijando solo el mínimo.
  - **Fuente:** la hoja se importa **una sola vez** (`scripts/importar_catalogo_detallado.py`, mismo patrón que
    DEC-L085: no toca la BD, genera `REVISION_CATALOGO.xlsx`, `PROPUESTA_PRODUCTOS_NUEVOS.xlsx` y
    `actualizar_catalogo.sql` idempotente); desde entonces **el sistema es la fuente** y la hoja queda como
    histórico. Cruce: código anterior → SKU de la V38.7 → variante; si no, nombre sin talla; si no, mismas
    palabras contando la marca/modelo de la fila (el catálogo lleva la marca en el nombre) o nombre del sistema
    recortado tras un número o conector. Lo que no cruza **se crea** (como `MaestroService.crear`, correlativo
    al correr el SQL): si una descripción viene con logos o modelos distintos son productos distintos y el
    logo/modelo va en el nombre; las tallas son variantes; solo lo idéntico es repetido. La familia sale del
    artículo (primera palabra) y de la FAMILIA de la hoja, con unas pocas correcciones a mano; lo parecido a un
    producto existente queda marcado en la revisión. Respuestas de Logística (21/12): estado **tal cual la
    hoja**, por talla (variante inactiva si su fila lo está; el producto queda activo si alguna talla lo está);
    crítico y tipo, que son del producto, por mayoría de sus filas; marca solo si es una sola (si no, la pone
    cada proveedor o se anota al recibir); mínimo y máximo de la hoja reemplazan al de la carga inicial; la
    serie es la columna SERIE? de la hoja. Marca o modelo que son empresa, cliente o proyecto no se cargan.
    Los proveedores de cada ítem (por RUC; uno mal escrito en la hoja se corrige en el script) quedan
    habilitados para el producto y su «ítem comercializado» se guarda como equivalencia (misma clave que
    `CotizacionOcrParser.clave`). El SQL se aplica en producción solo tras la revisión de Logística.
  - La trazabilidad por N° de serie (qué unidad entró, a qué CECO salió) es la siguiente entrega (DEC-L125).

- **DEC-L123 — Presupuesto aprobado a la hoja de Google de PyC (2026-12-18, v0.98.0).**
  PyC (Brady) mide los presupuestos en una hoja de Google Sheets propia que su Apps Script conecta
  con otra. Se pidió que cada presupuesto llegue solo a esa hoja, una pestaña por CECO + periodo.
  - **Cuándo:** solo al aprobarse (cada versión nueva reescribe su pestaña) y al anularse uno que ya
    tenía versión (la pestaña queda marcada ANULADO, en rojo, no se borra). Borradores y emitidos no.
  - **Qué:** la versión congelada, con las columnas del Excel del presupuesto (SKU, producto, familia,
    unidad, stock inicial, 6 meses, total, por cubrir, precio de venta, importe) y una cabecera.
    Pestaña `<código CECO> <año>-S<semestre>`.
  - **Cómo:** el sistema **empuja**; nunca una ruta pública que lea datos internos. `HojaPyc.encolar`
    escribe en `envio_hoja_pyc` (V67) en la transacción de la decisión y `DespachadorHojaPyc` lo manda
    después (mismo esquema que `correo_saliente`: `skip locked`, reintentos a 1/5/15/60 min, ERROR al
    quinto fallo y al registro de errores del ADMIN). Google nunca frena una aprobación.
  - **Destino:** la aplicación web de Apps Script de esa hoja (`scripts/apps_script/hoja_pyc_presupuestos.gs`,
    `AppsScriptHojaPyc`, sigue el 302 de Apps Script). La clave compartida va en el cuerpo
    (`HOJA_PYC_SECRETO` = propiedad `SECRETO` del script). Sin `HOJA_PYC_URL` los envíos esperan en
    PENDIENTE: al configurarla sale todo, también lo aprobado antes.
    Sin cuenta de servicio ni credenciales de Google en el sistema.
  - V67 encola lo que ya estaba aprobado (APROBADO o MODIFICADO con versión). PyC/ADMIN pueden
    «Reenviar a la hoja de PyC» desde el menú del presupuesto (`POST /api/presupuestos/{id}/hoja-pyc`).

- **DEC-L122 — Presupuesto aprobado: solo se reabre si el aprobador lo observa (2026-12-17, v0.97.0).**
  Corrige DEC-L036: el solicitante ya no abre por su cuenta la revisión de un
  presupuesto aprobado.
  - «Modificar» (`PresupuestoService.modificar`) es ahora una observación del
    **decisor** (aprobador copiado o Gerencia del CECO) sobre un APROBADO, con
    motivo obligatorio (`decision_reason`, auditado como MODIFICAR). Pasa a
    MODIFICADO y vuelve al solicitante. Nadie más lo reabre (ni PyC ni el
    solicitante).
  - Lo observado (OBSERVADO o MODIFICADO) lo corrige y reemite **solo el
    solicitante del presupuesto** (`puedeEditar`); el BORRADOR lo siguen
    redactando PyC, Gerencia, el aprobador del CECO y el solicitante.
  - Sin cambios: mientras tanto rige la última versión aprobada (control
    presupuestal, cumplimiento y borradores de REQ) hasta que se apruebe la nueva.

- **DEC-L121 — Tiempo real en todo el proyecto: un hilo WebSocket por módulo (2026-12-17, v0.96.0).**
  - Regla del usuario: toda interacción entre usuarios (aprobar, emitir, recibir, despachar, cotizar,
    habilitar…) se ve **al instante** en la pantalla de los demás, sin recargar.
  - Servidor: `realtime/CambiosEnVivoFilter` publica, en cada POST/PUT/PATCH/DELETE exitoso (2xx) bajo
    `/api`, un aviso en el hilo de su módulo `/topic/cambios/<hilo>` (`RealtimeNotifier.cambio`) cuando
    la respuesta ya salió (transacción confirmada). Hilos: requerimientos, aprobaciones, presupuestos,
    compras, almacen, stock, maestro, proveedores, caja-chica, admin (`HILOS`); `/api/publico` va al de
    compras. No publican auth, registro ni notificaciones (no cambian nada de otros). **Una ruta nueva
    queda cubierta sola**; un módulo nuevo con escrituras se suma a `HILOS` y a `realtime/cambios.ts`.
  - El aviso **no lleva datos** (`hilo`, `entidad` de la ruta, `actor`, `pestana`): cada cliente vuelve
    a leer por REST, donde se autoriza como siempre. `StompChannelInterceptor` solo acepta hilos
    conocidos. La cabecera `X-Pestana` (`realtime/pestana.ts`, enviada por `http.ts`) evita que la
    pestaña que actuó relea lo que ya tiene en su respuesta.
  - Cliente: `RealtimeProvider` se suscribe a todos los hilos; `cambios.ts` marca viejo lo operativo
    (bandeja, tablero, REQ, compras, almacén, stock, caja chica, presupuestos, dashboard…) y los datos de
    referencia solo del módulo que cambió, juntando la ráfaga en 150 ms: lo que está en pantalla con
    `useDatos` se relee solo. Las pantallas que cargan por su cuenta usan `useEnVivo(hilos, recargar,
    { pausar })`; mientras el usuario edita un formulario el cambio espera y se aplica al terminar
    (despacho, recepción, catálogo, ficha del proveedor), sin pisar lo escrito.
  - Reemplaza el canal propio del presupuesto de DEC-L120. Los avisos dirigidos que ya existían
    (aprobación asignada, decisión al solicitante, campana, caja chica, cotización por enlace) siguen:
    llevan el aviso visible; el hilo garantiza la actualización.

- **DEC-L120 — Presupuesto: repetir cantidad, stock inicial y borradores visibles (2026-12-17, v0.95.0).**
  - Validación con ATC PIURA (CECO 0311): el usuario casi siempre programa la misma cantidad cada mes.
    Al editar la programación, cada partida tiene «Repetir en todos los meses»: copia la primera
    cantidad escrita a los 6 meses (solo en pantalla; se guarda con «Guardar programación»).
  - Cada partida lleva su **stock inicial** (lo que el proyecto ya tiene del SKU; V66,
    `presupuesto_linea.initial_stock` y `presupuesto_version_linea.initial_stock`, que lo congela al
    aprobar). Se compara con lo requerido en el semestre: columna «Por cubrir» = requerido − stock
    (o «Cubierto»), también en el Excel. Decisión del usuario: **solo comparativa**; no descuenta
    cantidades, importe, control presupuestal ni los borradores de REQ.
  - Los REQ en borrador generados por un presupuesto (DEC-L049) los consulta, en solo lectura, quien
    ve ese presupuesto (aprobador del CECO, PyC, Gerencia de su ámbito): antes el enlace de
    «Requerimientos generados» respondía «No tienes permiso» porque un borrador solo lo veía su dueño
    y Logística/Admin. `RequerimientoService.exigirLectura` → `PresupuestoService.puedeVerPresupuesto`;
    enviar y editar siguen siendo del dueño (el solicitante del presupuesto, a cuyo nombre salen los
    borradores) y de Logística/Admin.
  - Al aprobarlo, la pantalla del solicitante seguía en «Emitido» y sin borradores hasta recargar:
    ningún cambio del presupuesto se publicaba. Lo resuelve DEC-L121 para todo el proyecto.

- **DEC-L119 — Aviso de la OC que espera a PyC o Gerencia y tope a la vista en caja chica (2026-12-16, v0.94.0).**
  - Cuando una OC queda `POR_APROBAR` en el tramo de PyC o de Gerencia (DEC-L118), `AvisosOrden` avisa
    a quienes la deciden por correo (`OC_POR_APROBAR`) y en la campana (`notificacion.kind =
    OC_POR_APROBAR`, abre Aprobaciones), nunca a quien actúa. Tramo PyC: a los usuarios PYC (si no hay
    ninguno, a GERENCIA); tramo Gerencia: a GERENCIA. Se avisa al abrir la aprobación (OC por
    cotización o directa sobre el tope) y al editar Condiciones solo si cambia el tramo (IGV, tipo de
    cambio). El tramo de Logística no avisa: ya lo ve en su tablero. Dedupe por OC + tramo + usuario.
  - `RecordatorioAprobaciones` (8:00) también recuerda las OC pendientes de días anteriores en el
    tramo PyC/Gerencia (`RECORDATORIO_OC`, uno por OC, usuario y día).
  - V65 amplía los check de `notificacion.kind` y `correo_saliente.event_type`.
  - Caja chica: junto al total se ve el tope ("Hasta S/ 50 sin comprobante · hasta S/ 800 con
    factura"); se pone en rojo y dice qué falta cuando la compra no cabe. Solo guía: el servidor sigue
    validando con `exigirTopes`.

- **DEC-L118 — Topes por monto para compras y comprobantes (2026-12-16, v0.93.0). Resuelve PD-04.**
  - Tabla de la empresa: sin comprobante hasta S/ 50 (en general); con factura y OC por regularizar
    hasta S/ 800 (proyectos, caja chica); OC normal y especial (OCN/OCE) hasta S/ 3,000 (Logística),
    hasta S/ 5,000 con aprobación de PyC y más de S/ 5,000 con aprobación de Gerencia.
  - Decisiones del usuario: los topes se comparan con el **total con IGV** (en otra moneda, con el tipo
    de cambio de la OC); hasta S/ 3,000 la OC no espera a nadie; solo Logística emite OC (los
    proyectos compran por caja chica); caja chica: hasta S/ 50 cualquier comprobante o ninguno, de
    S/ 50 a S/ 800 solo factura, más de S/ 800 no se permite.
  - **OC** (`AprobacionPorMonto`, calculado al leer, nada guardado): hasta S/ 3,000 decide Logística,
    **también quien la emitió** (excepción a DEC-L100 solo en este tramo); hasta S/ 5,000 PyC; más,
    Gerencia. Gerencia decide también los tramos menores y ADMIN todo. La OC por cotización sigue
    naciendo `POR_APROBAR` porque Logística ajusta IGV, plazo y lugar antes de confirmarla; la
    **OC directa** (OCE, DEC-L080) se crea con todo y sale aprobada hasta S/ 3,000; por encima queda
    `POR_APROBAR` con su aprobación pendiente, como la normal.
  - Moneda extranjera: `orden_abastecimiento.exchange_rate` (ya existía, nunca se llenaba) se ingresa
    en Condiciones o al crear la OC directa; sin tipo de cambio la OC no se puede ubicar y la aprueba
    Gerencia. `OrdenDto` trae `nivelAprobacion`, `exchangeRate` y `totalSoles`.
  - PyC entra a Aprobaciones y ve el detalle, documentos y PDF de la OC (`esDecisorDeOrden` y el
    tópico `/topic/ordenes-compra` lo incluyen); la lista "por aprobar" solo trae lo que cada uno decide.
  - **Caja chica** (`CompraCajaChicaService.exigirTopes`): tipo `SIN_COMPROBANTE` (V64) solo hasta
    S/ 50, con una foto como sustento obligatoria; su número sale del código de la compra
    (`SC-AAAAMMDD-XXXXXX`) y la OC de sustento dice "Sin comprobante". Los topes se validan al
    registrar y al editar. `regla_aprobacion` sigue vacía: los topes viven en código.

- **DEC-L117 — Un Aprobador solo aprueba los CECOs que tiene asignados (2026-12-15, v0.92.0).**
  - Decisión del usuario en el arranque de la marcha blanca: el aprobador de GOYDEL (CECO 0311)
    recibía y podía aprobar los REQ de los CECOs de TDEM sin aprobador asignado.
  - Antes (DEC-L030): REQ de un CECO sin aprobador asignado → decidía cualquier APROBADOR o GERENCIA.
    Ahora: solo GERENCIA (y ADMIN, DEC-L100). Un APROBADOR decide, ve y recibe correo solo de los
    CECOs donde es aprobador asignado (`ceco.approver_user_id`) o suplente (DEC-L087).
  - `AmbitoAprobacion.puedeDecidir` / `puedeVerComoAprobador` y `AvisosCorreo.aprobadores`
    (aviso al enviar y recordatorio de las 8:00). Sin cambios en presupuestos ni en OC.

- **DEC-L116 — Los solicitantes de un mismo CECO ven los requerimientos de los demás, solo lectura (2026-12-15, v0.91.0).**
  - Para no pedir dos veces lo mismo, un usuario con rol SOLICITANTE ve en la bandeja (vistas
    «En proceso» y «Cerrados») y en el detalle, avance, Tracking, PDF y entregas directas los REQ
    **ya enviados** de los CECOs que tiene asignados en `usuario_ceco`, aunque los haya pedido otro.
    Los borradores siguen siendo solo de su autor; «Pendientes míos» solo lista los propios.
  - Es solo lectura: `RequerimientoService.exigirLectura` amplía `exigirAcceso` únicamente donde se
    consulta. Editar, enviar, caja chica y recibir siguen exigiendo ser el dueño (o
    LOGISTICA/ADMIN); `exigirAcceso` no cambia, porque también autoriza operaciones de GERENCIA en
    destino. Solo cuenta el rol SOLICITANTE: el sync de RR.HH. pone el CECO de toda cuenta en
    `usuario_ceco`, y no debe abrirle a cualquier rol los REQ de su CECO.

- **DEC-L115 — Observaciones de Logística (Daysi, 07/12): caja chica editable, F-LOG-02 sin texto del sistema, CECO como en gestión de pagos y alta directa desde el REQ (2026-12-14, v0.90.0).**
  - **Caja chica editable** (obs. #9): quien registró la compra o LOGISTICA/ADMIN la corrige mientras
    esté REGISTRADA (`CompraCajaChicaService.editar`, `POST /api/caja-chica/compras/{id}/editar`,
    pantalla `/caja-chica/:id/editar` = el mismo formulario). Mismas validaciones que al registrar
    (CECO propio para el solicitante, comprobante único, boleta o factura); la factura se reemplaza
    solo si se adjunta otra. Auditado (`EDITAR`, antes/después). V63: `edit_count`, `updated_at`,
    `updated_by`; el repositorio vuelve a archivar la OC de sustento como versión `EDITADA-n`
    (archivo `-e<n>`). No se edita una anulada: se anula y se registra de nuevo.
  - **F-LOG-02 sin especificaciones del sistema** (obs. #6): «Especificaciones adicionales» lleva solo
    lo que escribió el solicitante (justificación, requisito técnico y observación de cada ítem). Fuera
    el propósito, la fecha requerida y la nota «Alta de producto SMP-…» (`MaestroService.esNotaDeAlta`),
    que alteraban el formato que se presenta en auditoría. La nota sigue visible en el detalle del REQ.
  - **CECO como en gestión de pagos** (obs. #8): «(0104) TDEM LIMA TRANSPORTE» = código, empresa corta
    y nombre (`EtiquetaCeco` en el backend, `etiquetaCeco` en `components/empresas.ts`). Se usa en el
    selector de CECO, en el REQ (detalle, PDF, correos) y en el detalle de caja chica; las tablas que
    solo muestran el código siguen igual. Los nombres de CECO no se tocan (son datos).
  - **Alta directa desde el REQ** (obs. #2 y #5): para LOGISTICA/ADMIN, «Dar de alta» en la fila de la
    solicitud abre Catálogo › Solicitudes (`?smp=<id>`) con esa solicitud lista para aprobar.
  - Sin cambio (obs. #3 y #4): los avisos sí salen (campana y correo a los demás de Logística); nunca
    se avisa a quien hizo la acción (DEC-L076/L101). Pendiente de aclarar con Daysi la obs. #7
    («pasar a emitido» desde el Tracking): el hito Emitido se marca solo al enviar a aprobación.

- **DEC-L114 — Fuera la unidad «ND»: los productos sin unidad pasan a UND, los guantes a PAR (2026-12-09, v0.89.1).**
  - «ND» (no definida) era el placeholder del seed V1 para los SKU que el maestro origen no traía con
    unidad; 299 productos la seguían usando y en las pantallas se veía mezclada con UND.
  - V62: esos productos pasan a UND, salvo los guantes (`^(SOBRE )?GUANTE`), que van en PAR como el
    resto de guantes del catálogo. REQ, necesidades, consolidados, RFQ y OC que la copiaron toman la
    unidad nueva de su producto (sin producto, UND); las solicitudes de alta propuestas con ND, UND.
  - La fila ND queda inactiva (V1 la referencia) y no se ofrece en ninguna parte. Aplicado también a
    mano en producción el 2026-12-09; la migración es idempotente.

- **DEC-L113 — Carga del Directorio y catálogo de proveedores de Logística (2026-12-03, sin versión).**
  - Fuente: la hoja de Google «DIRECTORIO Y CATÁLOGO DE PROVEEDORES - LOGÍSTICA» (256 proveedores y
    2.883 ítems que vendió cada uno). Carga de datos, sin cambio de código; scripts, SQL, respaldo
    previo y archivos de revisión en `.logistica-migracion/proveedores/` (fuera del repo).
  - Decisiones del usuario: los **nuevos** entran según la hoja (APROBADO → HABILITADO y activo;
    EN ESPERA → PENDIENTE_REVISION, que Compras no usa hasta que Logística los habilite); de los
    **existentes** solo se completan los campos vacíos (auditado `MIGRAR_DIRECTORIO` con antes y
    después) y se agregan las cuentas que falten; del **catálogo** solo se asocian los cruces seguros.
  - Resultado: 192 nuevos (26 habilitados, 166 pendientes, empresa TDEM, categorías tomadas de las
    familias de la hoja), 34 existentes completados, 202 cuentas leídas del texto libre (banco,
    moneda, tipo y CCI; BCP sin tipo escrito: 13 dígitos corriente, 14 ahorros) y 9 de detracción.
    No se cargaron 4 proveedores extranjeros (sin RUC peruano), un RUC con un dígito de más
    (duplicado de 20600208781) ni las cuentas dudosas (YAPE, números sin banco, CCI mal escrito).
  - Catálogo: regla de DEC-L085 (nombre igual o seguido solo de marca; talla, color, medida, logo y
    cliente nunca cruzan). 816 ítems seguros → 434 pares proveedor-producto (211 nuevos en
    `proveedor_producto`) y 365 equivalencias para leer sus cotizaciones (solo productos sin
    variantes). Los 2.067 ítems restantes quedan en un CSV para revisar; nada se creó en el catálogo.

- **DEC-L112 — Dirección de entrega en la ficha del CECO (2026-12-01, v0.89.0).**
  Al 01/12 ningún CECO en producción tenía punto de entrega y la app no permitía ligarle uno (el lugar
  que se agrega desde la OC nace sin CECO), así que la dirección de DEC-L111 seguía en «—». Decisión
  del usuario: las dos vías. ADMIN la escribe en Administración › CECOs, columna «Dirección de entrega»
  (`PUT /api/admin/cecos/{id}/direccion`, `AdminService.fijarDireccionCeco`): es el `punto_entrega`
  tipo CECO del CECO (uno solo: corregirla actualiza ese punto, vaciarla lo desactiva), así aparece
  también en la lista de lugares de la OC. Se audita (`FIJAR_DIRECCION`). La carga inicial llega en un
  Excel de Logística (CECO → dirección) que se inserta igual, una vez.
- **DEC-L111 — Dirección de envío del requerimiento deducida (2026-12-01, v0.88.0).**
  Observación 11 de Logística: la dirección de envío salía «—» en el Tracking (pantalla, Excel y PDF)
  porque solo leía `requerimiento.delivery_address_snapshot`, que nadie llena. Ahora la da
  `DireccionEntrega` (una sola regla, también para el F-LOG-02): la escrita en el REQ si la hubiera;
  si no, el punto de entrega de su última Nota de Inventario no anulada; si no, el punto de entrega
  activo del CECO (primero el de tipo CECO). Si el CECO no tiene punto de entrega sigue saliendo «—»;
  se le asigna en Administración › CECOs (DEC-L112). No se guarda.
- **DEC-L110 — Nota de Inventario en el formato F-LOG-10 v1 (2026-12-01, v0.87.0).**
  Logística entregó el formato aprobado (F-LOG-10, versión 1, 20/05/2025), que cierra el ALM-05 y la
  Nota de Inventario del punto 10 de sus observaciones. El PDF deja la maqueta genérica
  (`PdfCorporativo`, «PLT-NI v1») y se dibuja como el formato (`PdfNotaInventario` sobre `HojaPdf`):
  tipo de movimiento (con «VENTA A GOYDEL/METRIN» si es venta interna, DEC-L086), fecha y usuario de
  picking, estado de artículos, solicitante, origen, dirección de entrega (el punto de la nota, si no
  la del REQ, si no el punto del CECO destino), código del REQ y destino; una fila por producto con
  código, descripción, N° de serie (en blanco: el sistema no maneja series), UM, cantidad, valor
  unitario (precio de venta si es venta, si no el costo de referencia) y subtotal; valor total, total
  de ítems y de bultos; comentarios (más el motivo si está anulada); las dos cláusulas del formato y el
  V°B° Logística con la **firma de Logística de la empresa que emite** (Administración › Empresas, la
  misma de la OC; TDEM emite todas las NI), solo con la nota emitida y no anulada. Sin los datos del
  envío (el formato no los tiene; siguen en la pantalla y en el Tracking). V61 vacía el registro de
  las NI en el repositorio para volver a archivarlas con el formato nuevo.
- **DEC-L109 — Corte de numeración de requerimientos desde la pantalla (2026-11-30, v0.83.0).**
  En vez de fijar en la migración el último número del sistema anterior, Logística lo escribe en
  Requerimientos › «…» › Numeración de requerimientos (LOGISTICA/ADMIN, `CorteNumeracionService`,
  `GET/PUT /api/requerimientos/numeracion`). Hasta el corte cada empresa numera en forma provisional
  desde 1 (`empresa.request_number_cut_at` null). **Corte** (la primera vez): lo ya enviado se
  renumera desde el número escrito, en el mismo orden (se desplaza primero para no chocar con el
  índice único) y se vacía el archivo de sus REQ en el repositorio para volver a archivarlos con el
  código nuevo. **Después** el número solo sube (salta números, nunca uno ya usado). Cada cambio pide
  motivo y queda en `log_cambios` (`CORTE_NUMERACION_REQ` / `SALTO_NUMERACION_REQ`); la operación
  bloquea la fila de la empresa igual que `NumeracionRequerimiento.asignar`. Con más de 9999 el código
  crece (`REQ-10000-TDEM`), no se recorta.
- **DEC-L108 — Caja chica: detalle por OCR y OC de sustento F-LOG-09 (2026-11-30, v0.86.0).**
  Con la factura real de la observación (FPP1-008481) el OCR no leía ninguna línea. Causas: la imagen
  era chica (750 px) y se perdían los puntos decimales; la factura trae V/U, P/U e importe (tres
  montos) y descripciones en dos renglones; y las tres pasadas del OCR se juntaban. Ahora
  `OcrExtractor.paraOcr` agranda las imágenes de menos de 1600 px a ~2400 px y pone fondo blanco a las
  transparentes (también ayuda a las cotizaciones); `ComprobanteOcrParser` lee cada pasada por separado
  y se queda con la que cuadra con el total (o la de más líneas), acepta la fila de tres montos
  (cantidad × P/U con IGV, o × V/U) y une el renglón de arriba a la descripción. Además, la fecha es
  la de «FECHA DE EMISIÓN» (antes podía tomar la de vencimiento por «GUÍA DE REMISIÓN»), y el
  proveedor reconoce la razón social escrita completa («SOCIEDAD ANÓNIMA CERRADA»). Sigue pre-llenando
  solo lo que cuadra (DEC-L095). **Sustento**: cada compra tiene su **OC de caja chica** en el formato
  F-LOG-09 de la orden de compra (`GET /api/caja-chica/compras/{id}/pdf`,
  `DocumentosService.ordenCajaChica`): empresa del CECO, proveedor, comprobante, líneas, total con el
  IGV desglosado si es factura y la firma de quien compró (su firma de Administración); sin condiciones
  para el proveedor. La ven quien la registró, Logística, Gerencia, Admin y el aprobador del CECO
  (`CompraCajaChicaService.ver`). Se archiva en el repositorio (`ORDEN_CAJA_CHICA`, y otra vez si se anula).
- **DEC-L107 — La solicitud de alta de producto queda vinculada al requerimiento (2026-11-30, v0.85.0).**
  La solicitud SMP pedida desde la pantalla del requerimiento entra a «Tu pedido» como «Por dar de alta»
  con su cantidad y, al guardar el REQ, queda vinculada (`solicitud_maestro_producto.request_id`,
  `requested_qty`; `CrearRequerimientoRequest.solicitudes`, `SolicitudesAltaRequerimiento`). El REQ
  necesita igual al menos un producto del catálogo. Al aprobarla, Logística puede corregir el atributo
  (talla, color…) y el SKU nuevo **entra como ítem** del REQ (`request_item_id`): si el REQ aún no se
  aprueba, solo se agrega; si ya está aprobado (EN_ATENCION o PARCIAL), ese ítem reserva stock y genera
  su necesidad (`reservarDisponible`/`generarNecesidades` por ítems); si ya se cerró o se rechazó, no se
  agrega. Avisos en la campana: a todo LOGISTICA al llegar una solicitud (`PRODUCTO_SOLICITADO`, lleva a
  Catálogo › Solicitudes de alta) y al solicitante con la decisión. El código SMP se toma con un candado
  (antes `count+1` podía repetirse).
- **DEC-L106 — Logística devuelve un requerimiento aprobado para corregirlo (2026-11-30, v0.84.0).**
  Un REQ aprobado puede necesitar otra cantidad o tener un artículo equivocado (un proyecto TDEM que
  pidió la camisa con logo GOYDEL). Solo LOGISTICA/ADMIN, con motivo, lo **devuelve**
  (`POST /api/requerimientos/{id}/devolver`, `DevolucionRequerimientoService`): pasa de EN_ATENCION a
  OBSERVADO, se **borran** sus reservas de stock y sus necesidades de compra (lo que estaba en el
  consolidado ABIERTO se descuenta; si queda vacío y sin otros REQ, se anula) y se deja una fila de
  aprobación OBSERVADA con el motivo (comentario `DEVUELTO_POR_LOGISTICA`, el Tracking la muestra como
  «Devuelto para corregir»). Se audita (`DEVOLVER`) y el solicitante recibe el aviso en la campana.
  El solicitante o Logística corrigen y lo reenvían: vuelve a aprobación y al aprobarse reserva y
  compra de nuevo; conserva su número (DEC-L105). Solo mientras nada se movió: sin nota de inventario
  ni salida (aunque anulada), sin recepción directa, sin caja chica y con su compra aún en un
  consolidado ABIERTO; si no, el mensaje dice qué lo impide. Se borran (no se anulan) porque la
  edición reemplaza los ítems del REQ. El repositorio archiva cada aprobación (APROBADO, APROBADO-2…).
- **DEC-L105 — Correlativo del requerimiento, orden de la lista y PDF F-LOG-02 v3 (2026-11-30, v0.83.0).**
  Observaciones de Logística (Daysi) tras la validación. **Número**: `REQ-0730-TDEM`, correlativo
  por empresa (nombre corto TDEM/GOYDEL/METRIN) que continúa la numeración del sistema anterior
  (`empresa.request_number_start`). Se asigna al **primer envío** a aprobación
  (`NumeracionRequerimiento.asignar`, bloquea la fila de la empresa); un borrador lleva un código
  provisional `BOR-TDEM-XXXXXX` y no consume número, así la secuencia no tiene huecos (los
  borradores de presupuesto tampoco). Observar y reenviar conserva el número. V58 renumeró lo ya
  enviado en orden de envío. **Lista**: por defecto por número (el más reciente arriba), con
  «Ordenar» por fecha de emisión, fecha requerida (el orden anterior), prioridad o CECO (`?orden=`);
  la fila muestra la fecha de emisión. **PDF**: igual al formato controlado F-LOG-02 v3 (19/06/2025)
  que se presenta en auditoría (`PdfRequerimiento` sobre `HojaPdf`): datos del solicitante
  (teléfono = `usuario.phone`, que edita ADMIN; dirección de llegada = el punto de entrega del
  CECO; aprobado por y fecha), detalle del producto con cantidad a 2 decimales y **valor unitario =
  precio de venta interno sin IGV** de la empresa del REQ, congelado al enviar
  (`requerimiento_item.unit_value_snapshot`; nunca el costo de compra), total sin IGV, cantidad de
  ítems, modalidad de envío (la del primer envío; si no hay, terrestre normal) y especificaciones
  adicionales (propósito, justificación, fecha requerida y requisito u observación por ítem) con la
  nota final del formato. Las etiquetas de los PDF llevan tildes (`Etiquetas.legible`).
- **DEC-L104 — Reporte de observaciones sobre el esqueleto de la pantalla (2026-11-27, v0.82.0).**
  Tras la reunión de validación, los usuarios reportan desde la misma app. Un botón fijo «Reportar»
  (abajo a la derecha, en todas las pantallas con sesión, diferido como DEC-L051) activa el **modo
  reporte**: el contenido se dibuja como esqueleto en un canvas (`components/reportes/esqueleto.ts`
  arma los bloques: tarjetas `Card`/`data-esqueleto`, tablas, filas, pestañas, títulos, textos,
  botones, campos, imágenes y gráficos) y una capa recibe el puntero, así la app real no se opera.
  El bloque más chico bajo el puntero se resalta con su nombre y se ve real a través del esqueleto;
  al tocarlo se abre el formulario con módulo (menú), pantalla (`h1`) y la **zona** como ruta de
  nombres («Tarjeta «Pagos» › Botón «Registrar pago»»), o «Toda la pantalla». El usuario solo escribe
  la observación; la captura es opcional (archivo o Ctrl+V, PNG/JPG ≤ 5 MB, bucket privado). Solo se
  guardan textos visibles, nunca el HTML ni valores de campos. V57 `reporte_observacion` (número
  `OBS-0001`, estado PENDIENTE → EN_REVISION → RESUELTO / DESCARTADO, respuesta). Tope de 30 por
  usuario y hora. Cada usuario ve sus reportes con estado y respuesta; ADMIN los revisa en
  Administración › Observaciones (cambio auditado en `log_cambios`) y los exporta a Excel con las
  columnas de la hoja de consolidación (N°, fecha, usuario, rol, módulo/pantalla, zona, descripción,
  estado, respuesta, ruta). Un elemento que no deba aparecer en el esqueleto lleva
  `data-esqueleto-ignorar`.

- **DEC-L103 — Puntualidad del proveedor contra la fecha comprometida de la OC (2026-11-27, v0.81.0).**
  Cierra PD-14. En el desempeño del proveedor (DEC-L069), «Entregas a tiempo» compara la primera
  recepción de cada OC con su **fecha comprometida** (`PlazoEntrega.fechaComprometida`: aprobación +
  días hábiles sin feriados de Perú o calendario, DEC-L089), por día en Lima: a tiempo si llegó ese
  día o antes. Las OC anteriores a DEC-L089 (sin plazo estructurado) siguen comparándose con el plazo
  de la cotización y el indicador se marca «Referencial» solo mientras haya alguna así
  (`Plazo.conFechaComprometida`). `HistorialComercialService.desempeno` lee una fila por OC y calcula
  en Java (los días hábiles no se pueden contar en SQL); se quitó el pendiente «Cumplimiento de fecha
  comprometida».

- **DEC-L102 — F-LOG-08: verificación de adquisiciones por orden de compra (2026-11-26, v0.80.0).**
  Logística entregó el formato F-LOG-08 v1 (aprobado el 29/01/2025). Es **uno por OC** y se habilita
  cuando la OC está aprobada, no anulada y se recibió todo lo que pasa por el almacén (los servicios y
  productos escritos a mano cuentan como recibidos, DEC-L080/L094). Logística (LOGISTICA/ADMIN) marca
  por línea **Y** (conforme) / **F** (no conforme): funcionalidad por testeo/muestreo y estándares
  F-LOG-04 pueden quedar en blanco (no aplica); especificaciones y condiciones siempre se marcan; más
  una observación por línea y la conclusión. Gerencia la ve sin editar. Tablas `verificacion_oc` y
  `verificacion_oc_item` (V56); `VerificacionOcService`. **Firmas por usuario**: `usuario.firma_key`
  (bucket privado, la sube ADMIN en la ficha del usuario, `FirmaUsuarioService`); el V°B° Logística
  es quien guarda la verificación y el V°B° del área solicitante o especialista se elige (sugerido: el
  solicitante del REQ si la OC atiende uno solo). El documento adjunto es **la propia OC**: su código
  y el enlace a su ficha en la plataforma. **Relación automática con las Notas de Inventario**: por las
  líneas de requerimiento que atiende la OC (directas o por necesidad del consolidado) y que despacha
  cada NI; la ficha de la OC lista sus NI y la de la NI descarga el F-LOG-08 (quien ve la nota lo
  descarga). El PDF (`PdfVerificacionOc`, sobre la base nueva `HojaPdf`) se archiva en el repositorio
  como `VERIFICACION_OC` (DEC-L091). Volver a guardar reemplaza las marcas y queda en `log_cambios`.

- **DEC-L101 — Correos a Logística al emitir y al aprobar un requerimiento (2026-11-26, v0.80.0).**
  Además de los aprobadores (DEC-L066), cada usuario activo con rol **LOGISTICA** recibe un correo
  cuando un REQ se envía a aprobación (`REQ_ENVIADO`) y cuando se aprueba (`REQ_APROBADO`), para
  anticiparse y atenderlo. Nunca a quien hizo la acción. `AvisosCorreo.reqEnviadoALogistica` /
  `reqAprobadoALogistica`; V56 amplía el check de `correo_saliente.event_type`.

- **DEC-L100 — ADMIN decide todo, también lo suyo (2026-11-26, v0.79.0).**
  Antes nadie decidía su propio requerimiento ni la OC que emitió, ni siendo ADMIN (DEC-L030,
  DEC-L061). Logística pidió que **ADMIN pueda hacer todo**: `AmbitoAprobacion.puedeDecidir`
  devuelve verdadero para ADMIN antes de mirar quién lo pidió, `AprobacionService.decidir` y
  `OrdenCompraService.listarPorAprobar`/`decidir` dejan pasar a ADMIN aunque sea el solicitante o
  el emisor, y el frontend (`Aprobaciones`, `CicloOrden`) le muestra sus propias OC por decidir.
  Para los demás roles la regla sigue igual: nadie aprueba lo suyo.

- **DEC-L099 — Caja chica: la factura solo como PDF o foto (2026-11-26, v0.79.0).**
  Logística pidió quitar el enlace: la factura de una compra de caja chica se adjunta siempre como
  archivo, **PDF, PNG o JPG** (JPG porque es el formato de las fotos del celular; WEBP sale). El
  formulario ya no tiene la opción «Enlace» y `CompraCajaChicaService.registrar` rechaza
  `facturaUrl` y exige el archivo; «Leer con OCR» acepta los mismos formatos. Las compras ya
  registradas con enlace (`evidence_url`) se siguen mostrando igual.

- **DEC-L098 — OCR de caja chica: tercera lectura con más contraste (2026-11-26, v0.78.0).**
  Logística notó que, a la vista, el comprobante se lee mejor con más contraste. Estirarlo sin
  recortar no cambia nada al binarizar (DEC-L097), pero **recortando** sí: `OcrExtractor.realzarContraste`
  lleva el 2 % más oscuro a negro y todo lo tan claro como la mediana (el papel) a blanco, y esa
  imagen se lee con umbral adaptativo como **tercera pasada** del modo reforzado (las tres se
  suman separadas por `\f`). En un PDF, esa pasada usa la página dibujada en gris por PDFBox
  (conserva mejor el trazo tenue que convertir la de color); las otras dos siguen sobre la de
  color. Con los ejemplos reales sumó la fecha del ticket térmico y el tipo «Boleta» de la boleta
  manual, sin perder nada de lo que ya se leía. La lectura tarda unos 6 a 9 s.

- **DEC-L097 — OCR de caja chica afinado con comprobantes reales (2026-11-26, v0.77.0).**
  Logística probó un ticket térmico tenue (factura electrónica) y una boleta manual fotografiada
  junto a su OC. (1) `OcrExtractor` lee el PDF **página por página**: la que tiene texto se lee
  tal cual y la escaneada pasa por OCR (antes, si alguna página tenía texto, las fotos se
  ignoraban); renderiza a 300 DPI y separa páginas y pasadas con `\f`. (2) Para caja chica
  (`extraerTexto(..., reforzado)`) cada imagen se lee **dos veces**, con umbral global y con
  umbral adaptativo de Leptonica (`thresholding_method=1`): el adaptativo rescata el texto tenue
  de los tickets pero ensucia las fotos, así que se suman las dos lecturas. Estirar el contraste
  no cambiaba nada (el umbral de Otsu es invariante) y se descartó. (3) `ComprobanteOcrParser`:
  el RUC debe pasar el **dígito verificador** de SUNAT y no parecerse (≤ 3 dígitos distintos) a
  uno del grupo, así el RUC del cliente mal leído no pasa por emisor; el proveedor se busca en el
  membrete **hasta la etiqueta del cliente** (aunque se lea "CUENTE"/"CLENTE") y acepta el "De:"
  de las boletas de persona natural; el tipo sale solo del **título** del comprobante, no de una
  mención suelta; en la serie, O/I/L tras la letra son 0/1 (FO02 → F002); el total es el último
  importe de la línea de su etiqueta (aunque "S/" se lea "5/"), y "PRECIO TOTAL" cuenta; la línea
  pierde el código del proveedor y la unidad final; fecha "FECHA ddmmaaaa" sin barras.

- **DEC-L096 — Caja chica: solo boleta o factura, factura fija y sin nota (2026-11-26, v0.76.0).**
  Ajustes de Logística a DEC-L095. (1) El comprobante de una compra nueva es **solo boleta o
  factura** (`CompraCajaChicaService.TIPOS`; el check de la BD sigue aceptando ticket, recibo y
  otro de registros anteriores, que conservan su etiqueta en la lista); el OCR ya no propone
  ticket ni recibo. (2) La columna de la factura ya no se desplaza con la página: mide lo mismo
  que Comprobante + Lo comprado y la vista previa ocupa ese alto. (3) Se quita la **nota** del
  formulario (la API la sigue aceptando). "Número" es el correlativo que va después de la serie
  (en F001-00012345, el número es 00012345).

- **DEC-L095 — Caja chica: factura al lado del formulario y lectura por OCR (2026-11-26, v0.75.0).**
  Pedido de Logística (boceto). "Registrar compra" se parte en dos: a la izquierda el formulario
  y a la derecha la factura con su vista previa (imagen o PDF, sin subirla todavía). El botón
  **Leer con OCR** manda el archivo a `POST /api/caja-chica/compras/leer` (`LecturaComprobanteService`,
  el mismo Tesseract local de las cotizaciones; no guarda nada) y `ComprobanteOcrParser` devuelve
  solo lo que reconoce con seguridad: tipo, serie-número, RUC y razón social del emisor (nunca los
  del grupo, que figuran como cliente), fecha de emisión (no futura ni de hace más de 2 años),
  total y las líneas cuyo cálculo cuadra (cantidad entera × precio = importe; si los precios
  vienen sin IGV y con IGV suman el total, se pasan con IGV). Lo que no lee queda vacío: una
  factura ilegible no es un error, se completa a mano. Lo llenado se marca en verde; las líneas
  solo se reemplazan si estaban en blanco, y sin detalle se llena al menos el total en una
  línea. Con enlace no hay OCR.

- **DEC-L094 — OC: producto escrito, descripción editable, sin pie, pago con enlace y sin paso de liberación (2026-11-26, v0.74.0).**
  Pedidos de Logística. (1) **OC directa**: cada línea de producto se elige del catálogo y su
  **texto en la OC se puede editar** (`orden_item.description`, que el PDF usa siempre); si el
  producto no está en el catálogo se **escribe a mano** con su unidad
  (`CrearOrdenDirectaRequest.Linea.uomId`): queda **solo como texto en la OC**, sin SKU, no entra
  al stock ni al kardex y el almacén no lo recibe (como un servicio, pero con su unidad en vez
  de "SERV"). Es una excepción consciente a la regla de DEC-L093: solo lo que tiene SKU pasa por
  el stock. (2) El PDF de la OC (F-LOG-09) **ya no lleva el pie** "F-LOG-09 v1 · Generado el … por
  …" (solo el número de página; el formato ya figura en la cabecera). (3) **Registrar pago pide
  enlaces**, no archivos: constancia (`constanciaUrl`) y, en el pago final, número y enlace de la
  factura (`facturaUrl`); cada enlace queda como `documento` con `file_url` = la URL (visible en
  Documentos de la OC y en el Repositorio). La API sigue aceptando ids de documentos subidos.
  (4) **La liberación deja de ser un paso**: al aprobarse (o al emitirse la OC directa, que sale
  aprobada) la OC queda liberada (`OrdenCompraService.liberarAlAprobar`) y el almacén ya puede
  recibir; V55 libera las aprobadas que esperaban. El endpoint `/liberar` queda por
  compatibilidad y la acción `LIBERAR_OC` de la bandeja ya no aparece.

- **DEC-L093 — Ajustes de Logística: justificación opcional, cotizar primero, envío con ticket y kardex de la entrega directa (2026-11-26, v0.73.0).**
  Pedidos de la encargada de Logística. (1) La **justificación del requerimiento es opcional**
  (V54 quita el NOT NULL; en blanco se guarda nula). (2) La siguiente acción **Cotizar** de un
  requerimiento abre Compras con la elección de proveedores (`/compras?pedir=<consolidados>`), no
  el comparativo: primero se pide la cotización y después se comparan. (3) **Nota de Inventario:
  de picking pasa directo a envío**; el embalaje deja de ser un paso (su endpoint queda por
  compatibilidad) y **registrar envío pide solo el enlace del ticket** (`envio.ticket_url`, V54,
  obligatorio; modalidad por defecto AGENCIA, fecha hoy; el resto queda opcional en la API).
  (4) **Compras**: un consolidado EN_COTIZACION se puede volver a pedir a **otros** proveedores
  (antes: "ya tiene solicitud de cotización"); nunca se repite el par consolidado–proveedor de
  una RFQ no cerrada, y los candidatos ya no listan a quien ya se le pidió. (5) **Regla de
  Logística: toda compra entra al stock y luego sale**, aunque el proveedor entregue directo al
  proyecto: la entrega directa (DEC-L084) deja en el kardex del almacén central una ENTRADA y
  una SALIDA por lo aceptado (referencia RECEPCION, saldo neto cero); el kardex ordena la
  entrada antes que la salida del mismo instante.

- **DEC-L092 — Caja chica como módulo propio (2026-11-26, v0.72.0).**
  Reunión con Logística. La caja chica deja de ser una ruta dentro del requerimiento
  (DEC-L054) y pasa a ser un **módulo independiente** (`/caja-chica`, menú Solicitudes, todos
  los roles): el solicitante **registra lo que su proyecto compró** con la caja chica de un
  CECO suyo (`usuario_ceco`; LOGISTICA/ADMIN, cualquiera), con fecha (no futura),
  comprobante (factura, boleta, ticket, recibo u otro; la factura exige RUC), proveedor y
  líneas libres o del catálogo (`caja_chica_compra` + `caja_chica_compra_linea`, V53, código
  `CCH-...`). La **factura es obligatoria**: foto o PDF (documento `COMPROBANTE_CAJA_CHICA`) o
  enlace http(s) (`evidence_url`); la BD lo exige con un check. **Sin revisión**: la compra
  queda REGISTRADA; el dueño o LOGISTICA/ADMIN pueden anularla con motivo (auditado), y un
  mismo comprobante (RUC o proveedor + tipo + serie + número) no se registra dos veces.
  **Consolidado** (`GET /api/caja-chica/consolidado` y su Excel, una fila por línea): gasto en
  soles por CECO, mes y solicitante con su detalle, por periodo AAAA-MM (hasta 24 meses) y
  empresa; LOGISTICA, GERENCIA y ADMIN ven todo; el APROBADOR, los CECOs que aprueba o suple
  (DEC-L087). Las facturas aparecen en Documentos (DEC-L091). En el requerimiento se quitan
  la cantidad y la nota de caja chica, y en Compras la pestaña Caja chica y la ruta "Caja
  chica del proyecto" de Necesidades: el faltante de un REQ aprobado va siempre a compra
  (el código heredado de DEC-L054 queda solo para datos anteriores; en producción no había).

- **DEC-L091 — Repositorio de documentos por tipo, empresa y mes (2026-11-25, v0.71.0).**
  Observación 9 de Logística. Los PDF oficiales que genera el ERP se **archivan una vez**
  en el bucket privado, en `repositorio/<TIPO>/<EMPRESA>/<AAAA-MM>/<código>.pdf`
  (`repositorio_documento`): el requerimiento al aprobarse, la OC al aprobarse (con
  firmas) y la Nota de Inventario al emitirse y, si se anula, también su versión anulada
  (`-ANULADA`). Lo hace `ArchivadorDocumentos`, una tarea cada 3 minutos que recupera lo
  pendiente (un fallo del almacenamiento se reintenta solo, y no frena la acción del
  usuario); el PDF se genera como lo vería quien hizo la acción (su nombre va en el pie).
  La pantalla **Documentos** (`/documentos`, `RepositorioService`, una consulta) junta esas
  copias con lo que ya se sube: constancias y facturas de pago, guías, comprobantes de caja
  chica y documentos de proveedores con su vencimiento; filtra por mes, tipo, empresa y
  texto, y baja en ZIP (carpetas tipo/empresa/mes) los PDF archivados del filtro (hasta 300).
  Solo LOGISTICA, GERENCIA y ADMIN. La empresa de la OC y la NI es TDEM (DEC-L086); la del
  requerimiento, la de su CECO. `V52__repositorio_documentos.sql`.

- **DEC-L090 — Un usuario, una sesión (2026-11-25, v0.70.0).**
  Pedido del usuario: si dos personas comparten usuario, la auditoría no distingue quién
  hizo qué y se burlan controles como "nadie aprueba lo propio". Cada ingreso genera una
  sesión nueva (`usuario.session_id`, claim `sid` del JWT); `JwtAuthFilter` y el
  handshake del WebSocket rechazan los tokens de otra sesión (vía `AccesoVigente`, cuya
  caché se invalida al ingresar) y responden `401` con `code = SESION_REEMPLAZADA`
  ("Tu sesión se abrió en otro dispositivo."). Al ingresar se publica `/user/queue/sesion`
  y las pantallas abiertas con otra sesión se cierran al instante; el login muestra el
  motivo. Cerrar sesión rota la sesión a un valor que ningún token tiene (el token
  cerrado deja de servir aunque se haya copiado). Los tokens previos al cambio (sin `sid`)
  valen hasta vencer o hasta que el usuario vuelva a ingresar. `V51__sesion_unica.sql`.

- **DEC-L089 — Plazo y lugar de entrega estructurados, factura en el pago final y documentos de la OC (2026-11-25, v0.69.0).**
  Observaciones 7 y 8 de Logística en la marcha blanca.
  - **Plazo**: `orden_abastecimiento.delivery_days` (1–365) + `delivery_day_type`
    (`HABILES` sin fines de semana ni feriados de Perú, como `SlaAtencion`, o
    `CALENDARIO`), obligatorio en la OC directa y al editar condiciones. `delivery_term`
    sigue guardando el texto ("5 días hábiles") para el F-LOG-09 y las OC anteriores.
    La OC por cotización toma los días cotizados como hábiles (se ajusta antes de
    aprobar). **Fecha comprometida** (`PlazoEntrega.fechaComprometida`) = aprobación de
    la OC + plazo; resuelve PD-14 para las OC nuevas (el desempeño del proveedor la usa, DEC-L103).
  - **Lugar**: lista `punto_entrega` (tabla del diseño original, sin uso hasta ahora):
    arranca con el almacén central de TDEM y Logística agrega direcciones desde la misma
    OC ("Agregar dirección"); la OC guarda el punto y su texto en `delivery_location`.
    La OC por cotización usa por defecto el almacén central.
  - **Factura**: el pago **final** (PAGADO) exige el número (serie-número, p. ej.
    F001-123) y el archivo (`documento` tipo `FACTURA_PDF`); en el anticipo es opcional
    (decisión del usuario). `orden_abastecimiento.invoice_number` / `invoice_document_id`.
    Cada constancia y factura se liga a la OC en `documento_relacion` (entidad `ORDEN`),
    así la constancia del anticipo no se pierde al pagar el saldo.
  - **Documentos relacionados** (`DocumentosOrdenService`, una consulta): pagos, guías,
    recepciones y Notas de Inventario de los requerimientos de origen, con enlace al
    archivo o a su pantalla. Solo lectura; los archivos privados no se exponen.
  - `V50__plazo_lugar_factura_oc.sql`.

- **DEC-L088 — Anular una Nota de Inventario con motivo (2026-11-25, v0.68.0).**
  Observación de Logística en la marcha blanca. Se anula solo mientras la nota está
  EMITIDA y **sin envío registrado** (lo despachado no salió del almacén); con envío,
  lo que corresponde es la recepción en destino y la devolución (DEC-L063). Solo
  LOGISTICA/ADMIN, con motivo obligatorio (5–500 caracteres) auditado en `log_cambios`.
  - Efecto: cada línea vuelve al stock con un movimiento `DEVOLUCION` (referencia a la
    salida, mismo costo) y lo despachado vuelve a `RESERVADA` para su item (reserva más
    reciente primero, partida si sobra), así que reaparece en Por despachar.
  - La nota y su salida quedan `ANULADA` y **siguen en la lista** con su estado, motivo
    y fecha (`nota_inventario.annulled_at/by`, `annulment_reason`). Lo despachado de
    salidas anuladas no cuenta en Bandeja, Demanda, Tracking ni Ventas.
  - No hay borrador editable: la nota nace EMITIDA desde el despacho; corregirla es
    anularla y volver a despachar. `V49__anular_nota_inventario.sql`.

- **DEC-L087 — Suplente del aprobador por CECO (2026-11-25, v0.68.0).**
  Pedido de Logística: un aprobador y un suplente por CECO. `ceco.backup_approver_user_id`
  (distinto del aprobador, check en BD). El suplente decide, ve en Aprobaciones y recibe
  los mismos correos que el aprobador (`AmbitoAprobacion`, `AvisosCorreo`); no se le
  reasignan los pendientes: deciden ambos. Gerencia y Admin siguen siendo el respaldo
  general. Se asigna desde la ficha del usuario en Administración ("Suplente del
  aprobador en", `PUT /api/admin/usuarios/{id}/cecos-suplente`), auditado
  `ASIGNAR_SUPLENTE`; la tabla de CECOs muestra la columna Suplente. Solo aplica a
  requerimientos (los presupuestos siguen con el aprobador del CECO). `V48__suplente_aprobador_ceco.sql`.

- **DEC-L086 — TDEM es la empresa central: compra para las tres y vende a GOYDEL y METRIN (2026-11-25, v0.67.0).**
  Regla del usuario antes de la marcha blanca (proyecto ATC PIURA de GOYDEL): el
  ERP es de tres empresas, pero quien compra es TDEM, y TDEM le vende a las otras dos.
  - **Empresa central** = la dueña del almacén central (`AlmacenCentral.empresa()`,
    DEC-L045): TDEM. No hay una bandera nueva.
  - **Compras a nombre de TDEM**: el faltante de cualquier REQ entra al consolidado
    ABIERTO de **TDEM** + SKU + unidad, así que lo que piden TDEM, GOYDEL y METRIN
    del mismo producto se compra junto. La RFQ y la OC salen de TDEM (siguen al
    consolidado). La necesidad conserva la empresa de su REQ y la OC sigue
    repartiéndose a los CECOs de origen. La **OC directa** sale siempre de TDEM: el
    formulario ya no pide empresa y acepta CECO y REQ de cualquiera de las tres (si
    vienen ambos, deben ser de la misma empresa).
  - **Nota de Inventario de TDEM**: un solo correlativo `NI-<n>-TDEMSRL` (antes uno
    por empresa del REQ). La salida y el kardex siguen registrando la empresa del REQ.
  - **Venta**: lo que va a un CECO de GOYDEL o METRIN es venta de TDEM a esa empresa,
    al **precio de venta vigente de esa empresa** (`precio_venta_producto`, DEC-L035),
    congelado al despachar (`salida_item.sale_unit_price`, `nota_inventario.sale_company_id`
    y `total_sale_value`) o al recibir la entrega directa (`recepcion_item.sale_unit_price`).
    Sin precio vigente se despacha igual y la línea queda "sin precio" (nunca se
    inventa). A un CECO de TDEM no es venta. La Nota de Inventario (pantalla y PDF)
    muestra "Vendido a" y valoriza al precio de venta.
  - **Reporte**: Inicio › pestaña **Ventas** (`VentasService`, una consulta que devuelve
    JSON, + Excel) por empresa, mes y CECO; cuenta lo despachado menos lo devuelto al
    almacén y lo entregado directo por el proveedor. Solo LOGISTICA, GERENCIA y ADMIN
    (no el aprobador de CECO). La facturación entre empresas se hace fuera del ERP con
    ese reporte; no hay documento de venta interna.
  - **Consecuencias**: el presupuesto toma el último costo de compra del grupo (ya no
    filtra por la empresa de la OC); Gasto (DEC-L083) es lo que compra TDEM y su reparto
    por CECO sigue mostrando para qué proyecto fue. Los datos de empresa (dirección,
    firmas) que salen en la OC y la Nota de Inventario son los de TDEM.
  - `V47__venta_tdem_empresas.sql`. Tests: `VentaInternaTest`,
    `ConsolidacionComprasTest.tdemCompraParaLasTresEmpresasEnUnSoloConsolidado`, `OrdenDirectaTest`.

- **DEC-L085 — Carga inicial del almacén y del catálogo desde el sistema anterior (2026-11-23).**
  - Fuente: el reporte de Logística `stock_minimo_TDEM_GOYDEL_2026-01-01_2026-11-20.csv`
    (917 filas, códigos antiguos A0xxx de TDEM y GOYDEL). Lo procesa
    `scripts/carga_inicial_stock.py` (no toca la BD: genera la propuesta, la
    plantilla de Stock › Carga y un SQL idempotente de alta y precios).
  - Reglas del usuario: **un solo almacén** (TDEM y GOYDEL se consolidan en un
    producto); stock actual = stock contado; **cantidad a pedir = stock
    mínimo**; **precio unitario = precio de venta del catálogo** para TDEM,
    GOYDEL y METRIN, el mayor si las tallas o filas de un producto difieren
    (no es costo de compra: los presupuestos siguen con la última OC);
    costo de compra se ignora; **cada logo es otro producto**; **la marca
    no cambia el producto**.
  - Cruce: (1) correlativo, el código TDEM (o GOYDEL si coincide) contra el
    `legacySku` de la base de la V38.7, verificando la descripción (el mismo
    código puede ser otro artículo en cada empresa); (2) nombre, cuando todas
    las palabras del producto del catálogo están y lo que sobra es solo la
    marca o el modelo al final (sin números ni logo). Medida, color y logo
    distintos nunca cruzan.
  - El maestro de Jonathan llegaba hasta el A0833: lo demás se creó como
    **producto nuevo** (341, nombre sin marca ni modelo, tallas como
    variantes TALLA, subfamilia del producto más parecido o de la familia
    del Excel, SKU con el correlativo de la subfamilia como
    `MaestroService`, unidad UND/PAR del Excel y ND en el resto), más 2
    tallas en productos existentes. Altas auditadas `ALTA_CARGA_INICIAL`;
    precios auditados `PRECIO_VENTA` a nombre de Logística.
  - Resultado en producción: 931 productos, 1.176 variantes, 616 precios por
    empresa. El stock y los mínimos (839 variantes) los subió Logística en
    Stock › Carga con `CARGA_STOCK.xlsx` (INV-1: 316 ajustes, 757 mínimos).
  - Unidad de medida (`unidades_existentes.sql`): los productos del catálogo
    que estaban en ND toman la del reporte (UND/PAR, la más frecuente); 305
    actualizados, auditados `UNIDAD_CARGA_INICIAL`. Quedan en ND los que el
    reporte no trae y los de unidades que el sistema no tiene (KIT, PZA...).
  - Proveedores por producto: los productos nuevos se asocian a los
    proveedores habilitados por las familias del catálogo que atienden
    (`proveedor_categoria`, mismo criterio que la carga del 2026-11-20).
    762 de 931 productos tienen proveedor; los 169 restantes son de rubros
    sin proveedor registrado (oficina, construcción, aseo, muebles,
    vehicular, agregados): no se asocian proveedores de servicios.
  - Antes de arrancar se borraron los datos de prueba (7 requerimientos, 5
    OC, sus RFQ, cotizaciones, consolidados, aprobaciones y documentos),
    con respaldo en `.logistica-migracion/respaldo_datos_prueba_2026-11-23.json`.
    Se conservó el presupuesto PRE-00001 (borrador de un usuario real).

 — Entrega directa del proveedor al CECO (2026-11-23, v0.66.0, ALM-04 de la V38.7).**
  - La V38.7 solo la deja "pendiente", sin diseño. Decisiones del usuario:
    **no pasa por el kardex** (el stock central no se mueve, como la caja
    chica del proyecto); registran la recepción **Logística, Gerencia, Admin
    y también el dueño del requerimiento**; **una recepción por CECO**
    repartiendo según los requerimientos; **guía de remisión obligatoria**
    (resuelve PD-02 solo para la entrega directa).
  - La OC lleva `orden_abastecimiento.direct_delivery` (V46). Se marca en las
    condiciones mientras espera aprobación (DEC-L079) o al crear una OC
    directa (DEC-L080, exige CECO); aprobada, ya no cambia. Al marcarla,
    `DestinosEntrega` reparte cada línea de producto entre las necesidades de
    compra de su consolidado (mismo orden que la recepción en almacén); si
    sobran unidades sin requerimiento, no puede ser de entrega directa. Una
    OC directa sin requerimiento va entera al CECO de la orden.
  - La recepción reutiliza `recepcion`/`recepcion_item`: sin almacén y con
    `destination_ceco_id`, constancia (`conformity_url` o `document_id`) y,
    por línea, `request_item_id` + `need_id`. Así el saldo de la OC, la guía
    única (proveedor + serie + número) y las incidencias son las mismas. Sigue
    exigiendo la OC aprobada y liberada (DEC-L061). El almacén y la carga
    masiva rechazan una OC de entrega directa.
  - **Solo cuenta lo aceptado**: lo que llega mal se registra como incidencia
    (faltante, daño, producto errado) y queda pendiente para que el
    proveedor lo reponga; no hay cuarentena porque no hay almacén.
  - Lo entregado directo suma en la atención del REQ (`AtencionCalculator`),
    la Bandeja (avance, compra pendiente y la acción "Recibir en proyecto" del
    dueño), Mi resumen, el cumplimiento del presupuesto, el despacho, el
    Tracking (hitos, una fila por recepción y su historial) y el dashboard
    (A tiempo y la matriz ABC, que pasa a ser "despachado o entregado directo").
  - Pantallas: la recepción de la OC muestra el formulario por CECO; el
    detalle del REQ trae la tarjeta "Entrega directa en proyecto" con el avance,
    el formulario (lo que el usuario puede recibir) y el historial.
  - v0.66.1 (decisión del usuario): en pantalla se dice "proyecto", no "obra"
    ("Recibir en proyecto", "Entrega directa en proyecto"); la acción de la
    Bandeja es `RECIBIR_EN_PROYECTO`.

- **DEC-L083 — Dashboard con pestañas Proceso, Demanda y Gasto (2026-11-23, v0.65.0).**
  - Cierra el Lote 19 (dashboard). Decisiones del usuario: el dashboard
    operativo de la V38.7 (`dashboard-operativo.js`) va como pestaña de Inicio
    junto al de DEC-L020, no como entrada nueva del menú; se agregan los
    indicadores que la V38.7 dejaba "pendientes de información" que sí se
    pueden calcular (cumplimiento del plazo, gasto por empresa/CECO, matriz
    ABC); lo ven los mismos roles de antes (LOGISTICA, ADMIN, APROBADOR,
    GERENCIA, todas las empresas).
  - Período (30/90/365 días) y empresa valen para las tres pestañas; la familia
    del maestro solo para Demanda. La V38.7 filtra por fechas desde/hasta: se
    mantienen los períodos del Inicio. El filtro "Origen" (REAL/DEMO) de la
    V38.7 no aplica: aquí todo es dato real. Cada pestaña es una consulta que
    devuelve JSON (`DashboardService`, `DemandaService`, `GastoService`) y solo
    se pide la visible; `FiltrosDashboard` valida rol y filtros.
  - **Proceso**: "A tiempo" = REQ completados en el período cuya entrega llegó
    a su fecha requerida (`required_date`, DEC-L068), separado en "desde
    stock" (sin necesidad de compra) y "con compra"; la entrega es el último
    envío recibido en destino **o la caja chica del proyecto regularizada**
    (como `AtencionCalculator`; también cambia el ciclo completo). "Fuera de
    plazo" = abiertos con la fecha requerida vencida. El tiempo de respuesta de
    proveedores pasa al detalle de su tarjeta.
  - **Demanda** (V38.7): líneas de REQ enviados (no BORRADOR) por fecha de
    envío; por familia, mes, top 10 productos y estado; detalle con las
    últimas 100 líneas y Excel con todas (`GET /api/dashboard/demanda/excel`,
    columnas de la V38.7 + CECO). Matriz ABC de **lo despachado del almacén**
    en el período, valorizado al último costo neto (sin IGV) de una OC en soles
    aprobada de cada producto: A hasta el 80% del valor acumulado, B hasta el
    95%, C el resto (se decide por lo acumulado antes del producto). Los
    productos sin compra en soles quedan fuera y se cuentan aparte; la caja
    chica del proyecto no entra (no pasa por el almacén).
  - **Gasto**: OC aprobadas en el período (`approved_at`), no anuladas, sin
    IGV (VALOR TOTAL, DEC-L079) y siempre por moneda. Por empresa, mes, CECO
    (top 10), familia (top 10; líneas sin producto = "Servicios") y
    proveedor (top 8). El CECO de una línea es el de su REQ; si viene de un
    consolidado se reparte en proporción a sus necesidades de compra; si no,
    el CECO de la OC directa o "Para stock".
  - Gráficos en un solo tono de la marca (magnitud); la matriz ABC usa el
    mismo azul de oscuro a claro porque es un orden, no tres identidades.

- **DEC-L082 — Logística elige a qué proveedores pedir cada cotización (2026-11-20, v0.64.0).**
  - Decisión del usuario: los proveedores se asocian a los productos por las
    familias del catálogo que atienden (carga inicial desde las categorías de
    los módulos de TDEM y GOYDEL), y al pedir cotización Logística marca a
    cuáles. Antes se armaba una solicitud para cada proveedor habilitado del
    producto, lo que con la asociación por familia serían decenas.
  - `POST /api/compras/consolidados/candidatos` lista los habilitados de los
    consolidados elegidos (primero los que cubren más productos, luego los
    críticos); `PrepararSolicitudesRequest.supplierIds` restringe a los
    elegidos y exige que cada producto quede con al menos uno. Sin
    `supplierIds` se comporta como antes.
  - Críticos (decisión del usuario): la hoja de categorías críticas del Excel
    marca todas como "TRI NORMA", así que se tomaron las que tocan seguridad:
    EPP, calzado, uniforme, arnés, herramienta, equipos eléctricos, equipo de
    seguridad y servicios de calibración.

- **DEC-L081 — Empresa del proveedor (2026-11-20, v0.64.0).**
  - `proveedor.company_id` (V45): en qué empresa se registró. Filtra la
    pantalla de Proveedores y sus indicadores; **no restringe compras**.
  - Carga inicial (decisión del usuario): los repetidos en los módulos de TDEM
    y GOYDEL quedan en TDEM, con los datos de TDEM (se revirtieron las
    categorías de GOYDEL que se les habían sumado); solo los que venían
    únicamente de GOYDEL son de GOYDEL. Un proveedor nuevo es de TDEM si no
    se indica otra.

- **DEC-L080 — Orden de compra directa (2026-11-20, v0.63.0).**
  - Decisión del usuario: Logística puede emitir una OC sin solicitud de
    cotización, con productos del catálogo y/o servicios (texto libre). Sale
    aprobada, sin pasar por Gerencia: la emite quien decide compras. CECO y
    requerimiento son referencias opcionales.
  - `order_type = 'OC_DIRECTA'`, `quotation_id` nulo (V44; un check exige
    cotización a la `OC_NORMAL`). Una línea de servicio es un `orden_item` sin
    producto. `services_only` marca la orden que solo trae servicios.
  - Los productos siguen el camino de siempre (liberar → recepción en el
    almacén central) y entran como **stock libre**: no reservan para el
    requerimiento de referencia, que es solo informativo (aparece en la orden
    por `OrigenCompras`, no en el tracking ni en la atención del REQ).
  - Los servicios nunca pasan por el almacén (recepción, carga masiva y "por
    recibir" los excluyen). Una orden solo de servicios no se libera y queda
    `CERRADA` al registrar su pago `PAGADO`.
  - El PDF es el mismo F-LOG-09 (DEC-L079); las líneas de servicio salen con
    UM "SERV". Las condiciones se fijan al emitir (no pasa por `POR_APROBAR`).

- **DEC-L079 — Orden de compra con el formato F-LOG-09 (2026-11-20, v0.62.0).**
  - Decisión del usuario: la OC sale idéntica al formato F-LOG-09 v1 del sistema
    de gestión (código, versión 1, aprobado el 29/01/2024): cabecera con logo,
    RUC/dirección/teléfono de la empresa, proveedor y condiciones, detalle
    CÓDIGO/DESCRIPCIÓN/UM/CANTIDAD/VALOR UNITARIO/SUBTOTAL, VALOR TOTAL + IGV +
    PRECIO TOTAL, cuentas de depósito y de detracción del proveedor (DEC-L078),
    especificaciones adicionales, las dos condiciones adicionales fijas y los
    V°B° de Gerencia (Gerente General) y Logística (Gestor de Compras).
    GOYDEL y METRIN usan el mismo formato con sus propios datos.
  - IGV elegido en cada OC (`orden_abastecimiento.tax_mode`, V43): `MAS_IGV`
    (precios sin IGV, +18%; por defecto), `IGV_INCLUIDO` (se desglosa hacia
    atrás) o `NO_AFECTO`. `subtotal` = VALOR TOTAL, `tax_amount` = IGV,
    `total` = PRECIO TOTAL (`ImpuestoOrden`). Las OC previas quedan
    `NO_AFECTO` para no cambiar sus totales. El historial comercial del
    proveedor suma `total`, es decir, con IGV.
  - Logística edita IGV, plazo de entrega (sale del plazo de la cotización),
    lugar de entrega y especificaciones solo mientras la OC está
    `POR_APROBAR`: Gerencia aprueba el documento final.
  - Firmas escaneadas por empresa (no por usuario): el formato nombra cargos
    fijos. Se suben en Administración › Empresas junto con razón social,
    RUC, dirección, teléfono y logo; las imágenes van al bucket **privado**
    (DEC-L071) y la BD guarda solo la clave. Las firmas se estampan **solo si
    la OC está aprobada**; por aprobar dice "BORRADOR - PENDIENTE DE
    APROBACIÓN" y anulada "ORDEN ANULADA - SIN VALIDEZ". TDEM tiene además el
    logo del formato incluido en la aplicación como respaldo.
  - Maqueta propia (`documentos/PdfOrdenCompra`), no la corporativa: el formato
    es una grilla con bordes; la tabla salta de página repitiendo la cabecera.
  - Pendiente (v0.63.0): OC directa (servicios y productos sin RFQ).

- **DEC-L078 — Cuentas bancarias del proveedor (2026-11-20, v0.61.0).**
  - Decisión del usuario: el sistema guarda las cuentas bancarias de cada
    proveedor (para pagar y para la detracción), y se cargan las que ya tenía
    TDEM en su módulo de proveedores de Google Sheets.
  - Tabla `proveedor_cuenta_bancaria` (V42): banco, tipo (ahorros, corriente,
    detracción u otra), moneda, número, CCI y si es la principal (una sola por
    proveedor). Única por proveedor + banco + número.
  - **Dato sensible:** solo Logística y Admin (`AccesoProveedores`). No sale en
    `GET /api/proveedores`, ni en la ficha general, las cotizaciones o el enlace
    público. La auditoría (`log_cambios`) guarda el número y el CCI
    **enmascarados** (`****1234`), nunca completos.
  - Ficha del proveedor → pestaña "Cuentas bancarias" (agregar, editar,
    quitar con confirmación). Endpoints `/api/proveedores/{id}/cuentas-bancarias`
    y `/api/proveedores/cuentas-bancarias/{cuentaId}`.

- **DEC-L077 — PYC trabaja sobre todos los CECOs de las 3 empresas (2026-11-20, v0.60.0).**
  - Decisión del usuario: PYC no necesita CECOs asignados; ve todos los CECOs
    y presupuestos de TDEM, GOYDEL y METRIN.
  - `PresupuestoService`: PYC (sin Logística) lista todos los periodos y
    presupuestos, habilita, cierra y fija el control de cualquier CECO activo,
    y redacta en cualquiera. El Excel de cumplimiento también vale en todos.
  - **Decidir no cambia**: aprobar, observar y anular un presupuesto siguen
    siendo del aprobador copiado y de la Gerencia en su ámbito real. Una
    cuenta con PYC y Gerencia no aprueba todos los presupuestos por ser PYC.
  - `PrecioPlazoService`: PYC registra precios de venta en las 3 empresas.
  - Los CECOs asignados a un PYC solo le sirven para pedir, si además es
    Solicitante. En Administración, la pestaña PYC muestra "Todos los CECOs".

- **DEC-L076 — Resumen del solicitante y avisos solo por la plataforma (2026-11-19, v0.59.0).**
  - Decisión del usuario: quien pide ve el resumen de todo lo que pidió, y se
    entera de los cambios de estado de sus requerimientos **solo por la
    plataforma**, ya no por correo.
  - Resumen ("Mis requerimientos", Inicio de quien no tiene dashboard):
    `GET /api/requerimientos/mi-resumen` (`ResumenSolicitanteService`, una
    consulta JSON, siempre del usuario que consulta). Conteo por estado
    agrupado (por corregir o enviar, por aprobar, en atención, entregados),
    unidades entregadas de las pedidas (sin borradores ni rechazados;
    entregado = aceptado en destino + caja chica del proyecto regularizada),
    lo que más pide (top 5) y sus últimos 6 requerimientos con su avance.
  - Avisos: tabla `notificacion` (V41) y `notificaciones/AvisosPlataforma`. Se
    crea en la transacción de la acción y se envía en vivo
    (`/user/queue/notificaciones`) después del commit; nunca a quien hizo la
    acción. Eventos: aprobado, observado (con el motivo), rechazado, entrega
    parcial, atendido por completo, despachado y recepción registrada.
  - Campana en el menú (y en la barra del celular) con el número de no leídas
    y un panel con los últimos 40; abrir uno lo marca como leído y abre el
    requerimiento. El aviso en vivo (`Toast`) usa la misma notificación.
    `GET /api/notificaciones`, `POST /{id}/leida` y `/leidas`, solo las
    propias.
  - `AvisosCorreo` deja de enviar al solicitante (decisión, despacho y
    recepción). Siguen los correos a los aprobadores (por aprobar y
    recordatorio de las 8:00, DEC-L066).

- **DEC-L075 — Código de variante según el tipo de atributo (2026-11-19, v0.58.0).**
  - Decisión del usuario: al sugerir o crear un producto con atributo, el
    código de la variante sigue una nomenclatura por tipo (antes era el valor
    pegado tal cual: "AZUL MARINO" → `-AZULMARINO`).
  - Regla (`maestro/NomenclaturaVariante`): variante = SKU + "-" + prefijo +
    valor. Talla sin prefijo, como el catálogo sembrado (`EP01027-L`,
    `EP02010-42`); Clase `C` (`EP04002-C0`); Color `CL` (`-CLAZUL`); Modelo
    `M` (`-MXR200`); Otro `OT` (`-OT12`). Sin atributo, `-00`.
  - Del valor quedan letras y números sin tildes; si repite el nombre del tipo
    ("Color azul", "Clase 2", "C0") esa palabra se quita para no duplicar el
    prefijo. Código de hasta 20 caracteres (`attribute_code`); si no cabe, se
    pide abreviar.
  - Vale para el alta directa, para agregar una variante y para la solicitud del
    solicitante (se valida al enviarla). `CLASE` pasa a ser un tipo elegible
    (V40 amplía el check de `solicitud_maestro_producto`). Las 725 variantes
    sembradas no cambian.
  - El formulario muestra el código mientras se escribe
    (`components/maestro/atributos.codigoAtributo`, misma regla que el backend).
  - El stock en el formulario de requerimiento queda como está (DEC-L059):
    quien solo pide ve "Con stock"/"Sin stock"; Logística y Admin, la cantidad.

- **DEC-L074 — Guardados con menos idas a la BD (2026-11-19, v0.57.0).**
  - Problema: los ids se asignan a mano (`UUID.randomUUID()`), así que
    `save()` de Spring Data no sabía que la entidad era nueva y hacía `merge`:
    un SELECT por id antes de cada INSERT. Y sin lotes, cada fila era su propia
    ida y vuelta. Aprobar un REQ de 10 ítems costaba unas 105 idas a la BD
    con el almacén central bloqueado.
  - `repository/RepositorioBase` (base de todos los repositorios vía
    `JpaConfig`): `insertar` / `insertarTodos` hacen `persist` directo. Se usa
    **solo** al dar de alta una entidad recién creada con `new`; para
    modificar, `save` sigue igual. Cambiados los 39 sitios de alta.
  - `application.yml`: `hibernate.jdbc.batch_size: 50`, `order_inserts`,
    `order_updates` y `reWriteBatchedInserts=true` en el driver (INSERT
    multi-fila). Pool por defecto de 5 a 10 (proyecto propio, DEC-L072).
  - Aprobación por conjuntos: `StockService.reservarDisponible` lee el saldo
    de todos los SKU del REQ en una consulta (dos ítems del mismo SKU no
    reservan dos veces lo mismo) e inserta las reservas en lote;
    `AbastecimientoService.agregarAConsolidados` crea los consolidados que
    falten con un `batchUpdate` `on conflict do nothing`, los bloquea con un
    solo `for update` ordenado por id (sin interbloqueos entre aprobaciones) y
    suma los totales en lote. Mismas reglas: almacén único (DEC-L045), caja
    chica sin reserva (DEC-L054), PENDIENTE_RUTA (DEC-L039).
  - `/api/auth/me` (cada vez que se abre la app): una consulta con usuario,
    empresa y recorridos, roles de `AccesoVigente` y sin transacción.
  - Ficha del proveedor: la selección se lee una vez (antes dos).
  - `StockCentralTest.aprobarDiezItemsReservaYConsolidaPorLotes` fija el
    resultado y el tope de sentencias.

- **DEC-L073 — Pantallas con memoria: se ve lo último y se actualiza por detrás (2026-11-19, v0.56.0).**
  Amplía DEC-L051 (cache de la pestaña) y cambia la regla de la capa de guardado.
  - Problema: cada visita a una pantalla empezaba de cero con esqueletos; tras
    guardar, varias pantallas volvían a los esqueletos y la capa "Guardando"
    tapaba todo con desenfoque. La app ya era AJAX (fetch + JSON): lo lento era
    la espera visible, no la técnica.
  - `api/cache.ts` pasa a ser un store por clave (respuesta, hora, versión,
    suscriptores) y `api/useDatos.ts` lo lee con `useSyncExternalStore`
    (*stale-while-revalidate* propio, sin librería, por decisión del usuario):
    - Al abrir, se muestra lo último que se vio (si hay) y **siempre** se vuelve
      a pedir por detrás (`fresco = 0`): la memoria solo evita la pantalla
      vacía, nunca reemplaza la lectura. Esqueletos solo si no hay nada.
    - Claves `familia:filtros` (`bandeja:atencion|TDEM|`, `req:<id>`…);
      `invalidar("familia")` alcanza todas sus variantes y, si una pantalla la
      está mirando, la vuelve a pedir; si no, solo la marca vieja (sin
      peticiones de más). `luegoInvalidar` y `enCache` siguen igual.
    - Contador de versión: una respuesta vieja nunca pisa a una nueva ni a lo
      que se fijó con `mutar` (el dato que devolvió el servidor al guardar).
      `recargar` y `invalidar` descartan la lectura en curso.
    - Privacidad igual que DEC-L051: solo memoria de la pestaña, `vaciarCache`
      al entrar y salir, tope de 60 claves, API con `no-store`.
  - Los avisos en tiempo real (`RealtimeProvider`) invalidan las familias que
    cambian: bandeja, tablero, compras, órdenes, almacén.
  - Capa de guardado (`CapaCarga`): bloqueo transparente desde el primer
    instante (evita doble envío) y tarjeta "Guardando…" solo si pasa de 1 s,
    sobre un velo tenue **sin desenfoque**. El botón muestra que está ocupado.
  - Navegación: el `Suspense` del layout queda fijo (la `key` va adentro), así
    la pantalla anterior sigue visible mientras baja la nueva (react-router ya
    navega en transición); cualquier enlace interno precarga el código de su
    pantalla al pasar el mouse o recibir el foco (`paginas.precargarPagina`).
  - Filtros locales con `useDeferredValue` (Stock, Catálogo, Proveedores,
    Padrón, Usuarios) para que escribir no se trabe.

- **DEC-L072 — Logística en su propio proyecto Supabase (2026-11-19, v0.55.1).**
  Reemplaza DEC-L016 (BD en RRHH-SYSTEM) y la parte de DEC-L015 que usaba el
  Storage de RRHH.
  - Decisión del usuario: separar Logística de RR.HH. en datos, archivos y
    llaves. El proyecto `LOGISTICA-TDEM` (`uwaenymwvixuocwbavnz`, us-east-2,
    Postgres 17.6) ya existía, se pagaba igual y no se usaba.
  - Mismo diseño que en RR-HH: esquema `logistica`, rol `logistica_app` (creado
    con `db_design_reference/setup/rrhh_db_esquema_logistica.sql`), sin RLS,
    conexión por el pooler en modo sesión (`aws-0-us-east-2`, puerto 5432).
    Buckets `logistica-productos` (público) y `logistica-privado` (privado) con
    llaves S3 propias. **Sin cambios de código**: solo variables de Render.
  - Corte del 2026-11-19 (unos 15 min con el servicio suspendido): `pg_dump`
    del esquema en RR-HH → `pg_restore` (sin `CREATE SCHEMA`), copia de los 19
    archivos verificada por SHA-256 y reescritura de `documento.file_url` a la
    URL pública nueva **antes** de arrancar (si no, `LimpiezaFotos` las veía
    huérfanas y las borraba). Verificación: misma huella de conteos en las 85
    tablas (2617 filas), Flyway en V39, 0 URLs viejas.
  - En RR-HH, `logistica_app` quedó en `nologin` (vuelta atrás: `login` + las
    variables viejas). Pendiente a las 2 semanas: respaldo final, `drop schema
    logistica cascade; drop role logistica_app;`, borrar el bucket
    `logistica-productos` de RR-HH y **revocar las llaves S3 de RR-HH** que usaba
    Logística (abrían todos sus buckets). Plan y bitácora en
    `docs/06_PLAN_MUDANZA_SUPABASE.md`.
  - Los tests no cambian: `BdRrhhSimulada` sigue sirviendo (la BD sigue
    teniendo un esquema `logistica` junto a `public`).

- **DEC-L071 — Documentos del proveedor en un bucket privado (2026-11-18, v0.55.0).**
  - Decisión del usuario: los documentos de proveedores (ficha RUC, F-LOG-06,
    constancias, certificados, evidencias de evaluación) **no** van al bucket
    público `logistica-productos` (DEC-L015): van a un bucket **privado**
    (`app.storage.private-bucket`, `STORAGE_PRIVATE_BUCKET`, por defecto
    `logistica-privado`) en el mismo Storage de RR.HH. y con las mismas llaves S3.
  - El navegador nunca recibe una URL del bucket: `GET
    /api/proveedores/documentos/{id}/archivo` lo lee en el backend
    (`StorageClient.leerPrivado`) con sesión y rol LOGISTICA/ADMIN.
    `documento.file_url` guarda `privado:<clave>` (tipo `DOC_PROVEEDOR`, con
    hash SHA-256) para que nunca se confunda con una URL pública.
  - Requisitos de documentos configurables (`requisito_documento_proveedor`):
    nombre, obligatorio y si vence. "Obligatorio" solo **advierte** al habilitar
    (DEC-L069). Si vence, la fecha es obligatoria al subir.
  - Nada se borra: un documento se **anula con motivo** (queda en "Anulados" y
    en `log_cambios`) y el archivo se conserva.
  - Sin el bucket creado, solo la subida y la descarga fallan, con un mensaje claro.

- **DEC-L070 — Selección F-LOG-03 y evaluación F-LOG-07 con plantillas configurables (2026-11-18, v0.55.0).**
  - Decisión del usuario: se usan los **formatos corporativos de la V38.7**
    (`proveedores-integrados.js`), no la tabla referencial del pedido:
    - **F-LOG-03 v7 (selección)**: requisitos técnicos 50%, sistemas de gestión
      7%, precio 15%, tiempo de atención 10%, tiempo en el mercado 3%,
      condiciones de pago 4%, soporte y garantía 4%, reparto 3%, omisiones
      SUNAT 4%.
    - **F-LOG-07 v2 (desempeño)**: conformidad 60%, sin reclamos 10%, soporte
      5%, entrega en plazo 5%, SST 3%, precio 8%, pago 3%, calidad 3%,
      ambiental 3%.
    - Cada criterio tiene sus respuestas con puntaje (0/10, 0/5/10, 0/3/7/10).
  - Nota = Σ peso% × puntaje / 100 (2 decimales) en escala 0–10, nota
    aprobatoria 6, próxima evaluación a 12 meses, aviso 30 días antes. Todo es
    editable en Proveedores › Configurar (`plantilla_evaluacion`,
    `plantilla_criterio`); los pesos deben sumar 100%. Guardar sube la versión.
  - **Cada evaluación copia** formato, versión, escala, umbral y nombre, peso y
    respuesta de cada criterio (`evaluacion_criterio`): editar la plantilla no
    cambia el historial.
  - Resultado: bajo la nota → No aprobado; con nota suficiente pero sin las dos
    conformidades (Logística y área usuaria) → Conformidad pendiente; si no,
    Aprobado. **Es informativo**: no habilita, no bloquea ni deshabilita.
  - La selección se registra antes de habilitar (borrador, en revisión,
    observado o habilitado); la de desempeño solo con el proveedor habilitado y
    **sin exigir una OC recibida** (la V38.7 se contradice, PD-11). Fecha de
    evaluación no futura; la próxima fecha se puede ajustar.
  - **Vigencia** (calculada al leer, nunca guardada): última evaluación
    registrada de cualquier tipo → Vigente / Por vencer (dentro de los días de
    aviso) / Vencida / Sin evaluación. **Una evaluación vencida solo advierte**
    (indicador "Por reevaluar"); no frena compras ni cambia el estado (PD-10).
  - Una evaluación se **anula con motivo** (no se borra) y deja de contar para
    la vigencia.

- **DEC-L069 — Ciclo de incorporación y ficha única del proveedor (2026-11-18, v0.55.0).**
  - Estados (`proveedor.status`, V37): **Borrador → Pendiente de revisión →
    Habilitado / Observado / Rechazado**. Observado se corrige y se reenvía;
    rechazado se puede reabrir a borrador con motivo (no se duplica el RUC). Un
    rechazado no se edita ni se evalúa.
  - **Compras no cambia**: sigue leyendo `active` (`GET /api/proveedores` con su
    mismo contrato). Un check de la BD impide que un proveedor no habilitado
    esté activo; habilitar lo activa y Activar/Desactivar (con motivo) sigue
    para los habilitados. Los proveedores que ya existían quedan **Habilitados**
    (con su activo/inactivo) y "Sin evaluación".
  - Alta siempre como **Borrador** e inactivo. RUC único global, también contra
    rechazados (el mensaje dice a quién pertenece y en qué estado). Enviar a
    revisión exige un correo o teléfono.
  - Decisión del usuario: habilitar **con advertencias** (sin selección, nota
    bajo el umbral, conformidad pendiente, documento obligatorio faltante o
    vencido) se permite **escribiendo el motivo** (`code =
    HABILITAR_CON_ADVERTENCIAS`); las advertencias quedan en `log_cambios`.
    Observar y rechazar siempre piden motivo.
  - Decisión del usuario: habilitación y calificación **globales** (sirven a
    TDEM, GOYDEL y METRIN), no por empresa como la V38.7 (PD-09).
  - Solo LOGISTICA y ADMIN, como hasta ahora. La misma persona puede registrar
    y habilitar (PD-13).
  - Ficha: nombre comercial, contacto y cargo, teléfono, web, dirección,
    ciudad, lo que ofrece, condición de pago, días de crédito, plazo de entrega
    y garantía. **Categorías** (`proveedor_categoria`) con la clasificación del
    catálogo (Familia o Familia/Subfamilia). **Productos que ofrece** = la misma
    habilitación por producto de Compras (`proveedor_producto`, DEC-L039),
    editable ahora también desde el proveedor.
  - Toda acción va a `log_cambios` (entidad PROVEEDOR): crear, editar (solo lo
    que cambió), categorías, productos, cada transición, evaluaciones y
    documentos. El **historial de decisiones** de la ficha se lee de ahí.
  - **Historial comercial y desempeño** se leen de Compras y Almacén sin copiar
    datos: solicitudes respondidas y días de respuesta, cotizaciones, OC,
    productos con su precio histórico (por moneda: no hay tipo de cambio),
    cantidades atendidas (aceptado / ordenado), plazo real (liberación →
    primera recepción), recepciones observadas, incidencias y tasa de
    adjudicación. La "entrega en el plazo ofrecido" era **referencial**
    (liberación + plazo de la cotización contra la primera recepción, solo en
    las OC que tienen plazo); desde DEC-L103 se mide contra la fecha comprometida.
    Lo que no se puede medir se muestra como pendiente, nunca inventado.

- **DEC-L068 — Prioridad con tiempo de atención (SLA) y fecha que no se escribe (2026-11-18, v0.54.0).**
  - Decisión del usuario: tres prioridades con su plazo en **días hábiles**:
    **Urgente 2**, **Aprovisionamiento 10** e **Implementación 20**. Reemplazan
    a Normal / Urgente / Crítica (V36): Crítica y Urgente → Urgente, Normal →
    Aprovisionamiento; los REQ existentes conservan su fecha.
  - Hábil = lunes a viernes que no sea feriado nacional de Perú (fechas fijas
    más Jueves y Viernes Santo, `SlaAtencion`). Los feriados no se configuran:
    si cambia la ley, se edita `SlaAtencion.FERIADOS_FIJOS`.
  - **La fecha no la escribe el solicitante** (ni Logística): el servidor
    ignora `requiredDate` del cliente y guarda la **atención tentativa** = hoy +
    plazo de la prioridad, así nunca es pasada. Se recalcula al **enviar a
    aprobación** (el plazo corre desde el envío, también al reenviar un
    observado) y queda en `requerimiento.submitted_at`. Un borrador de
    presupuesto (DEC-L049) no se adelanta a su mes programado.
  - El cálculo va antes del control presupuestal: la fecha ubica al REQ en su
    semestre (DEC-L038).
  - Botón **Tiempo de atención** en el formulario: plazo de cada prioridad y la
    fecha tentativa si se envía hoy (`GET /api/requerimientos/sla`). El panel
    del REQ muestra el día hábil en curso frente al plazo o cuánto se pasó.
  - La programación de entrega de Logística (RF-068) no cambia. La ruta
    "mismo día" de caja chica (DEC-L039) queda para Urgente con la fecha de
    atención hoy o vencida.

- **DEC-L067 — Tablero Kanban de Requerimientos para Logística (2026-11-17, v0.52.0).**
  - Decisión del usuario: vista **Tablero** dentro de Requerimientos (selector
    Lista / Tablero, solo LOGISTICA y ADMIN), con la misma empresa y búsqueda.
    Una tarjeta por requerimiento que recorre todo el flujo.
  - Columnas: Por aprobar → Abastecimiento → Por despachar → En tránsito →
    Con diferencias → Atendido. Cada REQ va en la **primera etapa con algo
    pendiente** (lo que falta comprar frena antes que lo que falta despachar, y
    esto antes que lo que está en camino); la tarjeta lista **por qué no
    avanza**: las acciones de la bandeja, el paso de la nota sin enviar
    (picking, embalaje, envío) y las unidades observadas en destino.
  - Sin estados nuevos (DEC-L048): la etapa se calcula en `BandejaService` con
    la misma consulta de la bandeja (`GET /api/requerimientos/tablero`).
    Atendido muestra solo los 20 más recientes; las demás columnas, hasta 60.

- **DEC-L066 — Correos automáticos (2026-11-17, v0.51.0, RF-007, RF-063, ADM-03 de la V38.7).**
  - Proveedor: **Resend por HTTPS**, el mismo de RR.HH., con el dominio
    `tdemperu.com` ya verificado (`no-reply@tdemperu.com`). HTTPS y no SMTP:
    Render no permite SMTP en todos sus planes.
  - **Bandeja de salida** `correo_saliente` (V35): `AvisosCorreo` escribe el
    aviso en la misma transacción que la acción (si se revierte, no sale);
    `DespachadorCorreos` lo envía cada 30 s fuera de la petición, con
    `Idempotency-Key` = id del correo. Fallos: reintento a 1, 5, 15 y 60 min;
    al quinto queda `ERROR` y va al Registro de errores del ADMIN (RF-063).
  - Eventos (decisión del usuario): **aprobación pendiente** (aprobador
    asignado + GERENCIA del CECO; sin asignado, todo APROBADOR y GERENCIA; sin
    ADMIN, que es respaldo), **decisión** al solicitante (aprobado, observado
    con motivo, rechazado), **despacho enviado** y **recepción registrada** al
    solicitante. Más un **recordatorio** a las 8:00 (lunes a sábado) de lo que
    sigue por aprobar desde antes de hoy, una vez por día y persona.
  - Solo cuentas activas con acceso; nunca a quien hizo la acción. El texto de
    los usuarios se escapa en el HTML.
  - Sin aprobar desde el correo: un enlace a la plataforma; tras iniciar
    sesión se vuelve a la ruta pedida (solo rutas internas).

- **DEC-L065 — Padrón: estado Cesado y eliminación definitiva por ADMIN (2026-11-17, v0.50.0).**
  - Decisión del usuario: tres estados visibles, **Activo**, **Inactivo** (lo
    hizo un ADMIN, con fecha y quién; solo un ADMIN reactiva) y **Cesado**
    (lo trajo el sync de RR.HH., con fecha). Se calcula de `active` +
    `inactivated_by` (V34), sin columna nueva.
  - Además, el ADMIN puede **eliminar de verdad** a una persona
    (`POST /api/admin/personal/{id}/eliminar`): irreversible, exige motivo y
    queda en `log_cambios` (`ELIMINAR`) con sus datos y el motivo.
  - Solo se elimina **sin cuenta vinculada** (con cuenta se inactiva) y, si
    viene de RR.HH., **solo cesada**: una vigente en RR.HH. volvería en la
    siguiente sincronización.
  - Matiza DEC-L064 ("nadie se elimina"): inactivar sigue siendo lo normal;
    eliminar es para errores de carga o depuración.

- **DEC-L064 — Padrón de personal: CRUD sin borrado (2026-11-17, v0.49.0).**
  - Decisión del usuario: el padrón (`personal`, DEC-L041) se mantiene desde
    Administración › Personal; **nadie se elimina**, se inactiva y queda la
    fecha (`inactivated_at`) y el ADMIN que lo hizo (`inactivated_by`, V34).
    **Solo un ADMIN reactiva.**
  - Alta y edición individual solo en empresas sin padrón en RR.HH.
    (`identidad_manual_empresa_habilitada`, DEC-L028); empresa y DNI no se
    editan (son la clave). La cuenta MANUAL vinculada refleja nombre, correo,
    cargo y CECO de planilla. Lo de RR.HH. se corrige allá.
  - Inactivar vale para cualquier persona; su cuenta pierde acceso salvo que
    siga activa en el padrón de otra empresa. Reactivar la persona reactiva su
    cuenta.
  - Sync de RR.HH.: a quien inactivó un ADMIN no lo reactiva (ni a su cuenta)
    aunque RR.HH. lo siga enviando. Un cese de RR.HH. (`inactivated_by` null)
    no se reactiva a mano: vuelve cuando RR.HH. lo envíe. La carga Excel
    también deja fecha y ADMIN al inactivar.
  - Los inactivos previos a V34 toman `updated_at` como fecha de inactivación.

- **DEC-L063 — Lote 18b: recepción en destino con diferencias (2026-11-16, v0.48.0, ALM-03 de la V38.7).**
  - Se sigue la V38.7 tal cual (`opSaveDelivery`, `aiResolve`,
    `aiReceiveReturn`), con estas decisiones del usuario:
    - **Destino: solo ENTREGA DIRECTA** al CECO, con constancia. Los almacenes
      de destino vinculados a CECO de la V38.7 son subalmacenes y no se abordan
      todavía (DEC-L045 sigue: un solo almacén central).
    - **Evidencias como enlace**, como la V38.7: embalaje, subsanación,
      devolución y retorno. En la recepción, la Nota de Inventario firmada
      (archivo) o el enlace de la conformidad firmada. Reemplaza la evidencia
      de embalaje como archivo de DEC-L062 (lo ya subido se conserva).
    - **Operan LOGISTICA, GERENCIA y ADMIN** (V38.7 `cvAllowed`); GERENCIA solo
      en los requerimientos que puede ver (`exigirAcceso`). Reemplaza
      DEC-L017 para la recepción en destino.
  - Recepción parcial o total por producto, hasta el saldo enviado; resultado
    CONFORME o NO_CONFORME (observación obligatoria); un `client_token` por
    formulario evita registrar dos veces la misma recepción.
  - Por producto de la salida: `dest_received = dest_accepted + dest_observed +
    dest_returned` (V33). Envío `RECEPCION_PARCIAL` / `RECEPCIONADO` /
    `RECEPCIONADO_OBSERVADO` y `conformity_status`; la NI pasa a
    `RECEPCION_PARCIAL` o `RECEPCIONADA`.
  - **La atención del requerimiento cuenta solo lo aceptado** (V38.7
    `v37ReceivedQty`): AtencionCalculator, Bandeja, Tracking, Dashboard y
    cumplimiento de presupuesto leen `dest_accepted_qty`. Lo recepcionado antes
    de V33 queda aceptado y conforme.
  - Lo observado se **subsana** (pasa a aceptado) o se **devuelve** (queda
    EN_TRANSITO). El almacén central recibe la devolución **en cuarentena**
    (`RECIBIDA_OBSERVADA`): no vuelve a disponible ni entra al kardex; Stock
    la muestra en la columna Cuarentena. La V38.7 no trae un paso posterior
    para liberar esa cuarentena.
  - Pantallas: el detalle de la NI con el formulario de recepción, lo
    observado por resolver y el historial; Almacén › Diferencias (V38.7
    pestaña "Diferencias") con lo observado y los retornos.

- **DEC-L062 — Lote 18a: picking y embalaje de la Nota de Inventario (2026-11-16, v0.47.0, ALM-02 de la V38.7).**
  - Auditoria previa del Lote 18 contra la matriz V38.7: **ALM-01 ya estaba
    cubierto** (recepcion parcial/completa, exceso bloqueado, guia unica por
    proveedor + serie + numero, mas estricto que "por item"); la guia
    obligatoria sigue atada a PD-02. Pendientes del lote: ALM-03 (recepcion en
    destino con aceptado/observado, subsanar o devolver, cuarentena), ALM-04
    (entrega directa proveedor -> CECO) y ALM-05 (F-LOG-10, falta el formato).
  - La NI sigue el orden de la V38.7 (`aiPickGroup`/`aiPackingForm`/`opSendNote`):
    **picking -> embalaje -> envio**. Picking es una confirmacion; embalaje pide
    **bultos y evidencia**; el envio se bloquea sin embalaje.
  - **Fechas, no estados**: `picked_at/by`, `packed_at/by`,
    `packing_document_id` (V32). La NI sigue `EMITIDA` hasta el envio, como la
    liberacion de la OC (DEC-L061); la interfaz deriva "Por piquear / Por
    embalar / Por enviar".
  - ~~Evidencia como archivo subido~~ *Reemplazado por DEC-L063*: la
    evidencia del embalaje es un enlace, como en la V38.7.
  - El embalaje se puede corregir mientras la NI no se envie (queda la ultima
    evidencia y cada cambio en `log_cambios`). Solo LOGISTICA/ADMIN.
  - Las NI existentes quedan piqueadas y embaladas en su fecha de emision (sin
    evidencia), para no frenar envios en curso.

- **DEC-L061 — OC con aprobación, pago y liberación (2026-11-16, v0.46.0, Lote 17).**
  Adapta de la V38.7 `approveBuy` (aprobar la compra), `cvCoordinate` (estado
  de pago con constancia) y `caRelease` (liberar para recepción).
  - La OC nace `POR_APROBAR` (`V31`: nuevo estado y default) con una fila en
    `aprobacion` (`entity_type = 'COMPRA'`). Deciden GERENCIA y LOGISTICA, con
    ADMIN de respaldo; **nadie decide la OC que emitió**. GERENCIA decide
    cualquier OC (una OC junta varios CECOs, no se acota por CECO). Aprobar la
    pasa a `EMITIDA` (`approved_at/by`); rechazar exige motivo y la anula con
    la misma lógica que "Anular" (`ComprasService.anularInterna`): sus
    consolidados vuelven a cotización. Auditoría `APROBAR` / `RECHAZAR`.
  - **PD-04 resuelto así**: todas las OC pasan por aprobación, sin rangos por
    monto; `regla_aprobacion` sigue vacía. *Reemplazado por DEC-L118* (topes por monto).
  - Pago (`payment_status`: PENDIENTE → ANTICIPO → PAGADO, con documento
    `CONSTANCIA_PAGO` obligatorio desde ANTICIPO; no vuelve a PENDIENTE):
    lo registra LOGISTICA/ADMIN, solo con la OC aprobada. **Es un dato de
    control y nunca frena la recepción** (a diferencia de la V38.7); con pago
    o anticipo registrado la OC no se anula. Auditoría `PAGO`.
  - Liberación (`released_at/by`, `release_note` opcional): LOGISTICA/ADMIN,
    solo una OC `EMITIDA` (aprobada). Reemplaza el cierre administrativo de la
    V38.7 por un paso simple: el almacén es uno (DEC-L045) y el CECO ya viene
    en cada REQ. Auditoría `LIBERAR`.
  - Recepción manual y carga masiva solo sobre OC liberadas (`FlujoOrden`).
    `OrdenDto.bloqueoRecepcion` dice por qué no se puede recibir ("Falta
    aprobar…" / "Falta liberar…"); Almacén › Recibir lista también las OC por
    aprobar con ese motivo.
  - `V31` deja las OC existentes aprobadas y liberadas en su fecha de emisión,
    para no frenar recepciones en curso.
  - Bandeja (DEC-L048): nuevas acciones `APROBAR_OC` (espera) y `LIBERAR_OC`
    (Logística actúa) antes de `RECIBIR_OC`. Tracking muestra aprobación,
    rechazo, pago y liberación desde `log_cambios`. En tiempo real,
    `/topic/ordenes-compra` (GERENCIA, LOGISTICA, ADMIN) avisa la OC nueva.
  - GERENCIA puede leer el detalle y el PDF de una OC para decidirla; el resto
    de Compras sigue siendo de LOGISTICA/ADMIN. Aprobaciones muestra
    "Órdenes de compra" a GERENCIA, LOGISTICA y ADMIN (el APROBADOR de CECO
    sigue viendo solo requerimientos).

- **DEC-L060 — Registro de la plataforma para el administrador (2026-11-13, v0.45.0).**
  Administración › Registro (solo ADMIN) reúne en una pantalla operaciones,
  ingresos, cambios críticos, errores y movimientos de inventario.
  - `V30`: `registro_actividad` (metadata de cada POST/PUT/PATCH/DELETE bajo
    `/api` y de cada ingreso: usuario, ruta, módulo, entidad de la ruta,
    código HTTP, duración, IP, navegador y un `detail` sin secretos: correo
    intentado al ingresar o motivo del rechazo) y `registro_error` (errores
    inesperados del servidor y de la pantalla, con su detalle técnico). Nunca
    se guarda el cuerpo de la petición ni la contraseña. Las lecturas (GET) no
    se anotan.
  - `modules/registro/RegistroActividadFilter` corre después de Spring Security
    (orden por defecto) para tener el usuario; el ingreso lo marca
    `AuthController` con atributos de la petición. `GlobalExceptionHandler`
    manda los 5xx y conflictos a `registro_error` y deja el motivo de los
    rechazos (`ApiException`, validación) en la actividad.
  - `RegistroPlataforma` encola en memoria y escribe por lotes cada 3 s
    (`app.registro.intervalo-ms`), fuera de la petición y de su transacción: la
    BD está lejos y registrar nunca debe frenar ni tumbar una operación. Si la
    cola pasa de 5000 se descarta. Purga diaria: 180 días de actividad y 90 de
    errores (`app.registro.dias-actividad`, `app.registro.dias-errores`).
  - Errores de la pantalla: `registro/reporteErrores` (errores y promesas sin
    atrapar) y `components/PantallaError` (si una pantalla falla al dibujarse,
    aviso con "Recargar" en vez de quedar en blanco) los envían a
    `POST /api/registro/errores` (con sesión, tope de 20 por minuto por
    usuario; en el navegador una vez por minuto por mensaje y 15 por pestaña).
  - Cambios = `log_cambios` (RF-064, antes/después) y Movimientos = kardex
    (`movimiento_inventario`): ya existían; ahora se consultan aquí.
  - Vistas paginadas de 50 ("una de más" para saber si hay otra página, sin
    `count`), con periodo (máx. 1 año, días de Lima), búsqueda y un filtro por
    vista; el detalle completo se abre al tocar la fila. Indicadores de las
    últimas 24 h (operaciones, rechazadas, ingresos fallidos, errores).

- **DEC-L059 — Quien pide ve "con stock" o "sin stock", no la cantidad (2026-11-13, v0.44.0).**
  A pedido del usuario, el saldo del almacén solo lo ven LOGISTICA y ADMIN.
  - `RequerimientoService.stockDisponible`: a LOGISTICA/ADMIN le devuelve la
    cantidad disponible; al resto, `1` por cada variante con stock (las sin
    stock siguen sin venir). La cantidad no sale del servidor.
  - Frontend (`components/stock/verCantidad`): el buscador y "Tu pedido" muestran
    "Con stock" / "Sin stock"; no se muestra "N se comprarán". La confirmación
    del requerimiento cambia "Del almacén / Por comprar" (unidades) por
    "Con stock" (n.° de productos) y, en cada línea, "Con stock" / "Sin stock".
  - La reserva al aprobar no cambia: sigue tomando el disponible real.

- **DEC-L058 — Detalle de la fila al pasar el mouse (2026-11-13, v0.42.0, v0.43.0).**
  Las tablas muestran solo lo esencial en una línea; el detalle secundario
  sale en una tarjeta junto al cursor al dejar el mouse en cualquier parte de
  la fila (`components/ui/FilaConDetalle`, reemplaza al `<tr>`). La tarjeta
  no recibe clics (no tapa controles ni la fila siguiente), por eso no tiene
  scroll: sus listas llevan tope y "+N más". Se cierra al salir de la fila o
  al hacer scroll. En celulares no hay mouse: todo dato de la tarjeta debe
  estar también en la pantalla de la fila.
  - v0.42.0 lo probó por celda (`DetalleAlPasar`); el usuario lo pidió para
    toda la fila y se retiró.
  - Primer uso: Compras › Consolidados en dos columnas (lg): "Listos para
    orden de compra" (proveedor con empresa y n.° de productos, total,
    Emitir OC; detalle: cotización, condición de pago y líneas) y
    "Consolidados" (producto con código y enlace a su ficha, total, cotizado,
    estado; detalle: origen por CECO/REQ, ofertas, adjudicación y proveedores
    habilitados). Salen las columnas Origen y Proveedores y el enlace "Ver".

- **DEC-L057 — Una sola línea en todas las pantallas (2026-11-13, v0.41.1).**
  A pedido del usuario, ningún control parte su texto en dos líneas.
  - Regla global en `globals.css`: `white-space: nowrap` para botones y
    enlaces con ícono (`.inline-flex:has(> svg)`), pestañas
    (`[role="tab"]`), opciones de menú (`[role="menuitem"]`) y encabezados
    de tabla (`.cabecera-tabla th`); `Button` lleva `whitespace-nowrap`.
  - Toda tabla usa `.tabla` (celdas en una línea; la columna de texto
    principal con `.col-flex` se recorta con "…" y muestra el texto completo
    en `title`). Se sumaron Cumplimiento, Detalle de presupuesto y
    Comparativo; en el editor de cotización el producto pasa de 2 líneas a 1.
  - No se aplica a todo `button`: hay filas y tarjetas enteras que son
    botones con varias líneas. Un texto que sí deba partirse declara
    `whitespace-normal` (gana sobre la regla por estar en la capa de utilidades).

- **DEC-L056 — Densidad 85% en computadora (2026-11-13, v0.41.0).** A pedido
  del usuario, la app se ve como el navegador al 85% para que quepa más
  información: `html { font-size: 85% }` desde 64rem (≥1024 px) en
  `globals.css`. En el celular queda al 100% (legibilidad). Todo mide en
  `rem`: las clases con `px` fijos de texto y espaciado pasaron a `rem`
  (`text-[13px]` → `text-[0.8125rem]`) y el riel del menú lateral usa `rem`
  (`clip-path: inset(0 11rem 0 0)`). **Regla**: medidas nuevas en `rem`
  (clases de Tailwind o `[..rem]`); `px` solo para bordes, sombras y blur.

- **DEC-L055 — Recorrido guiado para usuarios nuevos (2026-11-13, v0.41.0).**
  - **Formato**: recorrido sobre las pantallas reales; oscurece todo menos el
    elemento del paso y explica en un globo (Paso n de N, Atrás / Siguiente,
    Esc para salir). Solo explica: la capa bloquea los clics y no crea datos.
  - **Componente propio, sin librería** (`components/tutorial/`): los pasos
    son datos en `recorridos.ts`; cada paso lleva a una ruta (con `?tab=` /
    `?vista=`) y resalta el elemento con `data-tutorial="<ancla>"`. Sigue al
    ancla cuadro a cuadro (aparece tras los esqueletos, el menú lateral se
    despliega con `.sidebar[data-recorrido]`); si no aparece en 2,5 s o no se
    ve (menú lateral en el celular), el globo va centrado. No reusa
    `Flotante` porque este solo se reubica con scroll/resize.
  - **Recorridos**: `solicitante` (todos) y `logistica` (LOGISTICA/ADMIN).
    PYC/Gerencia y Aprobador quedan para después.
  - **Cuándo**: se ofrece en el primer ingreso (después del cambio de
    contraseña) con una tarjeta "¿Te mostramos cómo usar el sistema?";
    LOGISTICA/ADMIN reciben el suyo y el resto el de pedir. Se repite con
    "Ver tutorial" en el menú o desde la búsqueda rápida (Ctrl+K).
  - **Persistencia por usuario en el servidor** (`usuario_tutorial`, V29:
    COMPLETADO u OMITIDO), así no reaparece en otro equipo. Va en
    `UsuarioDto.tutorialesVistos`; se marca con `PUT
    /api/auth/tutoriales/{codigo}` (solo el propio usuario, código
    `^[a-z-]{1,40}$`). SQL directo con `JdbcTemplate` (tabla de dos claves,
    sin entidad). No se audita: no es una acción crítica.

- **DEC-L054 — Caja chica del proyecto (2026-11-12).** Reemplaza el "Logistica
  compra y entra al almacen" de DEC-L026: cada proyecto tiene su caja chica.
  - **Sugerencia**: el solicitante indica en su borrador, por producto,
    cuantas unidades van "Por caja chica del proyecto"
    (`requerimiento_item.petty_cash_qty`, V28, v0.39.0); el resto sigue la via
    normal (stock y compra). Logistica puede **Dividir** una necesidad para dar
    a cada parte su ruta. Nota opcional para el REQ
    (`requerimiento.petty_cash_suggestion_note`; `petty_cash_suggested` = algun
    producto marcado, V27). Al
    aprobarse, el faltante queda PENDIENTE_RUTA con `suggested_reason =
    SOLICITANTE` (antes que las reglas de bajo monto / mismo dia / falla).
  - **Con stock** (v0.38.1): si el solicitante la sugiere, la aprobacion no
    aparta stock y todo lo pedido llega a Necesidades; ahi Logistica puede
    "Usar" el almacen (reserva lo disponible; lo que falte sigue por decidir).
  - **Autorizacion**: Logistica decide en Necesidades ("Caja chica del
    proyecto", "Compra normal" o "Usar" stock); al pasarla a CAJA_CHICA se avisa al
    solicitante en vivo (`/user/queue/caja-chica`).
  - **Compra**: la registra el dueno del REQ (o Logistica en su nombre) en
    `/requerimientos/:id/caja-chica`, solo sobre lo autorizado, con el
    comprobante adjunto obligatorio (subida propia en
    `/api/caja-chica/requerimientos/{id}/comprobante`). El motivo sale de la
    ruta, no se elige. **No entra al almacen ni se reserva**
    (`caja_chica_ref.destination = PROYECTO`; las compras anteriores quedan
    `ALMACEN`).
  - **Regularizacion**: Logistica verifica el comprobante (REGULARIZADO) u
    observa con motivo; el solicitante corrige (PUT `/api/caja-chica/{id}`,
    puede conservar el comprobante) y vuelve a revision. Todo auditado
    (`CAJA_CHICA`: REGISTRAR, OBSERVAR, CORREGIR, REGULARIZAR).
  - **Atencion**: lo comprado cuenta como atendido **cuando Logistica
    regulariza** (`AtencionCalculator` suma lo REGULARIZADO de destino
    PROYECTO a lo entregado por envio); la bandeja y el avance lo cuentan como
    entregado y el Tracking muestra la compra y la verificacion.
  - **El fondo no se controla** en el sistema (sigue en el aplicativo de caja
    chica); la regla corporativa solo sugiere.

- **DEC-L053 — Equivalencias por proveedor y revision asistida (2026-11-12).**
  Para los proveedores que igual mandan su propio PDF (sin usar el enlace de
  DEC-L052) con otros nombres y codigos.
  - **Revision asistida**: la lectura devuelve las lineas del documento con
    importes (`CotizacionOcrParser.lineasConPrecio`: con texto, sin totales,
    IGV ni descuentos; si la tabla esta partida toma los importes de la linea
    siguiente) y, por producto, de que linea salio el precio y como
    (`SKU`, `EQUIVALENCIA` o `NOMBRE`). En "Revisar cotizacion" cada producto
    muestra "En la cotizacion: «...»" y "Cambiar" / "Elegir linea del
    documento"; elegir propone el precio con la misma regla unitario/total
    (`unitarioDeLinea`). Un precio escrito a mano sin linea no se aprende.
  - **Equivalencias** (`proveedor_equivalencia`, Flyway V26): al guardar, cada
    linea confirmada se recuerda para ese proveedor y producto/variante, con
    su codigo (si la linea empieza con uno) y su descripcion normalizada
    (`CotizacionOcrParser.clave`: mayusculas, sin tildes, sin montos ni
    numeros sueltos). La misma descripcion confirmada para otro producto
    reemplaza a la anterior y se audita (`CAMBIAR_EQUIVALENCIA`).
  - **Orden de busqueda** por producto: nuestro SKU, luego lo aprendido de ese
    proveedor (codigo exacto o descripcion), luego el nombre. El proveedor
    sale de la columna o del elegido; si no, de su RUC.
  - Lo que escribio el proveedor queda en `cotizacion_item.supplier_code/
    supplier_description`; la OC lo muestra como "Ref. proveedor" (pantalla
    y PDF) para que el proveedor reconozca su producto.
  - Ficha del proveedor: seccion plegable "Como llama a nuestros productos"
    para quitar una equivalencia mal aprendida (auditado). Las cotizaciones
    por enlace ya vienen emparejadas y no generan equivalencias.

- **DEC-L052 — Enlace unico para que el proveedor cotice en linea (2026-11-12).**
  El usuario: los proveedores cotizan con sus propios nombres y codigos, y
  muchos generan la cotizacion desde su sistema, asi que no pueden citar
  nuestro SKU. Con un enlace ponen sus precios **sobre nuestras lineas** y el
  emparejamiento es exacto.
  - **Un enlace por RFQ** (`rfq_enlace`, Flyway V25): Logistica lo genera en
    el detalle de la RFQ y lo copia o descarga el PDF de la RFQ con el enlace y
    un QR (`PdfCorporativo.enlaceConQr`, zxing). El token son 32 bytes
    aleatorios; en la BD solo queda su SHA-256, asi que la URL se ve una sola
    vez. Generar otro anula el anterior. Vence a los 30 dias o al cerrar la RFQ.
  - **Pagina publica** `/cotizar/:token` (sin sesion) y API
    `/api/publico/cotizacion/{token}` (`EnlacePublicoController`). Muestra solo
    empresa, RFQ, proveedor, condiciones pedidas y lineas: nada de REQ, CECO,
    costos ni otros proveedores. Token invalido, anulado o vencido: el mismo
    404 generico. Tope de 30 solicitudes por minuto e IP (`LimiteSolicitudes`,
    ultima IP de `X-Forwarded-For`, la que agrega Render).
  - **El envio** (precio por linea, marca/modelo, moneda, pago, entrega,
    plazo, vigencia, su numero y un PDF/foto opcional en el mismo multipart)
    se registra con las reglas de `ComprasService.registrarCotizacion` (su
    cuerpo pasa a `registrarCotizacionInterna`, sin rol), con
    `cotizacion.source = ENLACE` y quien genero el enlace como responsable.
    Entra solo al comparativo. Reenviar reemplaza el envio anterior (lo
    descarta); si ya fue adjudicado o seleccionado, se rechaza.
  - Aviso en tiempo real solo a quien genero el enlace (`/user/queue/cotizaciones`).
  - El PDF de la RFQ pide citar nuestro SKU a quien mande su propio formato.
  - Lo que sigue (v0.37): equivalencias por proveedor y revision asistida para
    los PDF que no lleguen por el enlace.

- **DEC-L051 — Rendimiento: cache, carga por pantalla y consultas agrupadas (2026-11-11).**
  Resultado de la auditoria de rendimiento pedida por el usuario.
  - **Cache del navegador**: `/assets/**` (archivos con hash de Vite) va con
    `public, max-age=31536000, immutable` (`CacheAssetsConfig`); `index.html`
    y la API siguen con `no-store` de Spring Security. Antes cada visita
    volvia a bajar ~190 KB.
  - **Cache de datos en la pestana** (`frontend/src/api/cache.ts`): solo datos
    de referencia, en memoria de la pestana, vaciada al entrar y salir
    (`api/auth.ts`). Nunca una cache compartida: la API no cambia sus
    cabeceras. Catalogo del formulario 10 min (se invalida al crear/editar
    producto, variante, plazo, foto o aprobar una solicitud), clasificacion
    10 min, proveedores 5 min (se invalida al guardar; la pantalla Proveedores
    pide fresco), monedas 24 h. Stock, bandejas, aprobaciones y dashboard no
    se guardan.
  - **El stock sale del catalogo**: `GET /api/requerimientos/stock-disponible`
    (variantes con disponible > 0) se pide fresco al abrir Nuevo
    requerimiento; el catalogo (que ya no trae `stockDisponible`) puede venir
    de la cache. Reemplaza el detalle tecnico de DEC-L050; la regla de
    negocio no cambia.
  - **Carga por pantalla** (`frontend/src/paginas.ts`): cada pantalla se
    descarga al entrar (Login, Inicio y el layout van en el archivo
    principal); el menu la precarga al pasar el mouse. Si tras un deploy un
    archivo viejo ya no existe, se recarga una vez. La lista de Novedades
    tambien va aparte; la version visible la lee `vite.config.ts` de
    `novedades.ts` (`src/version.ts`), que sigue siendo la unica fuente.
  - **Consultas agrupadas** en lugar de una por item: recibido por item de OC
    (recepcion), entregado por item (estado de atencion), cubierto por stock y
    regla de Caja Chica (aprobar), items de las cotizaciones (detalle de RFQ),
    necesidades (registrar Caja Chica), estado de CECOs y proveedores, y
    bloqueo de consolidados con un solo `for update` ordenado por id.
  - **Compras** no se une en un solo endpoint: las 6 listas se piden en
    paralelo y unirlas las haria secuenciales en el servidor. Lo que se
    corrige es que cada accion recarga solo las listas que cambia.
  - **V24**: solo indices sobre llaves foraneas que se buscan seguido; no
    cambia tablas ni datos.

- **DEC-L050 — Quien pide ve el stock del almacen (2026-11-09).** Pedido del
  usuario: al armar un requerimiento, el solicitante ve cuanto hay en el
  almacen central (DEC-L045) de cada producto. Se muestra el **disponible**
  (fisico - reservas activas), no el fisico: lo reservado ya es de otro
  pedido. `GET /api/requerimientos/catalogo` trae `stockDisponible` por
  variante (`StockService.disponiblesCentral`, una consulta; 0 si no hay o si
  no hay almacen central). Es informativo: no cambia la reserva al aprobar
  (DEC-L018) ni bloquea pedir mas; el pedido avisa cuantas unidades se
  compraran.

- **DEC-L049 — Requerimientos en borrador al aprobar un presupuesto (2026-11-09).**
  Pedido del usuario: que no se vuelva a digitar en un REQ lo que ya se
  programo en el presupuesto. Al aprobar (`PresupuestoService.decidir`), en la
  misma transaccion, `BorradoresPresupuestoService.generar` crea **un REQ en
  BORRADOR por cada mes del semestre con cantidades** de la version aprobada.
  - Dueno: el solicitante del presupuesto (puede editarlo y enviarlo aunque no
    tenga rol SOLICITANTE). CECO y empresa del periodo; prioridad NORMAL,
    proposito CONSUMO, justificacion "Programacion PRE-xxxxx vN · Mes Anio",
    fecha requerida = primer dia del mes (hoy si el mes ya empezo), para que
    el control presupuestal lo cuente en su semestre. Meses ya terminados no
    se generan.
  - Trazabilidad: V23 agrega `requerimiento.budget_id`, `budget_version_id` y
    `budget_month`, con indice unico (presupuesto, mes). Re-aprobar tras
    Modificar rehace los borradores que siguen en BORRADOR con la version
    nueva; los ya enviados no se tocan ni se duplican.
  - Productos con una sola variante activa van con ella; con tallas/colores
    el item queda sin variante ("Elegir talla/color"): la edicion del REQ lo
    muestra para elegirla y `RequerimientoService.enviar` no deja enviarlo
    sin elegir. Los items que no van se quitan editando el borrador.
  - El detalle del presupuesto lista los REQ generados por mes con su estado.
  - Tambien en v0.32.0, sin decision aparte: Excel de la programacion del
    presupuesto (`GET /api/presupuestos/{id}/excel`, quien puede verlo) y
    columna "Cotizado" en Compras › Consolidados (mayor cantidad ofertada en
    cotizaciones no descartadas, no la suma, + numero de ofertas).

- **DEC-L048 — Bandeja operativa de Requerimientos (2026-11-06).** Pedido del
  usuario, con referencia funcional ERPNext Material Request: que Logistica
  sepa que debe gestionar sin abrir cada requerimiento. El estado no lo dice
  ("En atencion" mezclaba por cotizar, por adjudicar, OC por recibir, por
  despachar y en transito).
  - `GET /api/requerimientos/bandeja?vista&empresa&q&pagina`
    (`BandejaService`, solo lectura, sin migracion): una SQL trae por REQ su
    avance y lo pendiente en compras y almacen (misma logica que las etapas
    del dashboard); vistas, busqueda (sin tildes, incluye productos), orden
    (vencido, prioridad, fecha requerida, antiguedad), conteos y pagina de 50
    se resuelven en el servidor. Alcance: LOGISTICA/ADMIN todo menos
    borradores ajenos; el resto, solo lo suyo.
  - **Siguiente accion** derivada de datos reales: DESPACHAR (reserva activa),
    EMITIR_OC (consolidado adjudicado), ADJUDICAR (en cotizacion con ofertas),
    REGISTRAR_CAJA_CHICA, DECIDIR_RUTA, PEDIR_COTIZACION (consolidado
    abierto); en espera: ESPERA_COTIZACION, RECIBIR_OC, CONFIRMAR_ENTREGA,
    APROBACION, CORRECCION; del dueno: ENVIAR, CORREGIR. Cada una lleva a su
    pantalla existente.
  - **Vistas** (sin estados nuevos). Logistica: Requieren atencion (alguna
    accion propia) / Seguimiento (solo esperas) particionan lo abierto;
    Compras y Despacho son cortes transversales (un REQ puede estar en ambas);
    Cerrados. Quien pide: Pendientes mios / En proceso / Cerrados.
  - **Avance** promediado por producto (no mezcla unidades): entregado, en
    camino, listo en almacen, en compra. `GET /api/requerimientos/{id}/avance`
    da el detalle por producto (recibido de compra, etapa, consolidado y OC)
    con `exigirAcceso`.
  - Panel lateral (`?req=id`) con productos, datos, compras vinculadas,
    entregas, historial y acciones (aprobar/observar/rechazar, enviar,
    siguiente paso); la ficha completa sigue existiendo. Reemplaza las
    vistas por estado y los filtros Vencidos/Urgentes de DEC-L046.

- **DEC-L047 — Comparativo de tres cotizaciones con OCR (2026-11-06).** El
  usuario: al crear la RFQ, subir 3 cotizaciones, leerlas por OCR y comparar
  cual tiene el mejor precio.
  - Pantalla `/compras/comparativo?ids=...` sobre un grupo de consolidados
    **de una sola empresa** (cada empresa compra con su RFQ). Se entra desde
    Compras > Consolidados ("Comparar cotizaciones"); la pestana trabaja una
    empresa a la vez.
  - **Hasta 3 cotizaciones vigentes por producto** y una sola por proveedor:
    cargar otra del mismo proveedor exige "Reemplazar" (la anterior queda
    DESCARTADA).
  - **OCR** (`ComparativoService.leer`, mismo Tesseract/PDFBox): reconoce al
    proveedor por su RUC y propone el costo unitario de cada producto. Como
    los proveedores no usan nuestros codigos, si el codigo no aparece busca
    la linea con mas palabras del nombre del producto y, con la cantidad
    pedida, distingue unitario de total de linea
    (`CotizacionOcrParser.parsearItems`). Solo propone: Logistica revisa en
    un panel y guarda; `cotizacion.source = OCR` si se leyo algo.
  - **Guardar** usa el modelo de siempre: la RFQ abierta de empresa +
    proveedor que mas cubre esos consolidados (o una nueva), agrega las
    lineas que falten, pasa a EN_COTIZACION los consolidados abiertos y
    registra la cotizacion con `ComprasService.registrarCotizacion`. Quien
    cotiza un producto queda habilitado en `proveedor_producto`. "Pedir
    cotizacion" (RFQ a todos los habilitados para enviar) sigue existiendo;
    sus proveedores aparecen en el comparativo como "sin respuesta".
  - **Comparar**: matriz producto x proveedor con el mejor precio marcado;
    con soles y dolares se pide el tipo de cambio (solo para comparar, no se
    guarda). La seleccion parte de lo adjudicado o del mejor precio y se
    puede cambiar por celda; "Adjudicar" decide todo de una vez
    (`adjudicarLinea` por consolidado, auditado) y las OC se emiten desde la
    misma pantalla.

- **DEC-L046 — Bandeja de Requerimientos por empresa y etapa (2026-11-06).**
  El usuario: con tres empresas y muchos pedidos, Logistica se confundia con
  las tres columnas de tarjetas.
  - Selector de empresa (Todas / TDEM / GOYDEL / METRIN, con lo abierto de
    cada una); con "Todas" cada fila lleva la marca de color y el nombre de
    su empresa. La eleccion se recuerda en el navegador.
  - Vistas Abiertos / Atendidos / Rechazados / Todos. En Abiertos, grupos por
    etapa (para Logistica: En atencion, Atencion parcial, Por aprobar,
    Observados; para quien pide, primero lo que debe corregir).
  - Orden por urgencia: vencidos, luego prioridad (critica, urgente), fecha
    requerida y antiguedad. Cada fila muestra cuanto falta o hace cuanto
    vencio. Filtros rapidos Vencidos y Urgentes solo si hay.
  - Busqueda por codigo, CECO, solicitante **y producto**: el listado trae
    `itemsCount` y `resumenItems` (una sola consulta agregada).
  - Los borradores ajenos solo aparecen en "Todos".

- **DEC-L045 — Stock central del grupo, inventario por Excel, minimos y
  kardex (2026-11-05).** El usuario: "todo el stock solo lo maneja TDEM" y el
  modulo era muy simple.
  - **Un solo almacen** (Flyway V22, `almacen.is_group_central`): el CENTRAL
    de TDEMSRL atiende a las tres empresas. Reserva al aprobar, recepcion de
    OC, despacho y entrada por caja chica usan `findCentralDelGrupo()` /
    `AlmacenCentral`, sea cual sea la empresa del documento (que se sigue
    guardando en el movimiento). Los centrales vacios de GOYDEL y METRIN
    quedan inactivos. Un requerimiento de GOYDEL aparta stock de TDEM y solo
    compra el faltante (decision del usuario).
  - **Inventario por Excel** (`CargaStockService`): plantilla con todos los
    SKU, su stock en el sistema, reservado y minimo. Se escribe el **stock
    contado** (decision del usuario): cada diferencia es un `AJUSTE` con
    `reference_type = CARGA_STOCK` de una carga `INV-n` (tabla
    `carga_stock`). Subir el mismo archivo dos veces no duplica. En blanco =
    no se cuenta; minimo en blanco = no cambia, 0 = se quita. Contado menor
    que lo reservado se permite con aviso. Validar no escribe; confirmar
    bloquea el almacen, re-valida y aplica todo o nada; se audita.
  - **Stock minimo** por SKU (`stock_minimo`), en pantalla y por Excel. Bajo
    minimo = disponible < minimo; agotado = minimo y disponible <= 0.
  - **Kardex** por SKU: cada movimiento con su documento (OC y recepcion, NI,
    CC, INV-n), empresa, motivo (`movimiento_inventario.notes`) y usuario,
    con saldo acumulado.
  - **Ajuste manual** sin empresa, con signo (ingreso o salida) y motivo
    obligatorio; no deja el fisico en negativo.
  - Pantalla: todo el catalogo con filtros (con stock, bajo minimo, sin
    stock) y familia; el SKU abre un panel con su historial y su minimo.

- **DEC-L044 — Las fotos reemplazadas se borran (2026-11-05).** Decision del
  usuario: no conservar historial de fotos para no ocupar espacio. Al
  reemplazar la foto de un producto se borran su `producto_imagen`, su
  `documento` y el archivo del Storage. El archivo se borra recien cuando la
  BD confirma (si falla, la foto anterior sigue sirviendo); si la transaccion
  se revierte, se borra el archivo nuevo (`storage/BorradoDiferido`).
  Limpieza nocturna (`storage/LimpiezaFotos`, 03:30 Lima,
  `app.storage.limpieza-cron`): fotos inactivas que queden en la BD y archivos
  de fotos sin documento con mas de 24 h. Solo carpetas de fotos
  (`<product_id>/`, `sku/`), nunca cotizaciones, caja chica ni envios.

- **DEC-L043 — Carga masiva de fotos en el navegador (2026-11-05).**
  Logistica necesitaba cargar cientos de fotos sin el script de Python (que
  pide claves de Storage y aplicar SQL). Se hace en el Catalogo, sin endpoint
  nuevo: el navegador empareja cada archivo con su producto por el nombre,
  reduce la foto (1400 px, JPEG) y la sube por la subida individual
  existente, con sus permisos y su regla de una foto principal activa. Por
  defecto no reemplaza fotos existentes. El script queda para cargas
  iniciales hechas por TI.

- **DEC-L042 — Lenguaje visual v2 y busqueda rapida (2026-11-05).** El
  usuario pidio mejorar la UX/UI de todo el ERP con referencias de apps de
  datos (Linear, Stripe Dashboard, Attio) en vez de galerias de landing
  pages. Se cambia desde las primitivas y estilos compartidos, no pantalla por
  pantalla: texto en oracion en tablas, rotulos y estados; sombras tenidas de
  la marca; alturas de control uniformes; foco azul. Se mantienen la paleta
  (DEC-L021), Geist/Newsreader, el ancho completo y el riel lateral. La
  busqueda rapida (Ctrl+K) reduce opciones visibles (ley de Hick): el menu
  queda igual y lo demas se encuentra escribiendo.

- **DEC-L041 — Padron de personal separado de las cuentas (2026-11-05).**
  El sync con RR.HH. solo traia a quien tuviera correo (1 de 283 activos en
  TDEMSRL) porque creaba una cuenta por persona. El usuario quiere ver a todo
  el personal y decidir en Logistica a quien dar acceso.
  - **Tabla `personal`** (Flyway V21): empresa, DNI, nombre, correo (puede
    faltar), cargo, CECO de planilla, fuente, activo y `user_id` (la cuenta,
    si tiene). **Cada empresa tiene su propia lista** (clave empresa + DNI,
    decision del usuario): no se mezclan TDEM, GOYDEL y METRIN.
  - **Sync RR.HH.**: trae a todo el personal activo, tenga o no correo, y
    **ya no crea cuentas**. Vincula la cuenta existente (por DNI, o una alta
    MANUAL previa sin DNI con su correo) y le actualiza datos; nunca roles.
    Quien deja de venir cesa en el padron y su cuenta se desactiva. Lee todo
    de una vez y escribe por lotes (cientos de personas, BD lejana).
  - **Carga Excel GOYDEL/METRIN**: llena el padron (correo opcional, sin
    "Rol inicial"); si la persona ya tiene cuenta MANUAL, la refleja.
  - **Dar acceso** (Administracion → Personal, solo ADMIN): correo de
    ingreso + roles; crea la cuenta con su CECO de planilla, la vincula y
    devuelve la contrasena temporal. Se audita (`PERSONAL`/`DAR_ACCESO`). La
    cuenta hereda la fuente: la de RR.HH. la sigue controlando el sync.
  - V21 pasa al padron las cuentas que ya tenian DNI y empresa, vinculadas.
  - Requiere que RR.HH. publique el cambio de `personal-activo` (devolver
    `correo: null` en vez de omitir). Desplegar Logistica primero: la version
    anterior omitiria a esas personas con un aviso, sin romper.

- **DEC-L040 — Novedades por version en la app (2026-11-05).** Boton
  "Novedades" en el pie del menu con la version actual; abre el historial de
  versiones (la ultima desplegada, las anteriores plegadas) y marca con un
  punto la version que el usuario aun no abrio (`localStorage`, solo aviso).
  Decisiones del usuario: el texto es **redactado para el usuario** en
  `frontend/src/novedades.ts` (el `docs/CHANGELOG.md` es tecnico y sus
  primeras versiones no aplican al usuario final) y **todos los roles ven el
  mismo historial**. `novedades.ts` es la fuente de la version visible; al
  publicar una version se agrega alli y en el CHANGELOG con el mismo numero.
  El historial parte en 0.2.0 (primera version utilizable).
  - 2026-11-06 (pedido del usuario): sale del menu, no es un modulo; queda
    como pie discreto "vX · Novedades" al final de cada pantalla, y las
    versiones ya no muestran fecha.

- **DEC-L039 — Lote 16: necesidad, consolidacion y RFQ multiproducto
  (2026-11-05).** Adopta `purchaseNeeds`, `consolidations`, `rfqBundles` y la
  cotizacion por documento de `rfq-multiproducto.js`/`flujo-operativo.js` de
  la V38.7 (COM-01; Flyway V20). **Reemplaza DEC-L013** (una RFQ = un REQ, sin
  consolidacion) **y la RFQ automatica al proveedor habitual de DEC-L018.**
  Decisiones del usuario:
  - **Necesidad al aprobar**: tras reservar stock, el faltante de cada item
    crea una `necesidad_compra`. Si la regla de Caja Chica **no** aplica, entra
    sola al consolidado ABIERTO de su empresa + producto + variante + unidad
    (un solo consolidado abierto por clave: indice unico parcial
    `uq_consolidacion_abierta` + `insert ... on conflict do nothing` + `for
    update`). Si aplica (MISMO_DIA o BAJO_MONTO, a nivel de item) queda
    PENDIENTE_RUTA y **Logistica confirma** Caja Chica o compra normal.
  - **Consolidacion automatica**, con el **origen visible**: cada consolidado
    muestra de que CECO (proyecto) y REQ viene cada parte, para que Logistica
    no confunda a quien va lo comprado.
  - **Proveedores habilitados por producto** (`proveedor_producto`, varios por
    SKU; se edita en el menu del producto del Catalogo). Reemplaza al
    proveedor habitual unico (V9: `preferred_supplier_id` se migra a la
    cobertura y se elimina). Emitir una OC habilita al proveedor para esos
    productos si aun no lo estaba.
  - **Adjudicacion por producto y OC por cotizacion**: cada consolidado se
    adjudica a una linea cotizada (proveedores distintos por SKU); "Emitir
    OC" junta en una OC todo lo adjudicado a esa cotizacion (= proveedor y sus
    condiciones). Se emite directo (EMITIDA); la aprobacion previa de la OC,
    el pago y la liberacion son el Lote 17.
  Modelo:
  - `consolidacion`: ABIERTA (recibe necesidades) -> EN_COTIZACION (con RFQ;
    cerrado: lo aprobado despues abre otro) -> ADJUDICADA -> ORDENADA, o
    ANULADA con motivo. La necesidad apunta directo a su consolidado (entra
    entera a uno solo), sin `consolidacion_item`.
  - **RFQ multiproducto**: "Preparar solicitudes" toma los consolidados
    abiertos elegidos y agrega una linea por cada proveedor habilitado a la
    RFQ BORRADOR ("por enviar") de esa empresa + proveedor (la reutiliza si
    existe). `rfq.request_id` y `rfq_item.request_item_id` quedan solo en las
    RFQ previas; las nuevas lineas llevan `consolidation_id`. El envio sigue
    fuera del sistema (DEC-L009): la pantalla arma el texto para correo
    (`mailto`) o WhatsApp (`wa.me`) y Logistica **confirma el envio** con su
    canal (`sent_at/by/channel`). La RFQ se cierra sola cuando todas sus
    lineas quedan ordenadas o anuladas.
  - La cotizacion registra solo los productos que el proveedor cotizo (lo que
    no cotiza queda "sin respuesta" en el comparativo). No se puede descartar
    una cotizacion con productos adjudicados.
  - **OC por consolidado**: `orden_item.consolidation_id` (sin
    `request_item_id`); se elimina el UNIQUE de `orden_abastecimiento.quotation_id`
    (una cotizacion puede emitir mas de una OC si se adjudica en momentos
    distintos; la carrera la evita el bloqueo de los consolidados). Anular la
    OC devuelve sus consolidados a EN_COTIZACION sin adjudicar.
  - **Reparto de lo recibido**: la recepcion reparte la cantidad entre las
    necesidades del consolidado (CRITICA, URGENTE, NORMAL; luego la mas
    antigua) y reserva para cada item (`reserva_stock.need_id`); lo que sobra
    queda libre en el almacen. Despacho, NI, atencion y Tracking no cambian.
  - **Falla de proveedor** (RF-025): anular un consolidado en cotizacion deja
    sus necesidades ANULADAS y crea otras PENDIENTE_RUTA con sugerencia
    FALLA_PROVEEDOR (Caja Chica o nueva compra).
  - **Caja Chica** compra contra las necesidades del REQ en ruta Caja Chica o
    por decidir (`caja_chica_item.need_id`); registrar la compra confirma la
    ruta. Su pantalla por REQ reemplaza "Gestionar compra" (la RFQ manual por
    requerimiento ya no existe).
  - Datos previos (V20): cada linea de RFQ anterior pasa a ser un consolidado
    con su necesidad (ORDENADA si tenia OC, ANULADA si la RFQ se cerro sin OC,
    EN_COTIZACION si no); las OC y lo ya recibido quedan enlazados; el
    faltante de REQ en atencion que no estaba en ninguna RFQ queda
    PENDIENTE_RUTA. Probado en `MigracionLote16Test`.
  - Dashboard: el comparativo y el ahorro se miden por consolidado
    (adjudicada vs la oferta mas cara a la misma cantidad); las RFQ se
    filtran por su empresa.
  - No se toma de la V38.7: la solicitud integrada de varias empresas en una
    imagen (una RFQ por empresa + proveedor basta) ni los convenios (orden de
    pedido sin RFQ), que no estan construidos.
  API: `GET /api/compras/necesidades`, `POST /necesidades/{id}/ruta`,
  `GET /consolidados`, `GET /consolidados/{id}`, `POST /consolidados/solicitudes`,
  `POST /consolidados/{id}/adjudicar`, `POST /consolidados/{id}/anular`,
  `GET /por-emitir`, `POST /cotizaciones/{id}/emitir-oc`, `POST /rfq/{id}/enviar`,
  `GET /proveedores-producto`, `PUT /productos/{id}/proveedores`. Se eliminan
  `/pendientes`, `/proveedores-habituales`, `/productos/{id}/proveedor-habitual`,
  `POST /requerimientos/{id}/rfq` y `/cotizaciones/{id}/seleccionar`.
  Test: `ConsolidacionComprasTest` (reemplaza `AtencionAutomaticaTest`).

- **DEC-L038 — Lote 15: control presupuestal y cumplimiento (2026-11-02).**
  Adopta `bcCheck`, `bcRecordCheck`, `bcCompliance` y el Excel de PYC de
  `presupuestos-control.js` de la V38.7 (REQ-02, REQ-03, RES-01, RES-02;
  Flyway V19).
  - **Control por periodo**: `periodo_presupuestal.mandatory_control`, lo
    activa o desactiva PYC (menu del periodo). Desactivado por defecto: sin
    control no se valida ni se registra nada.
  - **Al enviar un REQ** (`RequerimientoService.enviar`, tambien al
    reenviar un observado): el semestre sale de la fecha requerida (o la de
    creacion, hora Lima). Disponible por SKU = programado en la **version
    aprobada vigente** (aunque el presupuesto este en revision, DEC-L030) -
    lo pedido por los otros REQ del CECO en el semestre que no estan en
    borrador ni rechazados. Desviaciones: SIN_PRESUPUESTO_APROBADO,
    SKU_NO_PRESUPUESTADO o EXCESO. Con desviaciones el backend responde
    `code = EXCEPCION_PRESUPUESTAL` y el envio exige justificacion (la UI la
    pide con la confirmacion con motivo). Se bloquea el periodo para que dos
    envios no consuman el mismo saldo.
  - Cada envio controlado queda en `control_presupuestal_req` (CUBIERTO o
    EXCEPCION_JUSTIFICADA, monto a precio congelado, justificacion y
    desviaciones). El detalle del REQ muestra el ultimo control; el aprobador
    lo ve al decidir.
  - **Alertas** (decision del usuario): no hay bandeja de notificaciones; las
    excepciones se listan en el detalle del presupuesto ("Excepciones
    presupuestales"), visibles para PYC, Gerencia, Logistica y Admin. Se
    muestra el ultimo control de cada REQ (equivale a la deduplicacion).
  - **Cumplimiento** (pestana del presupuesto, requiere version aprobada):
    por SKU programado, real (lo despachado a los REQ del CECO y semestre
    con envio RECEPCIONADO/CERRADO, como `AtencionCalculator`), pendiente
    (pedido - real), saldo (programado - real) y disponible (saldo -
    pendiente), valorizados con los precios congelados. Incluye SKU pedidos
    sin presupuesto. Sin precio = SIN PRECIO / INCOMPLETO, nunca cero. Precio
    de compra solo para PYC, Gerencia y Logistica.
  - **Excel** (2 hojas: Resumen por familia y Detalle por SKU, con
    metadatos y autofiltro): exclusivo de PYC en su ambito.
  - **No se adoptan**: gastos manuales (`budgetActuals`; decision del
    usuario: la propia V38.7 los marca "no es consumo por conformidad"),
    conformidad de servicios (el catalogo no tiene servicios) ni el filtro
    mensual (RES-03, pendiente tambien en la V38.7).

- **DEC-L037 — El aprobador del CECO se asigna desde el usuario
  (2026-11-02).** Decision del usuario. La V38.7 guarda un aprobador por
  empresa + CECO (`projectAssignments`), pero lo configura en **Accesos /
  usuarios**; el Lote 12 lo habia puesto en Administracion -> CECOs.
  - El dato no cambia: sigue en `ceco.approver_user_id` (un solo aprobador
    por CECO, la regla de quien decide no se toca).
  - La ficha del usuario con rol Aprobador o Gerencia tiene **"CECOs que
    aprueba"** (`PUT /api/admin/usuarios/{id}/cecos-aprobados`). Elegir un
    CECO que tenia otro aprobador se lo reasigna (la UI lo avisa); quitarlo
    lo deja sin aprobador. Cada cambio mueve los REQ pendientes y se audita
    (`ASIGNAR_APROBADOR`), igual que antes.
  - La pestana CECOs solo muestra el aprobador. Se elimina
    `PUT /api/admin/cecos/{id}/aprobador`.
  - Corrige un error previo: dejar un CECO sin aprobador fallaba en SQL
    (`assigned_to` recibia NULL sin tipo).
  - La ficha muestra "CECOs de su ambito" (en vez de "para los que puede
    pedir") a PYC y Gerencia (DEC-L036).

- **DEC-L036 — Lote 14: Presupuestos semestrales por CECO (2026-11-02).**
  Adopta `presupuestos-resultados.js`, `presupuestos-vistas.js`,
  `presupuestos-aprobacion.js` y la parte de periodos de
  `presupuestos-control.js` de la V38.7 (PRE-01..PRE-04; Flyway V18).
  - **Modelo**: `periodo_presupuestal` (CECO + anio + semestre de 6 meses,
    cerrado o habilitado) -> `presupuesto` (uno no anulado por periodo,
    indice unico parcial; codigo `PRE-00001`) -> `presupuesto_linea` (version
    de trabajo: SKU base x 6 cantidades, como el precio de DEC-L035).
    Cada aprobacion congela una `presupuesto_version` +
    `presupuesto_version_linea` con cantidades, **precio de venta vigente**
    (obligatorio) y **ultimo precio de compra** de la empresa (ultima OC no
    anulada; `SIN_COMPRA` o `NO_VALORIZABLE_PEN` si no hay o no es en PEN:
    nunca se inventa). `presupuesto.current_version_id` = version vigente.
  - **Ambito**: CECOs del usuario (`usuario_ceco`) + los CECOs donde es el
    aprobador asignado. LOGISTICA y ADMIN ven todos, solo consulta (ADMIN
    tampoco decide presupuestos: a diferencia de los REQ, no es respaldo).
  - **Periodos**: los habilita, cierra y reabre **PYC** en su ambito. Cerrado
    = todo solo consulta (no se edita, emite ni decide).
  - **Redactan** (crear, programar, emitir, modificar): PYC, GERENCIA y el
    APROBADOR del CECO en su ambito; el SOLICITANTE solo sus presupuestos
    (`bcWriter` de la V38.7; el usuario confirmo mantenerlo asi, aunque la
    corrida de Jonathan lo crea PYC).
    Nadie con rol LOGISTICA (separacion de funciones, como la V38.7).
  - **Estados**: BORRADOR -> EMITIDO -> APROBADO | OBSERVADO; APROBADO ->
    MODIFICADO (revision) -> EMITIDO; ANULADO. Emitir exige partidas, precio
    de venta en todas y aprobador del CECO (activo, APROBADOR o GERENCIA,
    distinto del solicitante); se copia al presupuesto como en los REQ.
  - **Deciden** (aprobar, observar, anular): el aprobador copiado y la
    GERENCIA del CECO, nunca el solicitante. Observar y anular piden motivo.
  - **Simplificaciones frente a la V38.7**: un OBSERVADO se corrige y
    reemite directo (sin pasar por "Modificar"); el redactor puede anular su
    propio BORRADOR (libera el periodo); un MODIFICADO sigue rigiendo con su
    version aprobada (DEC-L030).
  - Historial desde `log_cambios` (CREAR, EMITIR, OBSERVAR, APROBAR,
    MODIFICAR, ANULAR; PROGRAMACION se audita pero no se lista).
  - El control presupuestal en el REQ y el cumplimiento llegan en el Lote 15
    (DEC-L038).

- **DEC-L035 — Lote 13: precio de venta por empresa y plazo de atencion por
  SKU (2026-11-02).** Adopta `catalogo-precios.js` y `plazos-atencion.js` de
  la V38.7 (Flyway V17).
  - **Nivel**: SKU base (`producto`, 589), no variante (725): las tallas y
    colores de un producto comparten precio y plazo. La V38.7 no distingue
    variantes.
  - **Precio de venta** (`precio_venta_producto`): por empresa + SKU, en PEN y
    mayor que cero. Un vigente por empresa+SKU (indice unico parcial);
    registrar otro desactiva el anterior, que queda de historial. Repetir el
    mismo precio no crea fila. Se audita (`PRECIO_VENTA` en `log_cambios`).
  - **Quien registra** (decision del usuario, se aparta de la V38.7): solo
    **PYC y LOGISTICA**. Logistica es quien conoce los costos; PYC usa el
    precio en su presupuesto. La V38.7 tambien dejaba a GERENCIA (y ADMIN
    por ser respaldo de todo): se descarta porque ninguno conoce los costos.
    Excepcion a "ADMIN = todo lo de LOGISTICA".
  - **Quien ve**: PYC, LOGISTICA, GERENCIA (aprobara presupuestos con esos
    precios) y ADMIN. PYC/GERENCIA en su empresa y en las de sus CECOs;
    LOGISTICA/ADMIN en cualquier empresa activa (operan todos los CECOs,
    DEC-L029). PYC y GERENCIA ahora ven el Catalogo; siguen sin crear
    requerimientos.
  - **Plazo de atencion** (`producto.attention_days`): dias calendario
    0-3650 o sin configurar; solo LOGISTICA/ADMIN, desde el Catalogo (menu
    del producto). Se audita (`PLAZO_ATENCION`). Viaja en el catalogo del
    requerimiento: el carrito muestra el plazo de cada SKU y la fecha
    requerida sugiere la atencion estimada (hoy + el mayor plazo).
  - El precio aun no se usa en el flujo: lo consumen Presupuestos (Lote 14,
    precio congelado al aprobar) y el control presupuestal (Lote 15).

- **DEC-L034 — Familia y Subfamilia como en el maestro SKU (2026-10-12).**
  El usuario reviso el Excel: `13_Catalogo_SKU` trae **Familia** (6: AC, EP,
  EQ, HE, MA, MU) y **Subfamilia** (24, p. ej. AC01 ELECTRICO) y el SKU es
  Familia (2) + Subfamilia (2) + Producto (3). El seed las cargo un nivel mas
  arriba de como se llaman en el Excel, siguiendo el diccionario de 3
  niveles: Familia -> `tipo_producto`, Subfamilia -> `familia_producto`, y
  `subfamilia_producto` = "00 GENERAL" de relleno. No se migran datos ni
  cambian SKU: solo la presentacion.
  - La UI dice **Familia › Subfamilia** (`ACCESORIO › ELECTRICO`) en el
    Catalogo, el buscador del requerimiento, el carrito y las altas/
    solicitudes de producto.
  - Filtro unico agrupado (`components/FiltroFamilia`): cada familia con sus
    subfamilias y la opcion de elegirla entera. Corrige que "ELECTRICO",
    "INFORMATICA", "GENERAL" y "OFICINA" de distintas familias se mezclaban
    (limitacion de DEC-L012).
  - API: `FamiliaDto` y `VarianteCatalogoDto` suman la familia (`tipoId`,
    `tipoNombre`); los nombres de campo del backend siguen las tablas.
  - Pendiente con Jonathan: si el nivel `SUBFAMILIA_PRODUCTO` del
    diccionario se usara; mientras tanto queda oculto.

- **DEC-L033 — Nombres de CECO en mayusculas (2026-10-09).** A pedido del
  usuario, todo nombre de CECO se guarda en mayusculas, con tildes y sin
  espacios repetidos (`LIMA LOGÍSTICA`), venga del sync con RR.HH., de la
  carga Excel o del alta manual (`CodigoCeco.nombre`). Flyway V16 normaliza
  los existentes (la BD es `en_US.UTF-8`: `upper()` conserva las tildes).
  Efecto colateral corregido: el PDF omitia el codigo del CECO si el nombre
  "empezaba" con el (`ADM` en `ADMINISTRACION`); ahora solo si lo trae como
  palabra (`0102 LIMA`).

- **DEC-L032 — CECO repetidos por el cero inicial (2026-10-09).** En RR.HH.
  el mismo CECO existe dos veces: `0102 Lima Logística` y `102 LIMA
  LOGÍSTICA` (al cargar el padron desde Excel se perdio el cero). Eran 25
  pares entre los 61 CECO de TDEMSRL. El usuario pidio consolidarlos y
  borrar los repetidos.
  - **Codigo canonico** (`common/CodigoCeco`): un codigo solo numerico se
    rellena a 4 digitos, igual que el DNI a 8 (DEC-L028). Se aplica en el
    sync con RR.HH., la carga Excel de personal y el alta manual de CECOs.
  - **Sync**: `0102` y `102` son un solo CECO; manda el nombre del que ya
    venia con 4 digitos. El personal de RR.HH. colgado de `102` queda en
    `0102`.
  - **Flyway V15** une los que ya estaban en la BD: pasa los usuarios
    (`usuario_ceco`) y el aprobador al de 4 digitos y **borra el repetido**;
    si alguno tuviera requerimientos, NI o puntos de entrega el delete falla
    por FK y no se aplica nada. Sin par, solo corrige el codigo. Resultado en
    la BD: 36 CECO activos, sin repetidos.
  - **Pendiente en RR.HH.**: los repetidos siguen en su BD, con personal y
    perfiles repartidos entre ambos. Consolidarlos alla (mover referencias y
    dar de baja logica el de 3 digitos, mas normalizar su importacion de
    CECO y personal) queda para decidirlo con el responsable de RRHH-SYSTEM:
    toca datos de produccion de otro sistema. Mientras tanto Logistica ya
    no los duplica.

- **DEC-L031 — Catalogo completo de CECO desde RR.HH. (2026-10-09).** El
  usuario detecto que Administracion -> CECOs solo mostraba ADM y OPS, que no
  son CECOs reales (relleno sembrado por V1). Dos causas: el sync con RR.HH.
  nunca habia corrido contra esta BD, y aun corriendo solo traia los CECO del
  personal activo con correo (`personal-activo`): 1 de los 61 de TDEMSRL.
  - RRHH-SYSTEM publica `GET /api/integraciones/cecos` (solo lectura, mismo
    `X-Service-Token` y rate limit, DEC-006 de RRHH): numero, nombre y
    empresa de todos los CECO activos. Sin consultas entre esquemas
    (DEC-L016): sigue siendo HTTP.
  - `PersonalSyncService` trae el catalogo en la misma corrida y crea/
    actualiza todos los CECO por empresa + numero, tengan o no personal.
  - En cada empresa que RR.HH. cubre, **el CECO que ya no viene se desactiva**
    (decision del usuario: asi salen ADM y OPS). No se borra: los REQ
    historicos lo conservan. Nunca se tocan las empresas de alta manual
    (`identidad_manual_empresa_habilitada`).
  - Igual que con el personal: si el catalogo llega vacio no se desactiva
    ningun CECO; si RR.HH. aun no publica el endpoint (404) el sync sigue
    como antes, con un aviso. Por eso **desplegar RR.HH. primero**.
  - Resultado del sync: nuevo contador `cecosDesactivados`.

- **DEC-L030 — Adopcion de la V38.7 y Lote 12: roles PYC/GERENCIA y
  aprobador por CECO (2026-10-09).** Jonathan entrego la V38.7 fusionada
  (06/10/2026, en `docs_base/V38_7_ENTREGA_2026-10-06/`, gitignored: trae
  credenciales demo y datos de la empresa). Cambios principales frente al V38:
  modulo de **Presupuestos** (periodos por CECO/semestre, SKU x 6 meses,
  aprobacion, precios congelados, control en el REQ, cumplimiento), precios
  de venta por empresa, plazo de atencion por SKU, compras con necesidad +
  consolidacion entre REQ + RFQ multiproducto + aprobacion de OC + emision
  agrupada, pago y liberacion antes del ingreso, cuarentena de lo observado,
  NI programada/piqueada, recepcion en destino parcial con
  subsanacion/devolucion, y calificacion de proveedores (F-LOG-03/07).
  Decisiones del usuario:
  - **Roles**: se agregan **PYC** (presupuestos) y **GERENCIA**. COMPRAS y
    ALMACEN siguen dentro de LOGISTICA (no se separan).
  - **Orden de lotes**: 12 roles/aprobador -> 13 precios de venta y plazo
    de atencion -> 14 Presupuestos -> 15 control presupuestal y cumplimiento
    -> 16 necesidad/consolidacion/RFQ multiproducto -> 17 OC con aprobacion,
    pago y liberacion -> 18 almacen V38.7 -> 19 proveedores y dashboard.
  - **Compras**: se adopta el modelo V38.7 completo; al construir el Lote 16
    se reemplaza DEC-L013 (sin consolidacion) y la RFQ automatica al
    proveedor habitual de DEC-L018.
  - **Pago antes del ingreso**: configurable por condicion de pago
    (contado/anticipo exige pago; credito solo la liberacion de Compras). El
    prototipo exigia pago completo siempre.
  - No se copian inconsistencias del prototipo: un presupuesto en revision
    no deja al CECO "sin presupuesto"; el plazo de atencion se edita en el
    Catalogo; "Proveedor fallo" aplica a toda OC emitida; el modo pruebas de
    proveedores no existe; la reevaluacion de proveedores si es alcanzable.
  Lote 12 (Flyway V14):
  - `rol` PYC y GERENCIA. `ceco.approver_user_id` (+ quien/cuando): un
    **aprobador por CECO**, que fija ADMIN (desde el usuario, DEC-L037) (rol
    APROBADOR o GERENCIA, activo). Se audita (`ASIGNAR_APROBADOR`).
  - `aprobacion.assigned_to`: al enviar, el REQ copia el aprobador de su
    CECO. Decide ese usuario o la GERENCIA que tenga el CECO entre los suyos
    (`usuario_ceco`); ADMIN decide cualquiera como respaldo. Sin aprobador
    asignado (o si el asignado es el propio solicitante o esta inactivo)
    decide cualquier APROBADOR/GERENCIA, como antes.
  - **Nadie decide su propio requerimiento**, tampoco ADMIN.
  - A diferencia del prototipo, **cambiar el aprobador del CECO mueve los
    REQ pendientes** al nuevo (un reemplazo por vacaciones no deja la bandeja
    trabada).
  - Visibilidad (`AmbitoAprobacion`): el aprobador ve un REQ enviado si le
    toca o le toco decidirlo, si no tiene asignado, o (GERENCIA) si el CECO
    es suyo. Antes cualquier APROBADOR veia cualquier REQ enviado.
  - El detalle del REQ solo trae `pendingApprovalId` a quien puede decidir;
    el aviso en vivo va al asignado (`/user/queue/aprobaciones`) o, sin
    asignado, al topic de siempre. GERENCIA ve Aprobaciones y el dashboard.
  - Se mantiene la bandeja de Aprobaciones y Rechazar en el menu (DEC-L027);
    el prototipo los movio al detalle del REQ.

- **DEC-L029 — Ambito del solicitante por CECO y empresa (2026-10-02).**
  Igual que en RRHH-SYSTEM (`perfil_cecos`), el SOLICITANTE solo pide para
  los CECOs que ADMIN le asigna (`usuario_ceco`, sin migracion: la tabla ya
  existia). Antes veia todos los CECOs de su empresa.
  - **Varios CECOs de cualquier empresa**: el usuario decidio dejarlo libre
    porque la logica entre empresas puede variar. La **empresa del REQ sale
    del CECO elegido** (y su codigo `REQ-<empresa>-...`), no de
    `usuario.company_id`, que queda como empresa "de planilla".
  - Sin CECOs asignados no puede crear requerimientos (el formulario lo
    avisa; Administracion marca "Sin CECO" en la fila). LOGISTICA/ADMIN
    piden para cualquier CECO activo.
  - Al corregir un REQ (BORRADOR/OBSERVADO) se conserva su CECO aunque ya no
    este asignado, y no se cambia de empresa (crear uno nuevo).
  - Aplica tambien a usuarios de RR.HH.: es autorizacion de Logistica, no
    dato de personal. El sync de RR.HH. y la carga Excel (DEC-L028) solo
    **agregan** el CECO de planilla; nunca quitan los asignados a mano.
  - Administracion → ficha del usuario → "CECOs para los que puede pedir"
    (buscador + chips), `PUT /api/admin/usuarios/{id}/cecos`. El CECO sale
    de "Editar datos" de DEC-L028. La bandeja del solicitante sigue
    mostrando solo sus propios REQ.

- **DEC-L028 — Padron de personal de GOYDEL y METRIN (2026-09-30).**
  RRHH-SYSTEM solo tiene el personal de TDEM; el usuario decidio que el de
  GOYDEL y METRIN se registre **en Logistica** hasta que RR.HH. lo cubra
  (antes solo existia el alta manual de uno en uno, sin edicion ni cargo).
  - **Carga por Excel** (Administracion → Carga de personal, solo ADMIN,
    `PersonalManualService`): la plantilla trae al personal manual actual;
    un mismo archivo da altas, corrige datos y registra ceses (Activo = NO).
    Validar no escribe; confirmar re-valida y aplica todo o nada, igual que
    la carga masiva de almacen (DEC-L022). Solo empresas de
    `identidad_manual_empresa_habilitada`.
  - **El DNI identifica a la persona** (obligatorio en el Excel; si Excel
    quita ceros a la izquierda se rellenan a 8 digitos). Una persona MANUAL
    antigua sin DNI se reconoce por su correo. Nunca toca usuarios de
    RR.HH. ni de otra empresa, ni reutiliza un correo ajeno. Cuando RR.HH.
    incorpore la empresa, el sync los absorbe por DNI (DEC-L024).
  - **Rol inicial** solo para altas (SOLICITANTE por defecto; APROBADOR o
    LOGISTICA). ADMIN no se da por Excel y los roles de los existentes se
    cambian en su ficha. Cargo y CECO en blanco = no se cambian. Un CECO
    que no existe se crea si la fila trae su nombre.
  - El acceso (contrasena temporal) sigue siendo por persona: sin SMTP en
    v1.0 no se entregan contrasenas en lote.
  - **Edicion individual** de usuarios MANUAL (nombre, correo, DNI, cargo,
    CECO) y cargo en el alta manual. Sin migracion: `usuario.cargo` ya
    existia (V11).

- **DEC-L027 — Lote 10: observar, programar entrega y confirmaciones (2026-09-30).**
  - **Observar REQ** (RF-006/048): nuevo estado `OBSERVADO` del requerimiento
    (Flyway V13 amplia el CHECK). El aprobador observa con motivo obligatorio
    (`aprobacion.status = OBSERVADO`, motivo en `decision_reason`). El REQ
    vuelve al solicitante: se edita y se envia igual que un BORRADOR
    (`EstadoRequerimiento.EDITABLES`); reenviar crea **otra** aprobacion
    PENDIENTE, asi el historial conserva cada ronda. El motivo se muestra en
    el detalle solo mientras esta observado; el Tracking lo guarda como
    evento ("Observado: ..." / "Reenviado a aprobacion"). Aviso en vivo al
    solicitante; el correo (RF-007) queda para v1.1 (DEC-L023).
  - Aprobar/Observar/Rechazar: Aprobar a la vista, Observar como accion
    secundaria y Rechazar en el menu "⋯" (es terminal y menos frecuente).
  - **Programar entrega** (RF-068): Logistica/Admin fija
    `scheduled_delivery_date` mientras el REQ esta en atencion
    (VERIFICACION_STOCK, EN_ATENCION, ATENCION_PARCIAL), nunca en el pasado.
    No toca la fecha requerida. Reprogramar se permite; cada cambio se audita
    y aparece en el Tracking. La columna ya existia (V1) pero la entidad la
    tenia de solo lectura.
  - **Confirmaciones** (RF-047/064): ventana corporativa propia
    (`components/ui/Confirmacion.tsx`, `useConfirmar()`), reemplaza
    `window.confirm`. Se confirma toda accion sensible: decidir un REQ,
    anular OC, cerrar RFQ, inactivar producto, restablecer contrasena,
    desactivar usuario, aplicar carga masiva y confirmar recepcion en destino.
    Las irreversibles (anular OC, cerrar RFQ, observar, rechazar) **exigen
    motivo**, validado tambien en el backend.
  - **Auditoria**: `log_cambios` (existia desde V1 sin uso) registra quien,
    cuando, antes/despues y motivo de anular OC, cerrar RFQ y programar
    entrega (`common/Auditoria`), en la misma transaccion que la accion. No
    se agregan columnas de motivo a cada tabla.

- **DEC-L026 — Lote 9: Caja Chica como ruta de compra del REQ (2026-09-28).**
  Aplica DEC-L003 (ruta, no modulo aparte; solo referencia el aplicativo
  externo de Caja Chica, nunca duplica su fondo/rendicion).
  - **Lo comprado ya esta en mano**: al registrar la compra entra al almacen
    central (kardex ENTRADA, `reference_type = CAJA_CHICA`) y queda
    reservado para el item del REQ (`reserva_stock.origin = CAJA_CHICA`,
    con `petty_cash_item_id` para el costo). Asi el despacho, la NI (valor
    con el costo de la compra), el envio, la atencion (RF-079) y el Tracking
    no cambian. Se descarto un flujo de "recepcion de Caja Chica": duplicaba
    la recepcion de OC para algo que ya llego.
  - **Pendiente de compra** = solicitado - stock - RFQ activa - ordenado -
    **comprado por Caja Chica** (no anulado), en `ComprasService` y en la
    consulta unica de "Pendientes de compra".
  - **Regla** (`regla_caja_chica`, ya existia sin filas desde V1): se siembra
    la corporativa VIGENTE con **umbral S/ 100 referencial (PD-05 sigue
    abierto)**; ADMIN la edita (umbral y motivos habilitados).
  - **Motivos** (RF-023..025): BAJO_MONTO (total real <= umbral, misma
    moneda), MISMO_DIA (urgente/critico con fecha requerida hoy o vencida),
    FALLA_PROVEEDOR (RFQ cerrada sin OC) y EXCEPCION_AUTORIZADA (exige quien
    y por que). La sugerencia estima el pendiente con el ultimo costo
    conocido (OC o Caja Chica); sin costo de referencia no sugiere bajo monto.
  - **Comprobante unico** (RF-029/056): RUC (o razon social) + tipo + serie +
    numero sin ceros a la izquierda + importe. El proveedor se guarda como
    texto del comprobante (una ferreteria rara vez esta en el maestro) y se
    enlaza al maestro si el RUC existe.
  - **Regularizacion**: PENDIENTE_REGULARIZACION -> REGULARIZADO (con el
    codigo del movimiento en el aplicativo de Caja Chica) u OBSERVADO con
    motivo. Fuera de v1.0: OC de regularizacion (RF-028) y anular una compra
    ya ingresada (habria que revertir stock y reservas).

- **DEC-L025 — Lote 8b: alta de productos y solicitudes de alta (2026-09-28).**
  - **Codigo SKU generado por el sistema**, con el mismo formato de los 725
    sembrados: tipo (2) + familia (2) + correlativo de 3 digitos dentro de
    la familia (`AC01008`). La familia se bloquea (`for update`) mientras se
    calcula el correlativo. Variante = SKU + `-` + codigo del atributo
    (`EP01027-L`), o `-00` si no tiene atributo. El nombre se guarda en
    mayusculas y sin espacios repetidos, como el maestro origen.
  - **Solo LOGISTICA/ADMIN crean productos** (Catalogo → Nuevo producto).
    Duplicado exacto (mismo nombre en la familia) se bloquea.
  - **RF-004**: el solicitante pide el alta desde el formulario del
    requerimiento ("¿No encuentras el producto?"). Queda en
    `solicitud_maestro_producto` (tabla ya existente) como
    PENDIENTE_APROBACION_LOGISTICA, con aviso de posible duplicado (nombre
    parecido en la familia). Logistica la aprueba (puede corregir nombre,
    familia y unidad; se crea el SKU y queda enlazado en
    `producto.approved_request_id`) o la rechaza con motivo. El solicitante
    ve el estado y el SKU generado en "Mis solicitudes de producto".
  - Sin subfamilias en la UI: se usa la "00 GENERAL" de cada familia, igual
    que el seed (DEC-L012). La unidad `ND` no se ofrece para altas nuevas.
  - Edicion minima: inactivar (sale del buscador de requerimientos) y
    agregar una variante del mismo tipo de atributo.

- **DEC-L024 — Lote 8a: identidad desde RR.HH. y Administracion (2026-09-28).**
  - **Sync de solo lectura** (`modules/identidad/PersonalSyncService`) contra
    la API que ya existia en RRHH-SYSTEM (`GET /api/integraciones/personal-activo`,
    header `X-Service-Token`, DEC-006 de RRHH). Una sola llamada trae todo el
    personal activo (RRHH limita a 30/min). Upsert por DNI; si no existe por
    DNI pero si por correo (alta MANUAL previa), esa fila pasa a RRHH_SYNC
    sin duplicarse (DEC-L002). El CECO del trabajador se crea/actualiza por
    empresa + numero y va a `usuario_ceco`. Usuario nuevo = rol SOLICITANTE;
    el resto de roles los asigna ADMIN y el sync nunca los pisa.
  - **Cese (RF-041/065)**: quien deja de venir como activo se desactiva. Si
    RRHH devuelve una lista vacia **no se desactiva a nadie** (es mas
    probable un error de configuracion que un cese masivo).
  - Se ejecuta con "Sincronizar ahora" (ADMIN) y a diario a las 06:00 Lima
    (`RRHH_SYNC_CRON`). Sin `RRHH_API_URL` queda apagado. La llamada HTTP va
    fuera de la transaccion; la escritura es todo-o-nada.
  - **Acceso vigente por request** (`security/AccesoVigente`): el JWT guarda
    los roles del login; sin esto, un usuario desactivado o con roles
    cambiados seguiria operando hasta 8 h. Ahora el filtro consulta estado y
    roles (una consulta, cache de 60 s por usuario; ADMIN y el sync la
    invalidan).
  - **Acceso inicial sin correo** (no hay SMTP en v1.0): ADMIN genera una
    contrasena temporal que se muestra una sola vez; el usuario debe
    cambiarla al entrar (`usuario.must_change_password`, Flyway V11). Regla:
    minimo 8 caracteres con letras y numeros.
  - **Alta manual acotada**: usuarios y CECOs a mano solo para empresas en
    `identidad_manual_empresa_habilitada` (hoy METRIN y GOYDELSAC). Los de
    RRHH no se activan/desactivan a mano: para quitarles acceso se les
    quitan los roles.
  - La alta de productos/SKU (RF-004) pasa al Lote 8b.

- **DEC-L023 — Alcance de la v1.0 (marcha blanca) (2026-09-28).** Criterio:
  usuarios reales de las 3 empresas hacen en produccion el circuito completo
  sin tocar la BD a mano. Lotes: 8 (identidad RRHH + administracion + alta
  de SKU), 9 (Caja Chica con umbral configurable), 10 (Observar, programar
  entrega, confirmaciones), 11 (despliegue en Render region `ohio` y marcha
  blanca). Decisiones del usuario: correo en v1.1 (en v1.0 bastan los avisos
  en vivo); **Caja Chica en v1.0** con umbral editable aunque PD-05 siga
  abierto; **identidad sincronizada con RRHH desde v1.0**. Fuera de v1.0:
  aprobacion por monto (PD-04), evaluacion de proveedores (TO-BE no
  cerrado), convenios/consolidacion, comparativo contra ultima compra,
  solicitante externo (PD-08), valor congelado y el resto de alertas.

- **DEC-L022 — Lote 7 (parte 2): PDFs corporativos y carga masiva de
  ingresos (2026-09-28).**
  PDFs (RF-038/082/083):
  - Se generan en el backend con PDFBox (ya era dependencia por el OCR), no
    con jsPDF en el navegador como el prototipo: un solo lugar arma el
    documento y aplica los permisos. Paquete `documentos/`: `PdfCorporativo`
    (maqueta A4: cabecera con logo, pie con plantilla/version, quien y
    cuando lo genero, "Pagina i de n"; tablas que saltan de pagina) y
    `DocumentosPdf` (contenido de cada documento).
  - Cada PDF se arma desde el **mismo DTO de su pantalla**, obtenido por el
    servicio del modulo, asi que hereda sus permisos: REQ y Tracking los ve
    quien ve el REQ; RFQ, OC y NI solo LOGISTICA/ADMIN.
  - Documentos: Requerimiento, Solicitud de Cotizacion, Orden de Compra,
    Nota de Inventario y Tracking. **Fuera**: Orden de Pedido (depende de
    convenios, no construidos — DEC-L013) y Guia (en este sistema la guia es
    un documento del proveedor que solo se registra; no se emite).
  - "Versionado" = codigo de plantilla en el pie (`PLT-NI v1`, etc.); si
    cambia la maqueta de un documento se sube su version en `DocumentosPdf`.
    No se guarda copia de cada PDF emitido: se regenera desde los datos.
  - Logo de TDEM (extraido del prototipo V38) solo en documentos de
    TDEMSRL; GOYDEL y METRIN llevan su codigo en texto hasta tener su logo.
  - Helvetica estandar (sin fuentes embebidas): cubre tildes y enes; otros
    caracteres se reemplazan.
  Carga masiva (RF-031, "validar todo antes de afectar stock"):
  - Plantilla Excel con todo lo pendiente de las OC que admiten recepcion
    (una fila por item, con su ID). Logistica llena "Cantidad a ingresar"
    solo en lo que llego; **las filas sin cantidad se omiten** (el prototipo
    las marcaba como error, pero con una plantilla de todo lo pendiente eso
    obligaba a borrar filas).
  - Validar no escribe nada. Confirmar vuelve a validar y registra una
    recepcion por OC (`registration_source = CARGA_MASIVA`, ya previsto en
    V8) en **una sola transaccion**: si una fila falla, no entra ninguna.
    No hace falta tabla de lotes: la trazabilidad queda en `recepcion`.
  - Guia opcional por OC (serie, numero y fecha); una guia por OC, igual que
    en la recepcion manual. Incidencias (dano/faltante/producto errado) no
    van por Excel: se registran en la pantalla de recepcion de la OC.
  Tambien se corrigio un bug latente: las rutas `/almacen/*` del frontend
  (Lote 6) no estaban en `SpaController` ni en `SecurityConfig`; en el
  despliegue de un solo servicio, recargar esas pantallas habria fallado.

- **DEC-L021 — Paleta azul corporativa y login con escena animada (2026-09-25).**
  El usuario pidio un tono "mas acorde": se reemplaza el monocromo calido por
  azul corporativo. Solo cambian los tokens de `globals.css` (grises frios en
  la escala `slate`; `brand` = marino #0b3a6e para acciones principales y azul
  acero #2f6fb3 para enlaces y graficos), mas los rellenos que eran carbon
  (boton primario, barras de empresa, logo, barras de progreso).
  Login: texto minimo ("ERP LOGISTICO" + "TDEM · GOYDEL · METRIN") y una
  escena del rubro electrico (`EscenaEntrega.tsx`): un operario con casco
  lleva una caja desde el almacen, bajo el tendido de alta tension, hasta
  una subestacion; se enciende el farol y aparece el check de entregado.
  SVG dibujado en tiempo real con requestAnimationFrame (sin librerias; los
  pulsos de energia de los cables con SMIL). Se anima aun con
  `prefers-reduced-motion`: el equipo del usuario tiene apagados los efectos
  de animacion de Windows (comun en PCs corporativas) y la escena quedaba
  congelada; el movimiento es chico y sin zoom/parallax. El resto de la app
  si respeta esa preferencia. Se probo antes un carrusel de
  fotos (Skiper UI + Swiper) y se descarto: las fotos no eran del rubro.

- **DEC-L020 — Dashboard operativo en Inicio (2026-09-25).** A pedido del
  usuario, Inicio muestra (a LOGISTICA/ADMIN/APROBADOR) indicadores del
  proceso, de respuesta de proveedores y del ahorro por comparar
  cotizaciones. `GET /api/dashboard?dias=&empresa=` (`DashboardService`)
  resuelve todo en **una sola consulta SQL que devuelve JSON**: con la BD de
  Supabase en us-east-2, cada ida y vuelta desde local cuesta ~150 ms.
  Definiciones:
  - Abiertos: PENDIENTE_APROBACION, OBSERVADO (desde DEC-L027), VERIFICACION_STOCK, EN_ATENCION y
    ATENCION_PARCIAL (hoy, sin filtro de periodo).
  - Aprobacion: `aprobacion.decided_at - created_at` de las aprobadas.
  - Ciclo: creacion del REQ -> ultimo envio recibido en destino, de los REQ
    en ATENCION_COMPLETA.
  - Respuesta de proveedores: RFQ (no BORRADOR) con al menos una cotizacion;
    tiempo = primera `cotizacion.received_at` - `rfq.created_at`. Nueva
    columna `received_at` (Flyway V10); las cotizaciones previas se
    completaron con su fecha de emision o la de la RFQ. Mide cuando
    Logistica registra la respuesta, no cuando el proveedor la envio.
  - Ahorro: por REQ con cotizacion SELECCIONADA y 2+ cotizaciones no
    descartadas en la misma moneda, `mayor - elegida`, sumado por moneda
    (no se convierte PEN/USD).
  - Etapas: trabajo pendiente hoy; un REQ puede estar en varias (items en
    paralelo), por eso no es un embudo exclusivo.
  El solicitante sigue viendo el indice de modulos. `EMPRESAS` pasa a
  `components/empresas.ts` (compartido con Requerimientos).

- **DEC-L019 — Lote 7 (parte 1): Tracking calculado, no registrado (2026-09-25).**
  El Tracking (RF-039/081/083) no tiene tabla propia ni usa `log_eventos`
  (nadie la escribe): `TrackingService` lo reconstruye en cada consulta
  desde `aprobacion`, `reserva_stock`, `rfq`, `orden_abastecimiento`,
  `recepcion`, `nota_inventario` y `envio`, asi nunca se desalinea del flujo
  (la matriz V38 pide "los hitos se calculan desde eventos y entregas; no son
  checkboxes manuales"). Un solo DTO alimenta la pantalla y el Excel (RF-081).
  Reglas:
  - Avance = unidades entregadas en destino (envios RECEPCIONADO/CERRADO) /
    solicitadas; el exceso de un item no compensa el faltante de otro.
  - "Atencion parcial" se marca solo si hubo una entrega que no completo el
    REQ; si todo llego en una sola entrega queda sin marcar ("Atendido en una
    sola entrega").
  - "Aprobado" se toma del estado del REQ (y la fecha/usuario de la
    aprobacion si existe), para no depender de que haya fila en `aprobacion`.
  - Visibilidad: la misma del detalle del REQ (dueno, LOGISTICA/ADMIN,
    APROBADOR si no es borrador). No existe perfil Gerencia/Almacen aun.
  - "Valor del pedido" usa `requerimiento.total_value_net_snapshot`; como
    ningun flujo lo llena todavia, cae a la suma del valor de las NI emitidas.
    `scheduled_delivery_date` y `delivery_address_snapshot` tampoco se
    llenan: se muestran la fecha requerida y "—" hasta que exista el flujo de
    programacion de entrega.
  - Excel con Apache POI en el backend (y no SheetJS en el navegador) porque
    RF-031 (carga masiva de ingresos) tambien necesitara leer Excel.
  Pendiente del Lote 7: PDF del Tracking (RF-083) y de la NI (RF-082), PDFs
  corporativos (RF-038) y carga masiva de ingresos (RF-031).

- **DEC-L018 — Atencion automatica al aprobar (2026-09-24).** El usuario
  rechazo el paso manual "Verificar stock y reservar": tras aprobar un REQ,
  Logistica tenia que volver a confirmar cuanto apartar, lo que se sentia
  como una segunda aprobacion. Ahora, al aprobarse (`AprobacionService.decidir`,
  misma transaccion):
  1. `StockService.reservarDisponible` aparta por item min(disponible,
     solicitado) en el almacen central (RF-009, "Sistema"), con lock de la
     fila del almacen para que dos aprobaciones simultaneas no aparten el
     mismo stock.
  2. `ComprasService.crearRfqsAutomaticas` cotiza el faltante al **proveedor
     habitual** de cada producto (`producto.preferred_supplier_id`, V9): una
     RFQ ENVIADA por proveedor (RF-010). Items sin proveedor habitual quedan
     en "Pendientes de compra" para RFQ manual.
  3. El REQ pasa directo a EN_ATENCION. VERIFICACION_STOCK queda en el CHECK
     solo por historial; se eliminaron sus endpoints y la seccion del detalle.
  El proveedor habitual **se completa solo** con la primera OC emitida del
  producto y es editable en el Catalogo (solo LOGISTICA/ADMIN; el solicitante
  no lo ve). Como la RFQ automatica saca al REQ de "Pendientes de compra",
  Compras muestra ademas "RFQ en curso" (ENVIADA/RESPONDIDA). La pagina Stock
  pasa a mostrar saldos (fisico, reservado, disponible).
  Tambien a pedido del usuario: se quitaron los textos de ayuda largos de las
  pantallas (subtitulos descriptivos, parrafos explicativos, hints).

- **DEC-L017 — Lote 6: Almacen Central (2026-09-24).** Cierra el circuito
  Requerimiento -> Stock/Compra -> Recepcion -> Despacho (NI) -> Envio ->
  Entrega. Alcance: RF-030/032/033 (recepcion de OC, "en validacion
  funcional" en la matriz V38), RF-072..076/078 (despacho, NI, envio),
  RF-077/080 (adjuntos del envio) y RF-079 (atencion automatica). Fuera de
  alcance (Lote 7): carga masiva de ingresos (RF-031), Tracking completo y
  vista de entregas en el detalle del REQ (RF-039/081/083), PDFs (RF-038/082).
  Decisiones del usuario:
  - A stock entra **solo lo conforme**. Dano/faltante/producto errado se
    registra como `incidencia_recepcion` (con accion del proveedor: reponer,
    cambio, nota de credito) y la cantidad **sigue pendiente** en la OC.
  - Confirmar la recepcion en destino es **solo LOGISTICA/ADMIN** (matriz V38).
  - No hay perfil "Almacen" (07_Perfiles_V38): opera LOGISTICA/ADMIN.
  Reglas: lo recibido de una OC queda **reservado** para el item de REQ que
  origino la compra (`reserva_stock.origin = RECEPCION_OC`); solo se despacha
  lo reservado; cada despacho = `salida` + `salida_item` (con
  `request_item_id`) + `nota_inventario` (`NI-<n>-<EMPRESA>`, varias por REQ)
  + movimiento SALIDA en el kardex; las reservas se consumen FIFO y se parten
  si hace falta. Una OC con recepciones ya no se puede anular.
  Correcciones de bugs latentes que este lote habria destapado:
  1. `StockService.decidir` marcaba ATENCION_PARCIAL/COMPLETA al *reservar*.
     Ahora deja EN_ATENCION y el estado de atencion se calcula solo desde
     envios RECEPCIONADOS (`AtencionCalculator`, RF-079).
  2. `ComprasService.pendienteParaCompra` restaba solo reservas RESERVADA: al
     despachar, el item habria vuelto a "pendiente de compra", y lo recibido
     de una OC se habria restado dos veces. Ahora resta las reservas de
     origen VERIFICACION_STOCK (RESERVADA o DESPACHADA); las RECEPCION_OC ya
     cuentan como cantidad ordenada.
  `incidencia_recepcion.issue_type` usa `DANO` sin enye (el diccionario dice
  DANO con enye) para evitar problemas de codificacion; la UI muestra "Dano".

- **DEC-L016 — [Reemplazada por DEC-L072] LOGISTICA en la BD de RRHH-SYSTEM, esquema propio
  (2026-09-24).** El usuario ya paga Supabase Pro por RRHH y no quiere un
  segundo pago (~USD 10/mes por proyecto adicional) mientras LOGISTICA este
  en desarrollo. El proyecto `LOGISTICA-TDEM` solo tenia datos de prueba y se
  retira. Diseno:
  - Esquema `logistica` con rol dedicado `logistica_app` (dueno del esquema,
    sin permisos sobre las tablas de RRHH), creado a mano con
    `db_design_reference/setup/rrhh_db_esquema_logistica.sql`. Obligatorio:
    ambos sistemas tienen tablas `ceco`, `log_cambios`, `log_errores` y
    `log_eventos`.
  - El esquema no se expone en la Data API y no tiene grants a
    `anon`/`authenticated`: tablas sin RLS en `public` quedarian legibles con
    la anon key publica del frontend de RRHH.
  - Migraciones con placeholder `${schema}` en vez de `public.`. Se
    reescribieron V1..V7 (valido: la BD vieja se abandona). **Riesgo real
    corregido**: `V2__disable_rls.sql` borraba TODAS las policies y
    desactivaba RLS de TODO `public`; contra la BD de RRHH habria expuesto sus
    datos. Ahora es no-op, y V1 ya no crea las funciones/policies de Supabase
    Auth (muertas desde DEC-L008). `beforeMigrate.sql` aborta si el esquema
    fuera `public`. Se quito `baseline-on-migrate` (V1 era un snapshot que
    nunca se habia ejecutado con Flyway; ahora corre completo y esta cubierto
    por `MigracionesFlywayTest` sobre Postgres 17 real).
  - Separabilidad: nada de FKs/vistas/queries entre esquemas; la integracion
    con RRHH sigue siendo solo HTTP (DEC-L002). Separar = `pg_dump` del
    esquema + cambiar `DB_*` (runbook en `03_GUIA_OPERATIVA.md`).
  - Riesgos aceptados: un restore de backup de Supabase restaura ambos
    sistemas a la vez (mitigado con `pg_dump` periodico del esquema), y ambos
    comparten conexiones/CPU de la misma instancia (pool de Hikari en 5).
  - Render: fuera de alcance por ahora (cobra por servicio; se decide al
    acercarse la marcha blanca).

- **DEC-L015 — [Storage de RRHH reemplazado por DEC-L072] Storage S3-compatible para imagenes/documentos
  (2026-09-24).** Con ~725 SKU (589 productos base) con foto, el catalogo y el
  buscador de requerimientos cargan cientos de miniaturas por sesion. Se
  evaluo Cloudflare R2 (sin cargo por egress, 10 GB gratis), pero exige
  registrar una tarjeta y el usuario prefiere no atar el sistema a su
  tarjeta personal (lo ideal seria una tarjeta corporativa). Google Drive se
  descarto: no sirve como hosting de imagenes para una app web (hotlinking
  bloqueado, limites de trafico, cuentas de servicio sin cuota propia). Se
  usa **Supabase Storage del proyecto de RRHH** (el plan Pro incluye 100 GB
  + 250 GB de egress) via su API S3, con un unico `S3StorageClient` (AWS SDK
  v2) que tambien sirve para R2 cambiando solo variables. Se usan las llaves
  S3 de Storage, no la service_role key (esa daria acceso total a la BD de
  RRHH). Limitacion conocida: las llaves S3 de Supabase valen para TODOS los
  buckets del proyecto, incluidos los de RRHH (`cvs`, `cese-docs`, etc.);
  quien tenga las variables del backend de LOGISTICA podria leerlos. Al
  separar LOGISTICA a su propio proyecto (o migrar a R2) esto desaparece. Las imagenes se sirven directo desde la URL publica del bucket,
  nunca a traves del backend. Nota: las cotizaciones siguen en el mismo
  bucket publico; si se requiere privacidad, moverlas a un bucket privado
  con URLs firmadas.

- **DEC-L014 — OCR de cotizaciones con Tesseract local, no un LLM de pago
  (2026-09-23).** El diseno de referencia preve extraccion asistida al
  adjuntar una cotizacion ("el sistema propone, el usuario valida"). Se
  evaluaron dos caminos: (a) un modelo de vision hosteado (Claude/GPT),
  con salida JSON estructurada directa y costo estimado de ~$2-4 por 1000
  documentos con Haiku 4.5 (ver calculo en la sesion); (b) OCR clasico
  local (Tesseract). El usuario eligio (b): el proyecto va a integrar
  varias APIs mas adelante y prefirio no sumar otra dependencia de pago
  desde ahora, incluso siendo el costo marginal. Trade-off aceptado a
  proposito: Tesseract solo lee texto, no "entiende" el documento — no hay
  forma confiable de mapear automaticamente costos por item de la cotizacion
  a los items de la RFQ (el diseno de referencia tampoco lo hacia). Se
  extraen por regex solo campos de cabecera con patrones predecibles (RUC
  peruano, fecha, moneda, total, plazo en dias); el costo por item sigue
  siendo manual, con el texto OCR crudo visible como referencia. PDFBox
  rasteriza paginas de PDF a imagen (Tesseract no lee PDF nativo); tessdata
  en espanol se embebe como recurso del backend (`spa.traineddata`,
  variante "fast", ~2.2MB) para no depender de una instalacion nativa
  aparte de Tesseract en el servidor (Tess4j + `bytedeco:tesseract-platform`
  traen los binarios nativos). Verificado con una prueba de humo
  (`OcrExtractorTest`) que genera una cotizacion sintetica y confirma que
  las librerias nativas cargan y el texto se reconoce correctamente.

- **DEC-L013 — Alcance de Lote 5 (Proveedores + RFQ + Cotizaciones + Orden
  de Compra), sin Caja Chica (2026-09-23).** El diseno de referencia
  (`db_design_reference/migrations/0012_proveedores.sql`,
  `0018_abastecimiento.sql`, `0019/0020_cotizacion*.sql`,
  `0022_compras.sql`, `0023_caja_chica.sql`, `0024_documentos_compra.sql`)
  es mucho mas grande que lo construido: incluye consolidacion cruzada entre
  requerimientos, convenios de precio fijo, catalogo de precios por
  proveedor, caja chica como ruta alterna y documentos de compra que
  dependen de Almacen (Fase 2). Se le presento al usuario el recorte y
  eligio **Proveedores (CRUD simple) + RFQ + Cotizaciones + Orden de Compra
  unicamente**, dejando Caja Chica para un lote aparte (depende de validar
  el umbral PD-05) con una pantalla simple de alta de proveedores (no solo
  seed SQL) para poder probar el flujo end-to-end en el navegador.
  - **Sin consolidacion cruzada** (RN-002/004): una RFQ nace de items de UN
    solo requerimiento, no agrupa el mismo SKU entre varios requerimientos
    pendientes (`necesidad_abastecimiento`/`consolidacion` no se
    construyen; `rfq_item` referencia `requerimiento_item` directo, sin la
    tabla `rfq_item_origen` del diseno de referencia). Limitacion conocida:
    si dos requerimientos distintos piden el mismo SKU, Logistica manda dos
    RFQ separadas, con posible perdida de poder de negociacion por volumen.
  - **Sin `consulta_proveedor`/`comunicacion_proveedor`**: no hay
    integracion SMTP/WhatsApp (mismo argumento que DEC-L009). Logistica
    contacta proveedores fuera del sistema; el sistema solo registra la RFQ
    y las cotizaciones que vuelven (siempre `source='MANUAL'`, sin pipeline
    OCR).
  - **Sin convenios ni catalogo de precios** (`convenio_proveedor*`,
    `escala_precio_proveedor`, `proveedor_producto`): solo se construyo la
    ruta RFQ, no CONVENIO. Logistica tipea el costo a mano por item
    cotizado.
  - **Sin `orden_item_distribucion`**: este backend es 1 requerimiento = 1
    CECO, asi que `orden_item` lleva `request_item_id` directo.
  - **Una sola cotizacion ganadora por RFQ**: `seleccionarCotizacion`
    descarta automaticamente a las demas cotizaciones de la misma RFQ y la
    cierra. No se puede repartir el award de una RFQ entre dos proveedores.
  - **`orden_abastecimiento.quotation_id` queda `NOT NULL`**, sin las
    columnas `agreement_id`/`petty_cash_ref_id` del diseno de referencia
    (esas rutas no existen todavia) — costo aceptado a proposito: un lote
    futuro de Convenio/Caja Chica va a necesitar un `ALTER TABLE` para
    agregarlas.
  - **Sin `rfq.penalty_rule_id`**: `regla_penalidad` sigue sin filas (PD-03
    sin resolver) y nada en este lote lo lee — mismo criterio que no
    construir `v_costo_referencia_producto` (RN-007/008) "para despues".
  - **Sin documentos de compra** (`guia_remision`/`factura_proveedor*`/
    `plantilla_documento`): dependen de la recepcion fisica de Almacen
    (Fase 2).
  - **`requerimiento.status` no cambia** al emitir una OC: sigue en
    `EN_ATENCION`/`ATENCION_PARCIAL` hasta que Almacen (Fase 2) reciba
    fisicamente. La visibilidad de que "hay una compra en curso" se
    resuelve con un bloque de solo lectura en `RequerimientoDetalle.tsx`
    (lista las RFQ existentes), no con un estado nuevo — evita tocar el
    CHECK de `requerimiento.status`, del que ya dependen 3 lotes.
  - **PD-01 (visibilidad de costo)**: igual que el resto del backend — los
    endpoints de Compras estan gateados a LOGISTICA/ADMIN (mismo
    `exigirLogisticaOAdmin` que Stock/Catalogo), SOLICITANTE/APROBADOR
    nunca llaman a esos endpoints.
  - **PD-04 (rangos de aprobacion por monto)**: la Orden de Compra la emite
    directo LOGISTICA/ADMIN sin un paso de aprobacion monetaria adicional
    (`regla_aprobacion` sigue sin filas) — mismo criterio pragmatico que
    DEC-L009 para Aprobaciones.
    *Reemplazado por DEC-L061*: desde el Lote 17 toda OC se aprueba, sin
    rangos por monto.
  - **"Cantidad pendiente de comprar" por item** (solicitado - reservado -
    en RFQ activa - ya ordenado) se calcula en Java en `ComprasService`,
    nunca una columna — mismo patron que `StockService.saldoDisponible`
    (DEC-L011). Anular una orden o cerrar una RFQ sin OC libera
    automaticamente esa cantidad (se excluye de la suma por status).
  - **6 bugs reales corregidos en revision de codigo** (ver CHANGELOG
    0.7.0): rutas nuevas faltantes en `SpaController`/`SecurityConfig`
    (incluia `/catalogo` del Lote 4, tambien faltante), `OrdenItemDto`
    mostraba el SKU del requerimiento original en vez de lo efectivamente
    ordenado, falta de proteccion ante doble-seleccion de una cotizacion
    (resuelto con `unique(quotation_id)` en `orden_abastecimiento`), items
    de cotizacion duplicados sin validar, totales sin redondeo explicito, y
    una race de estado stale en el efecto de React que carga el detalle de
    compra.
  - No se pudo verificar end-to-end en navegador durante la sesion que lo
    escribio (sin credenciales de BD/Supabase disponibles); backend y
    frontend verificados en verde (compile/tsc/build). La prueba real la
    hace el usuario en su entorno, mismo criterio que el Lote 4 (DEC-L012).

- **DEC-L012 — Alcance de Lote 4 (Catalogo de Productos con imagenes) +
  redisenio de UI a Tailwind v4 (2026-09-23).** El diseno de referencia
  (`docs_base/ERP_Logistico_Corporativo_WEB_V38_FINAL_MAESTRO_SKU`, modulo
  Producto_Imagen) modela `PRODUCTO_IMAGEN` con `DOCUMENTO` generico como
  repositorio logico de archivos (la BD nunca guarda el binario, solo la
  URL en storage externo). Se implemento tal cual: `Documento`/
  `ProductoImagen` (nuevas), `SupabaseStorageClient` sube el binario al
  Storage de Supabase via su API REST (no existe SDK Java oficial) y
  devuelve la URL publica que es lo unico que se persiste.
  - **Alcance acotado a una sola foto principal por producto** (aplica a
    todas sus variantes, `variant_id` null), reutilizando el indice parcial
    de unicidad ya definido en `V1__baseline_lote1.sql`. Galeria de multiples
    fotos por producto/variante queda fuera de este lote.
  - **El catalogo (`VarianteCatalogoDto`/`FamiliaDto`) solo expone Familia**,
    no Tipo de Producto ni Subfamilia. `producto.family_id` es una
    clasificacion real y poblada en los 725 SKU (a diferencia de
    `subfamily_id`, que es un placeholder "00 GENERAL" sin dato de origen,
    ver PD pendiente mas abajo), pero `product_type_id` tambien es real y no
    se mapeo. Limitacion conocida: distintos `family_id` pueden compartir
    nombre bajo tipos de producto distintos (ej. "ELECTRICO" existe en
    Accesorios, Equipos y Materiales), y el filtro de
    `BuscadorProductos`/`CatalogoProductos` dedupe por nombre de familia,
    por lo que hoy no se puede distinguir cual "ELECTRICO" es cual. Si se
    necesita filtrar por Tipo de Producto, hace falta mapear
    `product_type_id` y agregarlo a los DTO/UI — no incluido en este lote.
  - **Redisenio de UI a Tailwind v4**: se retira el CSS propio
    (`globals.css`) y se migra a Tailwind v4 + un design system propio
    (`components/ui/`). Sin cambio de alcance funcional; verificado por
    revision de codigo que cada bloque removido (banners de error/exito,
    estados de carga, guards de doble-submit) tiene un reemplazo
    equivalente. `RequerimientosNuevo.tsx` cambia de UX (de filas de items
    en blanco a un carrito) pero mantiene la misma validacion de negocio
    (items con cantidad > 0 antes de crear el requerimiento en BORRADOR).
  - **3 bugs reales corregidos en revision de codigo** (ver CHANGELOG
    0.6.0): guard de doble-submit roto en `Button.tsx`, path traversal en
    la extension de archivo de `subirImagenProducto`, y `image/svg+xml`
    aceptado como imagen valida (riesgo de XSS). No se pudo verificar el
    lote end-to-end en navegador durante la sesion que lo escribio (sin
    credenciales de BD/Supabase disponibles); la prueba real la hizo el
    usuario en su entorno despues, exitosa.

- **DEC-L011 — Alcance de Lote 3 (Verificacion de Stock): kardex real +
  ajuste manual, saldo calculado en Java (2026-09-21).** El diseno de
  referencia (`db_design_reference/migrations/0011_inventario_almacen.sql`,
  `0016_reserva_stock.sql`) modela un kardex completo (`ALMACEN`,
  `MOVIMIENTO_INVENTARIO`, `RESERVA_STOCK`, `fn_saldo_stock()`), pero no
  existe todavia recepcion fisica contra OC (Almacen completo es Fase 2,
  fuera de alcance — DEC-L004), asi que no habia forma de cargar stock
  inicial para probar el modulo. Se le presento al usuario la alternativa de
  no persistir kardex (verificacion "a ojo", sin base de datos real) y la de
  sembrar saldo ficticio por SQL; eligio construir el kardex real tal cual el
  diseno de referencia, mas un endpoint minimo (`POST /api/stock/ajustes`,
  LOGISTICA/ADMIN) que registra un movimiento `AJUSTE` por producto — no es
  carga masiva ni recepcion contra OC (eso sigue fuera de alcance), es la
  unica via de entrada de stock hasta que Almacen exista. Un almacen
  `CENTRAL` sembrado por empresa (`V5__stock.sql`), sin gestion de
  sub-almacenes en este lote.
  - `fn_saldo_stock()` del diseno de referencia NO se implementa como
    funcion SQL: el saldo disponible (kardex - reservas activas) se calcula
    en Java, en `StockService`, siguiendo el mismo patron que DEC-L008 (toda
    la logica de negocio vive en la capa de servicio de Spring, el resto del
    backend no usa funciones SQL para nada).
  - La reserva de stock (`RESERVA_STOCK`) creada al confirmar la
    verificacion es un registro contable de compromiso; el despacho fisico
    real (`status DESPACHADA`) es modulo Almacen, Fase 2, fuera de alcance.
  - `RequerimientoService`/`AprobacionService` no se tocaron: el modulo
    `stock` es autonomo (calcula su propio saldo, no depende de otros
    modulos de negocio) salvo reutilizar `RealtimeNotifier.decisionTomada()`
    (ya generico) para avisar al solicitante — no se agrego canal WebSocket
    nuevo.

- **DEC-L010 — Notificaciones en tiempo real via WebSockets/STOMP
  (2026-09-18).** Pedido explicito del usuario: la bandeja de Aprobaciones y
  el detalle de un requerimiento debian actualizarse solos (sin refrescar)
  apenas ocurre un evento relevante — el tiempo de respuesta importa. Se le
  presento Server-Sent Events como alternativa mas liviana (el caso es
  estrictamente 1-via, servidor -> navegador) pero el usuario eligio
  WebSockets/STOMP a sabiendas, para dejar el canal bidireccional listo a
  futuro. El clic de aprobar/rechazar (`POST /api/aprobaciones/{id}/decidir`)
  sigue siendo HTTP normal; WebSockets solo avisa a los DEMAS clientes
  conectados.
  - `WebSocketConfig` (endpoint `/ws`, broker simple `/topic` + `/queue`),
    autenticado en el handshake HTTP contra la misma cookie `auth_token`
    (`WebSocketAuthHandshakeInterceptor` + `JwtService` ya existentes) — no
    hay sesion de Spring Security en `/ws/**` (`WebSecurityCustomizer` lo
    ignora por completo). `StompChannelInterceptor` autoriza el SUBSCRIBE a
    `/topic/aprobaciones` solo a APROBADOR/ADMIN. `RealtimeNotifier`
    concentra los 2 eventos: `nuevaAprobacionPendiente` (broadcast) y
    `decisionTomada` (dirigido al dueno via `convertAndSendToUser`).
  - **Sin `.withSockJS()`**: esa combinacion con Tomcat 11.0.24/Spring
    Framework 7.0.9 (version de este proyecto) produce un
    `StackOverflowError` recursivo real (confirmado en pruebas). WebSocket
    nativo alcanza para navegadores modernos; si mas adelante hace falta
    soportar redes que bloqueen WS, reevaluar el fallback.
  - **Bug real encontrado y corregido en el camino**: `SpaController`
    (pensado para servir el SPA empaquetado en produccion, ver Dockerfile)
    tenia un regex catch-all (`/{path:...}/**`) que tambien matcheaba
    `/ws` y su propio destino de forward (`/index.html`), causando un
    forward recursivo infinito -> el mismo `StackOverflowError`. Se
    reemplazo por una lista explicita de rutas del SPA (login, inicio,
    requerimientos, requerimientos/nuevo, requerimientos/{id},
    aprobaciones) en vez de un regex abierto.

- **DEC-L009 — Lote 2: modulo Aprobaciones, sin verificacion de stock
  (2026-09-18).** El flujo completo de un requerimiento incluye aprobacion
  (rol APROBADOR) y verificacion de stock/ruta de abastecimiento (rol
  LOGISTICA) como pasos separados. Se construyo solo el primero en este
  lote porque el segundo requiere ALMACEN/MOVIMIENTO_INVENTARIO, hoy vacios
  (la recepcion fisica es Modulo Almacen, Fase 2, fuera de alcance) — sin
  datos de prueba sembrados, "stock disponible" mostraria honestamente 0
  para todo. Queda para un Lote 3 aparte.
  - Tabla `aprobacion` (`V4__aprobaciones.sql`, basada en
    `db_design_reference/migrations/0017_workflow_aprobacion.sql`), sin la
    tabla `NOTIFICACION` (envio de correo fuera de alcance, no hay SMTP
    configurado).
  - **Simplificacion**: `aprobacion.approval_rule_id` queda siempre `null`.
    `regla_aprobacion` no tiene filas sembradas (PD-04 sigue pendiente:
    rangos monetarios) y el requerimiento todavia no captura valor/moneda,
    asi que no hay como resolver una regla por monto. Cualquier
    `APROBADOR`/`ADMIN` puede decidir sobre cualquier requerimiento
    `PENDIENTE_APROBACION`.
  - Solo decisiones `APROBADO`/`RECHAZADO` (no `OBSERVADO`: no existe un
    estado equivalente en `requerimiento.status` todavia).
  - Autorizacion ampliada en `RequerimientoService.obtener()`: un
    `APROBADOR` ahora puede ver el detalle de un requerimiento que ya no
    esta en `BORRADOR` (antes de este lote, un APROBADOR no podia ver
    absolutamente nada — ni siquiera lo que le tocaba decidir).

- **DEC-L008 — Migracion de Next.js+Supabase a Spring Boot + React
  (2026-09-18).** Pedido explicito del usuario (no motivado por una
  limitacion tecnica del stack anterior, que ya estaba funcionando probado
  end-to-end). Reemplaza DEC-L001/DEC-L005 en la parte de "que framework
  usar" (el resto de esas decisiones, forma del flujo y descarte de
  Fleetbase, siguen vigentes). Decisiones tomadas con el usuario:
  1. **Base de datos**: se reusa el mismo proyecto Postgres de Supabase
     (`LOGISTICA-TDEM`), pero como Postgres puro via JDBC/JPA. **RLS
     desactivado** (`V2__disable_rls.sql`): las policies leian
     `auth.uid()`/`current_rol()`, un GUC que solo Supabase (PostgREST/
     GoTrue) inyecta a partir del JWT — una conexion JDBC directa no pasa
     por ese mecanismo. Toda la autorizacion por rol/ownership se
     reimplemento en la capa de servicio de Spring (ver
     `RequerimientoService`), incluida la regla de DEC-L007.
  2. **Autenticacion**: Spring Security + JWT propio en cookie httpOnly,
     reemplazando Supabase Auth. Se agrego `usuario.password_hash`
     (`V3__usuario_password_hash.sql`) porque las credenciales vivian en
     `auth.users` de Supabase, tabla que no migra.
  3. **Estructura**: monorepo (`backend/` Spring Boot + Maven, `frontend/`
     React + Vite + TS) dentro de `LOGISTICA-SYSTEM`. El codigo Next.js se
     elimino del repo (queda recuperable en el historial de git, commit
     `98e1635`). `supabase/migrations/` se renombro a
     `db_design_reference/migrations/` (ya no se usa el CLI de Supabase;
     las 33 migraciones originales de Jonathan quedan como referencia de
     diseno para los lotes 2+ aun no construidos).
  Verificado con el mismo criterio que el Lote 1 en Next.js: flujo completo
  en navegador (Playwright headless) login SOLICITANTE -> crear
  requerimiento con SKU real -> enviar a aprobacion -> logout -> login
  LOGISTICA -> verlo en bandeja, mas el caso de permiso cruzado de DEC-L007
  (un tercero no puede ver/enviar el requerimiento de otro).

- **DEC-L001 — Sin `server.ts`/socket.io en Fase 1.** El flujo Requerimiento
  -> Aprobacion -> Verificacion de stock -> Ruta -> Cotizacion -> Orden de
  Compra es secuencial por rol, no requiere push en vivo compartido entre
  varios usuarios viendo la misma pantalla a la vez (a diferencia de la
  bandeja de reclutamiento de RRHH-SYSTEM). Se usa Next.js estandar
  (`next build`/`next start`) sobre Render como Web Service. Si en Fase 2
  (Almacen, con tracking de picking en vivo) se necesita tiempo real, evaluar
  primero Supabase Realtime nativo antes de replicar un servidor custom.

- **DEC-L002 — Identidad: RRHH_SYNC vs MANUAL.** `USUARIO` es la tabla de
  identidad/autorizacion del ERP (login, rol, CECO visible) — NO es un
  mantenedor de personal. Para TDEM (y GOYDEL cuando tenga padron) se llena
  por sincronizacion de SOLO LECTURA contra una API nueva de RRHH-SYSTEM
  (`/api/integraciones/personal-activo`, protegida por header
  `X-Service-Token`), marcando `fuente='RRHH_SYNC'`. Mientras RRHH no cubra
  METRIN (ni GOYDEL), se permite alta manual acotada (`fuente='MANUAL'`,
  modulo `identidad-manual`), restringida a las empresas listadas en
  `CONFIG.IDENTIDAD.EMPRESAS_MANUAL_HABILITADAS`. El upsert por DNI hace que
  una fila `MANUAL` se convierta en `RRHH_SYNC` automaticamente, sin
  duplicarse, en cuanto RRHH incorpore esa empresa.

- **DEC-L003 — Caja Chica es una ruta, no un modulo aparte.** Dentro de un
  mismo REQUERIMIENTO, Logistica decide la ruta de abastecimiento
  (STOCK / CONVENIO / CAJA_CHICA / RFQ) segun disponibilidad, convenio
  vigente, urgencia y umbral configurable (`REGLA_CAJA_CHICA`). El modulo
  `caja-chica` solo referencia el aplicativo externo de Caja Chica
  (`CAJA_CHICA_REF`), nunca duplica su fondo/rendicion.

- **DEC-L004 — Alcance de Fase 1.** Requerimientos + Compras (incluida la
  ruta Caja Chica). Quedan fuera de esta fase, documentado solo como
  pendiente: Almacen (recepcion fisica, carga masiva, incidencias, salidas,
  Nota de Inventario, envios/tracking) y evaluacion/reevaluacion de
  Proveedores (Jonathan aun no tiene el TO-BE cerrado, 40% de avance).

- **DEC-L006 — `producto_variante.attribute_type` ampliado a `CLASE`/`CLASE + TALLA`.**
  Al aplicar el seed del catalogo contra la BD real (2026-09-17) se detecto que
  el Excel origen (`13_Catalogo_SKU`, columna `ATRIBUTO`) trae 3 valores
  distintos: `TALLA` (167 filas), `CLASE + TALLA` (8 filas) y `CLASE` (1
  fila) — el CHECK original de `0008_producto.sql` solo contemplaba
  `TALLA/COLOR/MODELO/OTRO`. Se amplio el constraint para incluir `CLASE` y
  `CLASE + TALLA` tal cual vienen del origen, en vez de remapearlos a `OTRO`
  (evita perdida de informacion). Pendiente de confirmar con Jonathan si las
  8 filas `CLASE + TALLA` deberian modelarse como dos variantes separadas
  (una fila por atributo) en vez de un tipo compuesto.

- **DEC-L007 — Bugs encontrados y corregidos en la prueba end-to-end del Lote 1 (2026-09-17).**
  Al probar el flujo real en navegador (login SOLICITANTE -> crear
  requerimiento -> enviar a aprobacion -> verlo en bandeja LOGISTICA) aparecieron
  2 bugs que el typecheck/build no detectan (dependen de datos/RLS reales):
  1. `src/services/auth.service.ts`: la consulta de roles usaba el alias
     `rol:rol_id(code)`, pero la columna real de `usuario_rol` es `role_id`
     (ver `0004_seguridad.sql`). Al no revisar el `error` de esa consulta, el
     embed fallaba en silencio y TODO usuario quedaba sin roles (bloqueaba
     cualquier verificacion de permiso). Corregido a `rol:role_id(code)`.
  2. `supabase/migrations/0033_rls_modulo_requerimientos.sql`: el `WITH CHECK`
     de `requerimiento_update` exigia `status = 'BORRADOR'` sobre la fila
     NUEVA, lo que hacia imposible para el dueno (SOLICITANTE) la transicion
     BORRADOR -> PENDIENTE_APROBACION (el propio "enviar a aprobacion" nunca
     podia completarse). Corregido: el dueno puede dejar la fila en
     `BORRADOR` o `PENDIENTE_APROBACION`; cualquier otro estado requiere
     LOGISTICA/ADMIN. Aplicado tanto en el archivo fuente como con un ALTER
     directo sobre la BD ya desplegada.

- **DEC-L005 — Fleetbase descartado.** Se evaluo adaptar el open-source
  Fleetbase (github.com/fleetbase/fleetbase): PHP/Laravel + Ember.js, licencia
  AGPL-3.0 (o USD 25k/año comercial), enfocado en despacho/fleet/ultima
  milla. No cubre requisiciones, RFQ, proveedores, almacen ni caja chica, y no
  comparte nada del stack elegido (Next.js + Supabase + Render). Se construye
  a medida replicando el patron ya probado en RRHH-SYSTEM.

## Pendientes de decision de negocio (con Jonathan/Gerencia)

Implementados como filas CONFIGURABLES en las tablas `REGLA_*` (nunca
hardcodeadas), a validar antes de marchar en produccion:

- PD-01 — Visibilidad de costo de compra para el rol COMPRAS/LOGISTICA.
- PD-02 — Umbral/obligatoriedad de guia de remision (en la entrega directa al CECO ya es obligatoria, DEC-L084; falta decidirlo para la recepcion en almacen).
- PD-03 — Porcentaje de penalidad y cuando aplica.
- PD-04 — Rangos de aprobacion monetaria y excepciones por tipo de compra/proveedor.
  **Resuelto en DEC-L118** (antes DEC-L061, sin rangos): topes por el total con IGV —
  Logística hasta S/ 3,000, PyC hasta S/ 5,000, Gerencia por encima; caja chica hasta S/ 800.
- PD-05 — Umbral de alerta/aprobacion de Caja Chica (no usar el historico de
  S/ 4,900 como regla general).
- PD-06 — Familias/productos de alta rotacion habilitados para orden
  automatica via convenio.
- PD-07 — Vida util de EPP (pendiente con SSOMA).
- PD-08 — Si el solicitante externo tendra portal propio o solo tracking.
- PD-09 — Habilitación y calificación de proveedores por empresa (hoy global,
  DEC-L069; la V38.7 las maneja por proveedor + empresa).
- PD-10 — Si una evaluación vencida debe frenar compras o deshabilitar al
  proveedor (hoy solo advierte, DEC-L070).
- PD-11 — Si la evaluación F-LOG-07 exige una OC recibida del proveedor (la
  V38.7 lo exige en un lugar y lo hace opcional en otro).
- PD-12 — Frecuencia de reevaluación según criticidad (hoy 12 meses para todos).
- PD-13 — Separar quién registra de quién habilita un proveedor (hoy LOGISTICA
  y ADMIN pueden hacer ambos).
- ~~PD-14 — Fecha de entrega comprometida en la OC~~ — resuelto por DEC-L089
  (fecha comprometida) y DEC-L103 (puntualidad del proveedor).
- PD-15 — Datos bancarios, cuenta de detracciones y consulta SUNAT automática
  en la ficha del proveedor (fuera del Lote 19a).
- PD-16 — Si el solicitante puede proponer proveedores nuevos (hoy solo
  Logística/Admin los registran).
- Pendiente adicional (RESUELTO por inspeccion directa del Excel, confirmar
  igual con Jonathan): la hoja `13_Catalogo_SKU` solo tiene 2 niveles de
  clasificacion antes del producto (`COD_FAMILIA`/`FAMILIA_FINAL` y
  `COD_SUBFAMILIA`/`SUBFAMILIA_FINAL`), no 3. Se mapearon como
  `TIPO_PRODUCTO` y `FAMILIA_PRODUCTO` respectivamente (verificado: EP con
  subfamilias 01-04 = exactamente las 4 categorias EPP oficiales del
  informe). `SUBFAMILIA_PRODUCTO` (nivel 3 del diccionario, NOT NULL) no
  tiene dato de origen: se creo una subfamilia `00 GENERAL` de paso por cada
  familia (`scripts/seed_catalogo_sku.py`). Ajustar cuando Jonathan defina
  subfamilias reales. **Aclarado en DEC-L034**: en el Excel esos 2 niveles
  se llaman Familia y Subfamilia, y asi se muestran en la UI.
- El maestro origen NO trae UOM (confirmado en el Informe V38 Final, seccion
  6). Se sembro `unidad_medida.code = 'ND'` como placeholder explicito
  (`0007_maestros_clasificacion.sql`) y los 725 productos se cargan con esa
  unidad hasta completar el dato real.
