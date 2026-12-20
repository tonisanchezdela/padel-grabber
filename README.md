# Padel Grabber

App Android para grabar partidas de pádel con el propio móvil. El marcador va incrustado en el vídeo, la app monta repeticiones y un resumen, emite en directo por la wifi del club, permite pedir videoarbitraje con un gesto, sube todo a una web para descargarlo y tiene una sección de entrenamiento con biomecánica.

## Qué hace

| Fase | Función |
|---|---|
| 1 | Grabación con **marcador de pádel incrustado** (15-30-40, punto de oro o ventaja, tie-break, super tie-break, saque) y **cortinillas animadas Padel Grabber** al empezar, **entre cada punto** (la app detecta sola cuándo se para el juego), en los cambios de lado, al final de cada set y la de **final de partido** al terminar. |
| 2 | **Repeticiones** del final del punto más largo de cada juego, intercaladas en el vídeo del partido, y **resumen** con bolas de set, punto de partido y los puntos más largos (unos 2,5 min). |
| 3 | **Autopausa**: se para sola en los descansos (cambio de lado: mín. 30 s, entre sets: mín. 60 s) y cuando no hay movimiento en la pista. Vuelve a grabar cuando detecta juego. |
| 4 | **Videoarbitraje**: un jugador mira a cualquier cámara con un brazo levantado 3 segundos → se repiten los últimos segundos desde todas las cámaras, a cámara lenta. También con el botón VAR. |
| 5 | **Multicámara y directo** en la wifi del club: los móviles de los jugadores en modo «Cámara extra» envían su imagen al móvil principal, que hace de realizador. Cualquiera en la wifi ve el directo en el navegador (o en la app), y con el PIN puede apuntar puntos. |
| 6 | **Plataforma web**: los vídeos se suben a Supabase y se ven y descargan desde una web (GitHub Pages). |
| 7 | **Entrenamiento**: análisis de golpes en directo o desde un vídeo (codo, hombro, rodillas, giro del tronco, altura del impacto, terminación) con nota y consejos, y guía de biomecánica de derecha, revés, volea, bandeja, víbora, remate y saque. Cada análisis va a un **alumno** (o a ti); al terminar cada sesión sale un **informe con nota de 0 a 10**, nota por golpe, **acciones a tomar** y lo que sale bien (se puede compartir), y cada alumno tiene su **seguimiento con curvas de progreso** de la nota y de cada medida biomecánica de cada golpe. En directo, la app explica cómo colocarse (móvil en vertical a la altura de la cintura, a unos 3 m, de cuerpo entero y de perfil) y corrige la posición por voz; la sesión **empieza y termina levantando los dos brazos 3 s** (con cuenta atrás de 5 s al empezar) y cada golpe da un **pantallazo verde, amarillo o rojo** con un sonido distinto. |

## MASTER y PARTIDAS (el club, como Matchpoint)

La misma app tiene dos caras según la cuenta:

- **MASTER** (solo la cuenta del gestor: admin o recepción). Es web, por enlace, y no aparece en la app de jugadores: `https://TU_USUARIO.github.io/padel-grabber/admin/`. Contiene la gestión completa:
  **Clientes** (base de datos, ficha con datos personales y notas internas, saldo y movimientos, bonos, cuota, nivel e historial, histórico de partidas),
  **Planificación** (cuadrícula del día: crear, mover, editar, apuntar o quitar jugadores, bloquear y cancelar),
  **Economía** (caja, resumen por periodo, deudas), **Pagos** (de ejemplo, aún sin pasarela), **Mensajería** (a uno o a todos),
  **Multimedia** (vídeos subidos del club), **Noticias y promociones**, **Pistas y precios** y **Datos del club**.
- **PARTIDAS** (todos los que se dan de alta): partidas abiertas, reservar pista, **mis partidas** (cambiar o borrar las próximas y ver las anteriores),
  **mensajes** con el club y con otros jugadores, **saldo y bonos**, **mi nivel** y noticias.

ENTRENAMIENTOS, MULTIMEDIA (grabar, directo y vídeos) y YO siguen igual para todos.

**Resultados, nivel y clasificación.** Tras cada partida, cualquier jugador pone el resultado (qué pareja ganó, a 3 sets). La otra pareja lo recibe en Mensajes y cualquiera de los dos lo confirma o dice que no es correcto; si nadie responde en 24 horas, se confirma solo. Al confirmarse: los ganadores suben +0,01 de nivel y +1 punto en la clasificación de la liga de su nivel; los perdedores bajan −0,01 y no puntúan. Ligas: menos de 2,5 · 2,5–3 · 3–3,5 · 3,5–4 · 4–4,5 · más de 4,5. Desde el MASTER se editan ligas, reglas, puntos y resultados.

**Puesta en marcha (una vez):**
1. En Supabase › SQL Editor ejecuta `supabase/club.sql` (crea todo y unos datos de ejemplo: 4 pistas, tarifas, bonos y cuotas).
2. **Regístrate tú primero** (en la app o en el panel): la primera cuenta es la administradora.
3. En Supabase › Authentication › Sign In / Providers puedes desactivar «Confirm email» si no quieres que cada jugador tenga que confirmar su correo.
4. Entra al panel, cambia el nombre del club, horario, pistas y precios.

Los pagos funcionan con **saldo**: el jugador paga en recepción y el club se lo carga en el monedero. Las reservas, bonos y cuotas se descuentan de ese saldo (o se pagan en recepción). El pago con tarjeta está **solo de ejemplo** (no cobra nada) hasta que se conecte una pasarela.

## La app por enlace (web)

**https://tonisanchezdela.github.io/padel-grabber/app/** — la misma app (PARTIDAS, ENTRENAMIENTOS, MULTIMEDIA y YO) en el navegador, sin instalar nada y siempre en su última versión. Se puede añadir a la pantalla de inicio del móvil. Lo que usa la cámara (grabar, directo, análisis de golpes) sigue en la app Android.

## Domótica y entrenamientos (MASTER)

- **Domótica** (pestaña del MASTER): luces, cámaras, puerta y monitor de cada pista, a mano o en automático según el horario de reservas (encender antes, apagar después, bienvenida con los nombres). Cada partida tiene un código de puerta de 4 cifras que ven sus jugadores en Mis partidas.
  - Monitor para la tele de la pista: `https://tonisanchezdela.github.io/padel-grabber/monitor/`
  - Teclado de la puerta (tablet): `https://tonisanchezdela.github.io/padel-grabber/puerta/`
  - Los aparatos reales se conectan en «Aparatos» con el enlace (webhook HTTPS) de su sistema: Home Assistant, Shelly Cloud, Tuya, cerradura… Sin enlace, funciona en modo simulado.
- **Entrenamientos**: el club da de alta a sus monitores y reserva horarios como entrenamiento (uno o repetido cada semana), con plazas y precio por alumno; luego apunta a los alumnos.

## Actualizaciones automáticas

- **App**: siempre en el mismo enlace, `https://github.com/tonisanchezdela/padel-grabber/releases/latest/download/PadelGrabber.apk`. La app avisa sola al abrirse cuando hay versión nueva (y en YO › *Buscar actualización*).
- **Base de datos**: cada cambio en `supabase/` se aplica solo a Supabase con la acción *Actualizar base de datos*. Requiere, una vez, el secreto `SUPABASE_DB_URL` en GitHub (Settings › Secrets and variables › Actions) con la cadena **Session pooler** de Supabase (botón *Connect*), con la contraseña puesta.

## 1. Conseguir la APK

El proyecto se compila solo en GitHub:

1. Sube esta carpeta a un repositorio de GitHub (por ejemplo `padel-grabber`).
2. En la pestaña **Actions** se lanza «Compilar APK» (tarda unos 5-8 minutos).
3. En **Releases** aparece **PadelGrabber.apk**. Descárgala desde el móvil y ábrela (Android pedirá permiso para instalar apps de esa fuente).

Cada vez que se cambie el código se publica una APK nueva que se instala encima de la anterior sin perder los partidos.

Requisitos: Android 8.0 o superior. Recomendado: móvil de gama media o alta.

## 2. Plataforma de vídeos (opcional pero recomendado)

1. Crea un proyecto gratis en [supabase.com](https://supabase.com).
2. En **SQL Editor** pega el contenido de `supabase/setup.sql` y pulsa **Run**. Crea las tablas, el almacén de vídeos «partidos» y los permisos.
3. En **Project Settings › API** copia la **Project URL** y la clave **anon public**.
4. En la app: **Ajustes › Plataforma** → pega la URL y la clave.
5. Web: edita `docs/config.js` con la misma URL y clave. En GitHub, **Settings › Pages › Source: GitHub Actions**. La web quedará en `https://TU_USUARIO.github.io/padel-grabber/`. Pon esa dirección también en Ajustes de la app.

**Límite del plan gratuito de Supabase:** 50 MB por archivo y 1 GB en total. El resumen se comprime para caber en 50 MB. El partido completo y el de repeticiones pesan más: para subirlos necesitas el plan Pro o subir el límite en *Storage › Settings*. Si falla por tamaño, la app lo dice y sigue con el resto.

## 3. Cómo se usa

**Grabar un partido**
1. *Grabar un partido* → nombres de las parejas, club, pista y reglas.
2. Coloca el móvil en horizontal, detrás de la pista y a algo de altura, con toda la pista en el encuadre.
3. *Empezar a grabar*. Apunta cada punto con los botones grandes **+1**, con los **botones de volumen** (subir = A, bajar = B) o con un **mando Bluetooth de fotos**.
4. **Pista** (recomendado, una vez por sitio): toca las 4 esquinas de la pista en la pantalla (1 fondo izquierda, 2 fondo derecha, 3 cerca derecha, 4 cerca izquierda). Con eso la app confirma cada saque cuando ve a los cuatro jugadores en su cuadrado, quietos, y el que saca y el que resta detrás de la línea de saque; y se asegura de que antes de cada saque haya una cortinilla.
5. **Fin del punto, repeticiones y sets** (necesita la pista marcada): la app sigue la bola y da el punto por acabado cuando la bola, después de cruzar la red, se queda parada 1 s en cualquier parte de la pista (sin pista marcada usa el movimiento). **Cada 5 puntos** marca ese punto y en el vídeo de repeticiones mete una **repetición de sus 7 últimos segundos**. El marcador no se lleva punto a punto: cuando la pista se queda **sin jugadores y sin movimiento** después de un set, la app pregunta el **resultado del set** para apuntarlo a mano (también con el botón **Set**, o al pulsar **Fin**). Si quieres llevarlo punto a punto, actívalo en Ajustes → Grabación (vuelven los botones +1).
5. ↶ deshace el último punto. *Pausa* para pausar a mano. *Fin* para terminar.
5. Al acabar, la app crea el resumen y el partido con repeticiones y lo sube a la plataforma (se puede desactivar en Ajustes).

**Cámaras extra (otros ángulos)**
- En otro móvil, conectado a la **misma wifi**: *Cámara extra*. Se conecta solo al móvil principal (o con «Conectar por IP»).
- Graba su ángulo con el marcador, empieza y para con el principal, y envía su imagen al directo.
- En el principal, *Cámaras* muestra todas: toca una para ponerla en antena.

**Ver el directo**
- En el principal, *Directo* enseña un QR y la dirección (ej. `http://192.168.1.20:8080`). Se abre en cualquier navegador conectado a la wifi del club, o desde la app en *Ver un directo del club*.
- Con el **PIN** que sale en pantalla se pueden apuntar puntos, deshacer, pausar o pedir videoarbitraje desde la web.

**Videoarbitraje**
- Un jugador se acerca a una cámara, mira hacia ella y levanta un brazo por encima de la cabeza durante 3 segundos (también vale el botón **VAR**).
- Se abre la repetición desde todas las cámaras (×0,5, ×0,25 o normal, con barra para moverse). Queda marcada en el vídeo final.

**Entrenamiento**
- *Entrenamiento › Analizar golpes en directo*: elige el golpe (o «Automático»), ponte de cuerpo entero delante del móvil y golpea. Cada golpe sale con su nota, sus ángulos y un consejo (también hablado).
- *Analizar un vídeo de la galería*: hasta 40 s; se analiza fotograma a fotograma y puedes ver cada golpe con el esqueleto.
- *Guía de biomecánica*: fases, claves, errores y ejercicios de cada golpe, más cadena cinética, split-step, empuñadura y prevención de lesiones.

## Ajustes útiles

- **Calidad**: 720p por defecto (ocupa menos y se monta antes); 1080p en Ajustes.
- **Autopausa**: segundos sin movimiento y sensibilidad (1-5). Si se pausa de más, baja la sensibilidad o sube los segundos.
- **PIN** para apuntar desde otros móviles.
- **Nombre** del móvil cuando hace de cámara extra.

## Cosas a saber

- La pantalla debe seguir encendida y la app delante mientras graba (la app impide que se apague la pantalla). Si se sale de la app, la grabación se cierra y se guarda lo grabado.
- La duración de cada punto se estima por el movimiento en la imagen; si no apuntas los puntos, no habrá resumen ni repeticiones.
- El directo funciona dentro de la wifi del club (no por internet). Algunas wifis de invitados aíslan los móviles entre sí: si no se ven, usa una wifi normal o el punto de acceso de un móvil.
- El montaje del partido con repeticiones vuelve a codificar todo el vídeo: un partido de 90 min puede tardar 20-40 min en el móvil.
- Las medidas de biomecánica son en 2D y los rangos son orientativos para jugadores aficionados.

## Estructura del código

```
app/src/main/java/com/padelgrabber/
  score/      reglas y marcador de pádel
  match/      datos de cada partido y guardado
  overlay/    dibujo del marcador y las cortinillas
  record/     grabación (CameraX + marcador incrustado)
  analysis/   movimiento, autopausa y gesto de videoarbitraje (ML Kit)
  net/        servidor del directo, cámaras por wifi, descubrimiento
  camera/     modo cámara extra
  viewer/     ver el directo
  review/     pantalla de videoarbitraje
  process/    montaje de repeticiones y resumen (Media3)
  upload/     subida a Supabase
  training/   entrenamiento y biomecánica
  ui/         resto de pantallas
app/src/main/assets/viewer.html   web del directo
docs/                             web de la plataforma (GitHub Pages)
supabase/setup.sql                configuración de Supabase
```

## Torneos

En el MASTER, **Torneos**: se crea el torneo (fechas, precio por pareja, premios y categorías por nivel), se publica un **anuncio con cartel** (noticia destacada + mensaje a todos), se inscriben parejas (o se apuntan ellas desde la app, pagando con saldo, tarjeta de prueba o en recepción), se generan los **cruces** con cabezas de serie por nivel y se apuntan los resultados: el ganador pasa solo a la siguiente ronda hasta la final. En **Mensajería** hay plantillas de ejemplo (torneo, campeones, suscripciones, promoción, recordatorio, mantenimiento y bienvenida).
