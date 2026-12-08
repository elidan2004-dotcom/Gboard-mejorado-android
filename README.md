# Gboard con Ctrl en `?123`

Parche para Gboard **18.6.3.1002251336-release-arm64-v8a** (código **176071766**), probado en un **Nothing Phone (1) con Android 15**. Usa el APK original de esa compilación y se instala como **GboardWu**, junto al Gboard oficial, sin root.

## Cómo usarlo

Toca `?123` brevemente para abrir números y símbolos. Si la mantienes pulsada **125 ms**, se activa Ctrl y la tecla se muestra pulsada. La vibración breve depende de los ajustes hápticos del móvil. Mantén ese dedo en `?123` y usa otro para pulsar un atajo. Suelta `?123` para volver al modo normal.

| Atajo | Toque con el segundo dedo | Mantener el segundo dedo 400 ms |
| --- | --- | --- |
| Ctrl+C / V / X | Copiar / pegar / cortar | |
| Ctrl+A | Seleccionar todo | |
| Ctrl+Z / Y | Deshacer / rehacer | |
| Ctrl+Borrar | Borrar la palabra anterior | Vaciar el campo activo |
| Ctrl+K | Seleccionar una palabra hacia la izquierda | Seleccionar hasta el inicio del campo |
| Ctrl+Ñ | Seleccionar una palabra hacia la derecha | Seleccionar hasta el final del campo |
| Ctrl+L | Extender la selección una línea hacia abajo | Seleccionar hasta el final del campo |
| Ctrl+O | Extender la selección una línea hacia arriba | Seleccionar hasta el inicio del campo |

Mientras mantienes Ctrl, el inicio de la selección se queda fijo. Por ejemplo, si estás al final de una frase, **Ctrl+K** selecciona la última palabra y **Ctrl+Ñ** puede deseleccionarla. L y O siguen los saltos de línea del texto. La app donde escribes controla la apariencia del cursor y qué acciones de edición admite, incluido deshacer y rehacer.

## Instalar o actualizar

Conecta el móvil con la depuración USB activada y usa [ADB](https://developer.android.com/tools/adb) desde la carpeta donde tengas el APK compilado.

```powershell
adb install -r ".\Gboard-Ctrl.apk"
```

En Android, busca **Teclado en pantalla** en Ajustes, activa **GboardWu** y escógelo en el selector de teclado. Puedes volver al Gboard oficial desde ese mismo selector. Las actualizaciones de GboardWu necesitan la misma clave con la que se firmó la copia que tienes instalada.

## Construir el APK

Se necesita un entorno Bash en Linux (por ejemplo, WSL en Windows), Java 21, Python 3 y `unzip`. Coloca estas herramientas en el directorio `herramientas`:

| Herramienta | Archivo o ruta |
| --- | --- |
| [Morphe Desktop 2.6.3](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.6.3) | `morphe-desktop-2.6.3-all.jar` |
| [Gboard-patches 4.7.0](https://github.com/jasonwu1994/Gboard-patches/releases/tag/v4.7.0) | `patches-4.7.0.mpp` |
| [ECJ 3.40.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.40.0/) | `ecj-3.40.0.jar` |
| [API de Android 4.1.1.4](https://repo.maven.apache.org/maven2/com/google/android/android/4.1.1.4/) | `android-4.1.1.4.jar` |
| [JADX 1.5.7](https://github.com/skylot/jadx/releases/tag/v1.5.7) | Descomprimir en `jadx/` para que exista `jadx/lib/jadx-1.5.7-all.jar` |

1. Consigue los APK de **la versión exacta** indicada arriba. Con ADB puedes listar los de tu teléfono con `adb shell pm path com.google.android.inputmethod.latin` y copiar cada ruta con `adb pull`. Si son varios, reúne `base.apk` y todos los `split_*.apk` en la raíz de un ZIP y guárdalo como `original.apkm`.
2. Ejecuta estos comandos desde la raíz del proyecto. Morphe combina los APK y genera una copia con otro identificador. Se usa `--force` porque la versión exacta del proyecto está fuera del manifiesto de compatibilidad de *Package Rename* 4.7.0. Úsalo con la compilación indicada.

```bash
java -jar herramientas/morphe-desktop-2.6.3-all.jar patch \
  --patches=herramientas/patches-4.7.0.mpp \
  --exclusive --enable='Package Rename' --force --validate \
  --out=Gboard-prueba.apk original.apkm

bash patch/build.sh herramientas compilacion Gboard-prueba.apk \
  herramientas/morphe-data/morphe.keystore Gboard-Ctrl.apk
```

El segundo comando aplica el gesto y firma el APK con la clave de la copia base. Si usaste un almacén PKCS12 propio, indica su ruta y proporciona la contraseña mediante `GBOARD_SIGNING_PASSWORD`. Guarda la clave fuera del repositorio para poder instalar futuras versiones como actualización.

El parche usa la ventana del servicio de teclado para distinguir el toque corto del gesto con dos dedos. Envía las acciones al editor activo mediante `InputConnection` y conserva los recursos visuales de la copia base. Adaptarlo a otra versión requiere volver a localizar y comprobar los identificadores internos del teclado. Este repositorio contiene el código y las instrucciones de compilación.
