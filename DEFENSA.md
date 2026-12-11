# Defensa de Robot Operations Monitor

La aplicación supervisa una flota simulada. La pantalla presenta la última flota persistida, permite buscar y filtrar robots y procesa solicitudes operativas con validación de telemetría. El directorio de operadores es una consulta auxiliar independiente.

## Arquitectura

```mermaid
flowchart LR
    A["MainActivity · fábrica y tema"] --> UI["RobotRoute / RobotScreen"]
    UI -->|Eventos| VM["RobotViewModel"]
    VM -->|"StateFlow · collectAsStateWithLifecycle"| UI
    VM -->|Reglas y antigüedad| P["OperationPolicy"]
    VM -->|"GET, POST y lectura por ID"| R["RobotRepository"]
    R -->|HTTP| H["Retrofit / OkHttp"]
    H --> M["Mock configurado por JSON"]
    H --> D["Directorio público HTTPS"]
    R -->|Transacción y consulta por ID| DB["RobotDatabase / RobotDao"]
    DB -->|Flow de entidades| R
    R -->|Flow de modelos Robot| VM
```

| Componente | Responsabilidad |
| --- | --- |
| [MainActivity](app/src/main/java/ar/edu/dai/robotmonitor/MainActivity.kt) | Crea las dependencias con el contexto de aplicación y obtiene el ViewModel con `by viewModels` y su `ViewModelProvider.Factory`. Aplica Material 3. |
| [RobotRoute y RobotScreen](app/src/main/java/ar/edu/dai/robotmonitor/ui/RobotScreen.kt) | La ruta recolecta el estado con el ciclo de vida. La pantalla presenta datos y prioridades operativas, e informa acciones mediante callbacks. |
| [RobotViewModel](app/src/main/java/ar/edu/dai/robotmonitor/presentation/RobotViewModel.kt) | Coordina consultas y operaciones con `viewModelScope`, controla concurrencia y combina los flujos que forman `RobotUiState`. |
| [OperationPolicy](app/src/main/java/ar/edu/dai/robotmonitor/model/OperationPolicy.kt) | Define criticidad, edad y motivos de bloqueo. El ViewModel usa la misma política al construir las filas y al validar una acción. |
| [RoomRobotRepository](app/src/main/java/ar/edu/dai/robotmonitor/repository/RobotRepository.kt) | Encapsula Retrofit y Room. Valida los datos HTTP y mapea `RobotDto → RobotEntity → Robot`. Selecciona el cliente del directorio según su origen. |
| [RobotDatabase y RobotDao](app/src/main/java/ar/edu/dai/robotmonitor/local/RobotDatabase.kt) | Administran `robots.db` con una instancia por proceso y `applicationContext`. El DAO ofrece observación, lectura por ID y escrituras. |
| [ApiClient](app/src/main/java/ar/edu/dai/robotmonitor/remote/ApiClient.kt) | Proporciona el cliente con interceptor local y el cliente HTTPS público. Lee `operatorSource` fuera de la UI. |

MVVM separa los eventos y el dibujo de la pantalla de la coordinación de operaciones. `RobotScreen` recibe un estado y callbacks, mientras `RobotViewModel` se prueba con un repositorio controlado. El contrato `RobotRepository` permite hacer esas pruebas sin Android y concentra el límite entre el modelo de presentación y los detalles de Gson, Retrofit y SQL.

`uiState` es un `StateFlow` público de solo lectura. Cuando un colector se suscribe, recibe el último valor. La selección del filtro, la búsqueda, los resultados operativos y el estado del directorio permanecen en el ViewModel al recrear la Activity. `collectAsStateWithLifecycle` suspende la recolección de Compose por debajo de `STARTED`. `RobotRoute` le pasa el `LocalLifecycleOwner` de Compose UI directamente para que la misma integración funcione con R8 y las versiones del examen. El productor del reloj de 250 ms se comparte con `WhileSubscribed`, por lo que se detiene sin observadores. Las solicitudes iniciadas explícitamente y la observación de Room se gestionan dentro del ciclo de vida del ViewModel.

## Flujo de GET /robots

1. `RobotViewModel.init` inicia la observación de Room y llama una vez a `actualizar()`. El botón Actualizar usa el mismo método. La reserva `refreshing` en Main serializa la comprobación y el inicio del GET.
2. `RoomRobotRepository.refreshFleet()` pide a `RobotApi.obtenerRobots()` la representación completa. Valida campos, rango de batería, estado e IDs únicos antes de escribir. El mapeo conserva `updatedAt` en milisegundos. Los campos anulables de `RobotDto` y `OperationReply` permiten detectar omisiones de Gson y preservar el significado de `0` y `false`.
3. `RobotDatabase.withTransaction` rodea `eliminarTodos()` e `insertarTodos()`. Un fallo al insertar revierte el borrado y cualquier inserción previa. Una lista válida vacía confirma solo el borrado. Un fallo HTTP, un timeout o un error de conversión llega al ViewModel como error de actualización.
4. `refresh.collectLatest` vincula cada fase de actualización con una lectura de `observeFleet()`. Al terminar un GET exitoso, la fase se publica después del commit. La UI muestra el resultado de esa fase con la primera emisión de Room de esa nueva observación. Así la lista vacía que puede emitir inicialmente Room corresponde a carga, mientras que la lista vacía tras un commit correcto confirma la ausencia de flota.
5. `visibleFleet` combina esa flota con el filtro y con la búsqueda insensible a mayúsculas por nombre o ID. `FleetStatus` distingue carga inicial, actualización con registros guardados, actualización exitosa con robots, flota vacía, error con registros y error sin registros. `RobotScreen` usa la cantidad total para distinguir flota vacía de cero coincidencias.

Los datos remotos ingresan a la pantalla únicamente después del commit y la emisión de Room. Al rotar, `by viewModels` reutiliza la instancia en curso. Después de `am force-stop` y reapertura, se crea un ViewModel nuevo y vuelve a consultar. Room permite mostrar la telemetría anterior si falla ese GET. La presencia de filas se conserva en disco. La confirmación de vacío se muestra al terminar exitosamente la consulta de la fase actual. Se conservó el esquema versión 1, de modo que una base vacía y un fallo tras reabrir se muestran como error sin datos almacenados.

## Flujo de POST /robots/{id}/operations

1. `RobotScreen` habilita el botón según `RobotRow.blockers`. Al pulsarlo, `RobotViewModel.solicitar(id)` comprueba y registra `Pending` por ID antes de la primera suspensión en Main. Un segundo evento para ese ID encuentra la reserva. Otro ID puede iniciar su propia comprobación.
2. `repository.findRobot(id)` consulta Room por clave primaria. Si la fila desapareció, el ViewModel restaura el resultado anterior e informa el motivo. Si existe, llama a `OperationPolicy.blockers` con el reloj actual. Las cuatro condiciones son estado `IDLE`, batería de al menos 20%, edad de hasta 30.000 ms y ausencia de una reserva previa del mismo ID. La condición de reserva se verifica antes de consultar Room. `pending = false` en la llamada posterior indica que el método está evaluando su propia reserva ya concedida.
3. Ante una validación aprobada, `RoomRobotRepository.requestOperation()` llama a Retrofit. Devuelve la decisión explícita del gateway si la respuesta de negocio es válida. El ViewModel publica `Accepted` o `Rejected` con el detalle. Una excepción de transporte, HTTP o conversión que deja el resultado indeterminado se muestra como `Unknown`. Un fallo previo a enviar se informa como error de validación local. `CancellationException` se propaga y `finally` libera cualquier reserva pendiente.
4. `RobotCard` muestra el estado pendiente y el último resultado del ID. `setOperation` mantiene estos estados por fuera de la lista de Room. Un GET, un filtro o pasar a segundo plano no dispara envíos ni borra resultados con el ViewModel vivo. La aceptación registra la decisión del gateway y deja intacta la telemetría. Una operación indeterminada pudo llegar al gateway, por eso el cliente conserva ese estado y carece de reenvío automático.

La criticidad se calcula con `status == ERROR || battery < 20`. Una batería de 20% cumple el mínimo operativo y el estado `WORKING` bloquea la solicitud sin añadir criticidad por sí solo. La edad se calcula con `nowMs - updatedAt` y se valida en milisegundos. La tarjeta muestra segundos enteros. El reloj local actualiza la tarjeta sin polling HTTP y el procesamiento vuelve a consultar el reloj para resolver cualquier diferencia entre pulsación y renderizado.

## Directorio de operador

`RobotViewModel.consultarOperador()` muestra estados inicial, carga, éxito o error. `ApiClient.operatorSource()` lee la configuración externa en el dispatcher de E/S. `RoomRobotRepository.findOperator()` selecciona una sola fuente para la consulta. PUBLIC usa el endpoint HTTPS y MOCK usa el interceptor local con el mismo contrato. El nombre, el usuario y el origen se presentan como información de directorio. Autenticar requeriría verificar la identidad y autorizar requeriría comprobar sus permisos. El flujo de solicitudes operativas aplica solo la política del robot.

## Limitaciones de alcance

- Los resultados de solicitudes, el directorio, la búsqueda y el filtro viven en el ViewModel y se reinician con el proceso. La persistencia cubre la flota.
- La consulta pública depende de conectividad. Un fallo indica el origen elegido si pudo leerse del JSON.
- La validación usa una lectura puntual de Room justo antes de invocar Retrofit. Los cambios posteriores del mundo físico requerirían validación del gateway y telemetría posterior. El ejercicio usa un mock local.
- La edad se basa en el reloj de pared y un timestamp en la misma escala. Si el reloj retrocede y el timestamp queda por delante, la edad visible se acota a cero. El titular de la solicitud puede pulsar de nuevo cuando se libera la reserva y sigue siendo elegible, incluso tras un resultado desconocido.

## Preguntas de defensa oral

| Pregunta | Respuesta breve |
| --- | --- |
| ¿Por qué consultar Room para validar un clic si la tarjeta ya conoce al robot? | `findRobot()` obtiene el registro persistido por ID aun si la tarjeta muestra un estado anterior a un refresh. La política usa además el reloj real en el momento de decidir. |
| ¿Cuál es el riesgo de dos escrituras por separado? | Un fallo entre el DELETE y el INSERT dejaría la flota vacía y Room podría emitir ese estado intermedio. La transacción garantiza commit íntegro o rollback. La prueba instrumentada induce un fallo en la segunda inserción. |
| ¿Por qué reservar el ID antes de leer Room? | La consulta al DAO suspende. Si dos corrutinas llegaran a ese punto sin una reserva, las dos podrían enviar. Main serializa comprobación y reserva antes de suspender. |
| ¿Qué pasa a los 30.001 ms con batería de 20%? | La batería cumple el umbral inclusivo. `OperationPolicy.blockers` agrega `STALE` porque se superaron 30.000 ms. |
| ¿Qué distingue el timeout de un rechazo? | El rechazo requiere una respuesta de negocio con `accepted = false`. Un timeout deja un resultado desconocido y el gateway pudo recibir la solicitud. |
| ¿Cómo se distingue una búsqueda vacía de una flota vacía? | `fleetSize` expresa el total de Room y `rows` el resultado de combinar filtro y búsqueda. La confirmación de flota vacía también requiere una actualización exitosa. |
| ¿Dónde ocurre el GET después de rotar? | `init` ocurre al crear el ViewModel. Una rotación conserva esa instancia e instala un nuevo colector. Los GET posteriores se originan en Actualizar. |
| ¿Puede el directorio habilitar o bloquear operaciones? | La consulta de directorio usa su propio estado y su origen. `solicitar()` solo consulta Room, el reloj y la reserva por ID. |
