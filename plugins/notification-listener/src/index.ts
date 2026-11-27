import { registerPlugin } from '@capacitor/core';
import type { NotificationListenerPlugin } from './definitions';

const NotificationListener = registerPlugin<NotificationListenerPlugin>('NotificationListener');

export * from './definitions';
export { NotificationListener };
