# notification-listener-plugin

Detección automática de gastos, ingresos y transferencias leyendo las
notificaciones de bancos y Google Wallet (NotificationListenerService), al
estilo de la app Evoro.

## Cómo funciona

1. El usuario activa el interruptor "Detectar gastos por notificaciones" en
   Configuración de la app y concede el permiso de "acceso a notificaciones"
   en Ajustes del sistema (la app lo abre con `openListenerSettings()`).
2. `ExpenseListenerService` escucha SOLO las notificaciones de apps
   bancarias/de pago vigiladas: todos los bancos de México conocidos
   (BBVA, Banorte, Santander, Banamex, HSBC, Scotiabank, Inbursa, Azteca,
   Banregio, Mifel, Afirme, Bajío, Hey Banco, BanCoppel, Kubo, Bankaool,
   Invex, Multiva, Actinver, Compartamos, Bienestar) y fintechs/pago
   (Nu, Revolut, Ualá, Klar, Stori, DiDi, Mercado Pago, PayPal, Cuenca,
   Albo, Fondeadora, Toka, Aplazo, Google Wallet, Nayax); ninguna otra
   app se procesa jamás. Extrae monto y
   comercio con regex y guarda la detección en una cola local
   (`DetectionStore`, SharedPreferences). Todo el parseo es local.
3. Se publica una notificación propia "Gasto detectado · $XX" con botones
   **Guardar** y **Revisar** (`DetectionReceiver`): Guardar marca la
   detección como `save`, Revisar como `review`, y ambas abren la app.
4. La app web lee la cola con `getPendingDetections()` al arrancar y al
   volver al frente: con `save` crea el movimiento directo si la cuenta se
   identificó con certeza; si no, abre el formulario prellenado. Con
   `review` abre el formulario. Las pendientes también se ven en la lista
   "Por revisar" de Configuración.

Transferencias: si llegan una salida ("Has enviado MXN100…") y una entrada
("Recibiste $100…") con el mismo monto en menos de 2 minutos, se agrupan en
una sola transferencia. Anti-duplicados por hash (app + monto + minuto) y
por mismo monto entre apps en <2 min (p. ej. Wallet + Nayax avisan la misma
compra).

## Métodos (bridge Capacitor, nombre `NotificationListener`)

- `isEnabled()` → `{enabled}`: permiso del sistema concedido.
- `openListenerSettings()`: abre Ajustes del sistema.
- `setEnabled({enabled})`: bandera local que enciende/apaga el servicio.
- `requestNotifPermission()` → `{granted}`: permiso de notificaciones (Android 13+).
- `getPendingDetections()` → `{detectionsJson}`: cola como arreglo JSON.
- `resolveDetection({id, action})`: `saved`/`dismissed` quitan; `requeue` regresa a `pending`.
- `clearAll()`: vacía la cola.

Solo Android (Apple no permite leer notificaciones de otras apps).
