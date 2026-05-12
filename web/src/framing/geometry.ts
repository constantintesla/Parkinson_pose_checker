import type { NormPoint } from "./types";

export function inFrameWithMargin(nx: number, ny: number, margin: number): boolean {
  return nx >= margin && nx <= 1 - margin && ny >= margin && ny <= 1 - margin;
}

export function marginScore(nx: number, ny: number, margin: number): number {
  const dx =
    nx < margin ? nx / margin : nx > 1 - margin ? (1 - nx) / margin : 1;
  const dy =
    ny < margin ? ny / margin : ny > 1 - margin ? (1 - ny) / margin : 1;
  return Math.max(0, Math.min(1, Math.min(dx, dy)));
}

export function clamp01(v: number): number {
  return Math.max(0, Math.min(1, v));
}

export function faceRelativeArea(
  left: number,
  top: number,
  right: number,
  bottom: number,
): number {
  const w = Math.abs(right - left);
  const h = Math.abs(bottom - top);
  return w * h;
}

export function faceCenter(
  left: number,
  top: number,
  right: number,
  bottom: number,
): NormPoint {
  return { x: (left + right) / 2, y: (top + bottom) / 2 };
}

export function faceCenteredEnough(c: NormPoint, maxOffset = 0.22): boolean {
  return Math.abs(c.x - 0.5) <= maxOffset && Math.abs(c.y - 0.5) <= maxOffset;
}

export function singleDominantWrist(
  left: NormPoint | null,
  leftL: number,
  right: NormPoint | null,
  rightL: number,
  minDelta: number,
): boolean {
  if (!left && !right) return false;
  if (!left) return rightL >= 0.35;
  if (!right) return leftL >= 0.35;
  return Math.abs(leftL - rightL) >= minDelta;
}

export function wristProminenceScore(
  w: NormPoint,
  likelihood: number,
  margin: number,
): number {
  return clamp01(marginScore(w.x, w.y, margin) * likelihood);
}
