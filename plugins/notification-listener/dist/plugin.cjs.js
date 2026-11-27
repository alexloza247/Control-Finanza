'use strict';

var core = require('@capacitor/core');

const NotificationListener = core.registerPlugin('NotificationListener', {
    web: () => Promise.resolve().then(function () { return web; }).then(m => new m.NotificationListenerWeb()),
});

class NotificationListenerWeb extends core.WebPlugin {
    async isEnabled() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async openListenerSettings() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async setEnabled() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async requestNotifPermission() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async getPendingDetections() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async resolveDetection() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
    async clearAll() {
        throw this.unavailable('La detección por notificaciones solo está disponible en la app');
    }
}

var web = /*#__PURE__*/Object.freeze({
    __proto__: null,
    NotificationListenerWeb: NotificationListenerWeb,
});

exports.NotificationListener = NotificationListener;
