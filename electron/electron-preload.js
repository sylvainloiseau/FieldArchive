// electron/preload.js
// Preload script: exposes a safe API to the renderer (Angular)
// through contextBridge (no direct access to Node.js from Angular)

const { contextBridge, ipcRenderer, webUtils } = require('electron');

contextBridge.exposeInMainWorld('electronAPI', {
  getVersion: () => process.versions.electron,

  send: (channel, data) => {
    const allowedChannels = ['app-ready', 'open-file'];
    if (allowedChannels.includes(channel)) {
      ipcRenderer.send(channel, data);
    }
  },

  receive: (channel, callback) => {
    const allowedChannels = ['backend-status'];
    if (allowedChannels.includes(channel)) {
      ipcRenderer.on(channel, (event, ...args) => callback(...args));
    }
  },

  // ✅ NEW FEATURE
  selectFile: () => ipcRenderer.invoke('select-file'),

  // Directory chooser; resolves to the absolute path, or null when cancelled.
  selectDirectory: () => ipcRenderer.invoke('select-directory'),

  // Shows a directory in the OS file manager; resolves to '' on success, else an error message.
  openDirectory: (dirPath) => ipcRenderer.invoke('open-directory', dirPath),
  
  // Save dialog for an export; fileType is { name, extensions } (e.g. { name: 'Zip archive', extensions: ['zip'] }).
  saveFile: (data, suggestedName, fileType) => ipcRenderer.invoke('save-file', data, suggestedName, fileType),

  // Absolute path of a File chosen through an <input type="file"> in the renderer.
  // Replaces the removed File.path augmentation; must live here because the renderer
  // runs with contextIsolation and cannot require('electron') itself.
  getPathForFile: (file) => webUtils.getPathForFile(file),

});