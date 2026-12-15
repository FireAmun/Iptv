// Amar Iptv test app for LG webOS TVs. It proves three things before real screens are built:
// the TV plays the stream types people's providers use, a typed server can be read without CORS,
// and every step works with the remote. Results stay on screen so a remote test session can
// read them from a screenshot.

import { Action, actionForKey, nextIndex } from './keys.ts';
import { NO_CORS_PLAYLIST, TEST_STREAMS, playableUrl } from './streams.ts';

interface WebOSWindow extends Window {
  webOS?: { platformBack?: () => void };
}

const list = document.getElementById('list') as HTMLElement;
const player = document.getElementById('player') as HTMLElement;
const video = document.getElementById('video') as HTMLVideoElement;
const status = document.getElementById('status') as HTMLElement;
const log = document.getElementById('log') as HTMLElement;
const info = document.getElementById('info') as HTMLElement;

const MAX_LOG_LINES = 16;
let items: HTMLElement[] = [];
let focused = 0;
let playing = false;
let statusTimer = 0;

function write(line: string): void {
  const now = new Date();
  const time = [now.getHours(), now.getMinutes(), now.getSeconds()]
    .map((part) => (part < 10 ? '0' : '') + part)
    .join(':');
  const row = document.createElement('div');
  row.textContent = time + '  ' + line;
  log.appendChild(row);
  while (log.childNodes.length > MAX_LOG_LINES) log.removeChild(log.firstChild as Node);
}

function focus(index: number): void {
  if (items[focused]) items[focused].classList.remove('focused');
  focused = index;
  const item = items[focused];
  if (!item) return;
  item.classList.add('focused');
  if (item instanceof HTMLInputElement) item.focus();
  else if (document.activeElement instanceof HTMLInputElement) document.activeElement.blur();
  item.scrollIntoView(false);
}

function addItem(label: string, detail: string, run: () => void): void {
  const item = document.createElement('div');
  item.className = 'item';
  const title = document.createElement('div');
  title.className = 'title';
  title.textContent = label;
  const sub = document.createElement('div');
  sub.className = 'detail';
  sub.textContent = detail;
  item.appendChild(title);
  item.appendChild(sub);
  item.addEventListener('click', run);
  list.appendChild(item);
  items.push(item);
}

function play(title: string, url: string): void {
  write('Play ' + title);
  playing = true;
  list.classList.add('hidden');
  player.classList.remove('hidden');
  status.textContent = 'Loading ' + url;
  video.src = url;
  resume();
  window.clearInterval(statusTimer);
  statusTimer = window.setInterval(showTime, 1000);
}

/** Starts playback and logs a refusal, since older engines return no promise and newer ones may reject. */
function resume(): void {
  const started = video.play() as Promise<void> | undefined;
  if (started && started.catch) started.catch((error: Error) => write('play() refused: ' + error.message));
}

function showTime(): void {
  if (!playing) return;
  const size = video.videoWidth ? video.videoWidth + 'x' + video.videoHeight : 'no picture yet';
  status.textContent = (video.paused ? 'Paused' : 'Playing') + '  ' + video.currentTime.toFixed(1) + ' s  ' + size;
}

function stop(): void {
  playing = false;
  window.clearInterval(statusTimer);
  video.pause();
  video.removeAttribute('src');
  video.load();
  player.classList.add('hidden');
  list.classList.remove('hidden');
  write('Stopped');
  focus(focused);
}

function fetchWithoutCors(): void {
  write('Fetch ' + NO_CORS_PLAYLIST);
  const request = new XMLHttpRequest();
  request.open('GET', NO_CORS_PLAYLIST);
  request.timeout = 10000;
  request.onload = () => {
    const firstLine = (request.responseText || '').split('\n')[0];
    write('Fetch answered ' + request.status + ', first line: ' + firstLine.slice(0, 40));
  };
  request.onerror = () => write('Fetch blocked or failed (CORS or network)');
  request.ontimeout = () => write('Fetch timed out');
  request.send();
}

function buildList(): void {
  TEST_STREAMS.forEach((stream) => addItem(stream.title, 'Checks ' + stream.checks, () => play(stream.title, stream.url)));
  addItem('Read a playlist without CORS', 'Checks that a typed server can be read', fetchWithoutCors);

  const input = document.createElement('input');
  input.className = 'item input';
  input.type = 'url';
  input.placeholder = 'Type a stream link and press OK';
  input.addEventListener('keydown', (event) => {
    if (event.keyCode !== 13) return;
    // Handled here only: otherwise the document handler sees the player open and pauses it.
    event.preventDefault();
    event.stopPropagation();
    const url = playableUrl(input.value);
    if (url) {
      input.blur();
      play('your link', url);
    }
    else write('Not an http or https link');
  });
  list.appendChild(input);
  items.push(input);
}

function exitApp(): void {
  const webOS = (window as WebOSWindow).webOS;
  if (webOS && webOS.platformBack) webOS.platformBack();
  else window.close();
}

function onKey(event: KeyboardEvent): void {
  const action: Action | null = actionForKey(event.keyCode);
  if (!action) return;
  const inInput = document.activeElement instanceof HTMLInputElement;

  if (playing) {
    event.preventDefault();
    if (action === 'back' || action === 'stop') stop();
    else if (action === 'ok' || action === 'playPause') {
      if (video.paused) resume();
      else video.pause();
    } else if (action === 'play') resume();
    else if (action === 'pause') video.pause();
    return;
  }

  if (action === 'back') {
    event.preventDefault();
    exitApp();
  } else if (action === 'up' || action === 'down') {
    event.preventDefault();
    focus(nextIndex(focused, items.length, action));
  } else if (action === 'ok' && !inInput) {
    event.preventDefault();
    items[focused].click();
  }
}

['loadstart', 'loadedmetadata', 'canplay', 'playing', 'waiting', 'stalled', 'ended'].forEach((name) =>
  video.addEventListener(name, () => {
    const extra = name === 'loadedmetadata' ? ' ' + video.videoWidth + 'x' + video.videoHeight : '';
    write('video ' + name + extra);
  }),
);
video.addEventListener('error', () => {
  const error = video.error;
  write('video error ' + (error ? error.code + ' ' + (error.message || '') : 'unknown'));
});

info.textContent = window.innerWidth + 'x' + window.innerHeight + '  ' + navigator.userAgent;
buildList();
document.addEventListener('keydown', onKey);
focus(0);
write('Ready. Use the arrows and OK; Back stops a video or leaves the app.');
