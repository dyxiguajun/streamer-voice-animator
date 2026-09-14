const { app, BrowserWindow, desktopCapturer, dialog, ipcMain, Menu, net, protocol, screen, session } = require('electron');
const fs = require('node:fs/promises');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { pathToFileURL } = require('node:url');

let mainWindow = null;
let dragState = null;
let pointerTimer = null;
const capturePath = process.env.SVA_CAPTURE_PATH;
const testAudioPath = process.env.SVA_AUDIO_PATH;
const applicationRoot = path.resolve(__dirname, '..');
const streamingModelId = 'k2-fsa/web-assembly-asr-sherpa-onnx-zh-en-paraformer';
const legacyStreamingModelId = 'k2-fsa/web-assembly-asr-sherpa-onnx-zh-en';
const correctionModelId = 'onnx-community/whisper-base';
const streamingSpaceHost = 'https://k2-fsa-web-assembly-asr-sherpa-onnx-zh-en-paraform.ms.show';
const streamingSpaceRepository = 'k2-fsa/web-assembly-asr-sherpa-onnx-zh-en-paraformer';
const streamingFiles = [
  { filename: 'sherpa-onnx-asr.js', minimumSize: 40 * 1024 },
  { filename: 'sherpa-onnx-wasm-main-asr.js', minimumSize: 70 * 1024 },
  { filename: 'sherpa-onnx-wasm-main-asr.wasm', minimumSize: 10 * 1024 * 1024 },
  { filename: 'sherpa-onnx-wasm-main-asr.data', minimumSize: 220 * 1024 * 1024 }
].map((file) => ({
  ...file,
  destination: path.join(...streamingModelId.split('/'), file.filename),
  sources: [
    { url: `${streamingSpaceHost}/${file.filename}`, label: '官方镜像 · ModelScope' },
    { url: `https://huggingface.co/spaces/${streamingSpaceRepository}/resolve/main/${file.filename}`, label: '官方链路 · Hugging Face' }
  ]
}));
const correctionFiles = [
  'config.json',
  'generation_config.json',
  'preprocessor_config.json',
  'tokenizer.json',
  'tokenizer_config.json',
  'special_tokens_map.json',
  'added_tokens.json',
  'merges.txt',
  'normalizer.json',
  'vocab.json',
  'onnx/encoder_model_q4.onnx',
  'onnx/decoder_model_merged_q4.onnx'
].map((filename) => ({
  filename,
  minimumSize: filename.endsWith('.onnx') ? 1024 * 1024 : 2,
  destination: path.join(...correctionModelId.split('/'), filename),
  sources: [
    { url: `https://hf-mirror.com/${correctionModelId}/resolve/main/${filename}`, label: '高速镜像 · HF Mirror' },
    { url: `https://huggingface.co/${correctionModelId}/resolve/main/${filename}`, label: '官方链路 · Hugging Face' }
  ]
}));
const speechModelFiles = [...streamingFiles, ...correctionFiles];
let speechDownloadPromise = null;
let speechDownloadController = null;
let speechDownloadGeneration = 0;
let speechDownloadState = 'idle';
let speechDownloadProgress = 0;
let speechDownloadRoute = '';
const backgroundResourcePaths = new Map();

protocol.registerSchemesAsPrivileged([{
  scheme: 'sva',
  privileges: {
    standard: true,
    secure: true,
    supportFetchAPI: true,
    corsEnabled: true,
    stream: true
  }
}]);

if (capturePath || testAudioPath) {
  app.commandLine.appendSwitch('use-fake-device-for-media-stream');
  app.commandLine.appendSwitch('use-fake-ui-for-media-stream');
  if (testAudioPath) app.commandLine.appendSwitch('use-file-for-fake-audio-capture', testAudioPath);
}

function settingsPath() {
  return path.join(app.getPath('userData'), 'settings.json');
}

function speechModelRoot() {
  return path.join(app.getPath('userData'), 'speech-models');
}

function registerBackgroundResource(filePath) {
  if (!filePath) return '';
  const token = randomUUID();
  backgroundResourcePaths.set(token, filePath);
  while (backgroundResourcePaths.size > 12) {
    backgroundResourcePaths.delete(backgroundResourcePaths.keys().next().value);
  }
  return `sva://app/_background/${token}/${encodeURIComponent(path.basename(filePath))}`;
}

function backgroundMimeType(filePath) {
  return ({
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.webp': 'image/webp',
    '.bmp': 'image/bmp',
    '.gif': 'image/gif'
  })[path.extname(filePath).toLowerCase()] || 'application/octet-stream';
}

async function speechModelInstalled() {
  try {
    for (const file of speechModelFiles) {
      const info = await fs.stat(path.join(speechModelRoot(), file.destination));
      const minimumSize = file.expectedSize || file.minimumSize || 1;
      if (!info.isFile() || info.size < minimumSize) return false;
    }
    return true;
  } catch {
    return false;
  }
}

function sendSpeechDownloadUpdate(update) {
  if (Number.isFinite(update.progress)) speechDownloadProgress = update.progress;
  if (update.route) speechDownloadRoute = update.route;
  if (!mainWindow || mainWindow.isDestroyed()) return;
  mainWindow.webContents.send('speech-model:update', update);
}

function stopSpeechRequestTimer(timer) {
  if (timer) clearTimeout(timer);
}

async function downloadSpeechFile(file, fileIndex, generation) {
  const destination = path.join(speechModelRoot(), file.destination);
  const partial = `${destination}.part`;
  try {
    const existing = await fs.stat(destination);
    const minimumSize = file.expectedSize || file.minimumSize || 1;
    if (existing.size >= minimumSize) {
      sendSpeechDownloadUpdate({
        state: 'loading',
        progress: ((fileIndex + 1) / speechModelFiles.length) * 100,
        detail: `已验证 ${file.filename}`,
        route: '本机缓存'
      });
      return;
    }
  } catch {}

  await fs.mkdir(path.dirname(destination), { recursive: true });
  let finalError = null;
  for (const source of file.sources) {
    if (generation !== speechDownloadGeneration) throw new DOMException('下载已停止', 'AbortError');
    let existingBytes = 0;
    try { existingBytes = (await fs.stat(partial)).size; } catch {}
    const controller = new AbortController();
    speechDownloadController = controller;
    let requestTimer = setTimeout(() => controller.abort(), 15000);
    try {
      const response = await fetch(source.url, {
        headers: existingBytes > 0 ? { Range: `bytes=${existingBytes}-` } : {},
        redirect: 'follow',
        signal: controller.signal
      });
      if (!response.ok && response.status !== 206) throw new Error(`HTTP ${response.status}`);
      const append = response.status === 206 && existingBytes > 0;
      if (!append) existingBytes = 0;
      const responseBytes = Number(response.headers.get('content-length')) || 0;
      const expectedBytes = file.expectedSize || existingBytes + responseBytes;
      const fileHandle = await fs.open(partial, append ? 'a' : 'w');
      let receivedBytes = existingBytes;
      try {
        for await (const chunk of response.body) {
          if (generation !== speechDownloadGeneration) throw new DOMException('下载已停止', 'AbortError');
          stopSpeechRequestTimer(requestTimer);
          requestTimer = setTimeout(() => controller.abort(), 30000);
          const buffer = Buffer.from(chunk);
          await fileHandle.write(buffer);
          receivedBytes += buffer.length;
          const fileProgress = expectedBytes > 0 ? receivedBytes / expectedBytes : 0;
          const progress = ((fileIndex + Math.min(1, fileProgress)) / speechModelFiles.length) * 100;
          sendSpeechDownloadUpdate({
            state: 'loading',
            progress,
            detail: `正在下载 ${file.filename} · ${(receivedBytes / 1024 / 1024).toFixed(1)} MB`,
            route: source.label
          });
        }
      } finally {
        await fileHandle.close();
      }
      const downloaded = await fs.stat(partial);
      const minimumSize = file.expectedSize || file.minimumSize || 1;
      if (downloaded.size < minimumSize) throw new Error(`文件不完整（${downloaded.size} 字节）`);
      await fs.rename(partial, destination);
      speechDownloadRoute = source.label;
      return;
    } catch (error) {
      finalError = error;
      if (generation !== speechDownloadGeneration) throw error;
    } finally {
      stopSpeechRequestTimer(requestTimer);
      if (generation === speechDownloadGeneration) speechDownloadController = null;
    }
  }
  throw finalError || new Error(`无法下载 ${file.filename}`);
}

async function startSpeechModelDownload() {
  if (await speechModelInstalled()) {
    speechDownloadState = 'ready';
    const update = { state: 'ready', progress: 100, detail: '中英流式字幕与整句校正器已安装', route: '本机缓存' };
    sendSpeechDownloadUpdate(update);
    return update;
  }
  if (speechDownloadPromise) return speechDownloadPromise;
  const generation = ++speechDownloadGeneration;
  speechDownloadState = 'loading';
  speechDownloadPromise = (async () => {
    let finalError = null;
    sendSpeechDownloadUpdate({
      state: 'loading', progress: 0,
      detail: '正在准备中英流式模型与整句校正器…',
      route: '自动选择最快链路'
    });
    try {
      for (let index = 0; index < speechModelFiles.length; index += 1) {
        await downloadSpeechFile(speechModelFiles[index], index, generation);
      }
      await fs.rm(path.join(speechModelRoot(), ...legacyStreamingModelId.split('/')), {
        recursive: true,
        force: true
      });
      speechDownloadState = 'ready';
      const update = { state: 'ready', progress: 100, detail: '中英流式字幕与整句校正器已安装', route: '本机缓存' };
      sendSpeechDownloadUpdate(update);
      return update;
    } catch (error) {
      finalError = error;
      if (generation !== speechDownloadGeneration) return { state: speechDownloadState };
    }
    speechDownloadState = 'error';
    const update = { state: 'error', progress: 0, detail: `模型下载失败：${finalError?.message || '所有链路均不可用'}`, route: '' };
    sendSpeechDownloadUpdate(update);
    return update;
  })().finally(() => {
    if (generation === speechDownloadGeneration) {
      speechDownloadPromise = null;
      speechDownloadController = null;
    }
  });
  return speechDownloadPromise;
}

async function interruptSpeechModelDownload(state) {
  const previousDownload = speechDownloadPromise;
  speechDownloadState = state;
  speechDownloadGeneration += 1;
  speechDownloadController?.abort();
  speechDownloadController = null;
  speechDownloadPromise = null;
  const update = {
    state,
    progress: speechDownloadProgress,
    detail: state === 'paused' ? '下载已暂停；继续时会从已缓存部分恢复。' : '模型下载已停止',
    route: speechDownloadRoute
  };
  sendSpeechDownloadUpdate(update);
  if (previousDownload) {
    try { await previousDownload; } catch {}
  }
  return update;
}

async function deleteSpeechModelCache() {
  await interruptSpeechModelDownload('stopped');
  await fs.rm(speechModelRoot(), { recursive: true, force: true });
  speechDownloadState = 'idle';
  speechDownloadProgress = 0;
  speechDownloadRoute = '';
  const update = { state: 'idle', progress: 0, detail: '语音模型缓存已删除', route: '' };
  sendSpeechDownloadUpdate(update);
  return update;
}

async function pathExists(filePath) {
  if (!filePath) return false;
  try {
    await fs.access(filePath);
    return true;
  } catch {
    return false;
  }
}

async function loadSettings() {
  try {
    const stored = JSON.parse(await fs.readFile(settingsPath(), 'utf8'));
    if (await pathExists(stored.backgroundImagePath)) {
      stored.backgroundImageUrl = registerBackgroundResource(stored.backgroundImagePath);
    } else {
      stored.backgroundImagePath = '';
      stored.backgroundImageUrl = '';
    }
    return stored;
  } catch {
    return null;
  }
}

async function loadSensitiveVocabulary() {
  try {
    const buffer = await fs.readFile(path.join(applicationRoot, 'Sensitive-Vocabulary.txt'));
    const isUtf16Le = buffer.length >= 2 && buffer[0] === 0xff && buffer[1] === 0xfe;
    const text = buffer.toString(isUtf16Le ? 'utf16le' : 'utf8').replace(/^\uFEFF/u, '');
    const lines = text.split(/[\r\n\u2028\u2029]+/u).map((word) => word.trim()).filter(Boolean);
    const vocabulary = [];
    let replacement = '【文明用语】';
    for (const line of lines) {
      if (/^【[^】]+】$/u.test(line)) {
        replacement = line;
      } else {
        vocabulary.push({ word: line, replacement });
      }
    }
    return vocabulary;
  } catch {
    return [];
  }
}

async function saveSettings(_event, incoming) {
  const clean = JSON.parse(JSON.stringify(incoming || {}));
  const pendingPath = clean.pendingBackgroundPath;
  delete clean.pendingBackgroundPath;
  delete clean.pendingBackgroundUrl;
  delete clean.pendingBackgroundName;
  delete clean.backgroundImageUrl;

  if (pendingPath) {
    const allowed = new Set(['.png', '.jpg', '.jpeg', '.webp', '.bmp', '.gif']);
    const extension = path.extname(pendingPath).toLowerCase();
    if (!allowed.has(extension)) throw new Error('不支持的背景图片格式。');

    const destination = path.join(app.getPath('userData'), `background${extension}`);
    await fs.mkdir(path.dirname(destination), { recursive: true });
    await fs.copyFile(pendingPath, destination);
    clean.backgroundImagePath = destination;
  }

  const destination = settingsPath();
  const temporary = `${destination}.tmp`;
  await fs.mkdir(path.dirname(destination), { recursive: true });
  await fs.writeFile(temporary, JSON.stringify(clean, null, 2), 'utf8');
  await fs.rename(temporary, destination);

  if (await pathExists(clean.backgroundImagePath)) {
    clean.backgroundImageUrl = registerBackgroundResource(clean.backgroundImagePath);
  } else {
    clean.backgroundImagePath = '';
    clean.backgroundImageUrl = '';
  }
  return clean;
}

async function chooseBackground() {
  const result = await dialog.showOpenDialog(mainWindow, {
    title: '选择背景图片',
    properties: ['openFile'],
    filters: [
      { name: '图片', extensions: ['png', 'jpg', 'jpeg', 'webp', 'bmp', 'gif'] }
    ]
  });
  if (result.canceled || result.filePaths.length === 0) return null;
  const sourcePath = result.filePaths[0];
  return {
    sourcePath,
    url: registerBackgroundResource(sourcePath),
    name: path.basename(sourcePath)
  };
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 900,
    height: 780,
    minWidth: 520,
    minHeight: 540,
    title: 'Streamer Voice Animator',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    frame: false,
    transparent: true,
    hasShadow: false,
    backgroundColor: '#00000000',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });

  mainWindow.loadURL('sva://app/src/index.html');
  if (process.env.SVA_TEST_REPORT) {
    mainWindow.webContents.on('console-message', (_event, level, message, line, sourceId) => {
      console.log(`[renderer:${level}] ${message} (${sourceId}:${line})`);
    });
  }
  clearInterval(pointerTimer);
  pointerTimer = setInterval(() => {
    if (!mainWindow || mainWindow.isDestroyed() || mainWindow.webContents.isDestroyed()) return;
    if (mainWindow.webContents.isLoadingMainFrame()) return;
    const pointer = screen.getCursorScreenPoint();
    const bounds = mainWindow.getBounds();
    mainWindow.webContents.send('window:pointer-position', {
      x: pointer.x - bounds.x,
      y: pointer.y - bounds.y
    });
  }, 50);
  mainWindow.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  mainWindow.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('sva://app/')) event.preventDefault();
  });
  if (capturePath) {
    mainWindow.webContents.once('did-finish-load', async () => {
      await new Promise((resolve) => setTimeout(resolve, 500));
      if (process.env.SVA_CAPTURE_VIEW?.startsWith('controls')) {
        await mainWindow.webContents.executeJavaScript(
          "document.querySelector('input[name=backgroundType][value=transparent]').checked = true; document.querySelector('input[name=backgroundType][value=transparent]').dispatchEvent(new Event('input', { bubbles: true })); document.querySelector('#avatar').dispatchEvent(new MouseEvent('click', { bubbles: true }))"
        );
      } else if (!['home', 'drag-test', 'bubble-main', 'bubble-main-long', 'bubble-drag-test'].includes(process.env.SVA_CAPTURE_VIEW)) {
        await mainWindow.webContents.executeJavaScript(
          "document.querySelector('#avatar').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-settings') {
        await mainWindow.webContents.executeJavaScript(
          "document.querySelector('.bubble-card').scrollIntoView({ block: 'start' })"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-enabled') {
        await mainWindow.webContents.executeJavaScript(
          "const checkbox = document.querySelector('#bubbleEnabled'); checkbox.checked = true; checkbox.dispatchEvent(new Event('input', { bubbles: true })); document.querySelector('.bubble-card').scrollIntoView({ block: 'start' })"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-preview') {
        await mainWindow.webContents.executeJavaScript(
          "const microphone = document.querySelector('#microphoneEnabled'); microphone.checked = false; microphone.dispatchEvent(new Event('change', { bubbles: true })); const bubble = document.querySelector('#bubbleEnabled'); bubble.checked = true; bubble.dispatchEvent(new Event('input', { bubbles: true })); document.querySelector('.bubble-card').scrollIntoView({ block: 'start' })"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-preview-long') {
        await mainWindow.webContents.executeJavaScript(
          "const microphone = document.querySelector('#microphoneEnabled'); microphone.checked = false; microphone.dispatchEvent(new Event('change', { bubbles: true })); const bubble = document.querySelector('#bubbleEnabled'); bubble.checked = true; bubble.dispatchEvent(new Event('input', { bubbles: true })); const text = '这是一段用于检查气泡大小、尖角拼接以及描边粗细是否一致的较长字幕。'; document.querySelector('#speechBubbleText').textContent = text; document.querySelector('#previewBubbleText').textContent = text; document.querySelector('.bubble-card').scrollIntoView({ block: 'start' })"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-main') {
        await mainWindow.webContents.executeJavaScript(
          "const microphone = document.querySelector('#microphoneEnabled'); microphone.checked = false; microphone.dispatchEvent(new Event('change', { bubbles: true })); const bubbleEnabled = document.querySelector('#bubbleEnabled'); bubbleEnabled.checked = true; bubbleEnabled.dispatchEvent(new Event('input', { bubbles: true })); document.querySelector('#speechBubble').dispatchEvent(new MouseEvent('click', { bubbles: true }))"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-main-long') {
        await mainWindow.webContents.executeJavaScript(
          "const microphone = document.querySelector('#microphoneEnabled'); microphone.checked = false; microphone.dispatchEvent(new Event('change', { bubbles: true })); const bubbleEnabled = document.querySelector('#bubbleEnabled'); bubbleEnabled.checked = true; bubbleEnabled.dispatchEvent(new Event('input', { bubbles: true })); document.querySelector('#speechBubbleText').textContent = '这是一段用于检查气泡大小、尖角拼接以及描边粗细是否一致的较长字幕。'"
        );
      }
      if (process.env.SVA_CAPTURE_VIEW === 'about') {
        const aboutResult = await mainWindow.webContents.executeJavaScript(
          "document.querySelector('#aboutAuthor').click(); ({ settingsOpen: document.querySelector('#settingsDialog').open, aboutOpen: document.querySelector('#aboutDialog').open })"
        );
        console.log(`[about-test] ${JSON.stringify(aboutResult)}`);
      }
      if (process.env.SVA_CAPTURE_VIEW === 'bubble-drag-test') {
        const bubbleResult = await mainWindow.webContents.executeJavaScript(
          "const microphone = document.querySelector('#microphoneEnabled'); microphone.checked = false; microphone.dispatchEvent(new Event('change', { bubbles: true })); const enabled = document.querySelector('#bubbleEnabled'); enabled.checked = true; enabled.dispatchEvent(new Event('input', { bubbles: true })); const bubble = document.querySelector('#speechBubble'); const before = [bubble.style.getPropertyValue('--bubble-x'), bubble.style.getPropertyValue('--bubble-y')]; bubble.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0, pointerId: 72, clientX: 600, clientY: 180 })); document.dispatchEvent(new PointerEvent('pointermove', { bubbles: true, button: 0, pointerId: 72, clientX: 633, clientY: 204 })); document.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, button: 0, pointerId: 72, clientX: 633, clientY: 204 })); ({ before, after: [bubble.style.getPropertyValue('--bubble-x'), bubble.style.getPropertyValue('--bubble-y')], form: [document.querySelector('#bubblePositionX').value, document.querySelector('#bubblePositionY').value] })"
        );
        console.log(`[bubble-drag-test] ${JSON.stringify(bubbleResult)}`);
      }
      if (process.env.SVA_CAPTURE_VIEW === 'drag-test') {
        const before = mainWindow.getPosition();
        await mainWindow.webContents.executeJavaScript(
          "const avatar = document.querySelector('#avatar'); avatar.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0, pointerId: 71, screenX: 300, screenY: 300 })); document.dispatchEvent(new PointerEvent('pointermove', { bubbles: true, button: 0, pointerId: 71, screenX: 352, screenY: 327 })); document.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, button: 0, pointerId: 71, screenX: 352, screenY: 327 }))"
        );
        await new Promise((resolve) => setTimeout(resolve, 250));
        console.log(`[drag-test] ${JSON.stringify({ before, after: mainWindow.getPosition() })}`);
      }
      const settleMilliseconds = process.env.SVA_CAPTURE_VIEW === 'controls-faded'
        ? 5700
        : process.env.SVA_CAPTURE_VIEW === 'bubble-enabled'
          ? (Number(process.env.SVA_TEST_DURATION) || (process.env.SVA_TEST_REPORT ? 12000 : 25000))
          : 700;
      await new Promise((resolve) => setTimeout(resolve, settleMilliseconds));
      if (process.env.SVA_TEST_REPORT) {
        const report = await mainWindow.webContents.executeJavaScript(
          "({ crossOriginIsolated, status: document.querySelector('#speechStatus')?.textContent, progress: document.querySelector('#speechProgressOutput')?.textContent, caption: document.querySelector('#speechBubbleText')?.textContent, diagnostics: globalThis.__svaCaptionDiagnostics })"
        );
        console.log(`[stream-test] ${JSON.stringify(report)}`);
      }
      const image = await mainWindow.capturePage();
      await fs.writeFile(capturePath, image.toPNG());
      app.quit();
    });
  }
  mainWindow.on('closed', () => {
    clearInterval(pointerTimer);
    pointerTimer = null;
    mainWindow = null;
  });
}

app.whenReady().then(() => {
  Menu.setApplicationMenu(null);
  protocol.handle('sva', async (request) => {
    try {
      if (process.env.SVA_LOG_REQUESTS) console.log(`[sva] ${request.url}`);
      const url = new URL(request.url);
      const relativePath = decodeURIComponent(url.pathname).replace(/^\/+/, '');
      const appSpeechAsset = url.host === 'app' && relativePath.startsWith('_speech/');
      const appBackgroundAsset = url.host === 'app' && relativePath.startsWith('_background/');
      if (appBackgroundAsset) {
        const token = relativePath.split('/')[1] || '';
        const backgroundPath = backgroundResourcePaths.get(token);
        if (!backgroundPath || !await pathExists(backgroundPath)) return new Response('Not found', { status: 404 });
        const imageBytes = await fs.readFile(backgroundPath);
        const headers = new Headers({
          'Content-Type': backgroundMimeType(backgroundPath),
          'Cache-Control': 'no-store'
        });
        headers.set('Cross-Origin-Resource-Policy', 'same-origin');
        return new Response(imageBytes, { status: 200, headers });
      }
      const basePath = appSpeechAsset || url.host === 'model'
        ? path.join(app.getPath('userData'), 'speech-models')
        : url.host === 'app' ? applicationRoot : null;
      if (!basePath) return new Response('Not found', { status: 404 });
      const modelRelativePath = appSpeechAsset
        ? relativePath.slice('_speech/'.length)
        : url.host === 'model' ? relativePath.replace('/resolve/main/', '/') : relativePath;
      const resolvedPath = path.resolve(basePath, modelRelativePath);
      if (resolvedPath !== basePath && !resolvedPath.startsWith(`${basePath}${path.sep}`)) {
        return new Response('Forbidden', { status: 403 });
      }
      const response = await net.fetch(pathToFileURL(resolvedPath).href);
      const headers = new Headers(response.headers);
      headers.set('Cross-Origin-Opener-Policy', 'same-origin');
      headers.set('Cross-Origin-Embedder-Policy', 'require-corp');
      headers.set('Cross-Origin-Resource-Policy', 'cross-origin');
      return new Response(response.body, {
        status: response.status,
        statusText: response.statusText,
        headers
      });
    } catch {
      return new Response('Bad request', { status: 400 });
    }
  });
  session.defaultSession.setPermissionCheckHandler((_webContents, permission) => {
    return ['media', 'display-capture', 'speaker-selection', 'local-fonts'].includes(permission);
  });
  session.defaultSession.setPermissionRequestHandler((_webContents, permission, callback) => {
    callback(['media', 'display-capture', 'speaker-selection', 'local-fonts'].includes(permission));
  });
  session.defaultSession.setDisplayMediaRequestHandler(async (_request, callback) => {
    try {
      const sources = await desktopCapturer.getSources({ types: ['screen'] });
      if (!sources[0]) return callback({});
      callback({ video: sources[0], audio: 'loopback' });
    } catch {
      callback({});
    }
  });

  ipcMain.handle('settings:load', loadSettings);
  ipcMain.handle('settings:save', saveSettings);
  ipcMain.handle('sensitive-vocabulary:load', loadSensitiveVocabulary);
  ipcMain.handle('background:choose', chooseBackground);
  ipcMain.handle('speech-model:status', async () => {
    const installed = await speechModelInstalled();
    return {
      state: installed ? 'ready' : speechDownloadState,
      progress: installed ? 100 : speechDownloadProgress,
      detail: installed ? '中英流式字幕与整句校正器已安装' : '字幕模型尚未准备',
      route: installed ? '本机缓存' : speechDownloadRoute
    };
  });
  ipcMain.handle('speech-model:start', startSpeechModelDownload);
  ipcMain.handle('speech-model:pause', () => interruptSpeechModelDownload('paused'));
  ipcMain.handle('speech-model:stop', () => interruptSpeechModelDownload('stopped'));
  ipcMain.handle('speech-model:delete', deleteSpeechModelCache);
  ipcMain.on('window:quit', () => app.quit());
  ipcMain.on('window:minimize', (event) => {
    BrowserWindow.fromWebContents(event.sender)?.minimize();
  });
  ipcMain.on('window:maximize-toggle', (event) => {
    const window = BrowserWindow.fromWebContents(event.sender);
    if (!window) return;
    if (window.isMaximized()) window.unmaximize();
    else window.maximize();
  });
  ipcMain.on('window:set-always-on-top', (event, enabled) => {
    BrowserWindow.fromWebContents(event.sender)?.setAlwaysOnTop(Boolean(enabled));
  });
  ipcMain.on('window:set-ignore-mouse', (event, ignored) => {
    const window = BrowserWindow.fromWebContents(event.sender);
    if (!window) return;
    window.setIgnoreMouseEvents(Boolean(ignored), ignored ? { forward: true } : undefined);
  });
  ipcMain.on('window:drag-start', (event, point) => {
    const window = BrowserWindow.fromWebContents(event.sender);
    if (!window || !Number.isFinite(point?.x) || !Number.isFinite(point?.y)) return;
    const [windowX, windowY] = window.getPosition();
    dragState = { webContentsId: event.sender.id, pointerX: point.x, pointerY: point.y, windowX, windowY };
  });
  ipcMain.on('window:drag-move', (event, point) => {
    if (!dragState || dragState.webContentsId !== event.sender.id) return;
    if (!Number.isFinite(point?.x) || !Number.isFinite(point?.y)) return;
    const window = BrowserWindow.fromWebContents(event.sender);
    if (!window || window.isMaximized()) return;
    window.setPosition(
      Math.round(dragState.windowX + point.x - dragState.pointerX),
      Math.round(dragState.windowY + point.y - dragState.pointerY)
    );
  });
  ipcMain.on('window:drag-end', () => {
    dragState = null;
  });
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
