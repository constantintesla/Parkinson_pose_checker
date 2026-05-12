import { PoseLandmarker, type NormalizedLandmark } from "@mediapipe/tasks-vision";

import type { FramingTestSpec, PlacementSignal } from "../framing/types";
import { centerSquareNorm, mapLandmarksSquareToFull } from "./poseCoordMap";
import { LandmarkSmoother } from "./poseSmoothing";

export { centerSquareNorm } from "./poseCoordMap";

const NS = "http://www.w3.org/2000/svg";

const stroke = {
  ok: { main: "#2dd4bf", glow: "rgba(45, 212, 191, 0.45)", fill: "rgba(45, 212, 191, 0.08)" },
  adjusting: { main: "#fbbf24", glow: "rgba(251, 191, 36, 0.4)", fill: "rgba(251, 191, 36, 0.08)" },
  bad: { main: "#fb7185", glow: "rgba(251, 113, 133, 0.4)", fill: "rgba(251, 113, 133, 0.07)" },
} as const;

type StrokePalette = (typeof stroke)[PlacementSignal];

const skeletonTint: Record<PlacementSignal, { line: string; joint: string }> = {
  ok: { line: "rgba(45, 212, 191, 0.55)", joint: "rgba(45, 212, 191, 0.85)" },
  adjusting: { line: "rgba(251, 191, 36, 0.5)", joint: "rgba(251, 191, 36, 0.82)" },
  bad: { line: "rgba(251, 113, 133, 0.5)", joint: "rgba(251, 113, 133, 0.8)" },
};

export class FrameGuideOverlay {
  private readonly svg: SVGSVGElement;
  private readonly gZone: SVGGElement;
  private readonly gSkel: SVGGElement;
  private readonly gRest: SVGGElement;
  private spec: FramingTestSpec;
  private signal: PlacementSignal = "bad";
  private vw = 1;
  private vh = 1;
  private readonly smoother = new LandmarkSmoother();
  private poseDisplay: { x: number; y: number; visibility: number }[] | null = null;
  private lastRawSquare: NormalizedLandmark[] | null = null;

  constructor(spec: FramingTestSpec) {
    this.spec = spec;
    this.svg = document.createElementNS(NS, "svg");
    this.svg.setAttribute("class", "frame-guide-svg");
    this.svg.setAttribute("viewBox", "0 0 1 1");
    this.svg.setAttribute("preserveAspectRatio", "xMidYMid meet");
    this.svg.setAttribute("aria-hidden", "true");

    const defs = document.createElementNS(NS, "defs");
    defs.innerHTML = `
      <filter id="fg-soft-glow" x="-40%" y="-40%" width="180%" height="180%">
        <feGaussianBlur in="SourceGraphic" stdDeviation="0.012" result="blur"/>
        <feMerge>
          <feMergeNode in="blur"/>
          <feMergeNode in="SourceGraphic"/>
        </feMerge>
      </filter>
      <linearGradient id="fg-stroke-grad" x1="0%" y1="0%" x2="100%" y2="100%">
        <stop offset="0%" style="stop-color:white;stop-opacity:0.95"/>
        <stop offset="100%" style="stop-color:white;stop-opacity:0.35"/>
      </linearGradient>
    `;
    this.svg.appendChild(defs);

    this.gZone = document.createElementNS(NS, "g");
    this.gSkel = document.createElementNS(NS, "g");
    this.gSkel.setAttribute("class", "pose-skeleton-layer");
    this.gRest = document.createElementNS(NS, "g");
    this.gRest.setAttribute("filter", "url(#fg-soft-glow)");

    this.svg.appendChild(this.gZone);
    this.svg.appendChild(this.gSkel);
    this.svg.appendChild(this.gRest);
  }

  element(): SVGSVGElement {
    return this.svg;
  }

  setSpec(spec: FramingTestSpec): void {
    this.spec = spec;
    if (spec.detector === "face") {
      this.smoother.reset();
      this.poseDisplay = null;
      this.lastRawSquare = null;
      this.clearSkeleton();
    }
    this.redrawGuides();
    if (this.poseDisplay) this.drawSkeleton();
  }

  setSignal(s: PlacementSignal): void {
    this.signal = s;
    this.redrawGuides();
    if (this.poseDisplay) this.drawSkeleton();
  }

  setVideoSize(vw: number, vh: number): void {
    if (vw <= 0 || vh <= 0) return;
    this.vw = vw;
    this.vh = vh;
    this.redrawGuides();
    if (this.lastRawSquare?.length) {
      this.smoother.reset();
      this.rebuildPoseDisplayFromRaw();
    } else if (this.poseDisplay) {
      this.drawSkeleton();
    }
  }

  /** Обновить скелет (pose / pose_hands); null — скрыть. */
  setPoseLandmarks(lms: NormalizedLandmark[] | null): void {
    if (!lms || lms.length < 2 || this.spec.detector === "face") {
      this.smoother.reset();
      this.poseDisplay = null;
      this.lastRawSquare = null;
      this.clearSkeleton();
      return;
    }
    this.lastRawSquare = lms;
    const raw = mapLandmarksSquareToFull(lms, this.vw, this.vh);
    const xy = raw.map((p) => ({ x: p.x, y: p.y }));
    const sm = this.smoother.smooth(xy);
    this.poseDisplay = sm.map((p, i) => ({
      x: p.x,
      y: p.y,
      visibility: raw[i]?.visibility ?? 1,
    }));
    this.drawSkeleton();
  }

  private rebuildPoseDisplayFromRaw(): void {
    const lms = this.lastRawSquare;
    if (!lms?.length) return;
    const raw = mapLandmarksSquareToFull(lms, this.vw, this.vh);
    const xy = raw.map((p) => ({ x: p.x, y: p.y }));
    const sm = this.smoother.smooth(xy);
    this.poseDisplay = sm.map((p, i) => ({
      x: p.x,
      y: p.y,
      visibility: raw[i]?.visibility ?? 1,
    }));
    this.drawSkeleton();
  }

  private palette() {
    return stroke[this.signal];
  }

  private clearSkeleton(): void {
    while (this.gSkel.firstChild) this.gSkel.removeChild(this.gSkel.firstChild);
  }

  private drawSkeleton(): void {
    this.clearSkeleton();
    const pts = this.poseDisplay;
    if (!pts?.length) return;

    const tint = skeletonTint[this.signal];
    const minVis = 0.28;

    for (const conn of PoseLandmarker.POSE_CONNECTIONS) {
      const a = pts[conn.start];
      const b = pts[conn.end];
      if (!a || !b) continue;
      const v = Math.min(a.visibility, b.visibility);
      if (v < minVis) continue;
      const line = document.createElementNS(NS, "line");
      line.setAttribute("x1", String(a.x));
      line.setAttribute("y1", String(a.y));
      line.setAttribute("x2", String(b.x));
      line.setAttribute("y2", String(b.y));
      line.setAttribute("stroke", tint.line);
      line.setAttribute("stroke-width", String(0.0035 + 0.002 * v));
      line.setAttribute("stroke-linecap", "round");
      line.setAttribute("stroke-linejoin", "round");
      line.setAttribute("opacity", String(0.45 + 0.28 * v));
      this.gSkel.appendChild(line);
    }

    const rBase = 0.007;
    pts.forEach((p, i) => {
      if (p.visibility < minVis) return;
      const c = document.createElementNS(NS, "circle");
      c.setAttribute("cx", String(p.x));
      c.setAttribute("cy", String(p.y));
      c.setAttribute("r", String(rBase * (0.45 + 0.55 * p.visibility)));
      c.setAttribute("fill", tint.joint);
      c.setAttribute("opacity", String(0.35 + 0.45 * p.visibility));
      c.setAttribute("stroke", "rgba(255,255,255,0.35)");
      c.setAttribute("stroke-width", "0.0018");
      this.gSkel.appendChild(c);
    });
  }

  private redrawGuides(): void {
    while (this.gZone.firstChild) this.gZone.removeChild(this.gZone.firstChild);
    while (this.gRest.firstChild) this.gRest.removeChild(this.gRest.firstChild);

    const sq = centerSquareNorm(this.vw, this.vh);
    const c = this.palette();

    this.drawZonePlate(sq, c);

    if (this.spec.detector === "face") {
      this.drawFaceGuide(sq, c);
    } else if (this.spec.detector === "pose_hands") {
      this.drawHandsGuide(sq, c);
    } else {
      this.drawPoseGuide(sq, c);
    }

    this.drawCornerAccents(sq, c);
  }

  private drawZonePlate(sq: { x: number; y: number; w: number; h: number }, c: StrokePalette): void {
    const r = document.createElementNS(NS, "rect");
    r.setAttribute("x", String(sq.x));
    r.setAttribute("y", String(sq.y));
    r.setAttribute("width", String(sq.w));
    r.setAttribute("height", String(sq.h));
    r.setAttribute("rx", String(Math.min(sq.w, sq.h) * 0.04));
    r.setAttribute("fill", "rgba(15, 23, 42, 0.18)");
    r.setAttribute("stroke", "none");
    this.gZone.appendChild(r);
  }

  private drawFaceGuide(sq: { x: number; y: number; w: number; h: number }, c: StrokePalette): void {
    const cx = sq.x + sq.w * 0.5;
    const cy = sq.y + sq.h * 0.36;
    const rx = sq.w * 0.34;
    const ry = sq.h * 0.28;

    const ell = document.createElementNS(NS, "ellipse");
    ell.setAttribute("cx", String(cx));
    ell.setAttribute("cy", String(cy));
    ell.setAttribute("rx", String(rx));
    ell.setAttribute("ry", String(ry));
    ell.setAttribute("fill", c.fill);
    ell.setAttribute("stroke", c.main);
    ell.setAttribute("stroke-width", "0.006");
    this.gRest.appendChild(ell);

    this.label("Лицо в овале", cx, Math.max(0.02, cy - ry - 0.03), c.main);
  }

  private drawHandsGuide(sq: { x: number; y: number; w: number; h: number }, c: StrokePalette): void {
    const rw = sq.w * 0.72;
    const rh = sq.h * 0.52;
    const cx = sq.x + sq.w / 2;
    const cy = sq.y + sq.h * 0.48;
    const x = cx - rw / 2;
    const y = cy - rh / 2;
    const rr = Math.min(rw, rh) * 0.08;

    const path = roundedRectPath(x, y, rw, rh, rr);
    const p = document.createElementNS(NS, "path");
    p.setAttribute("d", path);
    p.setAttribute("fill", c.fill);
    p.setAttribute("stroke", c.main);
    p.setAttribute("stroke-width", "0.006");
    this.gRest.appendChild(p);

    const sub =
      this.spec.handMode === "single_dominant_wrist"
        ? "Одна рука в зоне"
        : this.spec.handMode === "close_wrist"
          ? "Рука ближе к центру"
          : "Кисти в зоне";
    this.label(sub, cx, Math.max(0.02, y - 0.04), c.main);
  }

  private drawPoseGuide(sq: { x: number; y: number; w: number; h: number }, c: StrokePalette): void {
    const profile = this.spec.poseProfile ?? "full_body";
    let inset = 0.06;
    let caption = "Вся фигура в рамке";

    if (profile === "torso_sit") {
      inset = 0.07;
      caption = "Туловище и колени";
    } else if (profile === "feet_lower") {
      const x = sq.x + sq.w * 0.08;
      const y = sq.y + sq.h * 0.46;
      const w = sq.w * 0.84;
      const h = sq.h * 0.5;
      const rr = Math.min(w, h) * 0.06;
      const p = document.createElementNS(NS, "path");
      p.setAttribute("d", roundedRectPath(x, y, w, h, rr));
      p.setAttribute("fill", c.fill);
      p.setAttribute("stroke", c.main);
      p.setAttribute("stroke-width", "0.006");
      this.gRest.appendChild(p);
      this.label("Стопы в нижней зоне", sq.x + sq.w / 2, Math.max(0.02, y - 0.03), c.main);
      return;
    }

    const x = sq.x + sq.w * inset;
    const y = sq.y + sq.h * inset;
    const w = sq.w * (1 - 2 * inset);
    const h = sq.h * (1 - 2 * inset);
    const rr = Math.min(w, h) * 0.06;

    const path = roundedRectPath(x, y, w, h, rr);
    const p = document.createElementNS(NS, "path");
    p.setAttribute("d", path);
    p.setAttribute("fill", c.fill);
    p.setAttribute("stroke", c.main);
    p.setAttribute("stroke-width", "0.006");
    this.gRest.appendChild(p);

    this.label(caption, sq.x + sq.w / 2, y - 0.035, c.main);
  }

  private label(text: string, x: number, y: number, color: string): void {
    const t = document.createElementNS(NS, "text");
    t.setAttribute("x", String(x));
    t.setAttribute("y", String(y));
    t.setAttribute("text-anchor", "middle");
    t.setAttribute("fill", color);
    t.setAttribute("font-size", "0.028");
    t.setAttribute("font-family", "system-ui, sans-serif");
    t.setAttribute("font-weight", "600");
    t.setAttribute("paint-order", "stroke");
    t.setAttribute("stroke", "rgba(0,0,0,0.55)");
    t.setAttribute("stroke-width", "0.004");
    t.textContent = text;
    this.gRest.appendChild(t);
  }

  private drawCornerAccents(sq: { x: number; y: number; w: number; h: number }, _c: StrokePalette): void {
    const L = Math.min(sq.w, sq.h) * 0.07;
    const t = 0.0045;
    const corners: [number, number, string][] = [
      [sq.x, sq.y, `m0,${L} L0,0 L${L},0`],
      [sq.x + sq.w, sq.y, `m0,${L} L0,0 L-${L},0`],
      [sq.x, sq.y + sq.h, `m0,-${L} L0,0 L${L},0`],
      [sq.x + sq.w, sq.y + sq.h, `m0,-${L} L0,0 L-${L},0`],
    ];
    for (const [tx, ty, d] of corners) {
      const path = document.createElementNS(NS, "path");
      path.setAttribute("transform", `translate(${tx},${ty})`);
      path.setAttribute("d", d);
      path.setAttribute("fill", "none");
      path.setAttribute("stroke", "url(#fg-stroke-grad)");
      path.setAttribute("stroke-width", String(t));
      path.setAttribute("stroke-linecap", "round");
      path.setAttribute("opacity", "0.85");
      this.gRest.appendChild(path);
    }
  }
}

function roundedRectPath(x: number, y: number, w: number, h: number, r: number): string {
  const rr = Math.min(r, w / 2, h / 2);
  return `M ${x + rr} ${y} L ${x + w - rr} ${y} Q ${x + w} ${y} ${x + w} ${y + rr} L ${x + w} ${y + h - rr} Q ${x + w} ${y + h} ${x + w - rr} ${y + h} L ${x + rr} ${y + h} Q ${x} ${y + h} ${x} ${y + h - rr} L ${x} ${y + rr} Q ${x} ${y} ${x + rr} ${y} Z`;
}
