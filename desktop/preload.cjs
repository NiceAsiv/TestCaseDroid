const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('studio', {
  open: (kind) => ipcRenderer.invoke('open', kind),
  query: (request) => ipcRenderer.invoke('query', request),
  stop: () => ipcRenderer.invoke('stop'),
  save: (format, data) => ipcRenderer.invoke('save', format, data),
})
