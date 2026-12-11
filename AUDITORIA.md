# Auditoría de entrega

El criterio de cobertura se tomó de [CONSIGNA.md](CONSIGNA.md). Las pruebas usan los archivos originales de `escenarios/`, variantes CUSTOM escritas como configuración privada y, para aislar el fallo de escritura, una base temporal instrumentada. Se compararon las huellas SHA-256 de los cuatro archivos del mock, los JSON originales, el asset de configuración y las reglas ProGuard con las de la copia inicial. Todas coincidieron.

## Matriz de cumplimiento

| Requisito textual | Implementación | Prueba | Evidencia | Resultado |
| --- | --- | --- | --- | --- |
| «Implementar MVVM y Repository» y mantener acceso a datos fuera de la UI | `MainActivity.onCreate`, `RobotRoute`, `RobotScreen`, `RobotViewModel`, `RoomRobotRepository` | Revisión de dependencias y `RobotViewModelTest` | La pantalla recibe `RobotUiState` y callbacks. Las pruebas del ViewModel inyectan `RobotRepository`. | Cumplido |
| «Exponer el estado mediante StateFlow y recolectarlo de forma compatible con el ciclo de vida» | `RobotViewModel.uiState`, `RobotRoute` | Revisión de código, filtro tras rotación y segunda suscripción en `initialFetchIsUniqueAndFilterCombinesWithRoomAndSearch` | `collectAsStateWithLifecycle()`. La nueva suscripción conserva el filtro y la búsqueda y no vuelve a solicitar la flota. | Cumplido |
| «Mantener la consulta manual y la carga inicial controlada» | `RobotViewModel.init` y `actualizar` | `initialFetchIsUniqueAndFilterCombinesWithRoomAndSearch`, Logcat `RobotMock` | La prueba mantiene la primera consulta suspendida, invoca Actualizar dos veces y comprueba una sola llamada. | Cumplido |
| «Conservar el mecanismo de configuración externa del mock» | `MockSettings.read`, `ApiClient` | ADB con `run-as` y comparación de huellas | Los JSON siguen ingresando por `files/mock_config.json`. Se conservó la configuración original del asset y el mecanismo de prioridad. | Cumplido |
| «Conservar […] la consulta auxiliar de operador» | `RobotViewModel.consultarOperador`, `RoomRobotRepository.findOperator` | `operatorFailureReportsPublicSourceAndDoesNotTouchFleetOrFallBack` y escenarios de operador | La prueba comprueba una sola llamada con origen PUBLIC al fallar y verifica que la flota sigue visible. | Cumplido |
| «Utilizar Room como fuente local observable de la flota» | `RobotDatabase.get`, `RobotDao.observarTodos`, `RoomRobotRepository.observeFleet` | `RoomRobotRepositoryTest` y lectura SQL por ADB | El resultado de GET ingresa al DAO. Las tarjetas proceden del `Flow` y conservan el timestamp remoto. | Cumplido |
| «Cada consulta HTTP exitosa devuelve una representación completa» y «los cambios del reemplazo deben ser atómicos» | `RoomRobotRepository.refreshFleet` | `failedInsertRollsBackDeletionAndEarlierInserts` y cambios CUSTOM | La prueba provoca un error al insertar la segunda fila y conserva íntegra la flota inicial. Al retirar la falla se aplica el reemplazo. | Cumplido |
| «Una lista vacía válida implica una flota vacía» | `RoomRobotRepository.refreshFleet`, `FleetStatus` | `unsuccessfulFetchesPreserveSnapshotAcrossReopenUntilSuccessfulEmpty` y EMPTY | La prueba recibe 200 con lista vacía, verifica cero filas y reabre la base con cero filas. | Cumplido |
| «Un error de comunicación no debe eliminar la última información válida» | `RoomRobotRepository.refreshFleet`, `RobotViewModel.actualizar` | HTTP_ERROR, TIMEOUT, JSON inválido y prueba instrumentada de conservación | Los fallos dejan intacta la lista de filas, con el mismo `updatedAt`. | Cumplido |
| «Distinguir carga inicial, flota vacía confirmada, error sin datos y error con datos almacenados» | `RobotViewModel` y `FleetStatus` | `initialEmptyIsLoadingThenErrorAndOnlySuccessConfirmsEmpty` | La prueba comprueba carga con y sin datos, error con y sin filas y vacío solo tras una actualización exitosa. | Cumplido |
| «Conservar los datos ante muerte del proceso y reapertura, incluso si la siguiente consulta falla» | `RobotDatabase.get`, `RoomRobotRepository.observeFleet` | Reapertura de la base instrumentada y prueba de proceso en el emulador | La base se vuelve a abrir con la misma flota. | Cumplido |
| «Alternar entre todos los robots y aquellos en condición crítica» y «estado ERROR o batería estrictamente inferior al 20%» | `RobotScreen`, `RobotViewModel.visibleFleet`, `OperationPolicy.isCritical` | `criticalRequiresErrorOrBatteryBelowTwenty` y NORMAL, LOW_BATTERY, RECOVERED, THRESHOLD, WORKING, STALE | El predicado unitario comprueba casos independientes, incluido 20% y WORKING. El filtro se actualiza al cambiar las filas de Room. | Cumplido |
| «Conservar el filtro ante cambios de configuración» y «mantener la búsqueda por nombre o ID» | `RobotViewModel.selection`, `search`, `visibleFleet` | Rotación en emulador y `initialFetchIsUniqueAndFilterCombinesWithRoomAndSearch` | Críticos permanece seleccionado al volver a vertical, con la misma cantidad y sin GET adicional. Las pruebas buscan por fragmentos de nombre e ID con mayúsculas mezcladas. | Cumplido |
| «La UI debe mostrar el estado y la batería» | `RobotCard` | Inspección de jerarquía de accesibilidad y presets | La tarjeta expone estado y batería como texto. Crítico y el motivo se leen como etiquetas. | Cumplido |
| «Estado IDLE» y «batería mayor o igual a 20%» | `OperationPolicy.blockers`, `RobotViewModel.solicitar` | `workingErrorAndPendingEachBlockOperations`, `batteryAndAgeUseInclusiveLimits`, CUSTOM | Las pruebas bloquean WORKING, ERROR y 19%. Permiten IDLE y 20% con telemetría vigente. | Cumplido |
| «Antigüedad de telemetría no mayor a 30 segundos, calculada desde updatedAt» | `OperationPolicy.ageMs`, `blockers`, `RobotViewModel.clock` y `solicitar` | `batteryAndAgeUseInclusiveLimits`, `operationRechecksExactClockAndCurrentRobotEvenBeforeNextUiTick`, STALE | 30.000 ms habilita y 30.001 ms bloquea. El test del ViewModel cambia el reloj antes de que la UI procese un nuevo tick y comprueba cero POST. | Cumplido |
| «Ninguna solicitud en curso para ese robot» y «evitar solicitudes duplicadas» | `RobotViewModel.solicitar`, `setOperation` | `duplicateCallsAreGuardedBeforeReadingRoomAndOtherIdsRunIndependently` y contadores `RobotMock` | Ocho intentos para un ID mientras se suspende la lectura originan una consulta por ID y luego un POST. Un segundo robot conserva independencia. | Cumplido |
| «La validación debe existir también fuera del botón […] mostrar el motivo» | `RobotViewModel.solicitar`, `OperationPolicy.blockers`, `RobotScreen` | `operationRechecksExactClockAndCurrentRobotEvenBeforeNextUiTick` | La invocación directa con edad vencida, batería cambiada o ID ausente produce motivo y cero POST. La pantalla muestra las causas vigentes. | Cumplido |
| «Distinguir solicitud en curso, aceptada, rechazada explícitamente y resultado desconocido» y «la aceptación no demuestra ejecución física» | `OperationResult`, `RoomRobotRepository.requestOperation`, `OperationStatus` | `RobotViewModelTest`, ACCEPTED, REJECTED y OPERATION_TIMEOUT | Los tipos separan decisión y fallo de comunicación. La telemetría continúa llegando de Room. | Cumplido |
| «No reenviar automáticamente […] al rotar, reiniciar o recuperar la comunicación» y conservar resultados en segundo plano | `RobotViewModel.solicitar`, `ApiClient`, `RobotRoute` | `timeoutIsUnknownAndCancellationReleasesReservationWithoutRetry` y Logcat | La prueba mantiene el resultado desconocido tras un GET posterior y verifica la liberación de la reserva al cancelar. El cliente conserva `retryOnConnectionFailure(false)`. | Cumplido |
| «Entregar el código fuente completo con sus scripts de build» y «no alterar el mecanismo del mock» | Wrapper, configuración Gradle, código fuente, [DEFENSA.md](DEFENSA.md) y [README.md](README.md) | Build, lint y comparación de SHA-256 | Se compiló con las versiones de la consigna. El único cambio en permisos del Wrapper fue marcar `gradlew` como ejecutable. | Cumplido |

## Compilaciones y pruebas

| Ejecución | Resultado |
| --- | --- |
| `./gradlew :app:assembleDebug` | APK Debug generado e instalado en Android API 34. |
| `./gradlew :app:testDebugUnitTest` | 9 pruebas, 0 fallos. |
| `./gradlew :app:lintDebug` | 0 errores y 12 avisos sobre versiones fijadas, uso de kapt, backup e ícono del proyecto base. Se corrigió el atributo del tema original que requería API 27 mediante `values-v27`. |
| `./gradlew :app:assembleRelease` | APK Release generado y minificado con R8, con las reglas ProGuard originales. |
| `./gradlew :app:assembleDebugAndroidTest` y `adb shell am instrument -w -r ar.edu.dai.robotmonitor.test/androidx.test.runner.AndroidJUnitRunner` | 2 pruebas, 0 fallos en API 34, incluida la reversión de una escritura incompleta. |

El entorno usó JDK 17.0.21, Gradle Wrapper 8.7 y Android SDK 34. La copia de trabajo se recibió sin metadatos Git. Las verificaciones se hicieron con builds locales y un AVD aislado.

## Escenarios con evidencia en Android API 34

Todos los escenarios originales se cargaron en `files/mock_config.json` con ADB y `run-as`. Para comprobar persistencia, se consultó `robots.db` con SQLite en el dispositivo y se usó `am force-stop` sin borrar datos. Los números de Logcat corresponden al contador del proceso que hizo la llamada.

| Escenario | Evidencia observada |
| --- | --- |
| NORMAL | GET #1. Tres filas en Room. Críticos mostró R02 y R03. R02 presentó el aviso de batería y R03 el de estado ERROR. |
| LOW_BATTERY | GET #2. R01 quedó con 10%, bloqueado por batería. Los tres robots aparecieron en Críticos. |
| RECOVERED | GET #3. R03 pasó a IDLE con 80%. Críticos mostró R01 y R02. |
| THRESHOLD | GET #4. Room guardó R02 con 20%. En Críticos quedó solo R03. |
| WORKING | GET #5 en la serie de filtros. R01 siguió fuera de Críticos. Al mostrar Todos, la tarjeta quedó deshabilitada y mostró «El robot está trabajando». |
| STALE | GET #6 en la serie de filtros. Se vieron 60 s de edad, el control de R01 quedó deshabilitado y Críticos siguió mostrando dos robots. |
| CUSTOM original y variantes | GET #7, #8 y #9. Se pasó de R01/R02/R03 a cuatro IDs nuevos con 19%, 20%, 21% y estados IDLE, WORKING y ERROR. El siguiente reemplazo cambió A-19 de 19% a 20%, añadió D-21 y eliminó los demás. |
| Configuración inválida | IDs duplicados, batería 101 y JSON malformado produjeron mensajes visibles. SQLite conservó las dos filas y sus timestamps exactamente. La prueba de rollback de Room fuerza además un error posterior al borrado. |
| HTTP_ERROR y TIMEOUT | GET #13 y #14. Se vio el aviso y se conservaron `A-19` y `D-21`, ambos con `updatedAt=1797026978097`. Al cerrar el proceso y reabrir con cada fallo, los PID cambiaron y cada proceso nuevo registró un solo GET #1. Las filas siguieron idénticas. |
| EMPTY y error sin caché | Tras EMPTY se vieron «Flota vacía confirmada» y 0 de 0. SQLite devolvió cero filas. Después de una reapertura con HTTP 503 se vieron 0 de 0 y «Sin datos almacenados». Al cargar NORMAL con Actualizar reaparecieron tres filas nuevas. |
| Búsqueda y rotación | La búsqueda `oRi` mostró R03. `zzz` mostró 0 de 3 y el aviso de falta de coincidencias. Críticos siguió seleccionado tras rotar y volver a vertical. Búsqueda y filtro generaron cero GET. Al rotar durante un GET manual se registró un solo GET. |
| ACCEPTED | Cuatro pulsaciones de R01 dieron un único `POST /robots/R01/operations #1 mode=ACCEPTED`. La captura durante el envío mostró «Solicitud en curso» y el botón deshabilitado. La aceptación persistió al rotar y al volver de segundo plano. Room siguió indicando IDLE y 65%. |
| REJECTED | `POST /robots/R01/operations #2 mode=REJECTED`. Se mostró «Rechazo explícito» y el detalle del gateway. |
| OPERATION_TIMEOUT | `POST /robots/R01/operations #3 mode=TIMEOUT`. Se mostró «Resultado desconocido». Volver a la Activity y luego actualizar la flota conservaron ese resultado sin otro POST. |
| Concurrencia por ID | La captura mostró «Solicitud en curso» en ALFA-20 y BETA-21 simultáneamente. Logcat registró `POST /robots/ALFA-20/operations #4 mode=ACCEPTED` y `POST /robots/BETA-21/operations #5 mode=ACCEPTED`, uno por ID pese a pulsaciones repetidas. |
| Vencimiento en pantalla | EXP-20 comenzó elegible en CUSTOM al 20%. Llegó a 34 s con el aviso de telemetría vencida y el botón deshabilitado. El único GET fue el que cargó la flota inicial de esa prueba. |
| Operador | MOCK devolvió «Operador de laboratorio (@demo) · Mock local». PUBLIC devolvió «Leanne Graham (@Bret) · HTTPS público». Ambos dejaron idénticas las filas de SQLite y los contadores de la flota. |

## Verificaciones de concurrencia y ciclo de vida

- En RECOVERED, un POST de R03 fue aceptado con 80% e IDLE. En THRESHOLD, un POST de R02 fue aceptado con exactamente 20%. Cada caso tuvo un solo GET y un solo POST. La validación exacta de 30.000 y 30.001 ms quedó cubierta por la prueba unitaria.
- Logcat en formato epoch ubicó el cambio de orientación 11 ms después de iniciar el GET, dentro de la demora original de 600 ms, y 312 ms después de iniciar el POST, dentro de sus 1.800 ms. No hubo otra llamada del mismo tipo en cada intervalo de rotación.
- Los POST de ALFA-20 y BETA-21 comenzaron con 29 ms de diferencia. Al probar un POST de R01, cambiar a Críticos y pulsar Actualizar, el GET comenzó 93 ms después de ese POST. Al volver a Todos se conservó la aceptación del mismo envío.
- Tras un POST con resultado desconocido se cerró el proceso y se reabrió con NORMAL. El nuevo PID registró un GET #1 y ningún POST. La app mostró «Sin solicitudes» para la nueva instancia.
- Con modo avión y Wi-Fi desactivado, MOCK devolvió el registro de laboratorio. PUBLIC mostró el error de resolución DNS con el origen HTTPS público. La flota conservó filas y timestamps y los contadores GET/POST no cambiaron.

## Archivos de la entrega

- `MainActivity.kt`, `presentation/` y `ui/RobotScreen.kt` implementan la conexión con el ciclo de vida, el estado, los eventos y la pantalla.
- `model/`, `repository/RobotRepository.kt`, `local/RobotDatabase.kt` y los DTO de `remote/` implementan la política operativa, el límite entre fuentes y el reemplazo de Room.
- `app/build.gradle.kts`, `app/src/test/` y `app/src/androidTest/` agregan las dependencias y casos de prueba. El recurso `values-v27/styles.xml` aplica la barra clara desde esa API y `values/styles.xml` mantiene el contraste en API 26.
- [README.md](README.md) documenta el cambio de escenarios con ADB y [DEFENSA.md](DEFENSA.md) explica las decisiones y prepara la defensa oral.

## Release y hallazgos corregidos

El primer APK Release cerraba al arrancar con `CompositionLocal LocalLifecycleOwner not present`. El mapeo de R8 mostró que la clase de Compose UI consultada por reflexión había cambiado de nombre. `RobotRoute` ahora obtiene el propietario de ciclo de vida directamente de Compose UI y lo pasa a `collectAsStateWithLifecycle`. El cambio conserva las versiones del examen y las reglas de Gson. [Código de compatibilidad de AndroidX](https://android.googlesource.com/platform/frameworks/support/%2B/cedecb539e584a956c3e164a2daa918555b58703/lifecycle/lifecycle-runtime-compose/src/androidMain/kotlin/androidx/lifecycle/compose/LocalLifecycleOwner.android.kt).

Después de recompilar se repitieron las pruebas unitarias, las instrumentadas y la rotación en Debug. El APK Release minificado se firmó con una clave local de prueba fuera del proyecto y se instaló en el AVD. Mostró la flota NORMAL, resolvió el operador MOCK y presentó la aceptación del POST a R01. Logcat registró un GET y un POST y R8 conservó `RobotDto`, `OperationReply` y `OperatorDto`. Al rotar el APK minificado se conservaron el resultado del POST y el operador, con cero GET y POST adicionales.

## Evaluación estimada

**9,5/10.** Se demostró el comportamiento de los cuatro puntos de la consigna y de los escenarios originales. La validación en ejecución se concentra en un emulador API 34. API 26 se revisó mediante Lint y los recursos versionados, con ejecución en API 26 y en hardware físico fuera de la cobertura. Lint dejó 12 avisos documentados y cero errores.
