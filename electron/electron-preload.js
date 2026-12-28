// Preload script: exposes a safe API to the renderer (Angular)
// through contextBridge (no direct access to Node.js from Angular)

const { contextBridge, ipcRenderer, webUtils } = require('electron');

contextBridge.exposeInMainWorld('electronAPI', {
  // File chooser; chosenFileTypes (optional) is [{ name, extensions }] ('*' for every file).
  // Resolves to the absolute path, or null when cancelled.
  chooseFilePath: (chosenFileTypes) => ipcRenderer.invoke('choose-file-path', chosenFileTypes),

  // Directory chooser; resolves to the absolute path, or null when cancelled.
  chooseDirectoryPath: () => ipcRenderer.invoke('choose-directory-path'),

  // Shows a directory in the OS file manager; resolves to '' on success, else an error message.
  showDirectoryInFileManager: (directoryPath) => ipcRenderer.invoke('show-directory-in-file-manager', directoryPath),

  // Shows a file or folder in the OS file manager, selected in its directory; resolves to '' on success, else an error message.
  showItemInFileManager: (itemPath) => ipcRenderer.invoke('show-item-in-file-manager', itemPath),
  
  // Save dialog for an export; savedFileType is { name, extensions } (e.g. { name: 'Zip archive', extensions: ['zip'] }).
  saveFile: (fileBytes, suggestedFileName, savedFileType) => ipcRenderer.invoke('save-file', fileBytes, suggestedFileName, savedFileType),

  // Absolute path of a File chosen through an <input type="file"> in the renderer.
  // Replaces the removed File.path augmentation; must live here because the renderer
  // runs with contextIsolation and cannot require('electron') itself.
  getPathForFile: (file) => webUtils.getPathForFile(file),

});