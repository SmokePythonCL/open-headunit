# Plan: mejoras para la Topway T3L en el Forthing T5 L

Estado: **fase 1 implementada, captura estacionado y viaje hechos**. El resto sigue en borrador.

## Punto de partida

- La lectura de `0x7D` y los comandos al BCM siguen el código de la app original (`com.tw.car`). No hay capturas del auto que lo confirmen.
- Lo que exige probar en el auto lleva la marca 🚗. El resto se puede hacer y testear en el PC.
- Cada fase termina en algo que se puede instalar y usar por sí solo.

| Fase | Qué entrega | Depende de | Tamaño |
|---|---|---|---|
| 1. Datos confiables | Captura guiada, caducidad, freno de mano | — | Mediano |
| 2. Validación 🚗 | Tabla `0x7D` confirmada con capturas propias | 1 | Una salida |
| 3. Llamadas y botones | Sin parpadeo, Phone largo | Prueba 🚗 de 3.1 | Mediano |
| 4. Mecánica | Alertas, mantenimiento, consumo, fallas | 2 | Mediano |
| 5. Home Assistant | Resumen del auto al llegar a casa | 2 | Chico |
| 6. Upstream | Aportes al proyecto original | 2 y 3 | Continuo |

## Fase 1. Datos confiables

### 1.1 Captura guiada
En **Información del vehículo → Captura CAN guiada**.

- 18 pasos con el auto detenido. Cada uno graba 3 s de reposo y después la acción, y muestra los bits que cambiaron y si coinciden con los que lee la app.
- "Grabar un viaje" sigue grabando al salir de la pantalla.
- Todo va a un CSV privado de hasta 64 MB, que se exporta a `Documents/OpenHeadunit`. El VIN se reemplaza antes de escribir.
- Falta el paso de contacto: la radio suele estar apagada antes de darlo.
- Encender el motor va al final, porque el arranque puede reiniciar la radio.
- El archivo se reproduce en un test con `CanFrames.parse` y `TopwayCarState.handleTwMessage`.

### 1.2 Caducidad
- Solo vencen velocidad y RPM, a los 3 s sin trama. Una velocidad 0 no vence: detenido, la caja calla. El auto avisa una vez por cambio, así que freno, luces y reversa valen aunque no se repitan.
- Una trama que dice "sin valor" no renueva el dato anterior.

### 1.3 Datos desconocidos hacia Android Auto
- Sin lectura no se envía freno, marcha, velocidad ni RPM. Antes salían "puesto", "D" y 0.
- El protocolo no permite decir "desconocido": al vencer un dato, el teléfono se queda con el último que recibió.

## Fase 2. Validación en el auto 🚗

### Resultado de la captura estacionado (2026-12-24)

La radio se identifica como variante `X5`.

| Dato | Resultado |
|---|---|
| Reversa, contacto, posición, bajas, altas, intermitentes | Coinciden con la tabla |
| Puertas y portalón | Llegan en `7D/05`, con izquierda y derecha al revés. Corregido |
| Freno de mano | El bit queda siempre en "puesto". Se trata como desconocido |
| Cinturones, limpiaparabrisas, seguros, capó | El auto no los informa (pasos hechos, ninguna trama) |
| RPM | Nada con el motor en ralentí |
| Ajustes BCM | Solo responde `0x40`. La pantalla original X5 no ofrece ninguno |

### Resultado del viaje (2027-01-02, 20 min, 17 km)

| Dato | Resultado |
|---|---|
| Velocidad (`7D/03`) | Llega cada 0,1 s. La escala es 0,05625/8 km/h por unidad, no 1/100: calza con el odómetro en cada km. Corregido |
| Velocidad detenido | La caja calla tras el último 0, hasta 97 s |
| Velocidad promedio | Siempre 0 |
| Odómetro (`7D/04`) | Llega una vez por km. Sin autonomía ni parciales |
| RPM, temperaturas, voltaje, consumo, pulsos de rueda | No llegaron en todo el viaje |

### Pendiente

1. Comparar velocidad y kilometraje contra el tablero.
2. Medir si la reversa se repite o llega una sola vez.
3. Probar la tecla Phone sin llamada, con una entrante y durante una llamada.
4. Probar la marca del firmware (3.1).

Las capturas sin VIN quedan como datos de test. **Hasta cerrar esta fase no se agregan escrituras al BCM.**

## Fase 3. Llamadas y botones

### 3.1 Sin parpadeo 🚗
El firmware no abre su app de teléfono si cree que hay una llamada de otra app. Se prueba a mano, detenido:

```bash
adb shell am broadcast -a com.zjinnova.zlink --es status PHONE_CALL_ON
```

```bash
adb shell am broadcast -a com.zjinnova.zlink --es status PHONE_CALL_OFF
```

- Con la marca puesta hay que revisar Phone, audio, micrófono, volumen y cámara de reversa. También escribe `0x302` en la radio, con efecto desconocido.
- Si sirve: se activa al empezar la proyección y se quita siempre al terminar. Podría cubrir también CarPlay.
- Si no sirve: queda el método actual, que trae la proyección de vuelta.

### 3.2 Phone largo
- Mantener Phone unos 0,6 s, sin llamada, marca un número favorito.
- `com.tw.bt` acepta la orden de marcar (`action.intent.AIOS_DIAL`), siempre que el teléfono esté unido al Bluetooth de la radio.
- Con una llamada entrante, mantener Phone ya la **rechaza** en el firmware. Eso no se toca.
- Sin número configurado, el botón queda como hoy. El número se guarda solo en la radio y no entra en logs.
- Costo: el toque corto tarda unos 0,4 s más, porque hay que esperar para saber si fue largo.

## Fase 4. Mecánica

### 4.1 Alertas
Ya existen, solo sobre la proyección: temperatura desde 105 °C, alternador, batería baja, freno de mano y cinturón. Falta:

- Exigir que la condición dure unos segundos, para evitar avisos por un dato suelto.
- Revisar el umbral del alternador (12,8 V). Un alternador inteligente puede bajar de ahí sin estar fallando.
- Avisar también fuera de la proyección.
- Voltaje en reposo: registrarlo al dar contacto, antes de arrancar, y avisar si cae entre días. Con la radio dormida no se puede medir.

### 4.2 Mantenimiento
Los intervalos de aceite, neumáticos y revisión general ya existen, pero solo se ven al entrar a Ajustes.

- Aviso al arrancar cuando falten 500 km o 15 días, una vez al día y posponible.
- Revisar los kilometrajes guardados: se registraron con el odómetro mal leído.

### 4.3 Consumo
- Registrar cada carga: litros, precio y estanque lleno o no. El odómetro se llena solo.
- Calcular el consumo entre dos cargas completas, compararlo con el de la ECU y mostrar la tendencia.
- Marcar o borrar los viajes anteriores a la corrección, que tienen datos falsos.

### 4.4 Fallas `0x41`
- Sacar los nombres desde `OriginalCarFailureActivity` de la app original y mostrarlos en español.
- Son los avisos que entrega el CANbox, no códigos OBD.

### 4.5 Volumen por velocidad
- Con las capturas de un viaje, ajustar los umbrales (hoy desde 70 km/h en nivel medio) y revisar que no oscile.

## Fase 5. Home Assistant

- Al conectarse al Wi-Fi de casa, enviar a un webhook: puertas abiertas y, si el viaje de prueba confirma que llegan, odómetro, autonomía, voltaje y resumen del último viaje. Los seguros no se pueden saber.
- Al cortar el contacto la radio puede dormirse antes de enviar, así que el resumen se guarda y sale en la próxima conexión.
- Apagado por defecto. No envía VIN ni ubicación. La dirección del webhook funciona como contraseña: no va a logs ni al respaldo de ajustes.
- Es de una sola vía: Home Assistant no puede mandar órdenes al auto.
- El portón se resuelve en Home Assistant. No conviene abrirlo solo porque la radio apareció en el Wi-Fi.

## Fase 6. Upstream

Proponer por separado, después de validar en el auto: el botón de llamadas, las pulsaciones largas y las teclas Topway en CarPlay nativo. La telemetría Dongfeng va después, si les interesa.

## Fuera de alcance

- Nuevas escrituras al BCM, sobre todo frenado de emergencia y asistentes de manejo.
- Más pantallas de telemetría.
- Control remoto del auto.
- Cambiar lo que hace el botón Mode (descartado por ahora).

## Decisiones por tomar

| # | Decisión | Propuesta |
|---|---|---|
| 1 | Phone largo | Un solo favorito |
| 2 | Atraso de 0,4 s en Phone corto | Aceptarlo solo si hay favorito configurado |
| 3 | Alertas fuera de la proyección | Solo temperatura y alternador |
| 4 | Viajes con datos falsos | Exportarlos y después borrarlos |
| 5 | Home Assistant | Webhook, solo en el Wi-Fi de casa |
