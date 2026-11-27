package com.alejandro.notificationlistener;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Cola local de detecciones pendientes, guardada en SharedPreferences
 * ("notif_detect", clave "detections_json") como arreglo JSON.
 *
 * El servicio nativo escribe aquí cuando detecta un gasto/ingreso/
 * transferencia en una notificación de banco; la app web lo lee con
 * getPendingDetections() al arrancar y al volver al frente. Nada se
 * registra como movimiento sin confirmación del usuario.
 *
 * Cada detección: id, ts, kind (expense|income|transfer|transfer_out|
 * transfer_in), amount, merchant, accountHint, fromHint, toHint, title,
 * text, status (pending|save|review), hash, notifId.
 *
 * Todo es local al teléfono: ningún texto de notificación sale del
 * dispositivo ni viaja en el respaldo de la app.
 */
public class DetectionStore {

    public static final String PREFS = "notif_detect";
    public static final String KEY_QUEUE = "detections_json";
    public static final String KEY_ENABLED = "detect_enabled";
    private static final int MAX_DETECTIONS = 50;

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isDetectEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ENABLED, false);
    }

    public static void setDetectEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    public static synchronized JSONArray loadQueue(Context ctx) {
        try {
            String s = prefs(ctx).getString(KEY_QUEUE, "[]");
            return new JSONArray(s == null || s.isEmpty() ? "[]" : s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static synchronized void saveQueue(Context ctx, JSONArray arr) {
        prefs(ctx).edit().putString(KEY_QUEUE, arr.toString()).apply();
    }

    /** Agrega una detección y recorta la cola (primero las resueltas viejas). */
    public static synchronized void addDetection(Context ctx, JSONObject det) {
        JSONArray arr = loadQueue(ctx);
        arr.put(det);
        while (arr.length() > MAX_DETECTIONS) {
            int removeIdx = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !"pending".equals(o.optString("status", "pending"))) {
                    removeIdx = i;
                    break;
                }
            }
            arr.remove(removeIdx);
        }
        saveQueue(ctx, arr);
    }

    public static synchronized JSONObject findById(Context ctx, String id) {
        JSONArray arr = loadQueue(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id", ""))) {
                return o;
            }
        }
        return null;
    }

    public static synchronized void updateStatus(Context ctx, String id, String status) {
        JSONArray arr = loadQueue(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id", ""))) {
                try {
                    o.put("status", status);
                } catch (Exception ignored) {
                }
                break;
            }
        }
        saveQueue(ctx, arr);
    }

    public static synchronized void removeById(Context ctx, String id) {
        JSONArray arr = loadQueue(ctx);
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !id.equals(o.optString("id", ""))) {
                out.put(o);
            }
        }
        saveQueue(ctx, out);
    }

    public static synchronized void clearAll(Context ctx) {
        prefs(ctx).edit().putString(KEY_QUEUE, "[]").apply();
    }
}
