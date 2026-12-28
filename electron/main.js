// electron/main.js
const { app, BrowserWindow, shell, ipcMain, dialog } = require('electron');
const { spawn, execSync } = require('child_process');
const findProcess = require('find-process').default;
const path = require('path');
const fs = require('fs');
const http = require('http');

let mainWindow;
let backendProcess;
const userDataPath = app.getPath('userData');


async function killExistingBackendOnPort(port) {
  const list = await findProcess('port', port);
  for (const p of list) {
    try { process.kill(p.pid, 'SIGKILL'); } catch (e) {}
  }
}


function killExistingBackendOnPort(port) {
  try {
    const pid = execSync(`lsof -ti :${port}`).toString().trim();
    if (pid) {
      console.log(`[Electron] Port ${port} already used by PID ${pid}, stopping it...`);
      execSync(`kill -9 ${pid}`);
    }
  } catch (e) {
    console.log(`[Electron] No process on port ${port} (or lsof unavailable).`);
  }
}
// ─────────────────────────────────────────────
// 1. START THE SPRING BOOT BACKEND
// ─────────────────────────────────────────────

async function startBackend() {
  await killExistingBackendOnPort(8080);
  // __dirname is <repository>/electron/: the repository root is one level up
  const projectRoot = path.join(__dirname, '..');
  const jarPath = app.isPackaged
    ? path.join(process.resourcesPath, 'Backend-0.0.1-SNAPSHOT.jar')
    : path.join(projectRoot, 'Backend', 'target', 'Backend-0.0.1-SNAPSHOT.jar');

  const backendCwd = app.isPackaged
  ? process.resourcesPath
  : path.join(projectRoot, 'Backend');

  console.log('[Electron] JAR path:', jarPath);
  console.log('[Electron] Starting the Spring Boot backend...');

  console.log('[Electron] Backend cwd :', backendCwd);

  // Importer plugins shipped with the application (Backend/target/ricImporterPlugins in development)
  const bundledPluginsDir = app.isPackaged
    ? path.join(process.resourcesPath, 'ricImporterPlugins')
    : path.join(projectRoot, 'Backend', 'target', 'ricImporterPlugins');

  backendProcess = spawn('java', ['-jar', jarPath, `--fieldarchive.importers.bundled-dir=${bundledPluginsDir}`], {
    cwd: backendCwd,
    stdio: 'pipe',
    env: { ...process.env, FIELD_ARCHIVE_DATA: userDataPath }
  });

  backendProcess.stdout.on('data', (data) => {
    console.log(`[Backend] ${data}`);
  });

  backendProcess.stderr.on('data', (data) => {
    console.error(`[Backend ERROR] ${data}`);
  });

  backendProcess.on('close', (code) => {
    console.log(`[Backend] Process exited with code ${code}`);
  });
}

// ─────────────────────────────────────────────
// 2. WAIT FOR THE BACKEND TO BE READY
// ─────────────────────────────────────────────

function waitForBackend(url, maxRetries = 30, interval = 1000) {
  return new Promise((resolve, reject) => {
    let attempts = 0;

    const check = () => {
      http.get(url, (res) => {
        // Any status below 500 means that Spring Boot answers (200, 404, etc.)
        if (res.statusCode < 500) {
          console.log(`[Electron] Backend ready (HTTP ${res.statusCode})`);
          resolve();
        } else {
          retry();
        }
      }).on('error', retry);
    };

    const retry = () => {
      attempts++;
      console.log(`[Electron] Backend not ready yet, attempt ${attempts}/${maxRetries}...`);
      if (attempts >= maxRetries) {
        reject(new Error(`Backend unavailable after ${maxRetries} attempts`));
      } else {
        setTimeout(check, interval);
      }
    };

    check();
  });
}

// ─────────────────────────────────────────────
// 3. CREATE THE MAIN WINDOW
// ─────────────────────────────────────────────

function createWindow() {
  mainWindow = new BrowserWindow({
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      preload: path.join(__dirname, 'electron-preload.js'),
      webSecurity: false   // allows file:// access
    }
  });

  // app.isPackaged is false in development, true in a packaged build
  const isDev = !app.isPackaged;

  const indexPath = app.isPackaged
    ? path.join(process.resourcesPath, 'frontend', 'browser', 'index.html')
    : path.join(__dirname, 'dist', 'frontend', 'browser', 'index.html');

  if (isDev) {
    // DEVELOPMENT: ng serve (port 4200)
    console.log('[Electron] Development mode: loading http://localhost:4200');
    mainWindow.loadURL('http://localhost:4200');
    //mainWindow.webContents.openDevTools();
  } else {
    // PRODUCTION: load the static Angular build
    console.log('[Electron] Production mode: loading', indexPath);
    mainWindow.loadFile(indexPath);

    //mainWindow.webContents.openDevTools();
  }

  // Open external links in the system browser
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    shell.openExternal(url);
    return { action: 'deny' };
  });

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

// ─────────────────────────────────────────────
// 5. IPC - FILE SELECTION
// ─────────────────────────────────────────────

// chosenFileTypes (optional): the file types offered, as fileDialogFiltersOf reads them
ipcMain.handle('choose-file-path', async (event, chosenFileTypes) => {
  const result = await dialog.showOpenDialog({
    properties: ['openFile'],
    filters: fileDialogFiltersOf(chosenFileTypes),
  });

  if (result.canceled || result.filePaths.length === 0) {
    return null;
  }

  return result.filePaths[0];
});

// Directory chooser (importer plugins reading a project folder, e.g. lameta)
ipcMain.handle('choose-directory-path', async () => {
  const result = await dialog.showOpenDialog({
    properties: ['openDirectory'],
  });

  if (result.canceled || result.filePaths.length === 0) {
    return null;
  }

  return result.filePaths[0];
});

// Shows a directory in the OS file manager (the importer plugin directory). Directories only.
ipcMain.handle('show-directory-in-file-manager', async (event, directoryPath) => {
  if (typeof directoryPath !== 'string' || !fs.existsSync(directoryPath) || !fs.statSync(directoryPath).isDirectory()) {
    return 'Not a directory: ' + directoryPath;
  }
  return shell.openPath(directoryPath); // '' on success, else an error message
});

// Shows a file or a folder in the OS file manager, selected in its parent directory. It never opens the file itself:
// an archive may contain scripts.
ipcMain.handle('show-item-in-file-manager', (event, itemPath) => {
  if (typeof itemPath !== 'string' || !path.isAbsolute(itemPath) || !fs.existsSync(itemPath)) {
    return 'Not found: ' + itemPath;
  }
  shell.showItemInFolder(path.normalize(itemPath));
  return '';
});

// ─────────────────────────────────────────────
// 5b. IPC - FILE EXPORT (SAVE)
// ─────────────────────────────────────────────

// fileType ({ name: 'Zip archive', extensions: ['zip'] }) is the type of the saved file, given by
// the caller: the dialog offers only it, and macOS adds its extension to a name without it. Without
// a valid fileType the dialog has no filter and keeps the name as given.
// The filters of a file dialog from the file types the renderer sends ({ name, extensions }, extensions
// without the dot, or ['*'] for every file); an invalid file type is left out.
function fileDialogFiltersOf(fileTypes) {
  const isValidFileType = fileType => fileType && typeof fileType.name === 'string' && Array.isArray(fileType.extensions)
    && fileType.extensions.length > 0
    && (fileType.extensions.every(extension => /^[A-Za-z0-9]+$/.test(extension))
      || (fileType.extensions.length === 1 && fileType.extensions[0] === '*'));
  return (Array.isArray(fileTypes) ? fileTypes : [])
    .filter(isValidFileType)
    .map(fileType => ({ name: fileType.name, extensions: fileType.extensions }));
}

ipcMain.handle('save-file', async (event, fileBytes, suggestedFileName, savedFileType) => {
  const win = BrowserWindow.fromWebContents(event.sender);

  const { canceled, filePath } = await dialog.showSaveDialog(win, {
    defaultPath: suggestedFileName,
    filters: fileDialogFiltersOf([savedFileType]),
  });

  if (canceled || !filePath) {
    return { wasSaved: false, wasCancelled: true };
  }

  try {
    const fs = require('fs');
    fs.writeFileSync(filePath, Buffer.from(fileBytes));
    return { wasSaved: true, filePath };
  } catch (err) {
    return { wasSaved: false, errorMessage: err.message };
  }
});

// ─────────────────────────────────────────────
// 4. ELECTRON LIFECYCLE
// ─────────────────────────────────────────────

app.whenReady().then(async () => {
  try {
    await startBackend();

    console.log('[Electron] Waiting for the backend to start...');
    // the backend listens on 127.0.0.1 only (server.address): localhost may resolve to ::1 first
    await waitForBackend('http://127.0.0.1:8080/data-sources');

    createWindow();

  } catch (err) {
    console.error('[Electron] Startup error:', err.message);
    console.warn('[Electron] Opening the window despite the backend error...');
    createWindow();
  }
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

app.on('activate', () => {
  if (BrowserWindow.getAllWindows().length === 0) {
    createWindow();
  }
});

app.on('before-quit', () => {
  if (backendProcess) {
    if (process.platform === 'win32') {
      execSync(`taskkill /pid ${backendProcess.pid} /f /t`);
    } else {
      backendProcess.kill('SIGTERM');
    }
  }
});
