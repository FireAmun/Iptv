// Remote-control keys. LG webOS sends key codes; the Back key is 461 when appinfo.json sets
// disableBackHistoryAPI. Escape stands in for Back when the app is tried in a desktop browser.

export type Action = 'up' | 'down' | 'left' | 'right' | 'ok' | 'back' | 'playPause' | 'play' | 'pause' | 'stop';

const KEY_CODES: { [code: number]: Action } = {
  37: 'left',
  38: 'up',
  39: 'right',
  40: 'down',
  13: 'ok',
  461: 'back', // LG webOS Back
  27: 'back', // Escape in a desktop browser
  415: 'play',
  19: 'pause',
  413: 'stop',
  179: 'playPause', // MediaPlayPause on keyboards
};

export function actionForKey(keyCode: number): Action | null {
  return KEY_CODES[keyCode] || null;
}

/** Moves focus through a vertical list without wrapping, so a held key stops at either end. */
export function nextIndex(current: number, count: number, action: Action): number {
  if (count <= 0) return -1;
  if (action === 'up') return Math.max(0, current - 1);
  if (action === 'down') return Math.min(count - 1, current + 1);
  return Math.min(Math.max(current, 0), count - 1);
}
