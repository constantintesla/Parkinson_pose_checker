/**
 * Центральный квадратный кроп кадра — убирает предупреждение
 * NORM_RECT без IMAGE_DIMENSIONS для неквадратного видео.
 */
export function drawVideoCenterSquare(
  video: HTMLVideoElement,
  canvas: HTMLCanvasElement,
): number {
  const vw = video.videoWidth;
  const vh = video.videoHeight;
  if (!vw || !vh) return 0;
  const side = Math.min(vw, vh);
  const sx = (vw - side) / 2;
  const sy = (vh - side) / 2;
  canvas.width = side;
  canvas.height = side;
  const ctx = canvas.getContext("2d");
  if (!ctx) return 0;
  ctx.drawImage(video, sx, sy, side, side, 0, 0, side, side);
  return side;
}
