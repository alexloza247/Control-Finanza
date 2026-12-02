package com.alejandro.notificationlistener;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import androidx.core.app.NotificationCompat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Escucha las notificaciones de bancos y Google Wallet para detectar
 * gastos, ingresos y transferencias (como la app Evoro). Solo se procesan
 * apps bancarias/de pago vigiladas (todos los bancos de México conocidos
 * y fintechs: Nu, Revolut, Ualá, Klar, Stori, DiDi, Mercado Pago, PayPal,
 * Google Wallet, Nayax, etc.); ninguna otra app (tiendas, promos, redes)
 * se lee jamás.
 *
 * Solo procesa algo si el usuario concedió el permiso de acceso a
 * notificaciones en Ajustes del sistema Y activó el interruptor en la app
 * (bandera "detect_enabled" en SharedPreferences). Todo el parseo es local:
 * ningún texto de notificación sale del teléfono.
 *
 * La detección se guarda en la cola de DetectionStore y se publica una
 * notificación propia "Gasto detectado · $XX" con botones Guardar/Revisar.
 * Nada se registra como movimiento sin confirmación del usuario.
 *
 * Patrones observados (capturas de Alejandro, 2026-11-26):
 * - Google Wallet: título "NAYAXX1*NAYAX BIMBO ME", texto "MXN 30.00 con
 *   Revolut Mastercard ••1234" → gasto $30, comercio NAYAX BIMBO ME.
 * - Nayax: "Has gastado MXN30" → gasto $30 (duplicado del de Wallet).
 * - Nu: "¡Recibiste una transferencia! / Recibiste $100.00 en tu Cuenta Nu."
 * - Revolut: "Transferencia realizada / Has enviado MXN100 a Axel TDD Nu".
 *   Salida + entrada con mismo monto en <2 min se agrupan en UNA transferencia.
 */
public class ExpenseListenerService extends NotificationListenerService {

    public static final String CHANNEL_ID = "detecciones_gastos";
    public static final String ACTION_SAVE = "com.alejandro.controlfinanzas.DETECT_SAVE";
    public static final String ACTION_REVIEW = "com.alejandro.controlfinanzas.DETECT_REVIEW";
    public static final String EXTRA_ID = "detect_id";
    public static final String EXTRA_ACTION = "detect_action";

    private static final long DEDUPE_WINDOW_MS = 120_000L;
    private static final Pattern MONEY =
        Pattern.compile("(?:MXN|MX\\$|\\$)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)");

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!DetectionStore.isDetectEnabled(this)) {
                return;
            }
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) {
                return;
            }
            String pkg = sbn.getPackageName() == null ? "" : sbn.getPackageName();
            if (pkg.equals(getPackageName())) {
                return; // nuestras propias notificaciones
            }
            Bundle extras = n.extras;
            String title = safe(extras.getCharSequence(Notification.EXTRA_TITLE));
            String text = safe(extras.getCharSequence(Notification.EXTRA_TEXT));
            String big = safe(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            String all = (title + " " + text + " " + big).trim();
            if (all.isEmpty()) {
                return;
            }
            String label = appLabel(pkg);
            String pkgLower = pkg.toLowerCase(Locale.ROOT);
            String labelLower = label.toLowerCase(Locale.ROOT);

            // Solo alertas de apps bancarias/de pago vigiladas (todos los
            // bancos de México y fintechs conocidos): ninguna otra app
            // (tiendas, promos, redes sociales) se procesa jamás.
            if (!isWatchedApp(pkgLower, labelLower)) {
                return;
            }

            Parsed p = parse(all, title, pkgLower, labelLower);
            if (p == null) {
                return;
            }

            long now = System.currentTimeMillis();
            String hash = pkg + "|" + Math.round(p.amount * 100) + "|" + (now / 60000L);

            synchronized (DetectionStore.class) {
                JSONArray queue = DetectionStore.loadQueue(this);
                // Anti-duplicados: mismo hash exacto.
                for (int i = 0; i < queue.length(); i++) {
                    JSONObject o = queue.optJSONObject(i);
                    if (o != null && hash.equals(o.optString("hash", ""))) {
                        return;
                    }
                }
                // Anti-duplicados entre apps: mismo monto en <2 min (p. ej.
                // Wallet + Nayax avisan la misma compra).
                if ("expense".equals(p.kind)) {
                    for (int i = 0; i < queue.length(); i++) {
                        JSONObject o = queue.optJSONObject(i);
                        if (o == null) {
                            continue;
                        }
                        long ots = o.optLong("ts", 0);
                        double oamt = o.optDouble("amount", -1);
                        if (Math.abs(now - ots) < DEDUPE_WINDOW_MS
                            && Math.abs(oamt - p.amount) < 0.005
                            && "expense".equals(o.optString("kind", ""))) {
                            return;
                        }
                    }
                }

                // Agrupar transferencias: salida + entrada con mismo monto en <2 min.
                if ("transfer_out".equals(p.kind) || "transfer_in".equals(p.kind)) {
                    String complement = "transfer_out".equals(p.kind) ? "transfer_in" : "transfer_out";
                    for (int i = 0; i < queue.length(); i++) {
                        JSONObject o = queue.optJSONObject(i);
                        if (o == null) {
                            continue;
                        }
                        long ots = o.optLong("ts", 0);
                        double oamt = o.optDouble("amount", -1);
                        if (Math.abs(now - ots) < DEDUPE_WINDOW_MS
                            && Math.abs(oamt - p.amount) < 0.005
                            && complement.equals(o.optString("kind", ""))) {
                            // Fusionar en UNA transferencia.
                            JSONObject merged = new JSONObject();
                            merged.put("id", UUID.randomUUID().toString());
                            merged.put("ts", Math.min(ots, now));
                            merged.put("kind", "transfer");
                            merged.put("amount", p.amount);
                            merged.put(
                                "merchant",
                                p.merchant != null && !p.merchant.isEmpty() ? p.merchant : o.optString("merchant", "")
                            );
                            String fromHint;
                            String toHint;
                            if ("transfer_out".equals(p.kind)) {
                                fromHint = p.accountHint;
                                toHint = o.optString("accountHint", "");
                            } else {
                                fromHint = o.optString("accountHint", "");
                                toHint = p.accountHint;
                            }
                            merged.put("fromHint", fromHint);
                            merged.put("toHint", toHint);
                            merged.put("accountHint", "");
                            merged.put("title", title);
                            merged.put("text", text);
                            merged.put("status", "pending");
                            merged.put("hash", hash);
                            int notifId = Math.abs(merged.getString("id").hashCode() & 0x7fffffff);
                            merged.put("notifId", notifId);
                            String oldId = o.optString("id", "");
                            int oldNotifId = o.optInt("notifId", 0);
                            DetectionStore.removeById(this, oldId);
                            DetectionStore.addDetection(this, merged);
                            try {
                                NotificationManager nm =
                                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                                if (nm != null) {
                                    nm.cancel(oldNotifId);
                                }
                            } catch (Exception ignored) {
                            }
                            postDetectionNotification(merged);
                            return;
                        }
                    }
                }

                JSONObject det = new JSONObject();
                det.put("id", UUID.randomUUID().toString());
                det.put("ts", now);
                det.put("kind", p.kind);
                det.put("amount", p.amount);
                det.put("merchant", p.merchant == null ? "" : p.merchant);
                det.put("accountHint", p.accountHint == null ? "" : p.accountHint);
                det.put("fromHint", p.fromHint == null ? "" : p.fromHint);
                det.put("toHint", p.toHint == null ? "" : p.toHint);
                det.put("title", title);
                det.put("text", text);
                det.put("status", "pending");
                det.put("hash", hash);
                int notifId = Math.abs(det.getString("id").hashCode() & 0x7fffffff);
                det.put("notifId", notifId);
                DetectionStore.addDetection(this, det);
                postDetectionNotification(det);
            }
        } catch (Exception ignored) {
            // Nunca romper el servicio por una notificación rara.
        }
    }

    private void postDetectionNotification(JSONObject det) {
        try {
            Context ctx = this;
            NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch =
                    new NotificationChannel(
                        CHANNEL_ID, "Detecciones de gastos", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Gastos, ingresos y transferencias detectadas desde tus bancos");
                nm.createNotificationChannel(ch);
            }
            String id = det.optString("id", "");
            int notifId = det.optInt("notifId", 0);
            String kind = det.optString("kind", "expense");
            double amount = det.optDouble("amount", 0);
            String amountStr = String.format(Locale.US, "$%.2f", amount);
            String title;
            String body;
            if ("transfer".equals(kind)) {
                title = "Transferencia detectada · " + amountStr;
                String from = det.optString("fromHint", "");
                String to = det.optString("toHint", "");
                body =
                    (!from.isEmpty() && !to.isEmpty())
                        ? from + " → " + to
                        : "Entre tus cuentas. Toca Revisar para guardarla.";
            } else if ("transfer_out".equals(kind) || "transfer_in".equals(kind)) {
                title = "Transferencia detectada · " + amountStr;
                body = "Toca Revisar para guardarla.";
            } else if ("income".equals(kind)) {
                title = "Ingreso detectado · " + amountStr;
                String hint = det.optString("accountHint", "");
                body = hint.isEmpty() ? "Toca Guardar para registrarlo." : "Va a: " + hint;
            } else {
                title = "Gasto detectado · " + amountStr;
                String merchant = det.optString("merchant", "");
                String hint = det.optString("accountHint", "");
                if (!merchant.isEmpty() && !hint.isEmpty()) {
                    body = merchant + " · Va a: " + hint;
                } else if (!merchant.isEmpty()) {
                    body = merchant;
                } else if (!hint.isEmpty()) {
                    body = "Va a: " + hint;
                } else {
                    body = "Toca Guardar para registrarlo.";
                }
            }

            // Las acciones abren la app directamente (Activity PendingIntent):
            // el sistema inicia la actividad por el toque del usuario, algo
            // que Android sí permite siempre. Un broadcast que luego intenta
            // abrir la app desde segundo plano lo bloquean las restricciones
            // de Android 10+ en muchos teléfonos. La app lee los extras con
            // consumeLaunchAction() al abrirse.
            PendingIntent savePi =
                PendingIntent.getActivity(
                    ctx,
                    notifId,
                    launchIntent(ctx, id, "save"),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            PendingIntent reviewPi =
                PendingIntent.getActivity(
                    ctx,
                    notifId + 1,
                    launchIntent(ctx, id, "review"),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            int icon;
            try {
                icon = ctx.getApplicationInfo().icon;
            } catch (Exception e) {
                icon = android.R.drawable.ic_dialog_info;
            }
            NotificationCompat.Builder b =
                new NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(icon)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .addAction(0, "Guardar", savePi)
                    .addAction(0, "Revisar", reviewPi);
            Intent contentIntent = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            if (contentIntent != null) {
                contentIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                // Tocar el cuerpo de la notificación abre el formulario de la
                // detección (como el botón Revisar); si no, la app abría sin
                // contexto y el recordatorio de saldos se robaba el modal.
                contentIntent.putExtra(EXTRA_ID, id);
                contentIntent.putExtra(EXTRA_ACTION, "review");
                b.setContentIntent(
                    PendingIntent.getActivity(
                        ctx,
                        notifId + 2,
                        contentIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            }
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {
        }
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            return l == null ? "" : l.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String safe(CharSequence cs) {
        return cs == null ? "" : cs.toString();
    }

    private static class Parsed {
        String kind = "expense";
        double amount = 0;
        String merchant = "";
        String accountHint = "";
        String fromHint = "";
        String toHint = "";
        boolean strong = false;
    }

    private Parsed parse(String all, String title, String pkgLower, String labelLower) {
        Matcher m = MONEY.matcher(all);
        if (!m.find()) {
            return null;
        }
        double amount;
        try {
            amount = Double.parseDouble(m.group(1).replace(",", ""));
        } catch (Exception e) {
            return null;
        }
        if (amount <= 0) {
            return null;
        }
        String low = all.toLowerCase(Locale.ROOT);
        // Notificaciones promocionales (descuentos, alertas de venta, cupones):
        // nunca son movimientos, aunque mencionen montos. Ej.: "llévate $200 OFF
        // al comprar desde $1,200" de Mercado Libre se leía como gasto de $200.
        if (isPromo(low)) {
            return null;
        }
        Parsed p = new Parsed();
        p.amount = amount;

        boolean hasRecibiste = containsWord(low, "recibiste") || containsWord(low, "recibido") || low.contains("te depositaron");
        boolean hasTransferWord = containsWord(low, "transferencia");
        boolean hasEnviado = low.contains("has enviado") || containsWord(low, "enviaste") || containsWord(low, "envió") || low.contains("envío realizado") || low.contains("transferencia realizada");
        boolean hasGasto = containsWord(low, "gastado") || containsWord(low, "gastaste") || containsWord(low, "gastó") || containsWord(low, "compraste")
            || containsWord(low, "compró") || containsWord(low, "compra") || containsWord(low, "cargo") || containsWord(low, "consumo")
            || low.contains("pago realizado") || containsWord(low, "pagaste");

        if (hasRecibiste) {
            p.kind = hasTransferWord ? "transfer_in" : "income";
            p.strong = true;
        } else if (hasEnviado) {
            p.kind = "transfer_out";
            p.strong = true;
        } else if (hasGasto) {
            p.kind = "expense";
            p.strong = true;
        } else {
            // Sin verbo claro: solo aceptamos si la app es de banco conocida.
            p.kind = "expense";
            p.strong = false;
        }

        // Comercio: título con código "ABC123*COMERCIO" → "COMERCIO".
        Matcher cm = Pattern.compile("^[A-Za-z0-9]{2,}\\*(.+)$").matcher(title.trim());
        if (cm.find()) {
            p.merchant = titleCase(cm.group(1).trim());
        } else if ("expense".equals(p.kind)) {
            // Comercio en el cuerpo: "Usaste tu Tarjeta de crédito en
            // ALSUPER SARABIA LERDO MX" (Ualá) → "Alsuper Sarabia Lerdo".
            p.merchant = merchantFromBody(all);
            if (p.merchant.isEmpty()) {
                String t = title.trim();
                boolean genericTitle = t.isEmpty()
                    || t.equalsIgnoreCase("Nayax")
                    || t.toLowerCase(Locale.ROOT).contains("transferencia")
                    || t.toLowerCase(Locale.ROOT).contains("recibiste")
                    // Un título que solo dice el monto ("Compraste por $ 40.00")
                    // nunca es el comercio.
                    || MONEY.matcher(t).find();
                if (!genericTitle) {
                    p.merchant = t;
                }
            }
        }

        // Cuenta origen/destino por app emisora y texto.
        String hint = bankHint(pkgLower, labelLower, low);
        p.accountHint = hint;
        if ("transfer_out".equals(p.kind)) {
            p.fromHint = hint;
            // Destino tras "a <nombre>": "Has enviado MXN100 a Axel TDD Nu"
            Matcher dm = Pattern.compile("(?i)\\ba\\s+([A-Za-zÁÉÍÓÚÜÑáéíóúüñ ]{2,40})").matcher(all);
            if (dm.find()) {
                String dest = dm.group(1).trim();
                if (dest.toLowerCase(Locale.ROOT).contains("nu")) {
                    p.toHint = "Nu";
                } else {
                    p.toHint = dest;
                }
            }
        }
        if ("transfer_in".equals(p.kind)) {
            p.toHint = hint;
        }
        return p;
    }

    /**
     * Comercio mencionado en el texto de la notificación, p. ej. Ualá:
     * "Usaste tu Tarjeta de crédito en ALSUPER SARABIA LERDO MX ." →
     * "Alsuper Sarabia Lerdo". Solo se aceptan nombres que empiecen en
     * mayúscula tras "en" para no capturar frases como "en tu cuenta".
     */
    private static String merchantFromBody(String all) {
        Matcher m =
            Pattern.compile("(?i:\\ben)\\s+([A-ZÁÉÍÓÚÜÑ0-9][A-ZÁÉÍÓÚÜÑ0-9 .&'*-]{1,58})")
                .matcher(all);
        if (m.find()) {
            String merch = m.group(1).trim().replaceAll("[\\s.]+$", "");
            // Ualá agrega el país al final ("... LERDO MX"); no es parte del comercio.
            merch = merch.replaceAll("(?i)\\s+MX$", "");
            // Debe tener al menos una letra (si no, es un número suelto, no un comercio).
            boolean hasLetter = false;
            for (int i = 0; i < merch.length(); i++) {
                if (Character.isLetter(merch.charAt(i))) {
                    hasLetter = true;
                    break;
                }
            }
            if (merch.length() >= 2 && hasLetter) {
                return titleCase(merch);
            }
        }
        return "";
    }

    /** Palabra completa (con límites de palabra), no subcadena: "comprar" no cuenta como "compra". */
    private static boolean containsWord(String low, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b").matcher(low).find();
    }

    /** Notificaciones promocionales/de venta: descuentos, cupones, alertas de temporada y referidos. */
    private static boolean isPromo(String low) {
        return low.contains(" off")
            || low.contains("% off")
            || low.contains("descuento")
            || low.contains("oferta")
            || low.contains("promoción") || low.contains("promocion")
            || low.contains("cupón") || low.contains("cupon")
            || low.contains("black friday")
            || low.contains("llévate") || low.contains("llevate")
            || low.contains("compra desde")
            || low.contains("desde $")
            || low.contains("envío gratis") || low.contains("envio gratis")
            || low.contains("hot sale") || low.contains("buen fin")
            || low.contains("cyber monday") || low.contains("cybermonday")
            || low.contains("ahorra ")
            // Referidos / reclutamiento (ej. Mercado Pago: "Tus contactos siguen
            // sin Mercado Pago. Mándales tu link y recibe $100 por cada uno..."):
            // el monto es el bono de la promo, nunca un movimiento.
            || low.contains("recibe $")
            || low.contains("gana $")
            || low.contains("tu link")
            || low.contains("por cada uno")
            || low.contains("siguen sin")
            || low.contains("invita")
            || low.contains("referido")
            || low.contains("regalamos")
            || low.contains("descarga la app")
            // Cashback y montos "hasta $X" (ej. Mercado Pago: "Recibe hasta
            // $300 de cashback con tu tarjeta de crédito..."): el monto es
            // el tope de la promo, nunca un movimiento.
            || low.contains("cashback")
            || low.contains("hasta $");
    }

    /**
     * Bancos de México y apps de pago vigiladas: token que aparece en el
     * paquete o en la etiqueta de la app → nombre de la cuenta probable.
     * Tokens cortos y ambiguos (stori, albo, kubo, nu) se manejan aparte
     * en isWatchedApp/bankHint para no chocar con "historial", "balboa", etc.
     */
    private static final String[][] BANK_APPS = {
        {"revolut", "Revolut"},
        {"nayax", "Nayax"},
        {"uala", "Ualá"},
        {"ualá", "Ualá"},
        {"bbva", "BBVA"},
        {"banorte", "Banorte"},
        {"santander", "Santander"},
        {"citibanamex", "Banamex"},
        {"banamex", "Banamex"},
        {"hsbc", "HSBC"},
        {"scotia", "Scotiabank"},
        {"inbursa", "Inbursa"},
        {"azteca", "Banco Azteca"},
        {"banregio", "Banregio"},
        {"mifel", "Mifel"},
        {"afirme", "Afirme"},
        {"bajio", "Bajío"},
        {"bajío", "Bajío"},
        {"mercadopago", "Mercado Pago"},
        {"mercado pago", "Mercado Pago"},
        {"paypal", "PayPal"},
        {"klar", "Klar"},
        {"cuenca", "Cuenca"},
        {"bankaool", "Bankaool"},
        {"heybanco", "Hey Banco"},
        {"hey banco", "Hey Banco"},
        {"bancoppel", "BanCoppel"},
        {"coppel", "BanCoppel"},
        {"invex", "Invex"},
        {"multiva", "Multiva"},
        {"actinver", "Actinver"},
        {"fondeadora", "Fondeadora"},
        {"toka", "Toka"},
        {"didi", "DiDi"},
        {"compartamos", "Compartamos"},
        {"bienestar", "Bienestar"},
        {"aplazo", "Aplazo"}
    };

    /** ¿La notificación viene de un banco/app de pago vigilado? */
    private static boolean isWatchedApp(String pkgLower, String labelLower) {
        // Nu: paquete com.nu.* o etiqueta exacta "Nu".
        if (pkgLower.contains(".nu.") || pkgLower.endsWith(".nu") || labelLower.equals("nu")) {
            return true;
        }
        // Solo Google Wallet (no otras carteras cripto): paquete de Google
        // con wallet, o etiqueta "Google Wallet"/"Cartera".
        if ((pkgLower.contains("google") && pkgLower.contains("wallet"))
            || labelLower.contains("google wallet") || labelLower.contains("cartera")) {
            return true;
        }
        // Tokens cortos con cuidado: "stori" choca con "historial",
        // "albo" con "balboa", "kubo" con "kubota".
        if (labelLower.equals("stori") || labelLower.startsWith("stori ")) {
            return true;
        }
        if (pkgLower.contains(".albo.") || pkgLower.endsWith(".albo") || labelLower.startsWith("albo")) {
            return true;
        }
        if (pkgLower.contains(".kubo.") || pkgLower.endsWith(".kubo") || labelLower.equals("kubo") || labelLower.startsWith("kubo ")) {
            return true;
        }
        for (String[] b : BANK_APPS) {
            if (pkgLower.contains(b[0]) || labelLower.contains(b[0])) {
                return true;
            }
        }
        return false;
    }

    /** Nombre de la cuenta probable según la app emisora (para guardar directo). */
    private static String bankHint(String pkgLower, String labelLower, String low) {
        // Google Wallet: la cuenta sale del texto ("con Revolut Mastercard", "cuenta Nu").
        if (pkgLower.contains("wallet") || labelLower.contains("wallet") || labelLower.contains("cartera")) {
            if (low.contains("revolut")) return "Revolut";
            if (low.contains("cuenta nu") || low.contains(" nu ") || low.contains("tarjeta nu")) return "Nu";
            if (low.contains("ualá") || low.contains("uala")) return "Ualá";
            if (low.contains("bbva")) return "BBVA";
            if (low.contains("banorte")) return "Banorte";
            if (low.contains("santander")) return "Santander";
            if (low.contains("banamex") || low.contains("citibanamex")) return "Banamex";
            if (low.contains("hsbc")) return "HSBC";
            if (low.contains("scotia")) return "Scotiabank";
            if (low.contains("inbursa")) return "Inbursa";
            if (low.contains("azteca")) return "Banco Azteca";
            if (low.contains("banregio")) return "Banregio";
            if (low.contains("klar")) return "Klar";
            if (low.contains("mercado pago")) return "Mercado Pago";
            if (low.contains("paypal")) return "PayPal";
            return "";
        }
        if (pkgLower.contains(".nu.") || pkgLower.endsWith(".nu") || labelLower.equals("nu")) {
            return "Nu";
        }
        if (labelLower.equals("stori") || labelLower.startsWith("stori ")) {
            return "Stori";
        }
        if (pkgLower.contains(".albo.") || pkgLower.endsWith(".albo") || labelLower.startsWith("albo")) {
            return "Albo";
        }
        if (labelLower.equals("kubo") || labelLower.startsWith("kubo ")) {
            return "Kubo";
        }
        for (String[] b : BANK_APPS) {
            if (pkgLower.contains(b[0]) || labelLower.contains(b[0])) {
                return b[1];
            }
        }
        // Último recurso: el texto menciona un banco conocido.
        if (low.contains("cuenta nu") || low.contains("tarjeta nu")) return "Nu";
        if (low.contains("revolut")) return "Revolut";
        if (low.contains("ualá") || low.contains("uala")) return "Ualá";
        return "";
    }

    private static String titleCase(String s) {
        StringBuilder out = new StringBuilder();
        boolean cap = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (cap && Character.isLetter(c)) {
                out.append(Character.toUpperCase(c));
                cap = false;
            } else {
                out.append(Character.toLowerCase(c));
            }
            if (c == ' ' || c == '-' || c == '/') {
                cap = true;
            }
        }
        return out.toString();
    }

    /** Intent que abre la app llevando la detección y la acción elegida. */
    private static Intent launchIntent(Context ctx, String id, String action) {
        Intent i = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
        if (i == null) {
            i = new Intent();
        }
        i.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra(EXTRA_ID, id);
        i.putExtra(EXTRA_ACTION, action);
        return i;
    }
}
