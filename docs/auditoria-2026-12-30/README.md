# Auditoría de Turboyomi para Windows

30 de diciembre de 2026 · Kotlin/JVM y Compose Desktop · base local `772d43fc8`

## Estado de las correcciones

Aplicadas el 30 y 31 de diciembre de 2026 sobre el mismo árbol de trabajo. Las secciones siguientes conservan el diagnóstico original, con las rutas y líneas de entonces.

| # | Hallazgo | Estado | Cambio y comprobación |
|---:|---|---|---|
| 1 | Renombrar solo mayúsculas | Corregido | `DownloadFiles.kt` mueve en dos pasos con la ruta vigente y deshace el primero si falla el segundo. La cola conserva los capítulos. `DownloaderTest` |
| 2 | Descarga sin publicar marcada como terminada | Corregido | Todo movimiento se verifica antes de borrar, indexar o anunciar éxito. Una prueba ocupa el destino a mitad de descarga, en CBZ y carpeta: termina en error, conserva las páginas y al reintentar no vuelve a pedirlas |
| 3 | Un perfil temporal cambia Windows | Corregido | Con `TURBOYOMI_HOME` no se registran protocolos, copias ni inicio con Windows. Comprobado con el ejecutable empaquetado: las cinco asociaciones no cambiaron |
| 4 | Listados repetidos al descargar | Corregido | Un índice por capítulo. Medido contra un servidor local, ver abajo |
| 5 | Presupuesto de memoria del lector | Corregido en la caché | El límite se aplica al insertar y respeta lo visible. `DecodedPageCacheTest`. Medido con tiras largas, ver abajo |
| 6 | Portadas canceladas | Corregido | Dos trabajadores sin marcas previas. `DesktopImageLoaderTest` cancela un lote de diez |
| 7 | Respuestas inválidas como portada | Corregido | Se valida la imagen antes de sustituir la anterior y al leer la caché. Un JPEG sin marcador de fin se trata como truncado |
| 8 | Fuente ausente vacía la cola | Corregido | Las entradas esperan a su extensión y la pestaña Descargas lo indica |
| 9 | Dos almacenes de ediciones | Corregido | Escritura atómica, vuelta atrás si falla la base, copia del JSON ilegible y campo opcional en la copia de seguridad que Mihon ignora |
| 10 | Nombres de temas a 800 × 600 | Corregido | Las miniaturas se reducen según la altura de la ventana y hay botones para avanzar. `OnboardingTest` a tamaño mínimo |
| 11 | Guardar página bloquea el lector | Corregido | Lectura y escritura fuera del hilo de interfaz, por temporal, con el nombre del capítulo de la página |
| 12 | Acciones y mensajes del lector | Corregido | Menú también en páginas divididas, confirmación solo tras copiar y causa concreta del error |
| 13 | Versión incompleta | Corregido | Mensaje propio cuando faltan el MSI o las sumas. No se añadió enlace a la publicación |
| 14 | Prueba de espacio libre | Corregido | Usa el proveedor inyectable |
| 15 | Compatibilidad de extensiones | Medido de nuevo | Ver abajo |
| 16 | Coste de la suite | Reducido | Dos JVM de prueba en paralelo, sin compartir proceso. No se agruparon pruebas puras |
| 17 | Consulta completa para portadas | Corregido | Consulta `libraryCovers` de cuatro columnas, sin migración |
| 18 | Precarga lineal | Corregido | Solo se recorren los índices de la ventana |

**Compatibilidad de extensiones.** Misma selección de 100 paquetes del informe de octubre, con navegador embebido: **87,6 %**, 78 de 89 evaluables, sin fallos de instalación, de carga ni de API de Android. Seis paquetes ya no están en el repositorio y cinco sitios bloquearon la petición. Los once no superados son seis de red, dos por tiempo, dos que exigen configurar un servidor y un 404. La muestra previa sacó a la luz dos extensiones que fallaban con `IncompatibleClassChangeError` al llamar métodos estáticos de interfaces. `AndroidBytecodeFixer` lo corrige y tiene prueba.

![Asistente a 800 × 600 después del cambio](small-corregido.png)

### Encontrado durante las correcciones y corregido

**19. Los ajustes se guardaban borrando antes el archivo anterior · media.** `JavaSharedPreferences.kt` borraba el XML y después copiaba el temporal encima. Un cierre brusco entre ambos pasos dejaba el perfil sin ese archivo. Ahora el temporal se escribe hasta el disco y sustituye al anterior en un solo movimiento atómico. Windows rechaza ese movimiento mientras otro proceso tiene el archivo abierto, así que se reintenta durante unos 200 ms. `AndroidCompatBootTest` lee el archivo sin parar mientras se guarda: antes faltaba en 2.101 lecturas, ahora en ninguna.

**20. El navegador embebido dejaba de emitir eventos · media.** La causa no estaba en el navegador, sino en la cola de mensajes del hilo principal de Android (`ShadowPausedMessageQueue.java`). Un aviso que llegaba entre comprobar que la cola estaba vacía y empezar a esperar se perdía, y el hilo dormía hasta reiniciar la aplicación. Desde ese momento no respondía ninguna extensión que usara WebView. El aviso ahora queda anotado y se consulta antes de esperar. `ShadowPausedMessageQueueTest` lo reproduce. En una prueba de carga de 20 segundos se perdían 5 avisos de 171.878, y ahora ninguno de 230.398. `CloudflareChallengeTest` fallaba en 2 de 12 ejecuciones y no ha fallado en las 21 posteriores.

**21. La primera serie local podía quedarse sin portada ni datos · media.** Al abrir dos archivos a la vez por primera vez, dos hilos iniciaban la biblioteca 7-Zip y uno fallaba con `SevenZipJBinding wasn't initialized successfully last time`. `ArchiveReader.kt` la inicia ahora una sola vez. `ArchiveReaderFirstUseTest` abre ocho archivos a la vez en un proceso nuevo: antes fallaban seis.

**22. La ventana podía ser más alta que la pantalla · baja.** Con escala de 150 % medía 788 píxeles de alto sobre 728 disponibles. El tamaño inicial y el mínimo se limitan ahora al área de trabajo, también en el navegador embebido. Además, la pantalla principal es la que indica Windows y no la primera de su lista. `WindowStateStoreTest` cubre monitores a la izquierda y encima del principal, y una ventana repartida entre dos.

### Comprobaciones que habían quedado pendientes

| Comprobación | Resultado |
|---|---|
| Escala de 125 % y 150 % | Biblioteca, explorar, ajustes, apariencia y botones de la ventana correctos con el ejecutable empaquetado. El lector se vio a 125 %. La escala se forzó con `sun.java2d.uiScale`, sin cambiar la de Windows. De aquí salió el hallazgo 22 |
| Memoria del lector | 20 tiras de 1600 × 20.000: 368 MB en reposo, máximo de 1.226 a 1.294 MB, unos 740 MB al cerrar. Estable en cinco aperturas seguidas |
| Efecto del límite de caché | El máximo de la caché baja de 725 a 602 MB con esas tiras. Sin diferencia con páginas de 800 × 12.000 |
| Descargas | Servidor local. 1.000 páginas pasan de 2,1 a 1,8 s. Reanudar ese capítulo pasa de 0,97 a 0,28 s. Sin diferencia con 200 páginas. En internet el tiempo lo marca la red |
| Paquete MSI | Generado y extraído sin instalar. Sus 432 archivos son idénticos a la imagen probada. Instalación por usuario, código de actualización fijo, retirada de la versión anterior, accesos directos y protocolos correctos. El guion que entrega la actualización al instalador espera al cierre de la aplicación y admite rutas con espacios y tildes |

**Sin comprobar.** La instalación y la actualización reales del MSI, porque sustituirían la copia instalada en este equipo. Conviene hacerlas en una máquina virtual. Tampoco se han usado dos monitores físicos: este equipo tiene uno.

### Verificación final

`gradlew spotlessCheck test :desktop-core:cefTest :desktop-app:appImage --continue` terminó correcto en 27 minutos. Los resultados suman 737 pruebas, incluidas las 14 del navegador real, ninguna fallida ni omitida. También pasaron `check-licenses.sh`, `check-no-android.sh` y `git diff --check`. Con la imagen resultante y un perfil aislado, la primera serie local abierta mostró portada, autor y resumen. Los datos reales quedaron idénticos.

El paquete MSI se generó y revisó antes de corregir el hallazgo 21, así que hay que volver a generarlo antes de publicar.

## Decisión de entrega

**Recomiendo aplazar la publicación hasta corregir y probar los tres hallazgos de prioridad alta.** Afectan a la ubicación de capítulos descargados, la confirmación de descargas y la integración con Windows. Los siguientes cambios con mayor beneficio son reducir las lecturas de disco, corregir la cancelación de portadas y hacer que el lector informe los fallos de archivo.

La auditoría incluye los cambios locales presentes al comenzar, entre ellos 31 archivos con diferencias frente al último commit y archivos nuevos de compatibilidad, imágenes y pruebas. El resultado describe este árbol de trabajo. El módulo Android `app/` es una referencia y queda fuera del producto compilado. No se modificó el código de la aplicación.

**Cómo leer la evidencia.** «Reproducido» indica una ejecución local. «Código» identifica una ruta concreta sin inducir el fallo completo en la interfaz. «Riesgo» requiere medir frecuencia o impacto en uso real. Las rutas de escritorio parten de `desktop-app/src/main/kotlin/`. Conservo los números de línea del árbol revisado.

## Resultados de verificación

**18 hallazgos**, 3 de prioridad alta, 13 de prioridad media y 2 de prioridad baja. La prioridad pondera el impacto y la posibilidad de recuperación. No todos son errores reproducidos.

| Comprobación local | Resultado |
|---|---|
| Windows, OpenJDK 23.0.2, Gradle 9.8.2, `gradlew.bat spotlessCheck test --continue` | Primera ejecución en 51 min 16 s. 699 pruebas, 698 aprobadas, una fallida, ninguna omitida según XML |
| Mismo comando sin cambiar el código | Correcto en 36 s. Volvió a pasar el módulo que falló, incluidas sus 37 pruebas. Gradle reutilizó las tareas vigentes, 213 de 215. No fue una segunda ejecución completa |
| Aplicación y núcleo de escritorio | 393 y 72 pruebas aprobadas respectivamente en la primera ejecución |
| Dominio, datos, presentación y archivos | 93, 2, 25 y 9 pruebas aprobadas respectivamente |
| Compatibilidad Android, adaptadores, API de fuentes, cargador y pruebas del evaluador de extensiones | 9, 7, 6, 39 y 7 pruebas aprobadas respectivamente |
| Código común | 36 de 37 en la primera ejecución. El hallazgo 14 explica la diferencia |
| Formato, licencias, importaciones de Android y `git diff --check` | Correctos |

**Qué se ejercitó.** Las pruebas de escritorio incluyen navegación inicial, biblioteca, cancelación de actualizaciones, restauración repetida y dañada, CBZ, carpetas, CB7, EPUB, caché de portadas sin conexión, lector paginado y vertical, seguimiento y actualizador con dependencias controladas. Las pruebas específicas de renombrado y presupuesto de caché también se repitieron con las clases recién compiladas. Las mediciones de disco y SQL son experimentos separados de la suite.

**Qué queda sin certificar.** No se utilizaron cuentas, biblioteca ni copias reales. No se ejecutaron la prueba separada de CEF real, instalaciones de extensiones externas, una actualización MSI, generación de paquetes ni validación manual en varios monitores, sistemas o escalas de DPI. La evaluación visual directa se limitó al arranque y al asistente. La revisión de otros flujos combina código y pruebas automatizadas. La primera ejecución avisó de APIs obsoletas de Gradle que deberán revisarse antes de adoptar Gradle 10.

## Prioridad alta

### 1. Cambiar solo las mayúsculas puede ocultar las descargas

**Reproducido en el componente de archivos.** En `DownloadManager.kt:343–392`, tanto para fuentes como para mangas, el cambio de mayúsculas se hace en dos pasos. Se mueve la carpeta a un nombre temporal y se vuelve a usar el mismo objeto para el segundo movimiento. En `compat-shims/.../UniFile.kt:14–18,59` ese objeto conserva la ruta original. El segundo movimiento busca una carpeta que ya no está allí.

Con una carpeta de prueba `Serie/01.cbz`, renombrar a `SERIE_tmp` y luego a `SERIE` con el mismo objeto deja el capítulo en el temporal. El usuario puede ver que desaparecen sus descargas. El archivo sigue siendo recuperable. Además, la cola del manga se retira antes de conocer el desenlace.

**Corregir y comprobar.** Trabajar con la ruta que devuelve cada movimiento, deshacer el primero si falla el segundo y actualizar el índice con la ruta final. Probar fuente y manga, cambios normales y solo de mayúsculas, destino ocupado y reinicio. El capítulo debe abrirse sin red y conservar sus bytes.

### 2. Una descarga puede figurar como terminada sin publicarse

**Código y fallo de sistema de archivos reproducido.** En `Downloader.kt:501–511,694–705` se ignora el booleano de `renameTo` para carpeta y CBZ. En CBZ se eliminan además las páginas de trabajo. Sin una excepción, se añade el capítulo al índice y se marca como descargado. La comprobación de destino al inicio, líneas 435–441, cubre un destino previo, pero no un bloqueo o una colisión sobrevenida al finalizar.

En Windows con JDK 23, intentar mover un temporal a un archivo ya existente devolvió `false` y conservó ambos. Es una prueba de la operación, sin forzar un fallo en una descarga real. En las líneas 589 y 630 se ignora también el resultado al renombrar páginas. Incluso con éxito, el objeto devuelto aún apunta a `001.tmp` y alimenta `page.uri` en la línea 553.

**Corregir y comprobar.** Validar el movimiento y la existencia del destino antes de borrar, indexar o anunciar éxito. Ante un error conservar un estado reanudable y ofrecer reintento. Inyectar un fallo después de escribir el último byte en ambos modos. Asegurar que el estado sea de error, que el capítulo no aparezca como disponible y que reanudar no repita descargas válidas.

### 3. Un perfil temporal cambia asociaciones del usuario en Windows

**Reproducido en Windows.** `Main.kt:179` llama a `ProtocolRegistrar.register` también cuando se define `TURBOYOMI_HOME`. `ProtocolRegistrar.kt:26–64` escribe en las clases de Windows del usuario. Al iniciar la versión de desarrollo, los cuatro esquemas de enlaces y `Turboyomi.Backup` quedaron apuntando a un archivo de argumentos temporal. Borrar el perfil en ese momento rompería la apertura desde otras aplicaciones.

**Efecto de la auditoría.** Se comprobaron las cinco órdenes y se redirigieron exclusivamente las que apuntaban al temporal de esta auditoría al ejecutable local instalado. Se verificaron de nuevo las cinco. Se desconoce si antes había una asociación personalizada. El arranque empaquetado también puede aplicar preferencias de inicio con Windows en `Main.kt:218–223`. No se confirmó un cambio en esa preferencia.

**Corregir y comprobar.** Desactivar estas integraciones en perfiles aislados salvo petición explícita. Inyectar un destino de prueba para el registro. Comparar las asociaciones antes y después de abrir y cerrar un perfil aislado, tanto con Java como con el ejecutable.

## Rendimiento y uso de recursos

### 4. Enumeración repetida al descargar capítulos largos · media

`Downloader.kt:539–544` busca cada imagen con `tmpDir.listFiles()`. `UniFile.kt:33` crea además un objeto por entrada. Para una reanudación con N páginas existentes se enumeran hasta N² entradas. En una descarga nueva la carpeta crece y el trabajo acumulado también es cuadrático.

| Archivos sintéticos | Entradas enumeradas en N listados | N listados | Un listado |
|---:|---:|---:|---:|
| 100 | 10.000 | 104 ms | 1,37 ms |
| 500 | 250.000 | 1.579 ms | 7,48 ms |
| 1.000 | 1.000.000 | 6.407 ms | 2,19 ms |

**Medición acotada.** Una pasada con `File.listFiles()`, archivos vacíos en el volumen temporal, JDK 23 y Gradle activo. Hay ruido de caché y carga. Se excluyen HTTP, creación de objetos UniFile, imágenes y compresión. Las cifras no predicen cuánto durará una descarga. Construir un índice por número al abrir el capítulo, excluir temporales, preservar las reglas de páginas divididas y mantener una comprobación final. Medir después con cinco repeticiones por tamaño, en frío y en caliente.

### 5. El presupuesto de memoria del lector se aplica tarde · media

**Reproducido con tamaños simulados.** `DecodedPageCache.kt:39–83` incorpora páginas en `put` y recorta en `retainAround`, llamado por los visores al cambiar de página. Con límite de 100 bytes y cinco objetos de 100 bytes declarados, tras una retención inicial quedaron cinco entradas hasta la siguiente retención, que dejó una. Se probaron metadatos, sin reservar mapas de bits grandes.

`PageContent.kt:96–102,256` lee todos los bytes con hasta dos decodificaciones simultáneas. `PageDecoder.kt:51–89,143` limita a 150 millones de píxeles y crea la imagen completa antes de dividirla. A cuatro bytes por píxel serían unos 572 MiB para una página extrema frente a 512 MiB de caché. El recorte puede compartir memoria con la imagen original. No se observó un agotamiento de memoria.

**Medida.** Aplicar el presupuesto al insertar, proteger las páginas visibles y contabilizar por separado las pendientes de liberar. Medir memoria nativa además del heap, latencia al cambiar de página y recuperación al cerrar el lector con tiras largas, rotación y desplazamiento rápido.

### 6. La cola de portadas pierde trabajo al cancelarse · media

**Código local nuevo.** `LibraryCoverSync.kt:76,99–110,148–153` registra todas las URL antes de obtener uno de dos permisos. Si cambia la biblioteca o el conjunto de fuentes, `collectLatest` cancela el lote. Quien aún esperaba permiso nunca entra en el bloque que retira la marca de intento. La siguiente emisión omite esas URL. La carga al visualizar una portada puede disimular el problema, pero la preparación sin conexión queda incompleta.

Usar dos trabajadores, deduplicar el trabajo activo y distinguir cancelación, error transitorio y éxito. Probar diez portadas, bloquear dos respuestas, emitir un cambio y liberar la red. Las diez deben estar disponibles después, sin reiniciar.

### 7. Persistencia de respuestas inválidas como portadas · media

**Código.** `LibraryCoverSync.kt:147–149` acepta una respuesta exitosa. `CoverCache.kt:155–177` comprueba que no esté vacía y la publica mediante temporal. `MangaCoverFetcher.kt:101–103` prefiere el archivo existente. Una respuesta HTML con estado 200 puede ocupar el lugar de la imagen e impedir la recuperación automática en esa ruta.

Verificar que el contenido se pueda interpretar como imagen, conservar la última portada válida y permitir invalidar y volver a pedir una sola vez al fallar la decodificación. Probar respuesta HTML, imagen truncada, archivo vacío y recuperación posterior sin vaciar toda la caché.

## Continuidad y recuperación

### 8. Una fuente ausente puede borrar capítulos pendientes de la cola · media

**Código, con riesgo adicional durante el arranque.** `DownloadStore.kt:94–115` omite entradas si la fuente no está disponible y luego vacía todo el almacén. `Downloader.kt:116–119,747–758` vuelve a guardar solo las entradas reconstruidas. `DesktopSourceManager.kt:30–34` comienza con la fuente local y consulta el valor actual. `ExtensionManager.kt:79–84` lanza la recarga en una corrutina. No hay espera explícita en la restauración. Una extensión deshabilitada ya basta para descartar la entrada. La coincidencia temporal con el arranque depende de cuándo se cree el descargador.

Conservar las solicitudes pendientes de fuente y reconciliarlas cuando termine la carga. Probar reinicio con una fuente retrasada y otra ausente, restaurar la segunda y verificar el orden original sin duplicados. Diferenciar en la interfaz «esperando extensión» de «error de descarga».

### 9. Los cambios manuales de fichas tienen dos almacenes · media

**Código y riesgo de recuperación.** `MangaEdits.kt:44–68,85–97` actualiza un mapa, escribe `manga-edits.json` y después cambia la base y la carpeta. Si falla la lectura se usa un mapa vacío. El siguiente guardado puede sobrescribir ediciones anteriores. Si falla una escritura posterior, la ficha y las excepciones de actualización pueden quedar desalineadas.

La copia incluye los valores de la ficha, pero `BackupCreator.kt:82–102` no transporta el registro separado que los protege frente a actualizaciones. Al restaurar en otro perfil, una actualización puede reemplazar campos editados según las preferencias. El título tiene su propia regla en `UpdateMangaFromRemote.kt:109–150`. No se demostró pérdida de una biblioteca.

Guardar una copia recuperable del JSON ilegible, devolver un error al editor y definir qué se restaura sin cambiar el formato de Mihon. Probar editar autor y descripción, exportar, restaurar en un perfil nuevo y actualizar desde una fuente controlada.

## Interfaz y experiencia de uso

### 10. El asistente oculta los nombres de los temas a 800 × 600 · media

**Observación visual.** En la [ventana maximizada](large.png) se leen los nombres. En la [ventana de 800 × 600](small.png), el tamaño mínimo admitido, las tarjetas alcanzan el separador de «Siguiente» y se pierden sus etiquetas en la vista inicial. La selección y el botón principal siguen visibles. La fila se extiende a la derecha en ambos tamaños sin una indicación clara de cómo avanzar con ratón. Esto dificulta identificar los temas sin distinguirlos por color.

Las capturas proceden de los JAR locales de Turboyomi 0.1.0 del 25 de diciembre, ejecutados con JDK 23 y un perfil desechable. La prueba visual no certifica la compilación de los cambios posteriores. Se revisaron `ThemeStep.kt`, `AppThemePreferenceWidget.kt:73–100` y `Main.kt:310`. Reducir las miniaturas al faltar altura, conservar el nombre de la selección y ofrecer controles de desplazamiento y foco visible. Comprobar teclado, ratón, 100/125/150 % de escala y texto en español.

### 11. Guardar una página puede bloquear el lector · media

**Código.** El menú en `PageContent.kt:160–165` llama directamente a `ReaderScreen.kt:472–482`. Se leen todos los bytes antes de abrir el diálogo y se escribe el destino sin cambiar al despachador de E/S. Cancelar el diálogo ya incurrió en el coste de lectura. Una página de un capítulo adyacente puede recibir el nombre de `state.currentChapter` en vez del de `page.chapter`.

Separar el selector de archivos de la E/S, limitar la lectura inicial a la firma, copiar por bloques a un temporal y comunicar errores. Validar al guardar desde una tira con dos capítulos visibles, cancelar, simular un destino no escribible y mantener la navegación fluida.

### 12. Las acciones y los mensajes del lector no son uniformes · media

- `PageContent.kt:123–165` dibuja la mitad de una página dividida fuera del menú de guardar y copiar. Definir si se exporta la mitad o la página completa e indicarlo en el menú.
- `ReaderScreen.kt:358–363,393–398` muestra la confirmación de copia aun si el flujo de bytes es nulo. Las dos ramas duplican la operación y carecen de gestión local de fallos del portapapeles. Unificar la operación y confirmar únicamente después de copiar.
- `PageContent.kt:119–125,194–202` usa «No se pudo cargar la imagen» para descarga y decodificación. `HttpPageLoader.kt:244–260` distingue causas. Mostrar una causa breve y una acción apropiada, con detalle opcional. Probar red ausente, archivo retirado de la caché y formato ilegible.

### 13. La comprobación de versiones puede dar una respuesta equivocada · baja

**Código.** `AppReleases.latest` devuelve nulo si faltan el MSI o las sumas. `AppUpdater.kt:70–95` registra el motivo, pero al consultar manualmente comunica que no hay novedades. El usuario no puede distinguir una publicación incompleta de una versión al día. Separar los estados y ofrecer el enlace a la publicación. Probar ambos archivos ausentes por separado, versión igual, versión superior y fallo de conexión.

## Calidad, compatibilidad y mantenimiento

### 14. Una prueba compara espacio libre en dos instantes distintos · media

**Fallo observado.** `core/common/src/test/kotlin/eu/kanade/tachiyomi/util/storage/DiskUtilTest.kt:30` leyó 88.509.272.064 bytes frente a 88.509.263.872 esperados. La diferencia fue de 8.192 bytes. La implementación delega en `File.getUsableSpace`. Entre las dos lecturas cualquier escritura del sistema puede alterar el resultado. No hay evidencia de que el producto calcule mal el espacio. La propia prueba dispone de un proveedor inyectable. Usarlo para verificar el archivo consultado y el valor exacto, y limitar la integración real a propiedades estables del volumen.

### 15. La compatibilidad histórica no certifica los cambios actuales · media

El informe local del **20 de octubre de 2026** recoge 85 éxitos, 10 errores y 5 bloqueos excluidos. El 89,5 % publicado se calcula sobre 95 casos evaluables. Tres errores mencionan WebView sin Looper. Otros corresponden a conectividad, configuración, formato de consulta o una excepción de referencia nula. No es correcto atribuir los diez al lector. Hay cambios posteriores en `source-api`, incluidos modelos e interfaces. Repetir la muestra con la misma selección e identificar por separado carga, consulta, lectura y dependencias externas. El flujo de CI permite que falle la prueba del navegador real.

### 16. La verificación local tiene un coste elevado de arranque · baja

`desktop-app/build.gradle.kts:103–107` y `desktop-core/build.gradle.kts:42` usan `forkEvery = 1`. Se cuentan 121 archivos de pruebas de escritorio y 26 en el núcleo. La separación protege el estado global de Koin y AndroidCompat. Conviene medir por separado el coste de una JVM nueva y clasificar pruebas puras frente a las que inician la plataforma. Agrupar solo las primeras y comprobar que el resultado sea estable al alterar el orden.

## Consultas y precarga

### 17. Las portadas vuelven a consultar la biblioteca completa · media

**Medición con datos sintéticos.** `LibraryCoverSync.kt:58–72` usa la misma consulta general que `LibraryViewModel.kt:419`. Solo necesita identificador, fuente, portada y fecha de cambio. `MangaRepositoryImpl.kt:73–82` ejecuta `libraryView.sq`, que agrupa capítulos, historial y categorías. El filtrado de duplicados ocurre después de consultar. Un cambio de progreso puede forzar trabajo aunque el conjunto de portadas siga igual.

| Favoritos | Capítulos | Vista de biblioteca | Cuatro columnas de manga |
|---:|---:|---:|---:|
| 100 | 10.000 | 14,46 ms | 0,22 ms |
| 1.000 | 100.000 | 208,64 ms | 2,02 ms |
| 5.000 | 500.000 | 683,37 ms | 13,37 ms |

Se usó SQLite 3.50.4 en memoria desde Python, esquema e índices de los cinco archivos SQLDelight implicados sin anotaciones Kotlin, 100 capítulos por obra, historial para el 10 % y sin exclusiones ni categorías. Mediana de cinco lecturas completas después de calentar, con Gradle activo. Incluye creación de filas de Python. No mide el tiempo del repositorio Kotlin ni la interfaz. La proyección propuesta solo sirve para sincronizar portadas. Antes de adoptarla, comparar emisiones de ambas consultas al leer, añadir un favorito y cambiar una portada.

### 18. La precarga recorre el capítulo completo por cada página visible · media

**Código.** `HttpPageLoader.kt:76–85,155–178` arma una lista con la página actual, sus vecinas, el resto por delante y las anteriores en orden inverso. Solo después limita el rango a una página anterior y las configuradas por delante. Es trabajo lineal por petición aunque la ventana sea pequeña. Construir directamente los índices válidos en el mismo orden de prioridad. Verificar al avanzar y retroceder rápidamente en un capítulo de 1.000 páginas, sin duplicar solicitudes ni cancelar la página visible.

## Fortalezas que conviene preservar

- Las copias se escriben en un temporal, se validan antes de sustituir el destino y solo después se aplica la retención. La restauración procesa entradas por grupos y registra errores parciales.
- El actualizador comprueba el archivo antes de instalar, contempla cancelación y distingue la instalación MSI de la distribución portátil.
- El lector limita el paralelismo de decodificación, comprueba dimensiones y pospone liberar imágenes todavía visibles. Las mejoras de memoria deben respetar ese ciclo de vida.
- La actualización de biblioteca agrupa por fuente, limita la concurrencia y recopila fallos por obra. La estructura modular permite probar estos comportamientos con fuentes simuladas.

## Orden de intervención

1. **Antes de publicar**, corregir los movimientos de archivos y el aislamiento del registro. Añadir pruebas de integración con destinos ocupados y reinicio. Preservar la cola cuando falte una fuente.
2. **En la siguiente iteración**, reducir listados por capítulo, controlar memoria al insertar, reanudar portadas canceladas y asegurar la recuperación de ediciones.
3. **En la revisión de interfaz**, resolver los recortes, unificar las acciones del lector y distinguir mensajes de error. Medir navegación con teclado y escalado de pantalla.
4. **Como control de entrega**, repetir la suite completa, el navegador real, la muestra de extensiones y la instalación y actualización en un entorno descartable. Registrar versión, duración y causas externas.
