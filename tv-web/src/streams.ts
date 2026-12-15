// Public test streams for checking playback on LG TVs. None needs a login. Big Buck Bunny and
// Tears of Steel are (c) Blender Foundation, CC BY 3.0; the rest are public test streams from
// Mux, Unified Streaming and Apple, which may change or stop.

export interface TestStream {
  title: string;
  /** What this case proves on the TV. */
  checks: string;
  url: string;
}

export const TEST_STREAMS: TestStream[] = [
  {
    title: 'Big Buck Bunny (HLS, https)',
    checks: 'HLS over https',
    url: 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8',
  },
  {
    title: 'Big Buck Bunny (HLS, http)',
    checks: 'HLS over plain http',
    url: 'http://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8',
  },
  {
    title: 'Apple sample (HLS, http, no CORS)',
    checks: 'http server that sends no CORS headers',
    url: 'http://devimages.apple.com/iphone/samples/bipbop/bipbopall.m3u8',
  },
  {
    title: 'Big Buck Bunny (MPEG-TS file, http)',
    checks: 'a raw .ts stream, as many providers send live channels',
    url: 'http://test-streams.mux.dev/x36xhzz/url_0/url_462/193039199_mp4_h264_aac_hd_7.ts',
  },
  {
    title: 'Live test stream (HLS live)',
    checks: 'a live HLS stream',
    url: 'https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8',
  },
];

/** The playlist fetched as text to check that a typed server address can be read without CORS. */
export const NO_CORS_PLAYLIST = 'http://devimages.apple.com/iphone/samples/bipbop/bipbopall.m3u8';

/** Accepts only http and https links, so a typed address cannot open local files. */
export function playableUrl(text: string): string | null {
  const trimmed = text.trim();
  return /^https?:\/\/[^\s/]+/i.test(trimmed) ? trimmed : null;
}
