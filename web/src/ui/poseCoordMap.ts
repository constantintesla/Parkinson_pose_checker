import type { NormalizedLandmark } from "@mediapipe/tasks-vision";

/** Нормализованный прямоугольник центрального квадратного кропа на полном кадре (0..1). */
export function centerSquareNorm(vw: number, vh: number): { x: number; y: number; w: number; h: number } {
  if (vw >= vh) {
    const w = vh / vw;
    return { x: (1 - w) / 2, y: 0, w, h: 1 };
  }
  const h = vw / vh;
  return { x: 0, y: (1 - h) / 2, w: 1, h };
}

/** Точки Pose в координатах квадратного кропа → нормализованные координаты полного кадра. */
export function mapLandmarksSquareToFull(
  lms: NormalizedLandmark[],
  vw: number,
  vh: number,
): { x: number; y: number; visibility: number }[] {
  const sq = centerSquareNorm(vw, vh);
  return lms.map((lm) => ({
    x: sq.x + lm.x * sq.w,
    y: sq.y + lm.y * sq.h,
    visibility: lm.visibility ?? 1,
  }));
}
