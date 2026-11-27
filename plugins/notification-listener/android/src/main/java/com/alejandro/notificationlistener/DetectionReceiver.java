package com.alejandro.notificationlistener;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Botones Guardar/Revisar de la notificación "Gasto detectado".
 *
 * Guardar: marca la detección como "save" en la cola y abre la app; la app
 * crea el movimiento directamente (o abre el formulario si la cuenta no se
 * identificó con certeza).
 * Revisar: marca la detección como "review" y abre la app con el formulario
 * de movimiento prellenado.
 *
 * Nada se registra como movimiento aquí: eso lo hace la app web al leer la
 * cola, siempre con confirmación del usuario.
 */
public class DetectionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            String action = intent.getAction();
            String id = intent.getStringExtra(ExpenseListenerService.EXTRA_ID);
            if (id == null || id.isEmpty()) {
                return;
            }
            if (ExpenseListenerService.ACTION_SAVE.equals(action)) {
                DetectionStore.updateStatus(ctx, id, "save");
            } else if (ExpenseListenerService.ACTION_REVIEW.equals(action)) {
                DetectionStore.updateStatus(ctx, id, "review");
            } else {
                return;
            }
            // Quitar la notificación de detección.
            try {
                org.json.JSONObject o = DetectionStore.findById(ctx, id);
                if (o != null) {
                    NotificationManager nm =
                        (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) {
                        nm.cancel(o.optInt("notifId", 0));
                    }
                }
            } catch (Exception ignored) {
            }
            // Abrir la app para que procese la detección.
            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(launch);
            }
        } catch (Exception ignored) {
        }
    }
}
