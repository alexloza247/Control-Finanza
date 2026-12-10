package com.alejandro.speechrecognition;

import android.Manifest;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.util.ArrayList;
import org.json.JSONArray;

/**
 * Puente Capacitor para dictar movimientos por voz dentro de la app.
 *
 * Usa el reconocedor de voz de Android (SpeechRecognizer, el mismo que usa
 * el dictado de Google). No graba ni guarda audio: el sistema devuelve solo
 * el texto reconocido y la app lo convierte en movimientos con su parser
 * local. Requiere el permiso de micrófono (RECORD_AUDIO), que se pide la
 * primera vez que se toca el micrófono en "Detección de movimiento".
 *
 * Métodos:
 * - isAvailable(): si el dispositivo tiene reconocimiento de voz.
 * - hasPermission(): si el permiso de micrófono ya está concedido.
 * - requestPermission(): pide el permiso de micrófono.
 * - startListening({language}): escucha una frase y resuelve con el texto
 *   ({transcript, matches}). Mientras escucha emite "partialResults" con
 *   el texto parcial.
 * - stopListening(): deja de escuchar; la escucha en curso resuelve con
 *   lo que se haya entendido hasta el momento.
 */
@CapacitorPlugin(
    name = "SpeechRecognition",
    permissions = {
        @Permission(alias = "microphone", strings = {Manifest.permission.RECORD_AUDIO})
    }
)
public class SpeechRecognitionPlugin extends Plugin implements RecognitionListener {

    private SpeechRecognizer recognizer;
    private PluginCall listeningCall;
    private boolean listening = false;

    private void cleanupRecognizer() {
        try {
            if (recognizer != null) {
                recognizer.destroy();
            }
        } catch (Exception ignored) {
        }
        recognizer = null;
        listening = false;
    }

    @PluginMethod
    public void isAvailable(PluginCall call) {
        JSObject r = new JSObject();
        r.put("available", SpeechRecognizer.isRecognitionAvailable(getContext()));
        call.resolve(r);
    }

    @PluginMethod
    public void hasPermission(PluginCall call) {
        JSObject r = new JSObject();
        r.put("granted", getPermissionState("microphone") == PermissionState.GRANTED);
        call.resolve(r);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        if (getPermissionState("microphone") == PermissionState.GRANTED) {
            JSObject r = new JSObject();
            r.put("granted", true);
            call.resolve(r);
            return;
        }
        requestPermissionForAlias("microphone", call, "micPermCallback");
    }

    @PermissionCallback
    public void micPermCallback(PluginCall call) {
        JSObject r = new JSObject();
        r.put("granted", getPermissionState("microphone") == PermissionState.GRANTED);
        call.resolve(r);
    }

    @PluginMethod
    public void startListening(PluginCall call) {
        if (listening) {
            call.reject("Ya estoy escuchando");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(getContext())) {
            call.reject("El reconocimiento de voz no está disponible en este dispositivo");
            return;
        }
        if (getPermissionState("microphone") != PermissionState.GRANTED) {
            call.reject("no-permission");
            return;
        }
        if (getActivity() == null) {
            call.reject("No se pudo iniciar el micrófono");
            return;
        }
        String language = call.getString("language", "es-MX");
        listeningCall = call;
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    recognizer = SpeechRecognizer.createSpeechRecognizer(getContext());
                    recognizer.setRecognitionListener(SpeechRecognitionPlugin.this);
                    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language);
                    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                    intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
                    listening = true;
                    recognizer.startListening(intent);
                } catch (Exception e) {
                    listeningCall = null;
                    listening = false;
                    call.reject("No se pudo iniciar el micrófono");
                }
            }
        });
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        try {
            if (recognizer != null && listening) {
                recognizer.stopListening();
            }
        } catch (Exception ignored) {
        }
        call.resolve();
    }

    @Override
    public void onReadyForSpeech(Bundle params) {
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float rmsdB) {
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
    }

    @Override
    public void onError(int error) {
        PluginCall call = listeningCall;
        listeningCall = null;
        cleanupRecognizer();
        if (call == null) {
            return;
        }
        String msg;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                msg = "No te escuché, inténtalo de nuevo.";
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                msg = "Sin permiso de micrófono no puedo escucharte.";
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                msg = "Sin conexión no puedo entenderte.";
                break;
            default:
                msg = "No pude escucharte, inténtalo de nuevo.";
                break;
        }
        call.reject(msg);
    }

    @Override
    public void onResults(Bundle results) {
        PluginCall call = listeningCall;
        listeningCall = null;
        if (call == null) {
            cleanupRecognizer();
            return;
        }
        ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String best = (matches != null && !matches.isEmpty()) ? matches.get(0) : "";
        if (best.isEmpty()) {
            cleanupRecognizer();
            call.reject("No te escuché, inténtalo de nuevo.");
            return;
        }
        JSObject r = new JSObject();
        r.put("transcript", best);
        r.put("matches", new JSONArray(matches));
        cleanupRecognizer();
        call.resolve(r);
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        ArrayList<String> matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) {
            return;
        }
        JSObject r = new JSObject();
        r.put("transcript", matches.get(0));
        notifyListeners("partialResults", r);
    }

    @Override
    public void onEvent(int eventType, Bundle params) {
    }
}
