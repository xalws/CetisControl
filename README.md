# CETis ASISTE

App Android para el **CETis No. 61** para controlar las entradas y salidas del plantel y gestión de la información de estatus de la comunidad escolar. Tipos de usuarios: alumnos, padres o tutores, prefectos y profesores.

![Plataforma](https://img.shields.io/badge/Android-3DDC84?logo=android&logoColor=white)
![Lenguaje](https://img.shields.io/badge/lenguaje-Kotlin-7F52FF)
![Backend](https://img.shields.io/badge/backend-Firebase-FFCA28)

## Qué hace

| Rol | Funciones principales |
|---|---|
| **Alumno** | Código QR personal, credencial digital, horario por día, boletín de anuncios y avisos del calendario, notificaciones, cambio de contraseña. |
| **Padre o tutor** | Registro con No. de control y código de vinculación, ubicación del alumno (dentro o fuera del plantel), historial de entradas y salidas, anuncios, notificaciones, varios hijos en una misma cuenta. |
| **Prefecto** | Escaneo de QR con la cámara o captura manual del No. de control, registro de entrada y salida con reglas de acceso, alertas, salidas autorizadas, horarios por turno y calendario. |
| **Profesor** | Sus grupos con la clase en curso, salida de grupo, ficha del alumno, estatus (falta, reporte, llamada de atención, castigo) con aviso a los padres, boletín y calendario. |

## Tecnologías

- Kotlin, vistas XML, una sola Activity con Fragments y menú lateral (`DrawerLayout`).
- Firebase: Authentication (correo y contraseña), Cloud Firestore, Cloud Messaging (en preparación) y Analytics.
- ZXing: lectura y generación de códigos QR.
- AndroidX Core SplashScreen.
- `minSdk 24` · `targetSdk 37` · Java 11 · Firebase BoM 34.19.0.

## Estructura del proyecto

```
app/src/main/
├── AndroidManifest.xml
├── java/com/cetisasiste/
│   ├── Main.kt                 Activity única: sesión, menú y navegación
│   ├── data/                   Repositorios y sesiones
│   │   ├── Repo.kt             Alumno, anuncios, notificaciones
│   │   ├── RepoPadre.kt        Registro, vinculación y datos del padre
│   │   ├── RepoPrefecto.kt     Registro de accesos, alertas, horarios
│   │   ├── RepoProfesor.kt     Grupos, estatus y salida de grupo
│   │   └── RepoCalendario.kt   Eventos y avisos del calendario
│   └── ui/                     Fragments y utilidades de pantalla
└── res/
    ├── layout/                 alumno_*, comun_*, padre_*, prefecto_*, profesor_*
    └── values/                 colors_cetis, dimens_cetis, strings_*, styles_*, themes
```

## Organización de la app

1. `Main` inicia sesión con Firebase Auth y lee `usuarios/{uid}.rol` en Firestore.
2. Según el rol (`alumno`, `padre`, `prefecto`, `profesor` o `maestro`) carga los datos del usuario, arma el menú lateral y abre la pantalla de inicio correspondiente.
3. Cada pantalla es un Fragment que lee y escribe en Firestore mediante los objetos `Repo*`.
4. El estado de la sesión vive en objetos en memoria (`Sesion`, `SesionPadre`, `SesionPrefecto`, `SesionProfesor`).

## Colecciones de Firestore

`usuarios` (con subcolección `notificaciones`) · `alumnos` (con subcolección `estatus`) · `horarios` · `periodos/{periodo}/registros` · `periodos/{periodo}/salidasDeGrupo` · `anuncios` · `eventos` · `notificaciones`

El detalle de campos está en la documentación técnica.

## Guía de Instalación

**Requisitos:** Android Studio estable reciente con la plataforma Android 37, un dispositivo o emulador con Google APIs y acceso al proyecto de Firebase.

```bash
git clone <URL-DEL-REPOSITORIO>
cd CetisAsiste
```

1. Abre la carpeta en Android Studio y espera la sincronización de Gradle.
2. Descarga `google-services.json` desde la consola de Firebase (paquete `com.cetisasiste`) y colócalo en `app/`.
3. Habilita **Authentication, correo y contraseña** y crea la base de **Firestore**.
4. Publica las reglas de seguridad y crea el índice compuesto de `registros` (`alumnoId` ascendente y `fecha` descendente).
5. Crea usuarios y documentos de prueba (ver la guía de instalación).
6. Ejecuta con **Run** o con:

```bash
./gradlew assembleDebug
```

## Permisos

| Permiso | Para qué |
|---|---|
| `CAMERA` | Escanear el QR del alumno (prefecto). |
| `POST_NOTIFICATIONS` | Avisos en el teléfono (Android 13 o superior). |


## Equipo y licencia

Proyecto para CETis No. 61.
Autores:
- Espinosa González Alejandra
- Balderas Torres Angel Uriel
- Flores Rodríguez Jesús Daniel
- Morales Ochoa Abraham Emilio

Licencias por definir.
