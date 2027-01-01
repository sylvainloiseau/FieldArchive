// Takes the screenshots of the documentation, described in scenes.js, in the pages of the application itself:
//   npm run build:all                                       once, and after a change of the application
//   npm run screenshots                                     every scene
//   npm run screenshots -- files-page                       one or several scenes
//   npm run screenshots -- files-page --project test        opens a copy of the project "test", shown under the name of the scene
//   npm run screenshots -- files-page --data <directory>    another data directory than that of the installed application
//
// The script works on a temporary copy of the project, with a backend of its own on a free port: neither the data nor a
// running FieldArchive are touched. Look at every picture before publishing it: it shows the content of the project.

const { app, BrowserWindow, session } = require('electron');
const { spawn } = require('child_process');
const fs = require('fs');
const net = require('net');
const os = require('os');
const path = require('path');
const scenes = require('./scenes.js');

const REPOSITORY = path.join(__dirname, '..', '..');
const BACKEND_JAR = path.join(REPOSITORY, 'Backend', 'target', 'Backend-0.0.1-SNAPSHOT.jar');
const BUNDLED_PLUGINS = path.join(REPOSITORY, 'Backend', 'target', 'ricImporterPlugins');
const FRONTEND_PAGE = path.join(REPOSITORY, 'electron', 'dist', 'frontend', 'browser', 'index.html');

/** The address written in the services of the frontend: its requests are redirected to the backend of the script. */
const BACKEND_ADDRESS_OF_FRONTEND = 'http://localhost:8080';
const DEFAULT_WINDOW_SIZE = { width: 1190, height: 700 };
/** Pictures have two pixels per point, whatever the screen, as on a high-density display. */
const PIXELS_PER_POINT = 2;
const WAIT_LIMIT_IN_MILLISECONDS = 20000;

const temporaryDirectory = fs.mkdtempSync(path.join(os.tmpdir(), 'fieldarchive-screenshots-'));
const installedApplicationData = path.join(app.getPath('appData'), 'field_archive');
// Electron writes there until it has quit: one directory for every run, without anything of the project (the pages are in memory)
app.setPath('userData', path.join(os.tmpdir(), 'fieldarchive-screenshots-electron'));
app.commandLine.appendSwitch('force-device-scale-factor', String(PIXELS_PER_POINT));
app.commandLine.appendSwitch('lang', 'en-US');
app.dock?.hide();

let backendProcess = null;

// ─────────────────────────────────────────────
// Command line
// ─────────────────────────────────────────────

function readCommandLine() {
  const options = { sceneNames: [], projectToCopy: null, dataDirectory: installedApplicationData };
  const words = process.argv.slice(2);
  while (words.length) {
    const word = words.shift();
    if (word === '--project' || word === '--data') {
      const value = words.shift();
      if (!value) throw new Error(`${word} needs a value.`);
      if (word === '--project') options.projectToCopy = value;
      else options.dataDirectory = path.resolve(value);
    } else if (scenes[word]) {
      options.sceneNames.push(word);
    } else {
      throw new Error(`Unknown scene or option: ${word}. The scenes are: ${Object.keys(scenes).join(', ')}.`);
    }
  }
  if (!options.sceneNames.length) options.sceneNames = Object.keys(scenes);
  return options;
}

// ─────────────────────────────────────────────
// Backend and project
// ─────────────────────────────────────────────

const pause = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds));

function findFreePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer().once('error', reject);
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      server.close(() => resolve(port));
    });
  });
}

/** Copies the project into the temporary data directory of the scene. */
function copyProject(dataDirectory, projectName, temporaryDataDirectory) {
  const projectsDirectory = path.join(dataDirectory, 'projects');
  const project = path.join(projectsDirectory, projectName);
  if (!fs.existsSync(path.join(project, 'store'))) {
    const knownProjects = fs.existsSync(projectsDirectory) ? fs.readdirSync(projectsDirectory).filter(name => fs.existsSync(path.join(projectsDirectory, name, 'store'))) : [];
    throw new Error(`No project "${projectName}" in ${projectsDirectory}. Projects: ${knownProjects.join(', ') || 'none'}. Choose the one to copy with --project.`);
  }
  if (fs.existsSync(path.join(project, 'store', 'lock'))) {
    throw new Error(`The project "${projectName}" is open in FieldArchive: close it first, so that its copy is complete.`);
  }
  fs.cpSync(project, path.join(temporaryDataDirectory, 'projects', projectName), { recursive: true });
}

/** Starts a backend on the data directory; resolves to its address. */
async function startBackend(dataDirectory) {
  const address = `http://127.0.0.1:${await findFreePort()}`;
  const log = fs.openSync(path.join(temporaryDirectory, 'backend.log'), 'a');
  backendProcess = spawn('java', ['-jar', BACKEND_JAR, `--server.port=${new URL(address).port}`, `--fieldarchive.importers.bundled-dir=${BUNDLED_PLUGINS}`],
    { env: { ...process.env, FIELD_ARCHIVE_DATA: dataDirectory }, stdio: ['ignore', log, log] });
  const startedProcess = backendProcess;
  let startError = null;
  startedProcess.once('error', error => { startError = error; });
  const limit = Date.now() + 60000;
  while (Date.now() < limit && !startError && startedProcess.exitCode === null) {
    if (await fetch(`${address}/projects`).then(answer => answer.ok, () => false)) return address;
    await pause(200);
  }
  throw new Error(`The backend did not start${startError ? `: ${startError.message}` : ''}.\n${fs.readFileSync(path.join(temporaryDirectory, 'backend.log'), 'utf8').slice(-2000)}`);
}

async function stopBackend() {
  if (!backendProcess || backendProcess.exitCode !== null) return;
  const stopped = new Promise(resolve => backendProcess.once('exit', resolve));
  backendProcess.kill();
  await Promise.race([stopped, pause(5000).then(() => backendProcess.kill('SIGKILL'))]);
}

async function callBackend(address, method, resourcePath, body) {
  const answer = await fetch(address + resourcePath, { method, headers: { 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
  if (!answer.ok) throw new Error(`${method} ${resourcePath}: HTTP ${answer.status} ${await answer.text()}`);
  return answer;
}

// ─────────────────────────────────────────────
// The page, as a scene uses it
// ─────────────────────────────────────────────

/** Runs in the page: the visible element that a user would call `label`, a control rather than a simple text. */
function findElementLabelled(label) {
  const textOf = element => (element.innerText ?? '').replace(/\s+/g, ' ').trim();
  const isLabelled = element => element.getAttribute('aria-label') === label || textOf(element) === label
    || (textOf(element).startsWith(label) && /^ ?\d+$/.test(textOf(element).slice(label.length))); // a tab and its count
  const isVisible = element => element.getClientRects().length > 0 && getComputedStyle(element).visibility !== 'hidden';
  // a dialog hides what is behind it
  const openDialogs = document.querySelectorAll('mat-dialog-container');
  const root = openDialogs.length ? openDialogs[openDialogs.length - 1] : document;
  const controls = 'button, a, input, select, textarea, label, summary, [role=tab], [role=menuitem], [role=option]';
  for (const selector of [controls, '*']) {
    const elements = [...root.querySelectorAll(selector)].filter(element => isVisible(element) && isLabelled(element));
    if (elements.length) return elements[elements.length - 1]; // the innermost one
  }
  return null;
}

class ScenePage {
  constructor(window, backendAddress) {
    this.window = window;
    this.backendAddress = backendAddress;
  }

  /** Evaluates an expression in the page. */
  evaluate(expression) {
    return this.window.webContents.executeJavaScript(`(() => { const findElementLabelled = ${findElementLabelled}; return ${expression}; })()`, true);
  }

  async waitUntil(expression, description) {
    const limit = Date.now() + WAIT_LIMIT_IN_MILLISECONDS;
    while (Date.now() < limit) {
      if (await this.evaluate(`!!(${expression})`)) return;
      await pause(100);
    }
    throw new Error(`Waited in vain for ${description}.`);
  }

  /** Clicks the button, tab, link… that has this text or aria-label, once it is there and enabled. */
  async click(label) {
    const element = `findElementLabelled(${JSON.stringify(label)})`;
    await this.waitUntil(`${element} && !${element}.disabled`, `"${label}"`);
    await this.evaluate(`${element}.click()`);
    await this.waitUntilAtRest();
  }

  /** The same for an element that only a CSS selector tells apart. */
  async clickSelector(selector) {
    const element = `document.querySelector(${JSON.stringify(selector)})`;
    await this.waitUntil(element, selector);
    await this.evaluate(`${element}.click()`);
    await this.waitUntilAtRest();
  }

  /** Chooses in the drop-down list `label` the option whose text is, or starts with, `optionText`. */
  async choose(label, optionText) {
    const list = `document.querySelector('select[aria-label=' + ${JSON.stringify(JSON.stringify(label))} + ']')`;
    const option = `[...(${list}?.options ?? [])].sort((a, b) => a.text.length - b.text.length)
      .find(option => option.text.trim() === ${JSON.stringify(optionText)} || option.text.trim().startsWith(${JSON.stringify(optionText + ' ')}))`;
    await this.waitUntil(option, `"${optionText}" in the list "${label}"`);
    await this.evaluate(`{ const list = ${list}; list.value = (${option}).value; list.dispatchEvent(new Event('change', { bubbles: true })); }`.replace(/^\{(.*)\}$/s, '(() => {$1})()'));
    await this.waitUntilAtRest();
  }

  /** Types a text in the field that has this aria-label or placeholder, in place of its content. */
  async type(label, text) {
    const field = `document.querySelector('[aria-label=' + ${JSON.stringify(JSON.stringify(label))} + '], [placeholder=' + ${JSON.stringify(JSON.stringify(label))} + ']')`;
    await this.waitUntil(field, `the field "${label}"`);
    await this.evaluate(`(() => { const field = ${field}; field.value = ${JSON.stringify(text)}; field.dispatchEvent(new Event('input', { bubbles: true })); })()`);
    await this.waitUntilAtRest();
  }

  waitForText(text) {
    return this.waitUntil(`document.body.innerText.includes(${JSON.stringify(text)})`, `the text "${text}"`);
  }

  /** Nothing is loading any more, and the fonts are there. */
  async waitUntilAtRest() {
    await pause(150);
    await this.waitUntil(`!document.querySelector('mat-progress-bar, mat-spinner') && document.fonts.status === 'loaded'`, 'the page to finish loading');
    await pause(150);
  }

  async capture() {
    await this.evaluate('document.activeElement?.blur()');
    await this.waitUntilAtRest();
    return (await this.window.webContents.capturePage()).toPNG();
  }
}

// ─────────────────────────────────────────────
// One scene
// ─────────────────────────────────────────────

async function takeScreenshot(sceneName, { projectToCopy, dataDirectory }) {
  const scene = scenes[sceneName];
  const temporaryDataDirectory = path.join(temporaryDirectory, sceneName);
  const copiedProject = projectToCopy ?? scene.project;
  copyProject(dataDirectory, copiedProject, temporaryDataDirectory);

  const backendAddress = await startBackend(temporaryDataDirectory);
  await callBackend(backendAddress, 'POST', '/projects/open', { projectName: copiedProject });
  if (copiedProject !== scene.project) {
    const { description } = await (await callBackend(backendAddress, 'GET', '/projects')).json().then(projects => projects.find(project => project.name === copiedProject));
    await callBackend(backendAddress, 'PUT', `/projects/${encodeURIComponent(copiedProject)}`, { newProjectName: scene.project, description });
    await callBackend(backendAddress, 'POST', '/projects/open', { projectName: scene.project });
  }

  const sessionInMemory = session.fromPartition(sceneName);
  sessionInMemory.webRequest.onBeforeRequest({ urls: [`${BACKEND_ADDRESS_OF_FRONTEND}/*`] },
    (request, callback) => callback({ redirectURL: request.url.replace(BACKEND_ADDRESS_OF_FRONTEND, backendAddress) }));

  const window = new BrowserWindow({
    ...DEFAULT_WINDOW_SIZE, ...scene.size, useContentSize: true, show: false,
    // the settings of electron/main.js
    webPreferences: { session: sessionInMemory, contextIsolation: true, nodeIntegration: false, preload: path.join(REPOSITORY, 'electron', 'electron-preload.js'), webSecurity: false, backgroundThrottling: false }
  });
  const page = new ScenePage(window, backendAddress);
  try {
    await window.loadFile(FRONTEND_PAGE);
    await page.waitForText(scene.project);
    await scene.show(page);
    const picture = path.join(REPOSITORY, scene.output);
    fs.mkdirSync(path.dirname(picture), { recursive: true });
    fs.writeFileSync(picture, await page.capture());
    console.log(`${sceneName}: ${scene.output}`);
  } catch (error) {
    const pictureOfFailure = path.join(os.tmpdir(), `fieldarchive-screenshot-failure-${sceneName}.png`);
    fs.writeFileSync(pictureOfFailure, (await window.webContents.capturePage()).toPNG());
    throw new Error(`${sceneName}: ${error.message} The page at this moment: ${pictureOfFailure}`);
  } finally {
    window.destroy();
    await stopBackend();
  }
}

app.on('window-all-closed', () => {}); // the next scene opens another window

app.whenReady().then(async () => {
  let exitCode = 0;
  try {
    const options = readCommandLine();
    for (const requiredFile of [BACKEND_JAR, FRONTEND_PAGE]) {
      if (!fs.existsSync(requiredFile)) throw new Error(`${path.relative(REPOSITORY, requiredFile)} does not exist: run "npm run build:all" first.`);
    }
    for (const sceneName of options.sceneNames) await takeScreenshot(sceneName, options);
  } catch (error) {
    console.error(error.message);
    exitCode = 1;
  } finally {
    await stopBackend();
    fs.rmSync(temporaryDirectory, { recursive: true, force: true });
    app.exit(exitCode);
  }
});
