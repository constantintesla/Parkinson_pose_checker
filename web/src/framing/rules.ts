import type { NormalizedLandmark } from "@mediapipe/tasks-vision";

import {
  clamp01,
  faceCenter,
  faceCenteredEnough,
  faceRelativeArea,
  inFrameWithMargin,
  marginScore,
  singleDominantWrist,
  wristProminenceScore,
} from "./geometry";
import type { FramingTestSpec, NormPoint, PlacementResult } from "./types";

/** Индексы BlazePose (33 точки). */
export const PoseIdx = {
  nose: 0,
  lShoulder: 11,
  rShoulder: 12,
  lWrist: 15,
  rWrist: 16,
  lHip: 23,
  rHip: 24,
  lKnee: 25,
  rKnee: 26,
  lAnkle: 27,
  rAnkle: 28,
} as const;

function vis(lm: NormalizedLandmark | undefined): number {
  if (!lm) return 0;
  return lm.visibility ?? 1;
}

function norm(lm: NormalizedLandmark | undefined): NormPoint | null {
  if (!lm) return null;
  return { x: lm.x, y: lm.y };
}

function scoreSet(
  lms: NormalizedLandmark[],
  indices: readonly number[],
  minL: number,
  margin: number,
): { ok: boolean; conf: number; msgOk: string; msgBad: string } {
  let sum = 0;
  let count = 0;
  let hardFail = 0;
  for (const i of indices) {
    const lm = lms[i];
    const v = vis(lm);
    if (!lm || v < minL) {
      hardFail++;
      continue;
    }
    if (!inFrameWithMargin(lm.x, lm.y, margin)) hardFail++;
    sum += marginScore(lm.x, lm.y, margin) * v;
    count++;
  }
  if (count === 0) {
    return {
      ok: false,
      conf: 0,
      msgOk: "",
      msgBad: "Недостаточно видимых точек тела — отойдите или улучшите свет.",
    };
  }
  const conf = clamp01(sum / count);
  const ok = hardFail === 0 && conf >= 0.5;
  return {
    ok,
    conf,
    msgOk: "Кадр подходит.",
    msgBad: "Целиком поместите тело в рамку с небольшими полями.",
  };
}

function scoreFeetLower(
  lms: NormalizedLandmark[],
  minL: number,
  margin: number,
): { ok: boolean; conf: number; msgOk: string; msgBad: string } {
  const ankles = [PoseIdx.lAnkle, PoseIdx.rAnkle];
  const knees = [PoseIdx.lKnee, PoseIdx.rKnee];
  let sum = 0;
  let n = 0;
  let lowerOk = 0;
  for (const i of [...ankles, ...knees]) {
    const lm = lms[i];
    if (!lm || vis(lm) < minL) continue;
    sum += marginScore(lm.x, lm.y, margin) * vis(lm);
    n++;
    if (ankles.includes(i) && lm.y >= 0.45 && inFrameWithMargin(lm.x, lm.y, margin))
      lowerOk++;
  }
  const conf = n === 0 ? 0 : clamp01(sum / n);
  const ok = lowerOk >= 1 && conf >= 0.45;
  return {
    ok,
    conf,
    msgOk: "Стопы в нижней части кадра — хорошо.",
    msgBad: "Покажите стопы и голени ниже, ближе к нижнему краю кадра.",
  };
}

function eitherWrist(
  lms: NormalizedLandmark[],
  spec: FramingTestSpec,
): PlacementResult {
  const minL = spec.minPoseLikelihood ?? 0.4;
  const margin = spec.margin ?? 0.1;
  const lw = lms[PoseIdx.lWrist];
  const rw = lms[PoseIdx.rWrist];
  let ln: NormPoint | null = null;
  let rn: NormPoint | null = null;
  let ll = 0;
  let rl = 0;
  if (lw && vis(lw) >= minL * 0.8) {
    ln = norm(lw);
    ll = vis(lw);
  }
  if (rw && vis(rw) >= minL * 0.8) {
    rn = norm(rw);
    rl = vis(rw);
  }
  let best = 0;
  if (ln) best = Math.max(best, wristProminenceScore(ln, ll, margin));
  if (rn) best = Math.max(best, wristProminenceScore(rn, rl, margin));
  const ok = best >= 0.42;
  return {
    signal: ok ? "ok" : best > 0.2 ? "adjusting" : "bad",
    confidence01: best,
    detailMessage: ok ? "Кисть в кадре — можно начинать." : spec.hint,
  };
}

function closeWrist(
  lms: NormalizedLandmark[],
  spec: FramingTestSpec,
): PlacementResult {
  const minL = spec.minPoseLikelihood ?? 0.45;
  const margin = spec.margin ?? 0.12;
  const score = (p: NormPoint, l: number) => {
    const d = Math.hypot(p.x - 0.5, p.y - 0.5);
    const center = clamp01(1 - d / 0.45);
    return wristProminenceScore(p, l, margin) * 0.65 + center * 0.35;
  };
  let best = 0;
  const lw = lms[PoseIdx.lWrist];
  const rw = lms[PoseIdx.rWrist];
  if (lw && vis(lw) >= minL * 0.8) best = Math.max(best, score(norm(lw)!, vis(lw)));
  if (rw && vis(rw) >= minL * 0.8) best = Math.max(best, score(norm(rw)!, vis(rw)));
  const ok = best >= 0.48;
  return {
    signal: ok ? "ok" : best > 0.22 ? "adjusting" : "bad",
    confidence01: best,
    detailMessage: ok ? "Рука у центра — подходит для постукивания пальцами." : spec.hint,
  };
}

function singleDominant(
  lms: NormalizedLandmark[],
  spec: FramingTestSpec,
): PlacementResult {
  const minL = spec.minPoseLikelihood ?? 0.45;
  const margin = spec.margin ?? 0.12;
  const lw = lms[PoseIdx.lWrist];
  const rw = lms[PoseIdx.rWrist];
  const ln = lw && vis(lw) >= minL * 0.8 ? norm(lw) : null;
  const rn = rw && vis(rw) >= minL * 0.8 ? norm(rw) : null;
  const ll = lw ? vis(lw) : 0;
  const rl = rw ? vis(rw) : 0;
  const dom = singleDominantWrist(ln, ll, rn, rl, 0.12);
  let best = 0;
  if (ln) best = Math.max(best, wristProminenceScore(ln, ll, margin));
  if (rn) best = Math.max(best, wristProminenceScore(rn, rl, margin));
  const centerOk =
    (ln != null &&
      Math.abs(ln.x - 0.5) < 0.28 &&
      Math.abs(ln.y - 0.5) < 0.32) ||
    (rn != null &&
      Math.abs(rn.x - 0.5) < 0.28 &&
      Math.abs(rn.y - 0.5) < 0.32);
  const ok = dom && best >= 0.45 && centerOk;
  return {
    signal: ok ? "ok" : best > 0.25 ? "adjusting" : "bad",
    confidence01: best * (dom ? 1 : 0.6),
    detailMessage: ok
      ? "Одна рука доминирует в кадре — можно снимать пронацию/супинацию."
      : spec.hint,
  };
}

export function evaluatePose(
  spec: FramingTestSpec,
  lms: NormalizedLandmark[] | null,
): PlacementResult {
  if (!lms || lms.length < 29) {
    return {
      signal: "bad",
      confidence01: 0,
      detailMessage: "Поза не обнаружена — встаньте полностью в кадр.",
    };
  }
  const minL = spec.minPoseLikelihood ?? 0.35;
  const margin = spec.margin ?? 0.08;
  const profile = spec.poseProfile ?? "full_body";

  let r: { ok: boolean; conf: number; msgOk: string; msgBad: string };
  if (profile === "full_body") {
    r = scoreSet(
      lms,
      [
        PoseIdx.nose,
        PoseIdx.lShoulder,
        PoseIdx.rShoulder,
        PoseIdx.lHip,
        PoseIdx.rHip,
        PoseIdx.lKnee,
        PoseIdx.rKnee,
        PoseIdx.lAnkle,
        PoseIdx.rAnkle,
      ],
      minL,
      margin,
    );
    return {
      signal: r.ok ? "ok" : r.conf > 0.35 ? "adjusting" : "bad",
      confidence01: r.conf,
      detailMessage: r.ok ? "Фигура в кадре — можно снимать походку." : r.msgBad,
    };
  }
  if (profile === "torso_sit") {
    r = scoreSet(
      lms,
      [
        PoseIdx.lShoulder,
        PoseIdx.rShoulder,
        PoseIdx.lHip,
        PoseIdx.rHip,
        PoseIdx.lKnee,
        PoseIdx.rKnee,
      ],
      minL,
      margin,
    );
    return {
      signal: r.ok ? "ok" : r.conf > 0.35 ? "adjusting" : "bad",
      confidence01: r.conf,
      detailMessage: r.ok ? "Туловище и колени в кадре — подходит для вставания." : r.msgBad,
    };
  }
  r = scoreFeetLower(lms, minL, margin);
  return {
    signal: r.ok ? "ok" : r.conf > 0.35 ? "adjusting" : "bad",
    confidence01: r.conf,
    detailMessage: r.ok ? r.msgOk : r.msgBad,
  };
}

export function evaluatePoseHands(
  spec: FramingTestSpec,
  lms: NormalizedLandmark[] | null,
): PlacementResult {
  if (!lms || lms.length < 17) {
    return {
      signal: "bad",
      confidence01: 0,
      detailMessage: "Руки не видны — попробуйте другой ракурс или свет.",
    };
  }
  const mode = spec.handMode ?? "either_wrist";
  if (mode === "either_wrist") return eitherWrist(lms, spec);
  if (mode === "close_wrist") return closeWrist(lms, spec);
  return singleDominant(lms, spec);
}

export function evaluateFace(
  spec: FramingTestSpec,
  box: { left: number; top: number; right: number; bottom: number } | null,
): PlacementResult {
  if (!box) {
    return {
      signal: "bad",
      confidence01: 0,
      detailMessage: "Лицо не найдено — повернитесь к камере.",
    };
  }
  const minS = spec.minFaceRelativeSize ?? 0.08;
  const maxS = spec.maxFaceRelativeSize ?? 0.55;
  const margin = spec.margin ?? 0.12;
  const { left, top, right, bottom } = box;
  const area = faceRelativeArea(left, top, right, bottom);
  const c = faceCenter(left, top, right, bottom);
  const sizeOk = area >= minS && area <= maxS;
  const marginOk =
    inFrameWithMargin(left, top, margin) &&
    inFrameWithMargin(right, top, margin) &&
    inFrameWithMargin(left, bottom, margin) &&
    inFrameWithMargin(right, bottom, margin);
  const centered = faceCenteredEnough(c);
  let conf =
    0.4 * clamp01(area / maxS) + (centered ? 0.35 : 0.1) + (marginOk ? 0.25 : 0);
  conf = clamp01(conf);
  const ok = sizeOk && marginOk && centered;
  return {
    signal: ok ? "ok" : conf > 0.4 ? "adjusting" : "bad",
    confidence01: conf,
    detailMessage: ok
      ? "Лицо в кадре — можно записывать мимику."
      : "Центрируйте лицо; избегайте слишком далёкого или крупного плана.",
  };
}

export function evaluatePlacement(
  spec: FramingTestSpec,
  poseLms: NormalizedLandmark[] | null,
  faceBox: { left: number; top: number; right: number; bottom: number } | null,
): PlacementResult {
  if (spec.detector === "face") return evaluateFace(spec, faceBox);
  if (spec.detector === "pose_hands") return evaluatePoseHands(spec, poseLms);
  return evaluatePose(spec, poseLms);
}
