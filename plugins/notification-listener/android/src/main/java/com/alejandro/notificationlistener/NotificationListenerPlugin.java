package com.alejandro.notificationlistener;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import org.json.JSONArray;

/**
 * Puente Capacitor para la detección de gastos por notificaciones.
 *
 * El servicio ExpenseListenerService escucha las notificaciones de bancos y
 * Google Wallet (solo si el usuario concedió el permiso en Ajustes del
 * sistema Y activó el interruptor en la app) y guarda las detecciones en la
 * cola de DetectionStore. Este plugin expone:
 * - isEnabled(): si el permiso del sistema está concedido.
 * - openListenerSettings(): abre la pantalla del sistema para concederlo.
 * - setEnabled(): bandera local que enciende/apaga el procesamiento.
 * - requestNotifPermission(): permiso de notificaciones (Android 13+).
 * - getPendingDetections(): la cola como arreglo JSON en texto.
 * - resolveDetection(): saved/dismissed quitan la detección; requeue la
 *   regresa a "pending" (p. ej. cuando la app abrió el formulario y el
 *   usuario lo canceló).
 * - clearAll(): vacía la cola.
 */
@CapacitorPlugin(
    name = "NotificationListener",
    permissions = {
        @Permission(alias = "notifications", strings = {Manifest.permission.POST_NOTIFICATIONS})
    }
)
public class NotificationListenerPlugin extends Plugin {

    // Acción con la que se abrió la app desde la notificación de detección
    // (Guardar/Revisar). Se captura al llegar el intent y se consume una vez.
    private String pendingLaunchId;
    private String pendingLaunchAction;

    private boolean listenerEnabled() {
        try {
            Context ctx = getContext();
            String flat =
                Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) {
                return false;
            }
            ComponentName cn = new ComponentName(ctx, ExpenseListenerService.class);
            return flat.contains(cn.flattenToString());
        } catch (Exception e) {
            return false;
        }
    }

    @PluginMethod
    public void isEnabled(PluginCall call) {
        JSObject r = new JSObject();
        r.put("enabled", listenerEnabled());
        call.resolve(r);
    }

    @PluginMethod
    public void openListenerSettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("No se pudieron abrir los ajustes");
        }
    }

    @PluginMethod
    public void setEnabled(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("enabled", false));
        DetectionStore.setDetectEnabled(getContext(), on);
        call.resolve();
    }

    @PluginMethod
    public void requestNotifPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            JSObject r = new JSObject();
            r.put("granted", true);
            call.resolve(r);
            return;
        }
        if (getPermissionState("notifications") == PermissionState.GRANTED) {
            JSObject r = new JSObject();
            r.put("granted", true);
            call.resolve(r);
            return;
        }
        requestPermissionForAlias("notifications", call, "notifPermCallback");
    }

    @PermissionCallback
    public void notifPermCallback(PluginCall call) {
        JSObject r = new JSObject();
        r.put("granted", getPermissionState("notifications") == PermissionState.GRANTED);
        call.resolve(r);
    }

    @PluginMethod
    public void getPendingDetections(PluginCall call) {
        JSONArray arr = DetectionStore.loadQueue(getContext());
        JSObject r = new JSObject();
        r.put("detectionsJson", arr.toString());
        call.resolve(r);
    }

    @PluginMethod
    public void resolveDetection(PluginCall call) {
        String id = call.getString("id", "");
        String action = call.getString("action", "saved");
        if (id == null || id.isEmpty()) {
            call.reject("Falta el id de la detección");
            return;
        }
        if ("requeue".equals(action)) {
            DetectionStore.updateStatus(getContext(), id, "pending");
        } else {
            // saved / dismissed: quitar de la cola y cancelar su notificación.
            try {
                org.json.JSONObject o = DetectionStore.findById(getContext(), id);
                if (o != null) {
                    android.app.NotificationManager nm =
                        (android.app.NotificationManager)
                            getContext().getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) {
                        nm.cancel(o.optInt("notifId", 0));
                    }
                }
            } catch (Exception ignored) {
            }
            DetectionStore.removeById(getContext(), id);
        }
        call.resolve();
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        captureLaunchAction(intent);
        try {
            if (getActivity() != null) {
                getActivity().setIntent(intent);
            }
        } catch (Exception ignored) {
        }
    }

    private void captureLaunchAction(Intent intent) {
        if (intent == null) {
            return;
        }
        String id = intent.getStringExtra(ExpenseListenerService.EXTRA_ID);
        if (id != null && !id.isEmpty()) {
            pendingLaunchId = id;
            String a = intent.getStringExtra(ExpenseListenerService.EXTRA_ACTION);
            pendingLaunchAction = (a != null && !a.isEmpty()) ? a : "review";
        }
    }

    /**
     * Lee la acción con la que se abrió la app desde la notificación de
     * detección (botones Guardar/Revisar). Marca la detección en la cola
     * (save/review), quita la notificación y resuelve con {id, action};
     * si no hay ninguna, resuelve con id vacío. Se consume una sola vez.
     */
    @PluginMethod
    public void consumeLaunchAction(PluginCall call) {
        JSObject r = new JSObject();
        try {
            if (pendingLaunchId == null && getActivity() != null) {
                captureLaunchAction(getActivity().getIntent());
            }
            String id = pendingLaunchId;
            String action = pendingLaunchAction;
            pendingLaunchId = null;
            pendingLaunchAction = null;
            try {
                Intent cur = getActivity() != null ? getActivity().getIntent() : null;
                if (cur != null) {
                    cur.removeExtra(ExpenseListenerService.EXTRA_ID);
                    cur.removeExtra(ExpenseListenerService.EXTRA_ACTION);
                }
            } catch (Exception ignored) {
            }
            if (id != null && !id.isEmpty()) {
                org.json.JSONObject o = DetectionStore.findById(getContext(), id);
                if (o != null) {
                    String st = "save".equals(action) ? "save" : "review";
                    DetectionStore.updateStatus(getContext(), id, st);
                    try {
                        android.app.NotificationManager nm =
                            (android.app.NotificationManager)
                                getContext().getSystemService(Context.NOTIFICATION_SERVICE);
                        if (nm != null) {
                            nm.cancel(o.optInt("notifId", 0));
                        }
                    } catch (Exception ignored) {
                    }
                    r.put("id", id);
                    r.put("action", st);
                }
            }
        } catch (Exception ignored) {
        }
        call.resolve(r);
    }

    @PluginMethod
    public void clearAll(PluginCall call) {
        DetectionStore.clearAll(getContext());
        call.resolve();
    }
}
