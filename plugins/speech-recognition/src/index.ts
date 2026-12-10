import { registerPlugin } from '@capacitor/core';
import type { SpeechRecognitionPlugin } from './definitions';

const SpeechRecognition = registerPlugin<SpeechRecognitionPlugin>('SpeechRecognition');

export * from './definitions';
export { SpeechRecognition };
