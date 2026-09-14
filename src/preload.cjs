const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('streamerAPI', {
  loadSettings: () => ipcRenderer.invoke('settings:load'),
  saveSettings: (settings) => ipcRenderer.invoke('settings:save', settings),
  loadSensitiveVocabulary: () => ipcRenderer.invoke('sensitive-vocabulary:load'),
  chooseBackground: () => ipcRenderer.invoke('background:choose'),
  getSpeechModelStatus: () => ipcRenderer.invoke('speech-model:status'),
  startSpeechModel: () => ipcRenderer.invoke('speech-model:start'),
  pauseSpeechModel: () => ipcRenderer.invoke('speech-model:pause'),
  stopSpeechModel: () => ipcRenderer.invoke('speech-model:stop'),
  deleteSpeechModel: () => ipcRenderer.invoke('speech-model:delete'),
  onSpeechModelUpdate: (callback) => ipcRenderer.on('speech-model:update', (_event, update) => callback(update)),
  quit: () => ipcRenderer.send('window:quit'),
  minimize: () => ipcRenderer.send('window:minimize'),
  toggleMaximize: () => ipcRenderer.send('window:maximize-toggle'),
  setAlwaysOnTop: (enabled) => ipcRenderer.send('window:set-always-on-top', enabled),
  setIgnoreMouse: (ignored) => ipcRenderer.send('window:set-ignore-mouse', ignored),
  startDrag: (point) => ipcRenderer.send('window:drag-start', point),
  moveDrag: (point) => ipcRenderer.send('window:drag-move', point),
  endDrag: () => ipcRenderer.send('window:drag-end'),
  onPointerPosition: (callback) => ipcRenderer.on('window:pointer-position', (_event, point) => callback(point)),
  platform: process.platform
});
