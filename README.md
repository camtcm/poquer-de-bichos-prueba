# Póquer de Bichos en línea

Versión multijugador del juego de cartas Póquer de Bichos, hecha en Scala para el proyecto
final de Lenguajes de Programación. Se juega desde el navegador, de 4 a 6 personas por sala.

El juego también está publicado en la web.

## Requisitos

- Java 21
- sbt

## Ejecutar en local

Desde la carpeta del proyecto:

```bash
sbt run
```

La primera vez tarda un poco porque descarga las dependencias. Cuando aparezca
`Póquer de Bichos listo en http://localhost:8080`, abre esa dirección en el navegador.

También se puede generar un solo `.jar` y ejecutarlo con Java:

```bash
sbt assembly
java -jar target/scala-3.3.6/poquer-de-bichos.jar
```

El servidor usa el puerto 8080. Para cambiarlo:

macOS / Linux:

```bash
PORT=9000 sbt run
```

Windows (Símbolo del sistema, `cmd`):

```bat
set PORT=9000
sbt run
```

Hay que iniciarlo desde la carpeta del proyecto para que encuentre `web/`.

Para detenerlo: `Ctrl+C`.

## Jugar

1. Escribe tu nombre y pulsa **Crear sala**.
2. Comparte el código de 4 letras o el enlace de invitación.
3. Los demás entran con el código o el enlace, ponen su nombre y pulsan **Unirse**.
4. Con 4 a 6 jugadores, el anfitrión pulsa **Iniciar partida**.

Para probar en una sola computadora, abre 4 pestañas: cada una es un jugador.
En la misma red, los demás pueden entrar con `http://IP-DE-TU-COMPUTADORA:8080`.
