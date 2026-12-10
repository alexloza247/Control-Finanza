export interface SpeechRecognitionPlugin {
    isAvailable(): Promise<{
        available: boolean;
    }>;
    hasPermission(): Promise<{
        granted: boolean;
    }>;
    requestPermission(): Promise<{
        granted: boolean;
    }>;
    startListening(options: {
        language?: string;
    }): Promise<{
        transcript: string;
        matches: string[];
    }>;
    stopListening(): Promise<void>;
}
