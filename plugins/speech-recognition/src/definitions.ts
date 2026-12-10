export interface SpeechRecognitionPlugin {
    /** ¿El dispositivo tiene reconocimiento de voz? */
    isAvailable(): Promise<{ available: boolean }>;
    /** ¿El permiso de micrófono ya está concedido? */
    hasPermission(): Promise<{ granted: boolean }>;
    /** Pide el permiso de micrófono. */
    requestPermission(): Promise<{ granted: boolean }>;
    /** Escucha una frase y resuelve con el texto entendido. */
    startListening(options: { language?: string }): Promise<{ transcript: string; matches: string[] }>;
    /** Deja de escuchar. */
    stopListening(): Promise<void>;
}
