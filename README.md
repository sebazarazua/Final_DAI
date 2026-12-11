# Robot Operations Monitor — Base del examen final DAI

Proyecto adaptado de **Jornadas** (`android.zip`) con el mismo Gradle Wrapper, AGP, Kotlin, compilador Compose, SDK y conjunto de dependencias. Se reemplazó el caso de jornadas por supervisión de robots y se cambió el identificador de aplicación para no sobrescribir Jornadas en el dispositivo. Se configuró Release con minificación para mantener la concordancia con la defensa escrita.

## Abrir y ejecutar

1. Descomprimir en una carpeta nueva y abrir esta carpeta (`RobotOperationsMonitor`) en Android Studio.
2. Seleccionar JDK 17 en Gradle JDK. Android SDK 34 debe estar instalado.
3. Sincronizar Gradle y ejecutar `app` en el emulador/dispositivo. El Wrapper ya está incluido; no ejecutar scripts de instalación ni actualizar versiones.


| Componente | Versión conservada de Jornadas |
|---|---|
| Gradle | 8.7 |
| AGP | 8.5.2 |
| Kotlin y kapt | 1.9.24 |
| Compose Compiler | 1.5.14 |
| Compose BOM | 2024.06.00 |
| Lifecycle | 2.8.3 |
| Room | 2.6.1 |
| Retrofit y converter-gson | 2.11.0 |
| compileSdk / targetSdk | 34 / 34 |
| minSdk / JDK | 26 / 17 |

Se conservaron las dependencias de producción. OkHttp y Gson llegan por Retrofit. JUnit y coroutines-test se usan en pruebas unitarias, y AndroidJUnitRunner ejecuta las pruebas de Room en el dispositivo.

## Fuentes de datos

- **Flota y operaciones:** cliente Retrofit con interceptor OkHttp local. `GET /robots` y `POST /robots/{id}/operations` producen JSON y errores reproducibles. La URL `https://robot-exam.invalid/` es nominal; nunca se abre una conexión real. No hay servidor ni robot físico. El archivo `mock_config.json` selecciona los escenarios para las próximas llamadas.
- **Directorio ficticio de operadores:** `GET https://jsonplaceholder.typicode.com/users/1`, consulta pública por HTTPS (443), sin token. Muestra nombre y usuario. No se envían datos de flota ni credenciales. El cliente público es independiente del interceptor local y tiene un timeout total configurado de 8 segundos. No es autenticación ni autorización.
- **GET alternativo local:** mismo contrato `OperatorApi`, respuesta local controlada a `/users/1`. Permite probar el caso sin Internet. El origen se muestra explícitamente al obtener una respuesta; no hay fallback automático que oculte un error real. Los contadores GET/POST de flota no incluyen las consultas de directorio.

El GET público es complementario; las cuatro consignas se pueden resolver íntegramente sin conexión después del build. Si la red del aula falla, configurar `operatorSource` en `MOCK`. Las dependencias deben estar cacheadas por separado de la conectividad en ejecución.

## Solución y verificación

`MainActivity` conecta la pantalla con `RobotViewModel`. `RoomRobotRepository` encapsula Retrofit y el acceso a Room. Consultá [DEFENSA.md](DEFENSA.md) para seguir el flujo y [AUDITORIA.md](AUDITORIA.md) para revisar la evidencia contra [CONSIGNA.md](CONSIGNA.md).

## Configurar el mock sin interfaz de pruebas

El archivo por defecto es `app/src/main/assets/mock_config.json`. Para cambiarlo en el código, editarlo y volver a ejecutar la app. No se requiere cambiar Kotlin ni Gradle. El mock lee la configuración en cada consulta; la copia privada `files/mock_config.json`, si existe, tiene prioridad sobre el asset. Esto permite modificar un escenario sin recompilar, reiniciar, rotar ni borrar Room.

En macOS o Linux, con el APK Debug instalado, cargá un escenario elegido mediante ADB. Si hay varios dispositivos, agregá `-s SERIAL` después de `adb`.

```sh
adb shell -T "run-as ar.edu.dai.robotmonitor sh -c 'mkdir -p files && cat > files/mock_config.json.tmp && mv files/mock_config.json.tmp files/mock_config.json'" < escenarios/threshold.json
adb logcat -s RobotMock:I
```

Pulsá **Actualizar** para consultar la flota o **Consultar operador** para el directorio. El siguiente POST manual usa el modo operativo del archivo.

```json
{
  "fetchMode": "NORMAL",
  "operationMode": "ACCEPTED",
  "operatorSource": "PUBLIC"
}
```

`fetchMode`: NORMAL, LOW_BATTERY, RECOVERED, THRESHOLD, WORKING, EMPTY, HTTP_ERROR, TIMEOUT, STALE o CUSTOM. `operationMode`: ACCEPTED, REJECTED, TIMEOUT. `operatorSource`: PUBLIC o MOCK. Los valores son sensibles a mayúsculas. En CUSTOM, `robots` es una lista de objetos con `id`, `name`, `sector`, `battery`, `status`, `ageSeconds`; ver `escenarios/custom.json`. `ageSeconds` es relativo al momento de la consulta, no un timestamp absoluto. Los datos inválidos producen un error, nunca se reemplazan silenciosamente por el escenario normal. Los presets conservan las flotas de los exámenes.

