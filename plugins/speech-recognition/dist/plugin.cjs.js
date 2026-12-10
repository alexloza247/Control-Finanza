'use strict';

var core = require('@capacitor/core');

const SpeechRecognition = core.registerPlugin('SpeechRecognition', {
    web: () => Promise.resolve().then(function () { return web; }).then(m => new m.SpeechRecognitionWeb()),
});

class SpeechRecognitionWeb extends core.WebPlugin {
    async isAvailable() {
        throw this.unavailable('El dictado por voz solo está disponible en la app');
    }
    async hasPermission() {
        throw this.unavailable('El dictado por voz solo está disponible en la app');
    }
    async requestPermission() {
        throw this.unavailable('El dictado por voz solo está disponible en la app');
    }
    async startListening() {
        throw this.unavailable('El dictado por voz solo está disponible en la app');
    }
    async stopListening() {
        throw this.unavailable('El dictado por voz solo está disponible en la app');
    }
}

var web = /*#__PURE__*/Object.freeze({
    __proto__: null,
    SpeechRecognitionWeb: SpeechRecognitionWeb,
});

exports.SpeechRecognition = SpeechRecognition;
