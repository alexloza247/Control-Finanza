export interface Detection {
    id: string;
    ts: number;
    /** expense | income | transfer | transfer_out | transfer_in */
    kind: string;
    amount: number;
    merchant: string;
    accountHint: string;
    fromHint: string;
    toHint: string;
    title: string;
    text: string;
    /** pending | save | review */
    status: string;
    hash: string;
    notifId: number;
}

export interface ListenerStatus {
    enabled: boolean;
}

export interface NotificationListenerPlugin {
    /** ¿El usuario concedió el permiso de acceso a notificaciones del sistema? */
    isEnabled(): Promise<ListenerStatus>;
    /** Abre la pantalla del sistema para conceder el permiso de escucha. */
    openListenerSettings(): Promise<void>;
    /** Activa/desactiva el procesamiento en el servicio (bandera local). */
    setEnabled(options: { enabled: boolean }): Promise<void>;
    /** Pide el permiso de notificaciones (Android 13+) y resuelve con el resultado. */
    requestNotifPermission(): Promise<{ granted: boolean }>;
    /** Devuelve la cola de detecciones pendientes como arreglo JSON en texto. */
    getPendingDetections(): Promise<{ detectionsJson: string }>;
    /** Resuelve una detección: saved/dismissed la quitan de la cola; requeue la regresa a pending. */
    resolveDetection(options: { id: string; action: string }): Promise<void>;
    /** Lee (y consume) la acción con la que se abrió la app desde la notificación de detección (Guardar/Revisar). Resuelve con id vacío si no hay ninguna. */
    consumeLaunchAction(): Promise<{ id: string; action: string }>;
    /** Vacía la cola de detecciones. */
    clearAll(): Promise<void>;
}
