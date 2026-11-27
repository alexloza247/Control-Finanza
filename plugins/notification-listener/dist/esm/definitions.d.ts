export interface Detection {
    id: string;
    ts: number;
    kind: string;
    amount: number;
    merchant: string;
    accountHint: string;
    fromHint: string;
    toHint: string;
    title: string;
    text: string;
    status: string;
    hash: string;
    notifId: number;
}
export interface ListenerStatus {
    enabled: boolean;
}
export interface NotificationListenerPlugin {
    isEnabled(): Promise<ListenerStatus>;
    openListenerSettings(): Promise<void>;
    setEnabled(options: {
        enabled: boolean;
    }): Promise<void>;
    requestNotifPermission(): Promise<{
        granted: boolean;
    }>;
    getPendingDetections(): Promise<{
        detectionsJson: string;
    }>;
    resolveDetection(options: {
        id: string;
        action: string;
    }): Promise<void>;
    consumeLaunchAction(): Promise<{
        id: string;
        action: string;
    }>;
    clearAll(): Promise<void>;
}
