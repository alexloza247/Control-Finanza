# speech-recognition-plugin

Dictado por voz dentro de la app: el usuario toca el micrófono en
"Detección de movimiento", dice el gasto como se lo contaría a alguien
("ayer a las 9 gasté 20 en la cena y hoy 5 en un café") y el reconocedor
de voz de Android devuelve el texto. La app entiende el texto en local
(monto, categoría, día y hora) y prellena el formulario.

No graba ni guarda audio: el sistema solo devuelve el texto reconocido.

## Métodos (bridge Capacitor, nombre `SpeechRecognition`)

- `isAvailable()` → `{available}`: el dispositivo tiene reconocimiento de voz.
- `hasPermission()` → `{granted}`: el permiso de micrófono está concedido.
- `requestPermission()` → `{granted}`: pide el permiso de micrófono.
- `startListening({language})` → `{transcript, matches}`: escucha una frase
  y resuelve con el texto entendido. Mientras escucha emite el evento
  `partialResults` con `{transcript}` parcial.
- `stopListening()`: deja de escuchar; la escucha en curso resuelve con lo
  que se haya entendido hasta el momento.

El permiso `RECORD_AUDIO` se declara en el `AndroidManifest.xml` del
plugin y se pide en tiempo de ejecución la primera vez que se toca el
micrófono. Sin el permiso, el micrófono avisa y la app sigue permitiendo
escribir la frase.
