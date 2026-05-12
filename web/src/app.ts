import "./style.css";

import { evaluatePlacement } from "./framing/rules";
import type { FramingTestSpec, PlacementResult } from "./framing/types";
import { PlacementHysteresis } from "./framing/hysteresis";
import {
  extractFaceBoxNorm,
  extractPoseLandmarks,
  getFaceDetector,
  getPoseLandmarker,
} from "./ml/vision";
import { drawVideoCenterSquare } from "./ml/squareFrame";
import { FrameGuideOverlay } from "./ui/frameGuideOverlay";

const THROTTLE_MS = 100;

async function loadTests(): Promise<FramingTestSpec[]> {
  const res = await fetch("/framing_tests.json");
  if (!res.ok) throw new Error("framing_tests.json");
  return res.json() as Promise<FramingTestSpec[]>;
}

function el<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  className?: string,
  text?: string,
): HTMLElementTagNameMap[K] {
  const e = document.createElement(tag);
  if (className) e.className = className;
  if (text !== undefined) e.textContent = text;
  return e;
}

export async function mountApp(root: HTMLElement): Promise<void> {
  const tests = await loadTests();

  root.appendChild(el("h1", "title", "Проверка кадра (MVP, веб)"));

  const row = el("div", "row");
  const label = el("label", "", "Проба: ");
  const select = document.createElement("select");
  select.id = "test-select";
  for (const t of tests) {
    const o = document.createElement("option");
    o.value = t.id;
    o.textContent = t.title;
    select.appendChild(o);
  }
  label.appendChild(select);
  row.appendChild(label);
  root.appendChild(row);

  const hint = el("p", "hint", tests[0]?.hint ?? "");
  root.appendChild(hint);

  const status = el("div", "status status--bad", "Камера не запущена");
  root.appendChild(status);

  const videoWrap = el("div", "video-wrap");
  const video = document.createElement("video");
  video.className = "video";
  video.playsInline = true;
  video.autoplay = true;
  video.muted = true;
  videoWrap.appendChild(video);

  const overlayHost = el("div", "video-overlay-host");
  const frameGuide = new FrameGuideOverlay(tests[0]!);
  frameGuide.setVideoSize(16, 9);
  overlayHost.appendChild(frameGuide.element());
  videoWrap.appendChild(overlayHost);

  root.appendChild(videoWrap);

  /** Квадратный кроп для MediaPipe (стабильнее, меньше предупреждений WASM). */
  const squareCanvas = document.createElement("canvas");

  video.addEventListener("loadedmetadata", () => {
    frameGuide.setVideoSize(video.videoWidth, video.videoHeight);
  });
  new ResizeObserver(() => {
    if (video.videoWidth && video.videoHeight) {
      frameGuide.setVideoSize(video.videoWidth, video.videoHeight);
    }
  }).observe(videoWrap);

  const stab = el("div", "stability", "Стабильность: 0/10");
  root.appendChild(stab);

  const btnRow = el("div", "btn-row");
  const btnCam = el("button", "btn", "Включить камеру") as HTMLButtonElement;
  const btnRec = el("button", "btn btn--primary", "Начать запись") as HTMLButtonElement;
  btnRec.disabled = true;
  btnRow.appendChild(btnCam);
  btnRow.appendChild(btnRec);
  root.appendChild(btnRow);

  const foot = el(
    "footer",
    "foot",
    "MediaPipe в браузере (модели с CDN). Сообщение про OpenGL в консоли от WASM — можно игнорировать.",
  );
  root.appendChild(foot);

  let spec: FramingTestSpec = tests[0]!;
  const hysteresis = new PlacementHysteresis(10, 8);
  let stream: MediaStream | null = null;
  let lastInfer = 0;
  let raf = 0;
  let recording = false;
  let mediaRecorder: MediaRecorder | null = null;
  const chunks: Blob[] = [];

  select.addEventListener("change", () => {
    const t = tests.find((x) => x.id === select.value);
    if (t) {
      spec = t;
      hint.textContent = t.hint;
      hysteresis.clear();
      frameGuide.setSpec(spec);
    }
  });

  function applyStatus(r: PlacementResult): void {
    hysteresis.push(r.signal === "ok");
    status.textContent = r.detailMessage;
    status.className =
      "status " +
      (r.signal === "ok"
        ? "status--ok"
        : r.signal === "adjusting"
          ? "status--warn"
          : "status--bad");
    stab.textContent = `Стабильность: ${hysteresis.okCountInWindow}/${hysteresis.window}${hysteresis.isStableOk ? " — можно записывать" : ""}`;
    btnRec.disabled = recording ? false : !hysteresis.isStableOk;
    frameGuide.setSignal(r.signal);
  }

  async function inferFrame(): Promise<void> {
    if (!stream || video.readyState < 2) return;
    const now = performance.now();
    if (now - lastInfer < THROTTLE_MS) return;
    lastInfer = now;

    const vw = video.videoWidth;
    const vh = video.videoHeight;
    if (!vw || !vh) return;

    const side = drawVideoCenterSquare(video, squareCanvas);
    if (!side) return;

    let poseLms = null as ReturnType<typeof extractPoseLandmarks>;
    let faceBox = null as ReturnType<typeof extractFaceBoxNorm>;

    try {
      if (spec.detector === "face") {
        const face = await getFaceDetector();
        const fr = face.detectForVideo(squareCanvas, now);
        faceBox = extractFaceBoxNorm(fr, side, side);
      } else {
        const pose = await getPoseLandmarker();
        const pr = pose.detectForVideo(squareCanvas, now);
        poseLms = extractPoseLandmarks(pr);
      }
    } catch (err) {
      console.error(err);
      const msg =
        err instanceof Error ? err.message : typeof err === "string" ? err : "неизвестная ошибка";
      applyStatus({
        signal: "bad",
        confidence01: 0,
        detailMessage:
          msg.length > 120
            ? `Ошибка ML: ${msg.slice(0, 120)}… (см. консоль; модели с CDN)`
            : `Ошибка ML: ${msg} (см. консоль; модели с CDN)`,
      });
      frameGuide.setPoseLandmarks(null);
      return;
    }

    const r = evaluatePlacement(spec, poseLms, faceBox);
    applyStatus(r);
    if (spec.detector === "face") {
      frameGuide.setPoseLandmarks(null);
    } else {
      frameGuide.setPoseLandmarks(poseLms);
    }
  }

  function loop(): void {
    if (!stream) return;
    raf = requestAnimationFrame(async () => {
      if (!stream) return;
      if (!recording) await inferFrame();
      loop();
    });
  }

  btnCam.addEventListener("click", async () => {
    if (stream) {
      cancelAnimationFrame(raf);
      stream.getTracks().forEach((t) => t.stop());
      stream = null;
      video.srcObject = null;
      btnCam.textContent = "Включить камеру";
      status.textContent = "Камера выключена";
      hysteresis.clear();
      frameGuide.setPoseLandmarks(null);
      btnRec.disabled = true;
      return;
    }
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: "environment", width: { ideal: 1280 } },
        audio: false,
      });
    } catch {
      status.textContent = "Нет доступа к камере.";
      return;
    }
    video.srcObject = stream;
    btnCam.textContent = "Выключить камеру";
    status.textContent = "Загрузка моделей…";
    try {
      if (spec.detector === "face") await getFaceDetector();
      else await getPoseLandmarker();
    } catch {
      status.textContent = "Не удалось загрузить модели (CDN / сеть).";
      stream.getTracks().forEach((t) => t.stop());
      stream = null;
      video.srcObject = null;
      btnCam.textContent = "Включить камеру";
      frameGuide.setPoseLandmarks(null);
      return;
    }
    status.textContent = "Анализ кадра…";
    hysteresis.clear();
    loop();
  });

  btnRec.addEventListener("click", async () => {
    if (!stream) return;
    if (!recording) {
      if (!hysteresis.isStableOk) return;
      chunks.length = 0;
      const mime =
        MediaRecorder.isTypeSupported("video/webm;codecs=vp9")
          ? "video/webm;codecs=vp9"
          : MediaRecorder.isTypeSupported("video/webm")
            ? "video/webm"
            : "";
      mediaRecorder = new MediaRecorder(stream, mime ? { mimeType: mime } : undefined);
      mediaRecorder.ondataavailable = (ev) => {
        if (ev.data.size) chunks.push(ev.data);
      };
      mediaRecorder.onstop = () => {
        const blob = new Blob(chunks, { type: mediaRecorder?.mimeType || "video/webm" });
        const a = document.createElement("a");
        a.href = URL.createObjectURL(blob);
        a.download = `probe_${spec.id}_${Date.now()}.webm`;
        a.click();
        URL.revokeObjectURL(a.href);
      };
      mediaRecorder.start(200);
      recording = true;
      btnRec.textContent = "Остановить запись";
      btnRec.disabled = false;
    } else {
      mediaRecorder?.stop();
      recording = false;
      btnRec.textContent = "Начать запись";
      btnRec.disabled = !hysteresis.isStableOk;
    }
  });
}
