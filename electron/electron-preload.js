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

  // File chooser; resolves to the absolute path, or null when cancelled.
  chooseFilePath: () => ipcRenderer.invoke('choose-file-path'),

  // Directory chooser; resolves to the absolute path, or null when cancelled.
  chooseDirectoryPath: () => ipcRenderer.invoke('choose-directory-path'),

  // Shows a directory in the OS file manager; resolves to '' on success, else an error message.
  showDirectoryInFileManager: (directoryPath) => ipcRenderer.invoke('show-directory-in-file-manager', directoryPath),
  
  // Save dialog for an export; savedFileType is { name, extensions } (e.g. { name: 'Zip archive', extensions: ['zip'] }).
  saveFile: (fileBytes, suggestedFileName, savedFileType) => ipcRenderer.invoke('save-file', fileBytes, suggestedFileName, savedFileType),

  // Absolute path of a File chosen through an <input type="file"> in the renderer.
  // Replaces the removed File.path augmentation; must live here because the renderer
  // runs with contextIsolation and cannot require('electron') itself.
  getPathForFile: (file) => webUtils.getPathForFile(file),

});